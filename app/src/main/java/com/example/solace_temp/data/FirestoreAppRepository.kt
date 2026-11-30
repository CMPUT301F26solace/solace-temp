/**
 * FirestoreAppRepository.kt
 * 
 * Purpose: Provides a Firestore-backed implementation of [AppRepository].
 * It manages real-time data synchronization with Firebase Firestore for profiles, campsites, lotteries, etc.
 * 
 * Needs Change/Issues:
 * - Device ID is used as an authentication mechanism, which is not secure for production. Real Firebase Auth should be implemented.
 * - Callbacks and snapshot listeners are not properly cleaned up or cancelled, which may cause memory leaks.
 */
package com.example.solace_temp.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.solace_temp.models.AccountStatus
import com.example.solace_temp.models.AdminAuditAccessLog
import com.example.solace_temp.models.AdminCampsiteDeletionLog
import com.example.solace_temp.models.AdminImageRemovalLog
import com.example.solace_temp.models.AdminOwnerRemovalLog
import com.example.solace_temp.models.AdminProfileRemovalLog
import com.example.solace_temp.models.AdminRatingRemovalLog
import com.example.solace_temp.models.AppNotification
import com.example.solace_temp.models.BroadcastNotification
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.CampsiteReview
import com.example.solace_temp.models.CancellationOutcome
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.MediaEntityType
import com.example.solace_temp.models.MessageDeliveryStatus
import com.example.solace_temp.models.MessageType
import com.example.solace_temp.models.NotificationChannel
import com.example.solace_temp.models.NotificationDeliveryStatus
import com.example.solace_temp.models.NotificationType
import com.example.solace_temp.models.OwnerEntrantMessage
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.SystemNotificationLog
import com.example.solace_temp.models.UploadedMediaAsset
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.models.buildConversationId
import com.example.solace_temp.models.isUpcomingAndCancellable
import com.example.solace_temp.ui.screens.isCampsiteAvailableForLottery
import com.example.solace_temp.validation.WaitingListException
import com.example.solace_temp.validation.WaitingListRules
import com.example.solace_temp.validation.WaitlistNotificationRules
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.storage.FirebaseStorage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Implementation of [AppRepository] using Firebase Firestore as the backend.
 * Provides real-time data flow using SnapshotListeners.
 * 
 * @property context The application context used to extract the device ID.
 */
class FirestoreAppRepository(context: Context) : AppRepository {

    /** Instance of Firebase Firestore used for database operations. */
    private val reviewResolver = context.applicationContext.contentResolver
    private val db = FirebaseFirestore.getInstance()

    /** 
     * Unique hardware ID for the device. 
     * Used for identifying users automatically on launch without requiring login (US 01.07.01). 
     */
    private val deviceId: String = DeviceIdentityManager.getOrCreateDeviceId(context)

    /** Mutable flow for the current user's profile state. */
    private val _currentProfile = MutableStateFlow(
        Profile(
            deviceId = deviceId,
            name = "New Explorer",
            email = "",
            phone = "",
            role = UserRole.ENTRANT,
            isAdmin = false
        )
    )
    
    /** Exposes the current profile flow. */
    override val currentProfile: StateFlow<Profile> = _currentProfile.asStateFlow()

    /** Mutable flow containing all user profiles. */
    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())

    /** Exposes the list of all profiles flow. */
    override val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    /** Mutable flow containing all campsites. */
    private val _campsites = MutableStateFlow<List<Campsite>>(emptyList())
    
    /** Exposes the list of campsites flow. */
    override val campsites: StateFlow<List<Campsite>> = _campsites.asStateFlow()

    /** Mutable flow containing all lotteries. */
    private val _lotteries = MutableStateFlow<List<Lottery>>(emptyList())
    
    /** Exposes the list of lotteries flow. */
    override val lotteries: StateFlow<List<Lottery>> = _lotteries.asStateFlow()

    private val _lotteryLoadError = MutableStateFlow<String?>(null)
    override val lotteryLoadError: StateFlow<String?> = _lotteryLoadError.asStateFlow()

    /** Mutable flow containing all reservations. */
    private val _reservations = MutableStateFlow<List<Reservation>>(emptyList())
    
    /** Exposes the list of reservations flow. */
    override val reservations: StateFlow<List<Reservation>> = _reservations.asStateFlow()

    /** Mutable flow containing the current user's notifications. */
    private val _notifications = MutableStateFlow<List<AppNotification>>(emptyList())

    /** Prevents [listenToCurrentProfile] from immediately recreating a deleted profile doc. */
    private var isProfileDeleted = false
    
    /** Exposes the list of notifications flow. */
    override val notifications: StateFlow<List<AppNotification>> = _notifications.asStateFlow()

    private val _ownerEntrantMessages = MutableStateFlow<List<OwnerEntrantMessage>>(emptyList())

    override val ownerEntrantMessages: StateFlow<List<OwnerEntrantMessage>> = _ownerEntrantMessages.asStateFlow()

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _allPlatformNotifications = MutableStateFlow<List<Pair<AppNotification, Long>>>(emptyList())
    private val _allPlatformBroadcasts = MutableStateFlow<List<BroadcastNotification>>(emptyList())
    private val _notificationsLogError = MutableStateFlow<String?>(null)
    private val _broadcastsLogError = MutableStateFlow<String?>(null)
    private val notificationFallbackTimestamps = ConcurrentHashMap<String, Long>()

    override val systemNotificationLogs: StateFlow<List<SystemNotificationLog>> = combine(
        _allPlatformNotifications,
        _allPlatformBroadcasts,
        _profiles,
        _campsites
    ) { allNotifs, allBroadcasts, allProfiles, allCampsites ->
        val profilesById = allProfiles.associateBy { it.deviceId }
        val campsitesById = allCampsites.associateBy { it.id }
        val broadcastIds = allBroadcasts.map { it.id }.toSet()

        val broadcastLogs = allBroadcasts.map { broadcast ->
            val senderProfile = profilesById[broadcast.ownerId]
            val siteName = broadcast.campsiteName.ifBlank {
                campsitesById[broadcast.campsiteId]?.name.orEmpty()
            }
            val audience = if (broadcast.lotteryName.isNotBlank()) {
                "Waitlist Entrants (${broadcast.lotteryName})"
            } else {
                "Waitlist Entrants"
            }
            SystemNotificationLog(
                id = broadcast.id,
                senderId = broadcast.ownerId,
                senderName = senderProfile?.name?.ifBlank { broadcast.ownerId } ?: broadcast.ownerId,
                senderRole = senderProfile?.role ?: UserRole.CAMPSITE_OWNER,
                recipientIds = broadcast.recipientIds,
                targetAudienceGroup = audience,
                campsiteId = broadcast.campsiteId,
                campsiteName = siteName,
                title = broadcast.title,
                messageBody = broadcast.message,
                type = NotificationType.OWNER_BROADCAST,
                deliveryStatus = NotificationDeliveryStatus.SENT,
                channel = NotificationChannel.IN_APP,
                timestampMillis = broadcast.sentAtMillis
            )
        }

        val notificationLogs = allNotifs
            .filter { (notif, _) -> notif.broadcastId.isBlank() || notif.broadcastId !in broadcastIds }
            .map { (notif, tsMillis) ->
                val senderId = notif.senderId.ifBlank { "system" }
                val senderProfile = profilesById[senderId]
                val senderName = senderProfile?.name?.ifBlank { senderId }
                    ?: if (senderId == "system") "Solace System" else senderId
                val senderRole = senderProfile?.role ?: when {
                    senderId == "system" || notif.id.startsWith("notif-owner-ban-") -> UserRole.ADMIN
                    else -> UserRole.CAMPSITE_OWNER
                }
                val notifType = when {
                    notif.id.startsWith("notif-owner-ban-") -> NotificationType.SYSTEM_UPDATE
                    notif.broadcastId.isNotBlank() -> NotificationType.OWNER_BROADCAST
                    notif.isLotteryWin ||
                        notif.id.startsWith("notif-lot") ||
                        notif.id.startsWith("notif-lose-") ||
                        notif.id.startsWith("notif-coowner-") ||
                        notif.title.contains("lottery", ignoreCase = true) -> NotificationType.LOTTERY_DRAW
                    notif.reservationConfirmationId.isNotBlank() ||
                        notif.id.startsWith("notif-res") ||
                        notif.id.startsWith("notif-cancel-") ||
                        notif.id.startsWith("notif-owner-cancel-") ||
                        notif.title.contains("Reservation", ignoreCase = true) ||
                        notif.title.contains("Booking", ignoreCase = true) -> NotificationType.RESERVATION_ALERT
                    else -> NotificationType.SYSTEM_UPDATE
                }
                val audienceGroup = when (notifType) {
                    NotificationType.LOTTERY_DRAW -> if (notif.isLotteryWin) "Lottery Winner" else "Lottery Waitlist"
                    NotificationType.OWNER_BROADCAST -> "Waitlist Entrants"
                    NotificationType.RESERVATION_ALERT, NotificationType.SYSTEM_UPDATE -> "Individual User"
                }
                val siteName = campsitesById[notif.campsiteId]?.name.orEmpty()
                SystemNotificationLog(
                    id = notif.id,
                    senderId = senderId,
                    senderName = senderName,
                    senderRole = senderRole,
                    recipientIds = listOfNotNull(notif.recipientId.takeIf { it.isNotBlank() }),
                    targetAudienceGroup = audienceGroup,
                    campsiteId = notif.campsiteId,
                    campsiteName = siteName,
                    title = notif.title,
                    messageBody = notif.message,
                    type = notifType,
                    deliveryStatus = NotificationDeliveryStatus.SENT,
                    channel = NotificationChannel.IN_APP,
                    timestampMillis = tsMillis
                )
            }

        (broadcastLogs + notificationLogs)
            .distinctBy { it.id }
            .sortedByDescending { it.timestampMillis }
    }.stateIn(
        scope = repoScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    override val notificationLogsError: StateFlow<String?> = combine(
        _notificationsLogError,
        _broadcastsLogError
    ) { notifErr, broadcastErr ->
        notifErr ?: broadcastErr
    }.stateIn(
        scope = repoScope,
        started = SharingStarted.Eagerly,
        initialValue = null
    )

    /** Mutable flow containing the waitlist notifications this owner has sent. */
    private val _sentBroadcasts = MutableStateFlow<List<BroadcastNotification>>(emptyList())
    override val sentBroadcasts: StateFlow<List<BroadcastNotification>> = _sentBroadcasts.asStateFlow()

    private val _sentBroadcastsError = MutableStateFlow<String?>(null)
    override val sentBroadcastsError: StateFlow<String?> = _sentBroadcastsError.asStateFlow()

    private val _adminAuditLogs = MutableStateFlow<List<AdminAuditAccessLog>>(emptyList())
    override val adminAuditLogs: StateFlow<List<AdminAuditAccessLog>> = _adminAuditLogs.asStateFlow()

    private val _adminCampsiteDeletionLogs = MutableStateFlow<List<AdminCampsiteDeletionLog>>(emptyList())
    override val adminCampsiteDeletionLogs: StateFlow<List<AdminCampsiteDeletionLog>> =
        _adminCampsiteDeletionLogs.asStateFlow()

    private val _adminProfileRemovalLogs = MutableStateFlow<List<AdminProfileRemovalLog>>(emptyList())
    override val adminProfileRemovalLogs: StateFlow<List<AdminProfileRemovalLog>> =
        _adminProfileRemovalLogs.asStateFlow()

    private val _adminOwnerRemovalLogs = MutableStateFlow<List<AdminOwnerRemovalLog>>(emptyList())
    override val adminOwnerRemovalLogs: StateFlow<List<AdminOwnerRemovalLog>> =
        _adminOwnerRemovalLogs.asStateFlow()

    override fun logAdminAuditAccess(
        adminId: String,
        adminName: String,
        reservationId: String,
        ownerId: String,
        entrantId: String
    ) {
        val entry = AdminAuditAccessLog(
            id = "audit-${UUID.randomUUID().toString().take(8)}",
            adminId = adminId,
            adminName = adminName.ifBlank { "Admin" },
            targetReservationId = reservationId,
            targetOwnerId = ownerId,
            targetEntrantId = entrantId,
            timestampMillis = System.currentTimeMillis()
        )
        _adminAuditLogs.update { list ->
            if (list.none { it.id == entry.id }) listOf(entry) + list else list
        }
        db.collection("adminAuditLogs")
            .document(entry.id)
            .set(entry)
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Failed to persist admin audit log ${entry.id}", error)
            }
    }

    init {
        listenToCurrentProfile()
        listenToAllProfiles()
        listenToCampsites()
        listenToLotteries()
        listenToReservations()
        listenToNotifications()
        listenToAllNotifications()
        listenToOwnerEntrantMessages()
        listenToSentBroadcasts()
        listenToAllBroadcasts()
        listenToCampsiteReviews()
        listenToAdminAuditLogs()
        listenToAdminCampsiteDeletionLogs()
        listenToAdminProfileRemovalLogs()
        listenToAdminOwnerRemovalLogs()
        listenToAdminRatingRemovalLogs()
    }

    /** Sets up a Firestore listener for the current user's profile document. */
    private fun listenToCurrentProfile() {
        val docRef = db.collection("profiles").document(deviceId)
        docRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.e("FirestoreRepo", "Profile listen failed", error)
                return@addSnapshotListener
            }
            if (snapshot != null && snapshot.exists()) {
                isProfileDeleted = false
                val profile = snapshot.toObject(Profile::class.java)
                if (profile != null) {
                    val rawAdmin = snapshot.getBoolean("admin") ?: snapshot.getBoolean("isAdmin")
                    val updated = if (rawAdmin != null) profile.copy(isAdmin = rawAdmin) else profile
                    _currentProfile.value = updated
                }
            } else if (!isProfileDeleted) {
                // First time this device opens the app -> create profile document in Firestore
                docRef.set(_currentProfile.value)
            }
        }
    }

    /** Sets up a Firestore listener for all user profiles. */
    private fun listenToAllProfiles() {
        db.collection("profiles").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) return@addSnapshotListener
            val list = snapshot.documents.mapNotNull { doc ->
                val p = doc.toObject(Profile::class.java) ?: return@mapNotNull null
                val rawAdmin = doc.getBoolean("admin") ?: doc.getBoolean("isAdmin")
                if (rawAdmin != null) p.copy(isAdmin = rawAdmin) else p
            }
            _profiles.value = list
        }
    }

    /** Sets up a Firestore listener for the campsites collection. */
    private fun listenToCampsites() {
        db.collection("campsites").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) return@addSnapshotListener
            _campsites.value = snapshot.toObjects(Campsite::class.java)
        }
    }

    override fun deleteEntrantProfile(
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val targetId = entrantId.ifBlank { deviceId }
        if (targetId.isBlank()) {
            onResult(Result.failure(IllegalStateException("Profile ID is unavailable.")))
            return
        }

        val profileToDelete = _profiles.value.find { it.deviceId == targetId }
            ?: _currentProfile.value.takeIf { it.deviceId == targetId }

        fun removeFromWaitingListsAndProfile() {
            if (targetId == deviceId) {
                isProfileDeleted = true
            }

            // 1. Remove entrant from all lotteries' waiting lists in Firestore
            db.collection("lotteries").get()
                .addOnSuccessListener { snap ->
                    val batch = db.batch()
                    for (doc in snap.documents) {
                        val lot = doc.toObject(Lottery::class.java) ?: continue
                        if (targetId in lot.waitingListEntrantIds || targetId in lot.waitlistJoinedAtMillis) {
                            val updatedWaitlist = lot.waitingListEntrantIds.filterNot { it == targetId }
                            val updatedJoinedAt = lot.waitlistJoinedAtMillis - targetId
                            batch.update(
                                doc.reference,
                                mapOf(
                                    "waitingListEntrantIds" to updatedWaitlist,
                                    "waitlistJoinedAtMillis" to updatedJoinedAt
                                )
                            )
                        }
                    }

                    // 2. Permanently delete the entrant's profile document
                    batch.delete(db.collection("profiles").document(targetId))

                    batch.commit()
                        .addOnSuccessListener {
                            _profiles.update { list -> list.filterNot { it.deviceId == targetId } }
                            _lotteries.update { list ->
                                list.map { lot ->
                                    lot.copy(
                                        waitingListEntrantIds = lot.waitingListEntrantIds.filterNot { it == targetId },
                                        waitlistJoinedAtMillis = lot.waitlistJoinedAtMillis - targetId
                                    )
                                }
                            }
                            if (targetId == deviceId) {
                                _currentProfile.value = Profile(
                                    deviceId = targetId,
                                    name = "",
                                    email = "",
                                    phone = "",
                                    role = UserRole.ENTRANT,
                                    isAdmin = false
                                )
                            }
                            onResult(Result.success(Unit))
                        }
                        .addOnFailureListener { err ->
                            isProfileDeleted = false
                            Log.e("FirestoreRepo", "Failed to delete profile $targetId", err)
                            onResult(Result.failure(err))
                        }
                }
                .addOnFailureListener { err ->
                    isProfileDeleted = false
                    Log.e("FirestoreRepo", "Failed to load lotteries for profile deletion", err)
                    onResult(Result.failure(err))
                }
        }

        // Delete associated profile picture from Firebase Storage if present
        val imageUrl = profileToDelete?.profileImageUrl.orEmpty()
        if (imageUrl.isNotBlank() && (imageUrl.startsWith("gs://") || imageUrl.contains("firebasestorage"))) {
            runCatching {
                FirebaseStorage.getInstance().getReferenceFromUrl(imageUrl).delete()
                    .addOnCompleteListener { removeFromWaitingListsAndProfile() }
            }.onFailure {
                Log.w("FirestoreRepo", "Could not resolve storage ref for profile image, continuing deletion", it)
                removeFromWaitingListsAndProfile()
            }
        } else {
            removeFromWaitingListsAndProfile()
        }
    }

    /** Sets up a Firestore listener for the lotteries collection. */
    private fun listenToLotteries() {
        db.collection("lotteries").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) {
                _lotteryLoadError.value = error?.localizedMessage ?: "Could not load lotteries."
                return@addSnapshotListener
            }
            _lotteryLoadError.value = null
            _lotteries.value = snapshot.toObjects(Lottery::class.java)
            triggerExpiredLotteryDraws()
        }
    }

    private fun parseReservationDoc(doc: DocumentSnapshot): Reservation? = try {
        doc.toObject(Reservation::class.java)?.let { res ->
            res.copy(
                id = res.id.ifBlank { doc.id },
                bookedDates = res.bookedDates.ifEmpty {
                    legacyBookingNights(doc.getString("startDate"), doc.getString("endDate"))
                }
            )
        }
    } catch (e: Exception) {
        Log.w("FirestoreRepo", "Fallback parsing reservation ${doc.id}", e)
        val rawStatus = doc.getString("status").orEmpty()
        val mappedStatus = when (rawStatus.uppercase()) {
            "CONFIRMED", "ACTIVE" -> ReservationStatus.ACTIVE
            "CANCELLED" -> ReservationStatus.CANCELLED
            "INVITED" -> ReservationStatus.INVITED
            "PAST", "COMPLETED" -> ReservationStatus.PAST
            "REJECTED" -> ReservationStatus.REJECTED
            else -> ReservationStatus.ACTIVE
        }
        val campsiteId = doc.getString("campsiteId").orEmpty()
        val campsiteName = doc.getString("campsiteName")
            ?: _campsites.value.find { it.id == campsiteId }?.name.orEmpty()
        val bookedDates = (doc.get("bookedDates") as? List<*>)
            ?.mapNotNull { it as? String }
            .orEmpty().ifEmpty {
                legacyBookingNights(doc.getString("startDate"), doc.getString("endDate"))
            }

        Reservation(
            id = doc.id,
            campsiteId = campsiteId,
            campsiteName = campsiteName,
            entrantId = doc.getString("entrantId").orEmpty(),
            ownerId = doc.getString("ownerId").orEmpty(),
            bookedDates = bookedDates,
            status = mappedStatus,
            agreedToRules = doc.getBoolean("agreedToRules") ?: true,
            cancelledAtMillis = doc.getLong("cancelledAtMillis")
        )
    }

    /** Sets up a Firestore listener for the reservations collection. */
    private fun listenToReservations() {
        db.collection("reservations").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) return@addSnapshotListener
            _reservations.value = snapshot.documents.mapNotNull { doc -> parseReservationDoc(doc) }
        }
    }

    /** Sets up a Firestore listener for notifications directed at the current device ID. */
    private fun listenToNotifications() {
        db.collection("notifications")
            .whereEqualTo("recipientId", deviceId)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                _notifications.value = snapshot.documents.map { doc ->
                    val parsed = doc.toObject(AppNotification::class.java) ?: AppNotification()
                    val seenFlag = doc.getBoolean("isSeen") ?: doc.getBoolean("seen") ?: parsed.isSeen
                    val winFlag = doc.getBoolean("isLotteryWin") ?: doc.getBoolean("lotteryWin") ?: parsed.isLotteryWin
                    parsed.copy(
                        id = doc.id,
                        isSeen = seenFlag,
                        isLotteryWin = winFlag
                    )
                }
            }
    }

    /** Sets up a platform-wide Firestore listener on `notifications` for administrative audit logs. */
    private fun listenToAllNotifications() {
        db.collection("notifications")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    _notificationsLogError.value =
                        error?.localizedMessage ?: "Could not load notification logs."
                    return@addSnapshotListener
                }
                _notificationsLogError.value = null
                _allPlatformNotifications.value = snapshot.documents.map { doc ->
                    val parsed = doc.toObject(AppNotification::class.java) ?: AppNotification()
                    val seenFlag = doc.getBoolean("isSeen") ?: doc.getBoolean("seen") ?: parsed.isSeen
                    val winFlag = doc.getBoolean("isLotteryWin") ?: doc.getBoolean("lotteryWin") ?: parsed.isLotteryWin
                    val notif = parsed.copy(
                        id = doc.id,
                        isSeen = seenFlag,
                        isLotteryWin = winFlag
                    )
                    notif to resolveNotificationTimestampMillis(doc, notif)
                }
            }
    }

    private fun resolveNotificationTimestampMillis(doc: DocumentSnapshot, notif: AppNotification): Long {
        val explicitMillis = doc.getLong("timestampMillis")
            ?: doc.getLong("sentAtMillis")
            ?: doc.getLong("createdAtMillis")
            ?: doc.getTimestamp("createdAt")?.toDate()?.time
            ?: doc.getTimestamp("sentAt")?.toDate()?.time
        if (explicitMillis != null && explicitMillis > 0L) {
            return explicitMillis
        }

        val idSuffixMillis = notif.id.substringAfterLast('-', "").toLongOrNull()
        if (idSuffixMillis != null && idSuffixMillis > 1_000_000_000_000L) {
            return idSuffixMillis
        }

        val rawTimestamp = notif.timestamp.trim()
        if (rawTimestamp.isNotBlank()) {
            for (locale in listOf(Locale.getDefault(), Locale.US)) {
                runCatching {
                    SimpleDateFormat("MMM dd, yyyy · h:mm a", locale).parse(rawTimestamp)?.time
                }.getOrNull()?.let { return it }
            }
            if (rawTimestamp.startsWith("Today · ", ignoreCase = true)) {
                val timePart = rawTimestamp.substringAfter("Today · ").trim()
                for (locale in listOf(Locale.getDefault(), Locale.US)) {
                    runCatching {
                        val parsedTime = SimpleDateFormat("h:mm a", locale).parse(timePart)
                        if (parsedTime != null) {
                            val timeCal = Calendar.getInstance().apply { time = parsedTime }
                            Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, timeCal.get(Calendar.HOUR_OF_DAY))
                                set(Calendar.MINUTE, timeCal.get(Calendar.MINUTE))
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }.timeInMillis
                        } else null
                    }.getOrNull()?.let { return it }
                }
            }
        }

        return notificationFallbackTimestamps.getOrPut(doc.id) { System.currentTimeMillis() }
    }

    /** Sets up a Firestore listener for the waitlist notifications sent from this device. */
    private fun listenToSentBroadcasts() {
        db.collection("broadcasts")
            .whereEqualTo("ownerId", deviceId)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    _sentBroadcastsError.value = error?.localizedMessage ?: "Could not load sent notifications."
                    return@addSnapshotListener
                }
                _sentBroadcastsError.value = null
                _sentBroadcasts.value = WaitlistNotificationRules.sentBy(
                    deviceId,
                    snapshot.toObjects(BroadcastNotification::class.java)
                )
            }
    }

    /** Sets up a platform-wide Firestore listener on `broadcasts` for administrative audit logs. */
    private fun listenToAllBroadcasts() {
        db.collection("broadcasts")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    _broadcastsLogError.value =
                        error?.localizedMessage ?: "Could not load broadcast logs."
                    return@addSnapshotListener
                }
                _broadcastsLogError.value = null
                _allPlatformBroadcasts.value = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(BroadcastNotification::class.java)?.let { broadcast ->
                        broadcast.copy(id = broadcast.id.ifBlank { doc.id })
                    }
                }
            }
    }

    /** Sets up a Firestore listener for the ownerEntrantMessages collection. */
    private fun listenToOwnerEntrantMessages() {
        db.collection("ownerEntrantMessages")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                _ownerEntrantMessages.value = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(OwnerEntrantMessage::class.java)?.let { msg ->
                        msg.copy(
                            id = msg.id.ifBlank { doc.id },
                            conversationId = msg.conversationId.ifBlank {
                                buildConversationId(msg.ownerId, msg.entrantId)
                            }
                        )
                    }
                }.sortedBy { it.timestampMillis }
            }
    }

    /** Sets up a Firestore listener for the adminAuditLogs collection. */
    private fun listenToAdminAuditLogs() {
        db.collection("adminAuditLogs")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                _adminAuditLogs.value = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(AdminAuditAccessLog::class.java)?.let { log ->
                        log.copy(id = log.id.ifBlank { doc.id })
                    }
                }.sortedByDescending { it.timestampMillis }
            }
    }

    /** Sets up a Firestore listener for the adminCampsiteDeletionLogs collection. */
    private fun listenToAdminCampsiteDeletionLogs() {
        db.collection("adminCampsiteDeletionLogs")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                _adminCampsiteDeletionLogs.value = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(AdminCampsiteDeletionLog::class.java)?.let { log ->
                        log.copy(id = log.id.ifBlank { doc.id })
                    }
                }.sortedByDescending { it.timestampMillis }
            }
    }

    /** Sets up a Firestore listener for the adminProfileRemovalLogs collection. */
    private fun listenToAdminProfileRemovalLogs() {
        db.collection("adminProfileRemovalLogs")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                _adminProfileRemovalLogs.value = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(AdminProfileRemovalLog::class.java)?.let { log ->
                        log.copy(id = log.id.ifBlank { doc.id })
                    }
                }.sortedByDescending { it.timestampMillis }
            }
    }

    /** Sets up a Firestore listener for the adminOwnerRemovalLogs collection. */
    private fun listenToAdminOwnerRemovalLogs() {
        db.collection("adminOwnerRemovalLogs")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                _adminOwnerRemovalLogs.value = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(AdminOwnerRemovalLog::class.java)?.let { log ->
                        log.copy(id = log.id.ifBlank { doc.id })
                    }
                }.sortedByDescending { it.timestampMillis }
            }
    }

    /** Sets up a Firestore listener for the adminRatingRemovalLogs collection. */
    private fun listenToAdminRatingRemovalLogs() {
        db.collection("adminRatingRemovalLogs")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                _adminRatingRemovalLogs.value = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(AdminRatingRemovalLog::class.java)?.let { log ->
                        log.copy(id = log.id.ifBlank { doc.id })
                    }
                }.sortedByDescending { it.timestampMillis }
            }
    }

    /**
     * Sends a 2-way direct message between a campsite owner and an entrant and persists it to Firestore.
     */
    override fun sendDirectMessage(
        ownerId: String,
        ownerName: String,
        entrantId: String,
        entrantName: String,
        senderId: String,
        senderRole: UserRole,
        campsiteId: String,
        campsiteName: String,
        reservationId: String,
        reservationStatus: ReservationStatus,
        messageType: MessageType,
        messageText: String,
        mediaUrl: String?,
        mediaPreviewUrl: String?,
        onResult: (Result<OwnerEntrantMessage>) -> Unit
    ) {
        val trimmedText = messageText.trim()
        when {
            ownerId.isBlank() || entrantId.isBlank() || senderId.isBlank() -> {
                onResult(Result.failure(IllegalArgumentException("Owner, entrant, and sender IDs are required.")))
                return
            }
            messageType == MessageType.TEXT && trimmedText.isBlank() -> {
                onResult(Result.failure(IllegalArgumentException("Message text cannot be empty.")))
                return
            }
            (messageType == MessageType.GIF || messageType == MessageType.IMAGE) && mediaUrl.isNullOrBlank() -> {
                onResult(Result.failure(IllegalArgumentException("Media URL is required for ${messageType.name} messages.")))
                return
            }
        }

        val msgId = "msg-${UUID.randomUUID().toString().take(12)}"
        val message = OwnerEntrantMessage(
            id = msgId,
            ownerId = ownerId,
            ownerName = ownerName,
            entrantId = entrantId,
            entrantName = entrantName,
            campsiteId = campsiteId,
            campsiteName = campsiteName,
            reservationId = reservationId,
            reservationStatus = reservationStatus,
            messageText = trimmedText,
            timestampMillis = System.currentTimeMillis(),
            status = MessageDeliveryStatus.SENT,
            conversationId = buildConversationId(ownerId, entrantId),
            senderId = senderId,
            senderRole = senderRole,
            messageType = messageType,
            mediaUrl = mediaUrl,
            mediaPreviewUrl = mediaPreviewUrl,
            reactions = emptyMap(),
            hasReservationContext = reservationId.isNotBlank()
        )

        _ownerEntrantMessages.update { list ->
            if (list.none { it.id == msgId }) list + message else list
        }

        db.collection("ownerEntrantMessages")
            .document(msgId)
            .set(message)
            .addOnSuccessListener {
                onResult(Result.success(message))
            }
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Failed to send direct message $msgId", error)
                _ownerEntrantMessages.update { list -> list.filterNot { it.id == msgId } }
                onResult(Result.failure(error))
            }
    }

    /**
     * Uploads a local chat image URI to Cloudinary and returns the resulting secure URL.
     */
    override fun uploadChatImage(
        context: Context,
        imageUri: Uri,
        onResult: (Result<String>) -> Unit
    ) {
        repoScope.launch {
            val result = CloudinaryUploadClient.uploadImage(context, imageUri)
            onResult(result)
        }
    }

    /**
     * Atomically toggles an emoji reaction from [userId] on `ownerEntrantMessages/{messageId}`
     * using a Firestore transaction, removing any emoji key whose user list becomes empty.
     */
    override fun toggleMessageReaction(
        messageId: String,
        emoji: String,
        userId: String
    ) {
        if (messageId.isBlank() || emoji.isBlank() || userId.isBlank()) return

        _ownerEntrantMessages.update { list ->
            list.map { msg ->
                if (msg.id == messageId) {
                    msg.copy(reactions = toggleReactionMap(msg.reactions, emoji, userId))
                } else msg
            }
        }

        val docRef = db.collection("ownerEntrantMessages").document(messageId)
        db.runTransaction { transaction ->
            val snapshot = transaction.get(docRef)
            if (!snapshot.exists()) return@runTransaction null
            val rawReactions = (snapshot.get("reactions") as? Map<*, *>)
                ?.mapNotNull { (key, value) ->
                    val emojiKey = key as? String ?: return@mapNotNull null
                    val userList = (value as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                    emojiKey to userList
                }
                ?.toMap()
                ?: emptyMap()
            val updated = toggleReactionMap(rawReactions, emoji, userId)
            transaction.update(docRef, "reactions", updated)
            updated
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Failed to toggle reaction on message $messageId", error)
        }
    }

    /**
     * Marks all unread messages in [conversationId] where `senderId != readerId` as [MessageDeliveryStatus.READ].
     */
    override fun markConversationRead(
        conversationId: String,
        readerId: String
    ) {
        if (conversationId.isBlank() || readerId.isBlank()) return

        val targetIds = _ownerEntrantMessages.value
            .filter { msg ->
                msg.id.isNotBlank() &&
                    msg.effectiveConversationId() == conversationId &&
                    msg.effectiveSenderId() != readerId &&
                    msg.status != MessageDeliveryStatus.READ
            }
            .map { it.id }
            .toSet()

        if (targetIds.isEmpty()) return

        _ownerEntrantMessages.update { list ->
            list.map { msg ->
                if (msg.id in targetIds) msg.copy(status = MessageDeliveryStatus.READ) else msg
            }
        }

        val batch = db.batch()
        targetIds.forEach { msgId ->
            batch.update(
                db.collection("ownerEntrantMessages").document(msgId),
                "status",
                MessageDeliveryStatus.READ.name
            )
        }
        batch.commit().addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Failed to mark conversation $conversationId read", error)
        }
    }

    private val _adminImageRemovalLogs = MutableStateFlow<List<AdminImageRemovalLog>>(emptyList())
    override val adminImageRemovalLogs: StateFlow<List<AdminImageRemovalLog>> = _adminImageRemovalLogs.asStateFlow()

    override val uploadedMediaAssets: StateFlow<List<UploadedMediaAsset>> = combine(
        _campsites,
        _profiles
    ) { sites, profs ->
        val siteAssets = sites.filter { !it.imageUrl.isNullOrBlank() }.map { site ->
            UploadedMediaAsset(
                id = "asset-camp-${site.id}",
                entityId = site.id,
                entityType = MediaEntityType.CAMPSITE_IMAGE,
                entityName = site.name,
                ownerId = site.ownerId,
                imageUrl = site.imageUrl!!,
                timestampMillis = site.dateCreatedMillis
            )
        }
        val profileAssets = profs.filter { !it.profileImageUrl.isNullOrBlank() }.map { prof ->
            UploadedMediaAsset(
                id = "asset-prof-${prof.deviceId}",
                entityId = prof.deviceId,
                entityType = MediaEntityType.PROFILE_AVATAR,
                entityName = prof.name.ifBlank { prof.deviceId },
                ownerId = prof.deviceId,
                imageUrl = prof.profileImageUrl!!,
                timestampMillis = prof.registrationDateMillis
            )
        }
        siteAssets + profileAssets
    }.stateIn(
        scope = GlobalScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    override fun removeImageAsAdmin(
        adminId: String,
        adminName: String,
        entityId: String,
        entityType: MediaEntityType,
        reason: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        var entityName = ""
        var targetImageUrl = ""

        if (entityType == MediaEntityType.CAMPSITE_IMAGE) {
            val site = _campsites.value.find { it.id == entityId }
            entityName = site?.name ?: entityId
            targetImageUrl = site?.imageUrl ?: ""

            _campsites.update { list ->
                list.map {
                    if (it.id == entityId) it.copy(imageUrl = null) else it
                }
            }

            db.collection("campsites").document(entityId)
                .update("imageUrl", null)
        } else if (entityType == MediaEntityType.PROFILE_AVATAR) {
            val profile = _profiles.value.find { it.deviceId == entityId }
            entityName = profile?.name ?: entityId
            targetImageUrl = profile?.profileImageUrl ?: ""

            _profiles.update { list ->
                list.map {
                    if (it.deviceId == entityId) it.copy(profileImageUrl = null) else it
                }
            }

            db.collection("profiles").document(entityId)
                .update("profileImageUrl", null)
        }

        val audit = AdminImageRemovalLog(
            id = "img-rem-${UUID.randomUUID().toString().take(8)}",
            adminId = adminId,
            adminName = adminName.ifBlank { "Admin" },
            entityId = entityId,
            entityType = entityType,
            entityName = entityName,
            imageUrl = targetImageUrl,
            reason = reason.ifBlank { "Administrative image moderation" },
            timestampMillis = System.currentTimeMillis()
        )
        _adminImageRemovalLogs.update { it + audit }

        onResult(Result.success(Unit))
    }

    private val _rawCampsiteReviews = MutableStateFlow<List<CampsiteReview>>(emptyList())
    private val reviewDocRefs = ConcurrentHashMap<String, DocumentReference>()

    override val campsiteReviews: StateFlow<List<CampsiteReview>> = combine(
        _rawCampsiteReviews,
        _campsites
    ) { reviews, sites ->
        val sitesById = sites.associateBy { it.id }
        reviews.map { review ->
            if (review.campsiteName.isBlank()) {
                review.copy(campsiteName = sitesById[review.campsiteId]?.name.orEmpty())
            } else {
                review
            }
        }
    }.stateIn(
        scope = repoScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    private val _adminRatingRemovalLogs = MutableStateFlow<List<AdminRatingRemovalLog>>(emptyList())
    override val adminRatingRemovalLogs: StateFlow<List<AdminRatingRemovalLog>> = _adminRatingRemovalLogs.asStateFlow()

    private fun parseReviewDoc(
        doc: DocumentSnapshot,
        fallbackCampsiteId: String = ""
    ): CampsiteReview? {
        val parsed = doc.toObject(CampsiteReview::class.java) ?: return null
        val parentCampsiteId = doc.reference.parent.parent?.id.orEmpty()
        val effectiveCampsiteId = parsed.campsiteId.ifBlank { parentCampsiteId }.ifBlank { fallbackCampsiteId }
        val effectiveAuthorId = parsed.authorId.ifBlank { doc.id }
        val rawId = parsed.id.trim()
        val effectiveId = if (
            rawId.isBlank() ||
            rawId == "published-${doc.id}" ||
            rawId == "published-$effectiveAuthorId"
        ) {
            "published-${effectiveCampsiteId}-${doc.id}"
        } else {
            rawId
        }
        val effectiveCampsiteName = parsed.campsiteName.ifBlank {
            _campsites.value.find { it.id == effectiveCampsiteId }?.name.orEmpty()
        }
        val removedFlag = doc.getBoolean("isRemoved") ?: doc.getBoolean("removed") ?: parsed.isRemoved
        return parsed.copy(
            id = effectiveId,
            campsiteId = effectiveCampsiteId,
            campsiteName = effectiveCampsiteName,
            authorId = effectiveAuthorId,
            isRemoved = removedFlag
        )
    }

    private fun listenToCampsiteReviews() {
        db.collectionGroup("reviews")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    if (error != null) {
                        Log.e("FirestoreRepo", "Campsite reviews listen failed", error)
                    }
                    return@addSnapshotListener
                }
                val parsedReviews = snapshot.documents.mapNotNull { doc ->
                    parseReviewDoc(doc)?.also { review ->
                        reviewDocRefs[review.id] = doc.reference
                    }
                }.sortedByDescending { it.timestampMillis }
                _rawCampsiteReviews.value = parsedReviews
            }
    }

    override fun watchPublishedReviews(
        campsiteId: String,
        onResult: (Result<List<CampsiteReview>>) -> Unit
    ): () -> Unit {
        val registration = db.collection("campsites").document(campsiteId)
            .collection("reviews").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onResult(Result.failure(error))
                } else if (snapshot != null) {
                    onResult(runCatching {
                        snapshot.documents.mapNotNull { doc ->
                            parseReviewDoc(doc, campsiteId)?.also { review ->
                                reviewDocRefs[review.id] = doc.reference
                            }
                        }.sortedByDescending { it.timestampMillis }
                    })
                }
            }
        return { registration.remove() }
    }

    override fun postReview(
        campsiteId: String, stars: Int, text: String, photo: Uri?, onResult: (Result<Unit>) -> Unit
    ) {
        val profile = currentProfile.value
        if (profile.role != UserRole.ENTRANT || profile.deviceId != deviceId || deviceId.isBlank()) {
            onResult(Result.failure(IllegalStateException("Open your entrant profile to post a review.")))
            return
        }
        if (stars !in 1..5 || text.length > REVIEW_TEXT_LIMIT) {
            onResult(Result.failure(IllegalArgumentException("Choose 1–5 stars and use at most $REVIEW_TEXT_LIMIT characters.")))
            return
        }
        val site = db.collection("campsites").document(campsiteId)
        val review = site.collection("reviews").document(deviceId)
        val rating = site.collection("ratings").document(deviceId)
        CoroutineScope(Dispatchers.Main).launch {
            var uploadedPhoto: com.google.firebase.storage.StorageReference? = null
            val result = runCatching {
                check(!review.get(com.google.firebase.firestore.Source.SERVER).await().exists()) {
                    "You already posted a review for this campsite."
                }
                val photoUrl = photo?.let { uri ->
                    val bytes = withContext(Dispatchers.IO) {
                        require(reviewResolver.getType(uri)?.startsWith("image/") == true) { "Choose an image file." }
                        val stream = requireNotNull(reviewResolver.openInputStream(uri)) { "Could not open the photo." }
                        stream.use {
                            val output = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = it.read(buffer)
                                if (count < 0) break
                                require(output.size() + count <= REVIEW_PHOTO_LIMIT) { "The photo must be 5 MB or smaller." }
                                output.write(buffer, 0, count)
                            }
                            require(output.size() > 0) { "The photo is empty." }
                            output.toByteArray()
                        }
                    }
                    val ref = FirebaseStorage.getInstance().reference
                        .child("review-photos/$campsiteId/$deviceId/${UUID.randomUUID()}")
                    uploadedPhoto = ref
                    val metadata = com.google.firebase.storage.StorageMetadata.Builder()
                        .setContentType(reviewResolver.getType(uri)).build()
                    ref.putBytes(bytes, metadata).await()
                    ref.downloadUrl.await().toString()
                }
                val timestamp = System.currentTimeMillis()
                db.runTransaction { transaction ->
                    val profileSnapshot = transaction.get(db.collection("profiles").document(deviceId))
                    check(profileSnapshot.exists() && profileSnapshot.getString("role") == UserRole.ENTRANT.name) {
                        "Open your entrant profile to post a review."
                    }
                    check(!transaction.get(review).exists()) { "You already posted a review for this campsite." }
                    val campsite = transaction.get(site)
                    check(campsite.exists()) { "This campsite is unavailable." }
                    val count = campsite.getLong("ratingCount") ?: 0L
                    val average = campsite.getDouble("rating") ?: 0.0
                    val previous = transaction.get(rating).getLong("score")
                    check(count >= 0 && (previous == null || count > 0)) { "The campsite rating total is invalid." }
                    val newCount = if (previous == null) count + 1 else count
                    val newAverage = (average * count - (previous ?: 0L) + stars) / newCount
                    transaction.set(review, CampsiteReview(
                        id = "published-$campsiteId-$deviceId",
                        campsiteId = campsiteId,
                        campsiteName = campsite.getString("name").orEmpty(),
                        authorId = deviceId,
                        authorName = profileSnapshot.getString("name").orEmpty().ifBlank { "Entrant" },
                        rating = stars.toDouble(),
                        reviewText = text.trim(),
                        timestampMillis = timestamp,
                        photoUrl = photoUrl
                    ))
                    transaction.set(rating, mapOf("entrantId" to deviceId, "campsiteId" to campsiteId, "score" to stars),
                        com.google.firebase.firestore.SetOptions.merge())
                    transaction.update(site, mapOf("rating" to newAverage, "ratingCount" to newCount))
                    true
                }.await()
                Unit
            }
            if (result.isFailure) uploadedPhoto?.delete()
            onResult(result)
        }
    }

    override fun removeCampsiteRatingReviewAsAdmin(
        adminId: String,
        adminName: String,
        reviewId: String,
        reason: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val cleanReason = reason.trim()
        if (cleanReason.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("A stated policy violation reason is required.")))
            return
        }

        repoScope.launch {
            val result = runCatching {
                var targetReview = campsiteReviews.value.find { it.id == reviewId }
                var reviewRef = reviewDocRefs[reviewId]

                if (targetReview == null || reviewRef == null) {
                    val groupSnap = db.collectionGroup("reviews").get().await()
                    val matchedDoc = groupSnap.documents.firstOrNull { doc ->
                        val parsed = parseReviewDoc(doc)
                        parsed?.id == reviewId || doc.id == reviewId
                    }
                    if (matchedDoc != null) {
                        reviewRef = matchedDoc.reference
                        targetReview = parseReviewDoc(matchedDoc)
                    }
                }

                val resolvedReview = targetReview
                    ?: throw IllegalArgumentException("Rating/review not found.")
                val resolvedRef = reviewRef
                    ?: throw IllegalArgumentException("Rating/review document reference not found.")

                val campsiteId = resolvedReview.campsiteId.ifBlank {
                    resolvedRef.parent.parent?.id.orEmpty()
                }
                require(campsiteId.isNotBlank()) { "Associated campsite ID is missing." }

                val authorId = resolvedReview.authorId.ifBlank { resolvedRef.id }
                val siteRef = db.collection("campsites").document(campsiteId)
                val ratingRef = if (authorId.isNotBlank()) {
                    siteRef.collection("ratings").document(authorId)
                } else {
                    null
                }

                // 1. Soft-remove the review document in Firestore for audit tracking
                resolvedRef.update(
                    mapOf(
                        "isRemoved" to true,
                        "removed" to true,
                        "removalReason" to cleanReason
                    )
                ).await()

                // 2. Delete the grouped rating document under campsites/{campsiteId}/ratings/{authorId}
                if (ratingRef != null) {
                    ratingRef.delete().await()
                }

                // 3. Recalculate campsite average rating & total rating count from Firestore
                val ratingsSnap = siteRef.collection("ratings").get().await()
                val reviewsSnap = siteRef.collection("reviews").get().await()

                val scoresByAuthor = mutableMapOf<String, Double>()
                for (doc in ratingsSnap.documents) {
                    if (authorId.isNotBlank() && doc.id == authorId) continue
                    val score = doc.getDouble("score") ?: doc.getLong("score")?.toDouble()
                    if (score != null && score > 0.0) {
                        scoresByAuthor[doc.id] = score
                    }
                }
                for (doc in reviewsSnap.documents) {
                    val parsed = parseReviewDoc(doc, campsiteId) ?: continue
                    if (parsed.id == resolvedReview.id || doc.id == resolvedRef.id || parsed.isRemoved) continue
                    val revAuthor = parsed.authorId.ifBlank { doc.id }
                    if (revAuthor !in scoresByAuthor && parsed.rating > 0.0) {
                        scoresByAuthor[revAuthor] = parsed.rating
                    }
                }

                val newCount = scoresByAuthor.size
                val newAverage = if (newCount > 0) {
                    Math.round((scoresByAuthor.values.sum() / newCount) * 10.0) / 10.0
                } else {
                    0.0
                }

                siteRef.update(
                    mapOf(
                        "rating" to newAverage,
                        "ratingCount" to newCount
                    )
                ).await()

                // 4. Persist administrative audit log to Firestore
                val campsiteName = resolvedReview.campsiteName.ifBlank {
                    _campsites.value.find { it.id == campsiteId }?.name.orEmpty()
                }
                val audit = AdminRatingRemovalLog(
                    id = "rate-rem-${UUID.randomUUID().toString().take(8)}",
                    adminId = adminId.ifBlank { deviceId },
                    adminName = adminName.ifBlank { "Admin" },
                    campsiteId = campsiteId,
                    campsiteName = campsiteName,
                    reviewId = resolvedReview.id,
                    authorId = authorId,
                    authorName = resolvedReview.authorName,
                    rating = resolvedReview.rating,
                    reviewText = resolvedReview.reviewText,
                    reason = cleanReason,
                    timestampMillis = System.currentTimeMillis()
                )
                db.collection("adminRatingRemovalLogs")
                    .document(audit.id)
                    .set(audit)
                    .await()

                // 5. Update local state flows immediately
                _rawCampsiteReviews.update { list ->
                    list.map {
                        if (it.id == resolvedReview.id) {
                            it.copy(isRemoved = true, removalReason = cleanReason)
                        } else it
                    }
                }
                _campsites.update { list ->
                    list.map { site ->
                        if (site.id == campsiteId) {
                            site.copy(rating = newAverage, ratingCount = newCount)
                        } else site
                    }
                }
                _adminRatingRemovalLogs.update { list ->
                    if (list.none { it.id == audit.id }) listOf(audit) + list else list
                }
            }
            result.onFailure { error ->
                Log.e("FirestoreRepo", "Failed to remove rating/review $reviewId", error)
            }
            onResult(result)
        }
    }

    /** Switches the local and remote profile role. */
    override fun switchRole(newRole: UserRole) {
        if (isProfileDeleted) return
        if (newRole == UserRole.ADMIN && !_currentProfile.value.isAdmin) {
            return
        }
        val updated = _currentProfile.value.copy(role = newRole)
        _currentProfile.value = updated
        db.collection("profiles").document(deviceId).set(updated)
    }

    override fun setProfilePhoto(image: Uri?, onResult: (Result<Unit>) -> Unit) {
        val storage = FirebaseStorage.getInstance()
        val photoFolder = "profile-images/$deviceId/"
        val profileRef = db.collection("profiles").document(deviceId)
        fun saveUrl(url: String?) {
            db.runTransaction { transaction ->
                val snapshot = transaction.get(profileRef)
                check(snapshot.exists()) { "Profile is unavailable." }
                val previous = snapshot.getString("profileImageUrl")
                transaction.update(profileRef, "profileImageUrl", url)
                previous
            }.addOnSuccessListener { previous ->
                if (previous != null && previous != url) {
                    runCatching {
                        val oldPhoto = storage.getReferenceFromUrl(previous)
                        if (oldPhoto.path.trimStart('/').startsWith(photoFolder)) {
                            oldPhoto.delete().addOnFailureListener {
                                Log.w("FirestoreRepo", "Could not clean up previous profile photo", it)
                            }
                        }
                    }
                }
                onResult(Result.success(Unit))
            }.addOnFailureListener { onResult(Result.failure(it)) }
        }

        if (image == null) {
            saveUrl(null)
            return
        }
        val photo = storage.reference.child(photoFolder + UUID.randomUUID().toString())
        photo.putFile(image).continueWithTask { upload ->
            if (!upload.isSuccessful) throw (upload.exception ?: IllegalStateException("Photo upload failed."))
            photo.downloadUrl
        }.addOnSuccessListener { saveUrl(it.toString()) }
            .addOnFailureListener {
                photo.delete()
                onResult(Result.failure(it))
            }
    }

    /** Updates the profile information in Firestore. */
    override fun updateProfile(profile: Profile) {
        isProfileDeleted = false
        _currentProfile.value = profile
        db.collection("profiles").document(deviceId).set(profile)
    }
    /**
     * Saves the profile and reports Firestore's write result.
     *
     * @param profile The updated profile.
     * @param onResult Receives success or failure when saving finishes.
     */
    override fun updateProfile(
        profile: Profile,
        onResult: (Result<Unit>) -> Unit
    ) {
        isProfileDeleted = false
        db.collection("profiles")
            .document(deviceId)
            .set(profile)
            .addOnSuccessListener {
                _currentProfile.value = profile
                onResult(Result.success(Unit))
            }
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Profile update failed", error)
                onResult(Result.failure(error))
            }
    }

    private fun myRatingRef(campsiteId: String) =
        db.collection("campsites").document(campsiteId).collection("ratings").document(deviceId)

    override fun readMyRating(campsiteId: String, done: (Result<Int?>) -> Unit) {
        myRatingRef(campsiteId).get()
            .addOnSuccessListener { done(Result.success(it.getLong("score")?.toInt())) }
            .addOnFailureListener { done(Result.failure(it)) }
    }

    override fun submitMyRating(campsiteId: String, score: Int, done: (Result<Unit>) -> Unit) {
        val profile = currentProfile.value
        val visit = ratingVisit(profile, campsiteId, reservations.value)
        if (profile.deviceId != deviceId || visit == null || score !in 1..5) {
            done(Result.failure(IllegalArgumentException("A past stay and a score from 1 to 5 are required.")))
            return
        }
        val siteRef = db.collection("campsites").document(campsiteId)
        val ratingRef = myRatingRef(campsiteId)
        val visitRef = db.collection("reservations").document(visit.id)
        db.runTransaction { tx ->
            val booking = tx.get(visitRef)
            val status = when (booking.getString("status")?.uppercase()) {
                "ACTIVE", "CONFIRMED" -> ReservationStatus.ACTIVE
                "PAST", "COMPLETED" -> ReservationStatus.PAST
                else -> throw IllegalStateException("A confirmed past stay is required.")
            }
            val dates = (booking.get("bookedDates") as? List<*>)?.map { it as? String ?: "" }.orEmpty()
            val verified = Reservation(
                entrantId = booking.getString("entrantId").orEmpty(),
                campsiteId = booking.getString("campsiteId").orEmpty(),
                bookedDates = dates.ifEmpty { legacyBookingNights(booking.getString("startDate"), booking.getString("endDate")) },
                status = status
            )
            requireNotNull(ratingVisit(profile, campsiteId, listOf(verified))) { "A past stay is required." }
            val site = tx.get(siteRef)
            check(site.exists()) { "Campsite no longer exists." }
            val previous = tx.get(ratingRef).getLong("score")
            val totals = RatingTotals(site.getDouble("rating") ?: 0.0, site.getLong("ratingCount") ?: 0L, previous, score)
            tx.set(ratingRef, mapOf("entrantId" to deviceId, "campsiteId" to campsiteId, "score" to score, "reservationId" to visit.id))
            tx.update(siteRef, mapOf("rating" to totals.average, "ratingCount" to totals.count))
            true
        }.addOnSuccessListener { done(Result.success(Unit)) }
            .addOnFailureListener { done(Result.failure(it)) }
    }

    private fun saveCampsiteDetails(campsite: Campsite) = db.runTransaction { tx ->
        val ref = db.collection("campsites").document(campsite.id)
        val existing = tx.get(ref)
        tx.set(ref, campsite.copy(
            rating = existing.getDouble("rating") ?: campsite.rating,
            ratingCount = existing.getLong("ratingCount")?.toInt() ?: campsite.ratingCount
        ))
        true
    }

    /** Creates a new campsite in Firestore. */
    override fun createCampsite(campsite: Campsite): Campsite {
        val newId = if (campsite.id.isBlank()) "camp-${UUID.randomUUID().toString().take(6)}" else campsite.id
        val newSite = campsite.copy(
            id = newId,
            ownerId = deviceId,
            qrCodePayload = "solace://campsite/$newId"
        )
        db.collection("campsites").document(newId).set(newSite)
        return newSite
    }

    /**
     * Updates an existing campsite's details in Firestore and updates the local state flow.
     * @param campsite The updated [Campsite] object to save.
     */
    override fun updateCampsite(campsite: Campsite) {
        if (campsite.id.isNotBlank()) {
            _campsites.update { list ->
                list.map { if (it.id == campsite.id) campsite else it }
            }
            saveCampsiteDetails(campsite)
                .addOnSuccessListener {
                    Log.d("FirestoreRepo", "Campsite updated successfully: ${campsite.id}")
                }
                .addOnFailureListener { error ->
                    Log.e("FirestoreRepo", "Campsite update failed", error)
                }
        }
    }

    /**
     * Updates an existing campsite's details in Firestore with result reporting.
     * @param campsite The updated [Campsite] object to save.
     * @param onResult Receives success or failure when saving finishes.
     */
    override fun updateCampsite(
        campsite: Campsite,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (campsite.id.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("Campsite ID cannot be empty")))
            return
        }
        _campsites.update { list ->
            list.map { if (it.id == campsite.id) campsite else it }
        }
        saveCampsiteDetails(campsite)
            .addOnSuccessListener {
                onResult(Result.success(Unit))
            }
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Campsite update failed", error)
                onResult(Result.failure(error))
            }
    }

    /**
     * Uploads a campsite image file/media URI to Firebase Storage and returns the public download URL.
     * @param campsiteId The ID of the campsite.
     * @param imageUri The Uri of the local image file to upload.
     * @param onResult Callback receiving Result with the download URL String on success or Throwable on failure.
     */
    override fun uploadCampsiteImage(
        campsiteId: String,
        imageUri: Uri,
        onResult: (Result<String>) -> Unit
    ) {
        try {
            val storageRef = FirebaseStorage.getInstance()
                .reference.child("campsites/${campsiteId}_${System.currentTimeMillis()}.jpg")
            storageRef.putFile(imageUri)
                .continueWithTask { task ->
                    if (!task.isSuccessful) {
                        task.exception?.let { throw it }
                    }
                    storageRef.downloadUrl
                }
                .addOnCompleteListener { task ->
                    if (task.isSuccessful && task.result != null) {
                        val downloadUrl = task.result.toString()
                        onResult(Result.success(downloadUrl))
                    } else {
                        val exc = task.exception ?: Exception("Failed to get image download URL")
                        Log.e("FirestoreRepo", "Image upload failed", exc)
                        onResult(Result.failure(exc))
                    }
                }
        } catch (e: Exception) {
            Log.e("FirestoreRepo", "Image upload exception", e)
            onResult(Result.failure(e))
        }
    }

    /** Creates a new lottery in Firestore. */
    override fun createLottery(lottery: Lottery): Lottery {
        val newId = if (lottery.id.isBlank()) "lot-${UUID.randomUUID().toString().take(6)}" else lottery.id
        val cleanCoOwners = lottery.coOwnerIds.filter { it.isNotBlank() && it != deviceId }.distinct()
        val cleanInvited = lottery.invitedOwnerIds
            .filter { it.isNotBlank() && it != deviceId && it !in cleanCoOwners }
            .distinct()
        val newLottery = lottery.copy(
            id = newId,
            ownerId = deviceId,
            campsiteIds = lottery.campsiteIds.filter { it.isNotBlank() }.distinct(),
            coOwnerIds = cleanCoOwners,
            invitedOwnerIds = cleanInvited
        )
        _lotteries.update { list -> if (list.none { it.id == newId }) list + newLottery else list }
        db.collection("lotteries").document(newId).set(newLottery)
        return newLottery
    }

    /** Creates a new lottery in Firestore and reports completion once persisted. */
    override fun createLottery(
        lottery: Lottery,
        onResult: (Result<Lottery>) -> Unit
    ) {
        val newId = if (lottery.id.isBlank()) "lot-${UUID.randomUUID().toString().take(6)}" else lottery.id
        val cleanCoOwners = lottery.coOwnerIds.filter { it.isNotBlank() && it != deviceId }.distinct()
        val cleanInvited = lottery.invitedOwnerIds
            .filter { it.isNotBlank() && it != deviceId && it !in cleanCoOwners }
            .distinct()
        val newLottery = lottery.copy(
            id = newId,
            ownerId = deviceId,
            campsiteIds = lottery.campsiteIds.filter { it.isNotBlank() }.distinct(),
            coOwnerIds = cleanCoOwners,
            invitedOwnerIds = cleanInvited
        )
        _lotteries.update { list -> if (list.none { it.id == newId }) list + newLottery else list }
        db.collection("lotteries").document(newId).set(newLottery)
            .addOnSuccessListener { onResult(Result.success(newLottery)) }
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Lottery creation failed", error)
                onResult(Result.failure(error))
            }
    }

    /** Invites other campsite owners to collaborate on a lottery inside a Firestore transaction. */
    override fun inviteOwnersToLottery(
        lotteryId: String,
        targetOwnerIds: List<String>,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (lotteryId.isBlank() || '/' in lotteryId) {
            onResult(Result.failure(IllegalArgumentException("Lottery not found.")))
            return
        }
        val cleanTargets = targetOwnerIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanTargets.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("Select at least one campsite owner to invite.")))
            return
        }

        val lotteryRef = db.collection("lotteries").document(lotteryId)
        val profileRefs = cleanTargets.map { it to db.collection("profiles").document(it) }

        db.runTransaction { tx ->
            val lottery = tx.get(lotteryRef).toObject(Lottery::class.java)
                ?: throw NoSuchElementException("Lottery not found.")
            val now = System.currentTimeMillis()
            if (lottery.isDrawn || (lottery.registrationEndMillis != null && lottery.registrationEndMillis <= now)) {
                throw IllegalStateException("Cannot invite co-owners after registration closes or draw completes.")
            }

            val profileSnapshots = profileRefs.map { (id, ref) -> id to tx.get(ref).toObject(Profile::class.java) }
            for ((targetId, targetProfile) in profileSnapshots) {
                if (targetProfile == null || targetProfile.role != UserRole.CAMPSITE_OWNER) {
                    throw IllegalArgumentException("Target owner $targetId does not have a campsite owner profile.")
                }
                if (targetId == lottery.ownerId || targetId in lottery.coOwnerIds) {
                    throw IllegalArgumentException("Owner $targetId is already participating in this lottery.")
                }
            }

            val newlyInvited = cleanTargets.filter { it !in lottery.invitedOwnerIds }
            val updatedInvited = (lottery.invitedOwnerIds + cleanTargets).distinct()
            tx.update(lotteryRef, "invitedOwnerIds", updatedInvited)

            val formattedTime = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault())
                .format(Date(now))
            val primaryCampsiteId = lottery.campsiteIds.firstOrNull().orEmpty()
            newlyInvited.forEach { targetId ->
                val notifId = "notif-coowner-${lottery.id}-$targetId"
                val notification = AppNotification(
                    id = notifId,
                    recipientId = targetId,
                    senderId = lottery.ownerId,
                    campsiteId = primaryCampsiteId,
                    title = "Joint Lottery Invitation",
                    message = "${lottery.name} · You've been invited to collaborate (${lottery.registrationStart} to ${lottery.registrationEnd}).",
                    timestamp = formattedTime,
                    isLotteryWin = false,
                    isSeen = false
                )
                tx.set(db.collection("notifications").document(notifId), notification)
            }
            updatedInvited
        }.addOnSuccessListener { updatedInvited ->
            _lotteries.update { list ->
                list.map { if (it.id == lotteryId) it.copy(invitedOwnerIds = updatedInvited) else it }
            }
            onResult(Result.success(Unit))
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Invite co-owners failed", error)
            onResult(Result.failure(error))
        }
    }

    /** Atomically accepts or declines a joint lottery invitation as the current device owner. */
    override fun respondToLotteryInvite(
        lotteryId: String,
        accept: Boolean,
        selectedCampsiteIds: List<String>,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (deviceId.isBlank()) {
            onResult(Result.failure(IllegalStateException("Device profile is unavailable.")))
            return
        }
        if (lotteryId.isBlank() || '/' in lotteryId) {
            onResult(Result.failure(IllegalArgumentException("Lottery not found.")))
            return
        }
        val cleanSiteIds = selectedCampsiteIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (accept && cleanSiteIds.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("Select at least one of your available campsites to join.")))
            return
        }

        val lotteryRef = db.collection("lotteries").document(lotteryId)
        val notifRef = db.collection("notifications").document("notif-coowner-${lotteryId}-$deviceId")
        val siteRefs = if (accept) cleanSiteIds.map { it to db.collection("campsites").document(it) } else emptyList()
        val relatedOtherLotteryIds = if (accept) {
            _lotteries.value
                .filter { it.id != lotteryId && it.campsiteIds.any { cid -> cid in cleanSiteIds } }
                .map { it.id }
                .distinct()
        } else {
            emptyList()
        }
        val otherLotteryRefs = relatedOtherLotteryIds.map { db.collection("lotteries").document(it) }

        db.runTransaction { tx ->
            val lottery = tx.get(lotteryRef).toObject(Lottery::class.java)
                ?: throw NoSuchElementException("Lottery not found.")
            if (deviceId !in lottery.invitedOwnerIds) {
                throw IllegalStateException("You do not have a pending invitation for this lottery.")
            }
            val now = System.currentTimeMillis()
            if (lottery.isDrawn || (lottery.registrationEndMillis != null && lottery.registrationEndMillis <= now)) {
                throw IllegalStateException("This lottery is no longer accepting co-owner responses.")
            }

            if (!accept) {
                val updatedInvited = lottery.invitedOwnerIds.filterNot { it == deviceId }
                tx.update(lotteryRef, "invitedOwnerIds", updatedInvited)
                tx.delete(notifRef)
                return@runTransaction Triple(updatedInvited, lottery.coOwnerIds, lottery.campsiteIds)
            }

            val loadedSites = siteRefs.map { (_, ref) -> tx.get(ref).toObject(Campsite::class.java) }
            val loadedOtherLotteries = otherLotteryRefs.mapNotNull { tx.get(it).toObject(Lottery::class.java) }

            for (site in loadedSites) {
                if (site == null) {
                    throw NoSuchElementException("Selected campsite could not be found.")
                }
                if (site.ownerId != deviceId) {
                    throw SecurityException("You can only add campsites that you own.")
                }
                if (!isCampsiteAvailableForLottery(site, loadedOtherLotteries)) {
                    throw IllegalStateException("${site.name} is already part of an ongoing lottery.")
                }
            }

            val updatedInvited = lottery.invitedOwnerIds.filterNot { it == deviceId }
            val updatedCoOwners = (lottery.coOwnerIds + deviceId).distinct()
            val updatedCampsites = (lottery.campsiteIds + cleanSiteIds).distinct()

            tx.update(
                lotteryRef,
                mapOf(
                    "invitedOwnerIds" to updatedInvited,
                    "coOwnerIds" to updatedCoOwners,
                    "campsiteIds" to updatedCampsites
                )
            )
            tx.delete(notifRef)
            Triple(updatedInvited, updatedCoOwners, updatedCampsites)
        }.addOnSuccessListener { (updatedInvited, updatedCoOwners, updatedCampsites) ->
            _lotteries.update { list ->
                list.map {
                    if (it.id == lotteryId) {
                        it.copy(
                            invitedOwnerIds = updatedInvited,
                            coOwnerIds = updatedCoOwners,
                            campsiteIds = updatedCampsites
                        )
                    } else {
                        it
                    }
                }
            }
            onResult(Result.success(Unit))
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Respond to lottery invite failed", error)
            onResult(Result.failure(error))
        }
    }

    /** Atomically removes the current co-owner and their campsites from a joint lottery. */
    override fun leaveJointLottery(
        lotteryId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (deviceId.isBlank()) {
            onResult(Result.failure(IllegalStateException("Device profile is unavailable.")))
            return
        }
        if (lotteryId.isBlank() || '/' in lotteryId) {
            onResult(Result.failure(IllegalArgumentException("Lottery not found.")))
            return
        }

        val lotteryRef = db.collection("lotteries").document(lotteryId)
        val cachedSiteIds = _lotteries.value.find { it.id == lotteryId }?.campsiteIds.orEmpty()
        val cachedSiteRefs = cachedSiteIds.map { it to db.collection("campsites").document(it) }

        db.runTransaction { tx ->
            val lottery = tx.get(lotteryRef).toObject(Lottery::class.java)
                ?: throw NoSuchElementException("Lottery not found.")
            if (deviceId !in lottery.coOwnerIds) {
                throw IllegalStateException("Only participating co-owners can leave a joint lottery.")
            }
            val now = System.currentTimeMillis()
            if (lottery.isDrawn || (lottery.registrationEndMillis != null && lottery.registrationEndMillis <= now)) {
                throw IllegalStateException("Cannot leave a joint lottery after registration closes or draw completes.")
            }

            // Read all campsite docs referenced by the lottery before writing
            val siteRefsMap = cachedSiteRefs.toMap()
            val mySiteIds = lottery.campsiteIds.filter { siteId ->
                val ref = siteRefsMap[siteId] ?: db.collection("campsites").document(siteId)
                val site = tx.get(ref).toObject(Campsite::class.java)
                site?.ownerId == deviceId
            }.toSet()

            val remainingSites = lottery.campsiteIds.filterNot { it in mySiteIds }
            if (remainingSites.isEmpty()) {
                throw IllegalStateException("Cannot leave because at least one campsite must remain in the lottery.")
            }

            val updatedCoOwners = lottery.coOwnerIds.filterNot { it == deviceId }
            tx.update(
                lotteryRef,
                mapOf(
                    "coOwnerIds" to updatedCoOwners,
                    "campsiteIds" to remainingSites
                )
            )
            updatedCoOwners to remainingSites
        }.addOnSuccessListener { (updatedCoOwners, remainingSites) ->
            _lotteries.update { list ->
                list.map {
                    if (it.id == lotteryId) {
                        it.copy(coOwnerIds = updatedCoOwners, campsiteIds = remainingSites)
                    } else {
                        it
                    }
                }
            }
            onResult(Result.success(Unit))
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Leave joint lottery failed", error)
            onResult(Result.failure(error))
        }
    }

    /**
     * Updates an existing lottery configuration in Firestore and updates the local state flow.
     * @param lottery The updated [Lottery] configuration to save.
     */
    override fun updateLottery(lottery: Lottery) {
        if (lottery.id.isNotBlank()) {
            updateLottery(lottery) {}
        }
    }

    /**
     * Updates an existing lottery in Firestore with callback response inside a transaction,
     * preserving concurrent waitlist, co-owner, invitation, and winner changes.
     * @param lottery The updated [Lottery] configuration to save.
     * @param onResult Receives success or failure when saving finishes.
     */
    override fun updateLottery(
        lottery: Lottery,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (lottery.id.isBlank() || '/' in lottery.id) {
            onResult(Result.failure(IllegalArgumentException("Lottery ID cannot be empty")))
            return
        }
        val lotteryRef = db.collection("lotteries").document(lottery.id)
        val cachedSitesById = _campsites.value.associateBy { it.id }

        db.runTransaction { tx ->
            val liveLottery = tx.get(lotteryRef).toObject(Lottery::class.java)
                ?: throw NoSuchElementException("Lottery not found.")
            val liveCoOwners = liveLottery.coOwnerIds
                .filter { it.isNotBlank() && it != liveLottery.ownerId }
                .distinct()
            val candidateSiteIds = (liveLottery.campsiteIds + lottery.campsiteIds)
                .filter { it.isNotBlank() }
                .distinct()
            val liveSitesById = candidateSiteIds.associateWith { siteId ->
                tx.get(db.collection("campsites").document(siteId)).toObject(Campsite::class.java)
                    ?: cachedSitesById[siteId]
            }
            val livePartnerSiteIds = liveLottery.campsiteIds.filter { siteId ->
                val site = liveSitesById[siteId]
                site != null && site.ownerId != liveLottery.ownerId && site.ownerId in liveCoOwners
            }
            val leadOwnedSiteIds = lottery.campsiteIds.filter { siteId ->
                val site = liveSitesById[siteId]
                site == null || site.ownerId == liveLottery.ownerId
            }
            val mergedCampsiteIds = (leadOwnedSiteIds + livePartnerSiteIds)
                .filter { it.isNotBlank() }
                .distinct()

            tx.update(
                lotteryRef,
                mapOf(
                    "name" to lottery.name,
                    "campsiteIds" to mergedCampsiteIds,
                    "maxWinners" to lottery.maxWinners,
                    "waitlistCapacity" to lottery.waitlistCapacity,
                    "registrationStartMillis" to lottery.registrationStartMillis,
                    "registrationEndMillis" to lottery.registrationEndMillis,
                    "registrationStart" to lottery.registrationStart,
                    "registrationEnd" to lottery.registrationEnd,
                    "bookingStartMillis" to lottery.bookingStartMillis,
                    "bookingEndMillis" to lottery.bookingEndMillis,
                    "bookingStart" to lottery.bookingStart,
                    "bookingEnd" to lottery.bookingEnd,
                    "isDrawn" to lottery.isDrawn
                )
            )
            liveLottery.copy(
                name = lottery.name,
                campsiteIds = mergedCampsiteIds,
                maxWinners = lottery.maxWinners,
                waitlistCapacity = lottery.waitlistCapacity,
                registrationStartMillis = lottery.registrationStartMillis,
                registrationEndMillis = lottery.registrationEndMillis,
                registrationStart = lottery.registrationStart,
                registrationEnd = lottery.registrationEnd,
                bookingStartMillis = lottery.bookingStartMillis,
                bookingEndMillis = lottery.bookingEndMillis,
                bookingStart = lottery.bookingStart,
                bookingEnd = lottery.bookingEnd,
                isDrawn = lottery.isDrawn
            )
        }.addOnSuccessListener { updatedLive ->
            _lotteries.update { list ->
                list.map { if (it.id == updatedLive.id) updatedLive else it }
            }
            Log.d("FirestoreRepo", "Lottery updated successfully: ${updatedLive.id}")
            onResult(Result.success(Unit))
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Lottery update failed", error)
            onResult(Result.failure(error))
        }
    }

    /** Adds the given entrant to the waiting list of a specific lottery in Firestore. */
    @Deprecated(
        message = "Use joinWaitingListWithResult instead.",
        replaceWith = ReplaceWith("joinWaitingListWithResult(lotteryId, entrantId) { onResult.onResult(it.exceptionOrNull()?.message) }")
    )
    override fun joinWaitingList(lotteryId: String, entrantId: String, onResult: WaitingListErrorCallback) {
        joinWaitingListWithResult(lotteryId, entrantId) { result ->
            onResult.onResult(result.exceptionOrNull()?.let(WaitingListRules::failureMessage))
        }
    }

    /** Removes the given entrant from the waiting list of a specific lottery in Firestore. */
    @Deprecated(
        message = "Use leaveWaitingList with onResult callback instead.",
        replaceWith = ReplaceWith("leaveWaitingList(lotteryId, entrantId) {}")
    )
    override fun leaveWaitingList(lotteryId: String, entrantId: String) {
        leaveWaitingList(lotteryId, entrantId) {}
    }
    /** Atomically checks dates, duplicates and capacity before joining (US 01.02.01). */
    override fun joinWaitingListWithResult(
        lotteryId: String,
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        updateWaitingList(
            lotteryId,
            entrantId,
            joining = true,
            onResult = onResult
        )
    }

    /** Removes this device's entry and reports the committed result (US 01.02.02). */
    override fun leaveWaitingList(
        lotteryId: String,
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        updateWaitingList(
            lotteryId,
            entrantId,
            joining = false,
            onResult = onResult
        )
    }

    private fun updateWaitingList(
        lotteryId: String,
        entrantId: String,
        joining: Boolean,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (entrantId != deviceId || entrantId.isBlank()) {
            onResult(
                Result.failure(
                    WaitingListException(
                        "Your device profile is unavailable. Please reopen the app."
                    )
                )
            )
            return
        }

        if (lotteryId.isBlank() || '/' in lotteryId) {
            onResult(
                Result.failure(
                    WaitingListException("This lottery is no longer available.")
                )
            )
            return
        }

        val reference = db.collection("lotteries").document(lotteryId)

        db.runTransaction { transaction ->
            // Read the latest document on every retry, before any write.
            val snapshot = transaction.get(reference)
            val lottery = snapshot.toObject(Lottery::class.java)

            val error = if (joining) {
                WaitingListRules.joinError(lottery, entrantId)
            } else {
                WaitingListRules.leaveError(lottery, entrantId)
            }

            if (error != null) throw WaitingListException(error)

            val entrants = requireNotNull(lottery).waitingListEntrantIds

            val updated = if (joining) {
                (entrants + entrantId).distinct()
            } else {
                entrants - entrantId
            }

            val joinedAt = if (joining) {
                lottery.waitlistJoinedAtMillis +
                        (entrantId to System.currentTimeMillis())
            } else {
                lottery.waitlistJoinedAtMillis - entrantId
            }

            transaction.update(
                reference,
                mapOf(
                    "waitingListEntrantIds" to updated,
                    "waitlistJoinedAtMillis" to joinedAt
                )
            )
            null
        }.addOnSuccessListener {
            onResult(Result.success(Unit))
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Waiting list update failed", error)
            onResult(Result.failure(error))
        }
    }

    /** Saves an invited entrant's reservation and claims its nights atomically. */
    override fun confirmBooking(
        campsiteId: String,
        lotteryId: String,
        checkInMillis: Long,
        checkOutMillis: Long,
        agreedToRules: Boolean,
        onResult: (String?) -> Unit
    ) {
        if (!agreedToRules) {
            onResult("You must agree to the campsite rules and policy before confirming your booking.")
            return
        }
        val nights = bookingNights(checkInMillis, checkOutMillis)
        if (nights.isEmpty()) {
            onResult("Choose a valid check-in and check-out date (up to 60 nights).")
            return
        }

        val campsiteRef = db.collection("campsites").document(campsiteId)
        val lotteryRef = db.collection("lotteries").document(lotteryId)
        val reservationId = "res-${campsiteId}-${lotteryId}-${deviceId}"
        val reservationRef = db.collection("reservations").document(reservationId)
        // One document per campsite night prevents two simultaneous bookings of the same night.
        val slotRefs = nights.map { day ->
            db.collection("reservationSlots").document("${campsiteId}_$day")
        }

        db.runTransaction { tx ->
            // Complete all transaction reads before writing anything.
            val site = tx.get(campsiteRef).toObject(Campsite::class.java)
                ?: throw IllegalStateException("Campsite not found.")
            val lottery = tx.get(lotteryRef).toObject(Lottery::class.java)
                ?: throw IllegalStateException("Lottery not found.")
            val existing = tx.get(reservationRef)
            val occupiedSlots = slotRefs.map { tx.get(it) }

            val error = bookingValidationError(
                site,
                lottery,
                deviceId,
                checkInMillis,
                checkOutMillis,
                _reservations.value,
                agreedToRules = agreedToRules
            )
            if (error != null) throw IllegalStateException(error)
            if (existing.exists() && existing.toObject(Reservation::class.java)?.status == ReservationStatus.ACTIVE) {
                throw IllegalStateException("You already have a reservation for this campsite and lottery.")
            }
            if (occupiedSlots.any { it.exists() }) {
                throw IllegalStateException("One or more selected dates are already booked.")
            }

            val reservation = Reservation(
                id = reservationId,
                campsiteId = site.id,
                campsiteName = site.name,
                entrantId = deviceId,
                ownerId = site.ownerId,
                bookedDates = nights,
                totalPrice = site.pricePerNight * nights.size,
                status = ReservationStatus.ACTIVE,
                agreedToRules = agreedToRules
            )
            val receipt = reservation.confirmationNotification()
            tx.set(reservationRef, reservation)
            tx.set(db.collection("notifications").document(receipt.id), receipt)
            slotRefs.forEachIndexed { index, slotRef ->
                tx.set(slotRef, mapOf(
                    "reservationId" to reservationId,
                    "campsiteId" to campsiteId,
                    "date" to nights[index]
                ))
            }
            true
        }.addOnSuccessListener {
            onResult(null)
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Booking confirmation failed", error)
            onResult(error.localizedMessage ?: "Unable to confirm the reservation.")
        }
    }

    /** Performs a random draw for the specified lottery and updates Firestore with winners. */
    override fun drawLotteryWinners(lotteryId: String) {
        if (lotteryId.isBlank()) return
        val document = db.collection("lotteries").document(lotteryId)
        db.runTransaction { tx ->
            val lottery = tx.get(document).toObject(Lottery::class.java)
                ?: return@runTransaction null
            if (lottery.isDrawn) {
                return@runTransaction null
            }
            val count = minOf(lottery.waitingListEntrantIds.size, lottery.maxWinners)
            val winners = lottery.waitingListEntrantIds.shuffled().take(count)

            tx.update(
                document,
                mapOf(
                    "invitedWinnerIds" to winners,
                    "isDrawn" to true
                )
            )
            lottery to winners
        }.addOnSuccessListener { result ->
            if (result != null) {
                val (lottery, winners) = result
                _lotteries.update { list ->
                    list.map {
                        if (it.id == lotteryId) it.copy(invitedWinnerIds = winners, isDrawn = true) else it
                    }
                }
                val losers = lottery.waitingListEntrantIds.filterNot { it in winners }
                sendLotteryDrawNotifications(lottery, winners, losers)
            }
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Lottery draw failed", error)
        }
    }

    /** Redraws or picks backup winners from remaining waitlist in Firestore. */
    override fun redrawLottery(lotteryId: String) {
        if (lotteryId.isBlank()) return
        val document = db.collection("lotteries").document(lotteryId)
        db.runTransaction { tx ->
            val lottery = tx.get(document).toObject(Lottery::class.java)
                ?: return@runTransaction null
            if (!lottery.isDrawn) {
                return@runTransaction null
            }
            val remaining = lottery.waitingListEntrantIds.filter { id -> id !in lottery.invitedWinnerIds }
            val needed = lottery.maxWinners - lottery.invitedWinnerIds.size
            if (needed <= 0 || remaining.isEmpty()) {
                return@runTransaction null
            }
            val newWinners = remaining.shuffled().take(needed)
            val updatedWinners = lottery.invitedWinnerIds + newWinners

            tx.update(
                document,
                mapOf(
                    "invitedWinnerIds" to updatedWinners,
                    "isDrawn" to true
                )
            )
            Triple(lottery, updatedWinners, newWinners)
        }.addOnSuccessListener { result ->
            if (result != null) {
                val (lottery, updatedWinners, newWinners) = result
                _lotteries.update { list ->
                    list.map {
                        if (it.id == lotteryId) it.copy(invitedWinnerIds = updatedWinners, isDrawn = true) else it
                    }
                }
                sendWinnerNotifications(lottery, newWinners)
            }
        }.addOnFailureListener { error ->
            Log.e("FirestoreRepo", "Lottery redraw failed", error)
        }
    }

    override fun triggerExpiredLotteryDraws() {
        val now = System.currentTimeMillis()
        val expired = _lotteries.value.filter { lottery ->
            val endMillis = lottery.effectiveRegistrationEndMillis()
            endMillis != null && endMillis <= now && !lottery.isDrawn
        }
        expired.forEach { lottery ->
            drawLotteryWinners(lottery.id)
        }
    }

    private fun sendWinnerNotifications(lottery: Lottery, winnerIds: List<String>) {
        sendLotteryDrawNotifications(lottery, winnerIds, emptyList())
    }

    private fun sendLotteryDrawNotifications(
        lottery: Lottery,
        winnerIds: List<String>,
        loserIds: List<String>
    ) {
        if (winnerIds.isEmpty() && loserIds.isEmpty()) return
        val campsiteId = lottery.campsiteIds.firstOrNull().orEmpty()
        val campsiteName = _campsites.value.find { it.id == campsiteId }?.name ?: lottery.name
        val profilesById = _profiles.value.associateBy { it.deviceId }
        val batch = db.batch()
        var writeCount = 0

        winnerIds.forEach { winnerId ->
            if (profilesById[winnerId]?.receiveNotifications == false) return@forEach
            val notifId = "notif-${lottery.id}-$winnerId"
            val notification = AppNotification(
                id = notifId,
                recipientId = winnerId,
                senderId = lottery.ownerId,
                campsiteId = campsiteId,
                title = "You won the lottery!",
                message = "$campsiteName · A spot is yours! Accept your invitation to confirm your campsite dates.",
                timestamp = "Just now",
                isLotteryWin = true
            )
            batch.set(db.collection("notifications").document(notifId), notification)
            writeCount++
        }

        loserIds.forEach { loserId ->
            if (profilesById[loserId]?.receiveNotifications == false) return@forEach
            val notifId = "notif-lose-${lottery.id}-$loserId"
            val notification = AppNotification(
                id = notifId,
                recipientId = loserId,
                senderId = lottery.ownerId,
                campsiteId = campsiteId,
                title = "Lottery Draw Update",
                message = "$campsiteName · You were not selected in this draw, but remain on the waitlist in case a spot opens.",
                timestamp = "Just now",
                isLotteryWin = false
            )
            batch.set(db.collection("notifications").document(notifId), notification)
            writeCount++
        }

        if (writeCount > 0) {
            batch.commit().addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Failed to send lottery draw notifications for ${lottery.id}", error)
            }
        }
    }

    /**
     * Commits Firestore write operations in chunks below Firestore's 500-operation batch limit.
     */
    private suspend fun commitChunkedBatches(operations: List<(WriteBatch) -> Unit>) {
        if (operations.isEmpty()) return
        for (chunk in operations.chunked(450)) {
            val batch = db.batch()
            chunk.forEach { op -> op(batch) }
            batch.commit().await()
        }
    }

    /**
     * Best-effort cleanup of a Firebase Storage image URL so missing or external URLs do not block moderation.
     */
    private suspend fun deleteStorageImageBestEffort(imageUrl: String?) {
        val url = imageUrl.orEmpty()
        if (url.isNotBlank() && (url.startsWith("gs://") || url.contains("firebasestorage"))) {
            runCatching {
                FirebaseStorage.getInstance().getReferenceFromUrl(url).delete().await()
            }.onFailure { err ->
                Log.w("FirestoreRepo", "Could not delete storage image $url, continuing moderation", err)
            }
        }
    }

    /**
     * Deactivates a user profile as an administrator in Firestore, removing them from active
     * lottery waitlists/winners, cancelling their active reservations and freeing `reservationSlots`,
     * and recording an [AdminProfileRemovalLog] entry.
     */
    override fun removeProfileAsAdmin(
        adminId: String,
        adminName: String,
        targetUserId: String,
        reason: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val current = _currentProfile.value
        if (!current.isAdmin || current.role != UserRole.ADMIN) {
            onResult(Result.failure(SecurityException("Access Denied: Administrator privileges required.")))
            return
        }
        val cleanTargetId = targetUserId.trim()
        if (cleanTargetId.isBlank() || '/' in cleanTargetId) {
            onResult(Result.failure(IllegalArgumentException("Target user ID is invalid.")))
            return
        }

        repoScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val profileRef = db.collection("profiles").document(cleanTargetId)
                val profileSnap = profileRef.get().await()
                if (!profileSnap.exists()) {
                    throw NoSuchElementException("Profile not found.")
                }
                val targetProfile = profileSnap.toObject(Profile::class.java)
                    ?.let { if (it.deviceId.isBlank()) it.copy(deviceId = profileSnap.id) else it }
                    ?: Profile(deviceId = cleanTargetId)

                deleteStorageImageBestEffort(targetProfile.profileImageUrl)

                val operations = mutableListOf<(WriteBatch) -> Unit>()

                // 1. Remove target user from lottery waitlists, winners, co-owners, and pending invites
                val lotteriesSnap = db.collection("lotteries").get().await()
                val updatedLotteriesMap = mutableMapOf<String, Lottery>()
                for (doc in lotteriesSnap.documents) {
                    val lot = doc.toObject(Lottery::class.java)?.let {
                        if (it.id.isBlank()) it.copy(id = doc.id) else it
                    } ?: continue
                    val touched = cleanTargetId in lot.waitingListEntrantIds ||
                        cleanTargetId in lot.waitlistJoinedAtMillis ||
                        cleanTargetId in lot.invitedWinnerIds ||
                        cleanTargetId in lot.coOwnerIds ||
                        cleanTargetId in lot.invitedOwnerIds
                    if (touched) {
                        val updatedWaitlist = lot.waitingListEntrantIds.filterNot { it == cleanTargetId }
                        val updatedJoinedAt = lot.waitlistJoinedAtMillis - cleanTargetId
                        val updatedWinners = lot.invitedWinnerIds.filterNot { it == cleanTargetId }
                        val updatedCoOwners = lot.coOwnerIds.filterNot { it == cleanTargetId }
                        val updatedInvitedOwners = lot.invitedOwnerIds.filterNot { it == cleanTargetId }
                        operations.add { batch ->
                            batch.update(
                                doc.reference,
                                mapOf(
                                    "waitingListEntrantIds" to updatedWaitlist,
                                    "waitlistJoinedAtMillis" to updatedJoinedAt,
                                    "invitedWinnerIds" to updatedWinners,
                                    "coOwnerIds" to updatedCoOwners,
                                    "invitedOwnerIds" to updatedInvitedOwners
                                )
                            )
                        }
                        updatedLotteriesMap[lot.id] = lot.copy(
                            waitingListEntrantIds = updatedWaitlist,
                            waitlistJoinedAtMillis = updatedJoinedAt,
                            invitedWinnerIds = updatedWinners,
                            coOwnerIds = updatedCoOwners,
                            invitedOwnerIds = updatedInvitedOwners
                        )
                    }
                }

                // 2. Cancel active/invited reservations and delete their reservationSlots docs
                val resSnap = db.collection("reservations")
                    .whereEqualTo("entrantId", cleanTargetId)
                    .get()
                    .await()
                val cancelledReservationIds = mutableSetOf<String>()
                for (doc in resSnap.documents) {
                    val res = parseReservationDoc(doc) ?: continue
                    if (res.status == ReservationStatus.ACTIVE || res.status == ReservationStatus.INVITED) {
                        cancelledReservationIds.add(res.id)
                        operations.add { batch ->
                            batch.update(
                                doc.reference,
                                mapOf(
                                    "status" to ReservationStatus.CANCELLED.name,
                                    "cancelledAtMillis" to now
                                )
                            )
                        }
                        res.bookedDates.filter { it.isNotBlank() }.forEach { day ->
                            val slotRef = db.collection("reservationSlots").document("${res.campsiteId}_$day")
                            operations.add { batch -> batch.delete(slotRef) }
                        }
                    }
                }

                // 3. Deactivate/suspend profile in profiles/{targetUserId} and revoke avatar/notifications/admin
                operations.add { batch ->
                    batch.update(
                        profileRef,
                        mapOf(
                            "accountStatus" to AccountStatus.SUSPENDED.name,
                            "profileImageUrl" to null,
                            "receiveNotifications" to false,
                            "isAdmin" to false
                        )
                    )
                }

                // 4. Write administrative profile removal audit log
                val auditLog = AdminProfileRemovalLog(
                    id = "prof-rem-${UUID.randomUUID().toString().take(8)}",
                    adminId = adminId.ifBlank { current.deviceId },
                    adminName = adminName.ifBlank { current.name.ifBlank { "Admin" } },
                    targetUserId = cleanTargetId,
                    targetUserName = targetProfile.name,
                    targetUserEmail = targetProfile.email,
                    reason = reason.ifBlank { "Administrative profile removal" },
                    timestampMillis = now
                )
                operations.add { batch ->
                    batch.set(db.collection("adminProfileRemovalLogs").document(auditLog.id), auditLog)
                }

                commitChunkedBatches(operations)

                // Sync local state flows
                _profiles.update { list ->
                    list.map { p ->
                        if (p.deviceId == cleanTargetId) {
                            p.copy(
                                accountStatus = AccountStatus.SUSPENDED,
                                profileImageUrl = null,
                                receiveNotifications = false,
                                isAdmin = false
                            )
                        } else p
                    }
                }
                if (updatedLotteriesMap.isNotEmpty()) {
                    _lotteries.update { list -> list.map { updatedLotteriesMap[it.id] ?: it } }
                }
                if (cancelledReservationIds.isNotEmpty()) {
                    _reservations.update { list ->
                        list.map { res ->
                            if (res.id in cancelledReservationIds) {
                                res.copy(status = ReservationStatus.CANCELLED, cancelledAtMillis = now)
                            } else res
                        }
                    }
                }
                _adminProfileRemovalLogs.update { list ->
                    if (list.none { it.id == auditLog.id }) listOf(auditLog) + list else list
                }
            }.onSuccess {
                onResult(Result.success(Unit))
            }.onFailure { err ->
                Log.e("FirestoreRepo", "Failed to remove profile $cleanTargetId as admin", err)
                onResult(Result.failure(err))
            }
        }
    }

    /**
     * Bans a campsite owner for a policy violation in Firestore: suspends their profile,
     * deletes their campsites, closes/cleans up affected lotteries, cancels active/invited
     * reservations and deletes `reservationSlots`, writes notification docs for affected entrants,
     * and logs an [AdminOwnerRemovalLog] entry.
     */
    override fun removeOwnerForPolicyViolation(
        adminId: String,
        adminName: String,
        targetOwnerId: String,
        policyViolationReason: String,
        onResult: (Result<Int>) -> Unit
    ) {
        val current = _currentProfile.value
        if (!current.isAdmin || current.role != UserRole.ADMIN) {
            onResult(Result.failure(SecurityException("Access Denied: Administrator privileges required.")))
            return
        }
        val cleanOwnerId = targetOwnerId.trim()
        if (cleanOwnerId.isBlank() || '/' in cleanOwnerId) {
            onResult(Result.failure(IllegalArgumentException("Target owner ID is invalid.")))
            return
        }
        val cleanReason = policyViolationReason.trim()
        if (cleanReason.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("A policy violation reason is required.")))
            return
        }

        repoScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val formattedTime = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault())
                    .format(Date(now))
                val profileRef = db.collection("profiles").document(cleanOwnerId)
                val profileSnap = profileRef.get().await()
                if (!profileSnap.exists()) {
                    throw NoSuchElementException("Owner profile not found.")
                }
                val targetProfile = profileSnap.toObject(Profile::class.java)
                    ?.let { if (it.deviceId.isBlank()) it.copy(deviceId = profileSnap.id) else it }
                    ?: Profile(deviceId = cleanOwnerId)

                deleteStorageImageBestEffort(targetProfile.profileImageUrl)

                val operations = mutableListOf<(WriteBatch) -> Unit>()

                // 1. Delete all campsites owned by the banned owner so they are delisted from search/browse/QR
                val sitesSnap = db.collection("campsites")
                    .whereEqualTo("ownerId", cleanOwnerId)
                    .get()
                    .await()
                val ownedSites = sitesSnap.documents.mapNotNull { doc ->
                    doc.toObject(Campsite::class.java)?.let {
                        if (it.id.isBlank()) it.copy(id = doc.id) else it
                    }
                }
                val ownedSiteIds = ownedSites.map { it.id }.toSet()
                val ownedSitesById = ownedSites.associateBy { it.id }
                for (siteDoc in sitesSnap.documents) {
                    deleteStorageImageBestEffort(ownedSitesById[siteDoc.id]?.imageUrl)
                    operations.add { batch -> batch.delete(siteDoc.reference) }
                }

                // 2. Close/delete lotteries owned by targetOwnerId, or detach their sites/membership from joint lotteries
                val lotteriesSnap = db.collection("lotteries").get().await()
                val deletedLotteryIds = mutableSetOf<String>()
                val updatedLotteriesMap = mutableMapOf<String, Lottery>()
                val affectedEntrantInfos = mutableMapOf<String, MutableList<String>>()

                for (doc in lotteriesSnap.documents) {
                    val lot = doc.toObject(Lottery::class.java)?.let {
                        if (it.id.isBlank()) it.copy(id = doc.id) else it
                    } ?: continue

                    if (lot.ownerId == cleanOwnerId) {
                        deletedLotteryIds.add(lot.id)
                        operations.add { batch -> batch.delete(doc.reference) }
                        (lot.waitingListEntrantIds + lot.invitedWinnerIds)
                            .filter { it.isNotBlank() && it != cleanOwnerId }
                            .distinct()
                            .forEach { entrantId ->
                                affectedEntrantInfos.getOrPut(entrantId) { mutableListOf() }
                                    .add("lottery '${lot.name}'")
                            }
                    } else {
                        val remainingSites = lot.campsiteIds.filterNot { it in ownedSiteIds }
                        val touched = remainingSites.size != lot.campsiteIds.size ||
                            cleanOwnerId in lot.coOwnerIds ||
                            cleanOwnerId in lot.invitedOwnerIds ||
                            cleanOwnerId in lot.waitingListEntrantIds ||
                            cleanOwnerId in lot.waitlistJoinedAtMillis ||
                            cleanOwnerId in lot.invitedWinnerIds
                        if (touched) {
                            if (remainingSites.isEmpty()) {
                                deletedLotteryIds.add(lot.id)
                                operations.add { batch -> batch.delete(doc.reference) }
                                (lot.waitingListEntrantIds + lot.invitedWinnerIds)
                                    .filter { it.isNotBlank() && it != cleanOwnerId }
                                    .distinct()
                                    .forEach { entrantId ->
                                        affectedEntrantInfos.getOrPut(entrantId) { mutableListOf() }
                                            .add("lottery '${lot.name}'")
                                    }
                            } else {
                                val updatedCoOwners = lot.coOwnerIds.filterNot { it == cleanOwnerId }
                                val updatedInvitedOwners = lot.invitedOwnerIds.filterNot { it == cleanOwnerId }
                                val updatedWaitlist = lot.waitingListEntrantIds.filterNot { it == cleanOwnerId }
                                val updatedJoinedAt = lot.waitlistJoinedAtMillis - cleanOwnerId
                                val updatedWinners = lot.invitedWinnerIds.filterNot { it == cleanOwnerId }
                                operations.add { batch ->
                                    batch.update(
                                        doc.reference,
                                        mapOf(
                                            "campsiteIds" to remainingSites,
                                            "coOwnerIds" to updatedCoOwners,
                                            "invitedOwnerIds" to updatedInvitedOwners,
                                            "waitingListEntrantIds" to updatedWaitlist,
                                            "waitlistJoinedAtMillis" to updatedJoinedAt,
                                            "invitedWinnerIds" to updatedWinners
                                        )
                                    )
                                }
                                updatedLotteriesMap[lot.id] = lot.copy(
                                    campsiteIds = remainingSites,
                                    coOwnerIds = updatedCoOwners,
                                    invitedOwnerIds = updatedInvitedOwners,
                                    waitingListEntrantIds = updatedWaitlist,
                                    waitlistJoinedAtMillis = updatedJoinedAt,
                                    invitedWinnerIds = updatedWinners
                                )
                            }
                        }
                    }
                }

                // 3. Cancel active/invited reservations linked to owner or their campsites & delete reservationSlots
                val resSnap = db.collection("reservations").get().await()
                val cancelledReservationIds = mutableSetOf<String>()
                for (doc in resSnap.documents) {
                    val res = parseReservationDoc(doc) ?: continue
                    val isAffectedReservation = res.ownerId == cleanOwnerId ||
                        res.campsiteId in ownedSiteIds ||
                        res.entrantId == cleanOwnerId
                    if (isAffectedReservation &&
                        (res.status == ReservationStatus.ACTIVE || res.status == ReservationStatus.INVITED)
                    ) {
                        cancelledReservationIds.add(res.id)
                        operations.add { batch ->
                            batch.update(
                                doc.reference,
                                mapOf(
                                    "status" to ReservationStatus.CANCELLED.name,
                                    "cancelledAtMillis" to now
                                )
                            )
                        }
                        res.bookedDates.filter { it.isNotBlank() }.forEach { day ->
                            val slotRef = db.collection("reservationSlots").document("${res.campsiteId}_$day")
                            operations.add { batch -> batch.delete(slotRef) }
                        }
                        if (res.entrantId.isNotBlank() && res.entrantId != cleanOwnerId) {
                            val siteLabel = res.campsiteName.ifBlank {
                                ownedSitesById[res.campsiteId]?.name.orEmpty().ifBlank { "campsite" }
                            }
                            affectedEntrantInfos.getOrPut(res.entrantId) { mutableListOf() }
                                .add("reservation ${res.id} at $siteLabel")
                        }
                    }
                }

                // 4. Clean up stale pending notifications tied to deleted campsites
                val deletedNotifIds = mutableSetOf<String>()
                if (ownedSiteIds.isNotEmpty()) {
                    val notifSnap = db.collection("notifications").get().await()
                    for (doc in notifSnap.documents) {
                        val docSiteId = doc.getString("campsiteId").orEmpty()
                        if (docSiteId in ownedSiteIds) {
                            deletedNotifIds.add(doc.id)
                            operations.add { batch -> batch.delete(doc.reference) }
                        }
                    }
                }

                // 5. Write policy-violation cancellation notification docs for all affected entrants
                val ownerDisplayName = targetProfile.name.ifBlank { cleanOwnerId }
                val createdNotifications = mutableListOf<AppNotification>()
                affectedEntrantInfos.forEach { (entrantId, contexts) ->
                    val notifId = "notif-owner-ban-${cleanOwnerId}-${entrantId}-$now"
                    val contextSummary = contexts.distinct().take(3).joinToString(", ")
                    val notif = AppNotification(
                        id = notifId,
                        recipientId = entrantId,
                        senderId = adminId.ifBlank { current.deviceId },
                        campsiteId = ownedSiteIds.firstOrNull().orEmpty(),
                        title = "Booking & Lottery Cancellation Notice",
                        message = "Owner '$ownerDisplayName' was removed for a policy violation ($cleanReason). Affected: $contextSummary.",
                        timestamp = formattedTime,
                        isLotteryWin = false,
                        isSeen = false
                    )
                    createdNotifications.add(notif)
                    operations.add { batch ->
                        batch.set(db.collection("notifications").document(notifId), notif)
                    }
                }

                // 6. Suspend the owner's profile and revoke avatar/notifications/admin access
                operations.add { batch ->
                    batch.update(
                        profileRef,
                        mapOf(
                            "accountStatus" to AccountStatus.SUSPENDED.name,
                            "profileImageUrl" to null,
                            "receiveNotifications" to false,
                            "isAdmin" to false
                        )
                    )
                }

                // 7. Write administrative owner removal audit log
                val auditLog = AdminOwnerRemovalLog(
                    id = "owner-rem-${UUID.randomUUID().toString().take(8)}",
                    adminId = adminId.ifBlank { current.deviceId },
                    adminName = adminName.ifBlank { current.name.ifBlank { "Admin" } },
                    targetOwnerId = cleanOwnerId,
                    targetOwnerName = targetProfile.name,
                    targetOwnerEmail = targetProfile.email,
                    policyViolationReason = cleanReason,
                    affectedCampsitesCount = ownedSiteIds.size,
                    affectedEntrantsNotifiedCount = affectedEntrantInfos.size,
                    timestampMillis = now
                )
                operations.add { batch ->
                    batch.set(db.collection("adminOwnerRemovalLogs").document(auditLog.id), auditLog)
                }

                commitChunkedBatches(operations)

                // Sync local state flows
                _profiles.update { list ->
                    list.map { p ->
                        if (p.deviceId == cleanOwnerId) {
                            p.copy(
                                accountStatus = AccountStatus.SUSPENDED,
                                profileImageUrl = null,
                                receiveNotifications = false,
                                isAdmin = false
                            )
                        } else p
                    }
                }
                if (ownedSiteIds.isNotEmpty()) {
                    _campsites.update { list -> list.filterNot { it.id in ownedSiteIds } }
                }
                _lotteries.update { list ->
                    list.filterNot { it.id in deletedLotteryIds }
                        .map { updatedLotteriesMap[it.id] ?: it }
                }
                if (cancelledReservationIds.isNotEmpty()) {
                    _reservations.update { list ->
                        list.map { res ->
                            if (res.id in cancelledReservationIds) {
                                res.copy(status = ReservationStatus.CANCELLED, cancelledAtMillis = now)
                            } else res
                        }
                    }
                }
                _notifications.update { list ->
                    val remaining = list.filterNot { it.id in deletedNotifIds }
                    val localNew = createdNotifications.filter { it.recipientId == deviceId }
                    localNew + remaining
                }
                _adminOwnerRemovalLogs.update { list ->
                    if (list.none { it.id == auditLog.id }) listOf(auditLog) + list else list
                }

                affectedEntrantInfos.size
            }.onSuccess { notifiedCount ->
                onResult(Result.success(notifiedCount))
            }.onFailure { err ->
                Log.e("FirestoreRepo", "Failed to remove owner $cleanOwnerId for policy violation", err)
                onResult(Result.failure(err))
            }
        }
    }

    /** Delegates to the full admin removal pipeline with override enabled. */
    override fun removeCampsiteAsAdmin(campsiteId: String) {
        removeCampsiteAsAdmin(campsiteId, forceOverride = true) {}
    }

    /**
     * Removes a campsite as an administrator in Firestore with full dependency checks,
     * active reservation cancellation, `reservationSlots` cleanup, lottery cleanup,
     * chunked batch writes, and audit logging (US 03.01.01).
     */
    override fun removeCampsiteAsAdmin(
        campsiteId: String,
        forceOverride: Boolean,
        onResult: (Result<Unit>) -> Unit
    ) {
        val admin = _currentProfile.value
        if (!admin.isAdmin || admin.role != UserRole.ADMIN) {
            onResult(Result.failure(SecurityException("Access Denied: Administrator privileges required.")))
            return
        }
        val cleanCampsiteId = campsiteId.trim()
        if (cleanCampsiteId.isBlank() || '/' in cleanCampsiteId) {
            onResult(Result.failure(IllegalArgumentException("Campsite ID is invalid.")))
            return
        }

        repoScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val siteRef = db.collection("campsites").document(cleanCampsiteId)
                val siteSnap = siteRef.get().await()
                val targetSite = siteSnap.toObject(Campsite::class.java)?.let {
                    if (it.id.isBlank()) it.copy(id = siteSnap.id) else it
                }
                if (!siteSnap.exists() || targetSite == null) {
                    throw NoSuchElementException("Campsite not found.")
                }

                // Inspect live Firestore reservations and lotteries linked to this campsite
                val resSnap = db.collection("reservations")
                    .whereEqualTo("campsiteId", cleanCampsiteId)
                    .get()
                    .await()
                val activeReservations = resSnap.documents
                    .mapNotNull { parseReservationDoc(it) }
                    .filter { it.status == ReservationStatus.ACTIVE }
                val activeReservationIds = activeReservations.map { it.id }

                val lotSnap = db.collection("lotteries")
                    .whereArrayContains("campsiteIds", cleanCampsiteId)
                    .get()
                    .await()
                val linkedLotteries = lotSnap.documents.mapNotNull { doc ->
                    doc.toObject(Lottery::class.java)?.let {
                        if (it.id.isBlank()) it.copy(id = doc.id) else it
                    }
                }
                val openLotteryIds = linkedLotteries
                    .filter { WaitingListRules.entryError(it) == null }
                    .map { it.id }
                val affectedLotteryIds = linkedLotteries.map { it.id }

                val requiresOverrideWarning = activeReservationIds.isNotEmpty() || openLotteryIds.isNotEmpty()
                if (requiresOverrideWarning && !forceOverride) {
                    throw IllegalStateException(
                        "Cannot remove campsite while active reservations or open lotteries exist without override."
                    )
                }

                deleteStorageImageBestEffort(targetSite.imageUrl)

                val operations = mutableListOf<(WriteBatch) -> Unit>()

                // 1. Cancel active reservations and remove their reservationSlots documents
                for (res in activeReservations) {
                    operations.add { batch ->
                        batch.update(
                            db.collection("reservations").document(res.id),
                            mapOf(
                                "status" to ReservationStatus.CANCELLED.name,
                                "cancelledAtMillis" to now
                            )
                        )
                    }
                    res.bookedDates.filter { it.isNotBlank() }.forEach { day ->
                        val slotRef = db.collection("reservationSlots").document("${cleanCampsiteId}_$day")
                        operations.add { batch -> batch.delete(slotRef) }
                    }
                }

                // 2. Clean up associated lotteries (delete single-site lotteries, detach from multi-site lotteries)
                val deletedLotteryIds = mutableSetOf<String>()
                val updatedLotteriesMap = mutableMapOf<String, Lottery>()
                for (lottery in linkedLotteries) {
                    val remainingSites = lottery.campsiteIds.filterNot { it == cleanCampsiteId }
                    val lotRef = db.collection("lotteries").document(lottery.id)
                    if (remainingSites.isEmpty()) {
                        deletedLotteryIds.add(lottery.id)
                        operations.add { batch -> batch.delete(lotRef) }
                    } else {
                        operations.add { batch ->
                            batch.update(lotRef, "campsiteIds", remainingSites)
                        }
                        updatedLotteriesMap[lottery.id] = lottery.copy(campsiteIds = remainingSites)
                    }
                }

                // 3. Remove pending notifications tied to the removed campsite
                val notifSnap = db.collection("notifications")
                    .whereEqualTo("campsiteId", cleanCampsiteId)
                    .get()
                    .await()
                for (notifDoc in notifSnap.documents) {
                    operations.add { batch -> batch.delete(notifDoc.reference) }
                }

                // 4. Delete the campsite document
                operations.add { batch -> batch.delete(siteRef) }

                // 5. Write administrative campsite deletion audit entry
                val auditEntry = AdminCampsiteDeletionLog(
                    id = "del-${UUID.randomUUID().toString().take(8)}",
                    adminId = admin.deviceId,
                    adminName = admin.name.ifBlank { "Admin" },
                    campsiteId = targetSite.id,
                    campsiteName = targetSite.name,
                    ownerId = targetSite.ownerId,
                    timestampMillis = now,
                    overrideUsed = requiresOverrideWarning,
                    cancelledReservationIds = activeReservationIds,
                    cleanedLotteryIds = affectedLotteryIds
                )
                operations.add { batch ->
                    batch.set(db.collection("adminCampsiteDeletionLogs").document(auditEntry.id), auditEntry)
                }

                commitChunkedBatches(operations)

                // Sync local state flows
                if (activeReservationIds.isNotEmpty()) {
                    val cancelledSet = activeReservationIds.toSet()
                    _reservations.update { list ->
                        list.map { res ->
                            if (res.id in cancelledSet) {
                                res.copy(status = ReservationStatus.CANCELLED, cancelledAtMillis = now)
                            } else res
                        }
                    }
                }
                _lotteries.update { list ->
                    list.filterNot { it.id in deletedLotteryIds }
                        .map { updatedLotteriesMap[it.id] ?: it }
                }
                _notifications.update { list -> list.filterNot { it.campsiteId == cleanCampsiteId } }
                _campsites.update { list -> list.filterNot { it.id == cleanCampsiteId } }
                _adminCampsiteDeletionLogs.update { list ->
                    if (list.none { it.id == auditEntry.id }) list + auditEntry else list
                }
            }.onSuccess {
                onResult(Result.success(Unit))
            }.onFailure { err ->
                Log.e("FirestoreRepo", "Failed to remove campsite $cleanCampsiteId as admin", err)
                onResult(Result.failure(err))
            }
        }
    }

    override suspend fun declineLotteryInvitation(notificationId: String, campsiteId: String) {
        if (deviceId.isBlank()) return
        try {
            db.collection("notifications").document(notificationId).delete()
            val query = db.collection("lotteries")
                .whereArrayContains("campsiteIds", campsiteId)
                .get()
                .await()
            for (doc in query.documents) {
                val lot = doc.toObject(Lottery::class.java) ?: continue
                val updatedWinners = lot.invitedWinnerIds.filterNot { it == deviceId }
                val updatedWaitlist = lot.waitingListEntrantIds.filterNot { it == deviceId }
                val updatedJoinedAt = lot.waitlistJoinedAtMillis - deviceId
                db.collection("lotteries").document(doc.id).update(
                    mapOf(
                        "invitedWinnerIds" to updatedWinners,
                        "waitingListEntrantIds" to updatedWaitlist,
                        "waitlistJoinedAtMillis" to updatedJoinedAt
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("FirestoreRepo", "Error declining invitation", e)
        }
    }

    @Deprecated(
        message = "Use confirmBooking instead.",
        replaceWith = ReplaceWith("confirmBooking(campsiteId, lotteryId, checkInMillis, checkOutMillis, true, onResult)")
    )
    @Suppress("DEPRECATION")
    override suspend fun createReservation(
        campsiteId: String,
        notificationId: String,
        startDate: String,
        endDate: String
    ): Boolean = createReservation(
        campsiteId = campsiteId,
        notificationId = notificationId,
        startDate = startDate,
        endDate = endDate,
        agreedToRules = true
    )

    @Deprecated(
        message = "Use confirmBooking instead.",
        replaceWith = ReplaceWith("confirmBooking(campsiteId, lotteryId, checkInMillis, checkOutMillis, agreedToRules, onResult)")
    )
    override suspend fun createReservation(
        campsiteId: String,
        notificationId: String,
        startDate: String,
        endDate: String,
        agreedToRules: Boolean
    ): Boolean {
        if (!agreedToRules) return false
        if (deviceId.isBlank()) return false
        val checkInMillis = parseUtcIsoDateMillis(startDate) ?: return false
        val checkOutMillis = parseUtcIsoDateMillis(endDate) ?: return false

        val winningLotteryId = _lotteries.value.firstOrNull {
            campsiteId in it.campsiteIds && deviceId in it.invitedWinnerIds
        }?.id ?: runCatching {
            db.collection("lotteries")
                .whereArrayContains("campsiteIds", campsiteId)
                .get()
                .await()
                .toObjects(Lottery::class.java)
                .firstOrNull { deviceId in it.invitedWinnerIds }
                ?.id
        }.getOrNull() ?: return false

        val error = suspendCancellableCoroutine { cont ->
            confirmBooking(
                campsiteId = campsiteId,
                lotteryId = winningLotteryId,
                checkInMillis = checkInMillis,
                checkOutMillis = checkOutMillis,
                agreedToRules = agreedToRules
            ) { bookingError ->
                if (cont.isActive) cont.resume(bookingError)
            }
        }
        if (error != null) return false

        if (notificationId.isNotBlank()) {
            runCatching {
                db.collection("notifications").document(notificationId).delete().await()
            }.onFailure { e ->
                Log.w("FirestoreRepo", "Confirmed reservation, but failed to delete notification $notificationId", e)
            }
        }
        return true
    }

    /** Expands an inclusive YYYY-MM-DD range into individual ISO date strings (up to 60 days). */
    @Deprecated(
        message = "Use bookingNights instead.",
        replaceWith = ReplaceWith("bookingNights(checkInMillis, checkOutMillis)")
    )
    @Suppress("unused")
    private fun expandIsoDateRange(startDate: String, endDate: String): List<String> {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
        }
        val start = runCatching { formatter.parse(startDate.trim()) }.getOrNull() ?: return emptyList()
        val end = runCatching { formatter.parse(endDate.trim()) }.getOrNull() ?: return emptyList()
        if (end.before(start)) return emptyList()

        val calendar = Calendar.getInstance().apply { time = start }
        val dates = mutableListOf<String>()
        while (!calendar.time.after(end) && dates.size < 60) {
            dates.add(formatter.format(calendar.time))
            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }
        return dates
    }

    /**
     * Cancels an active reservation in Firestore, frees its booked night slots, and records a
     * cancellation confirmation notification in the entrant's in-app notification log.
     *
     * Notification delivery is executed after the cancellation batch commits so that if
     * notification creation fails, the UI can inform the entrant cleanly without hiding the
     * completed cancellation or blocking CSV export.
     *
     * @param reservationId The unique confirmation ID of the reservation to cancel.
     * @param onResult Callback reporting the [CancellationOutcome] or a cancellation failure.
     */
    override fun cancelReservation(
        reservationId: String,
        onResult: (Result<CancellationOutcome>) -> Unit
    ) {
        if (deviceId.isBlank()) {
            onResult(Result.failure(IllegalStateException("Device profile unavailable. Please reopen the app.")))
            return
        }

        val target = _reservations.value.find { it.id == reservationId }
        when {
            target == null || target.id.isBlank() -> {
                onResult(Result.failure(NoSuchElementException("Reservation could not be found.")))
                return
            }
            target.entrantId != deviceId -> {
                onResult(Result.failure(SecurityException("You can only cancel your own reservations.")))
                return
            }
            target.status != ReservationStatus.ACTIVE -> {
                onResult(Result.failure(IllegalStateException("This reservation is already ${target.status.name.lowercase()}.")))
                return
            }
            !target.isUpcomingAndCancellable() -> {
                onResult(Result.failure(IllegalStateException("Only upcoming active reservations can be cancelled.")))
                return
            }
        }

        val cancelledAt = System.currentTimeMillis()
        val cancelledReservation = target.copy(
            status = ReservationStatus.CANCELLED,
            cancelledAtMillis = cancelledAt
        )

        // Atomically mark the reservation CANCELLED and free its reserved night slots
        val batch = db.batch()
        val reservationRef = db.collection("reservations").document(target.id)
        batch.update(
            reservationRef,
            mapOf(
                "status" to ReservationStatus.CANCELLED.name,
                "cancelledAtMillis" to cancelledAt
            )
        )
        target.bookedDates.forEach { day ->
            val slotRef = db.collection("reservationSlots").document("${target.campsiteId}_$day")
            batch.delete(slotRef)
        }

        batch.commit()
            .addOnSuccessListener {
                // Optimistically update local reservation state so the UI reflects cancellation immediately
                _reservations.update { list ->
                    list.map { if (it.id == target.id) cancelledReservation else it }
                }

                // Build the cancellation confirmation notification with campsite name, dates, and confirmation ID
                val dateSummary = when {
                    cancelledReservation.bookedDates.isEmpty() -> "Dates not specified"
                    cancelledReservation.bookedDates.size == 1 -> cancelledReservation.bookedDates.first()
                    else -> "${cancelledReservation.bookedDates.first()} to ${cancelledReservation.bookedDates.last()}"
                }
                val formattedTime = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault())
                    .format(Date(cancelledAt))
                val siteName = cancelledReservation.campsiteName.ifBlank { "Campsite Reservation" }
                val notifId = "notif-cancel-${cancelledReservation.id}"

                val confirmationNotification = AppNotification(
                    id = notifId,
                    recipientId = deviceId,
                    senderId = cancelledReservation.ownerId.ifBlank { "system" },
                    campsiteId = cancelledReservation.campsiteId,
                    title = "Reservation Cancelled",
                    message = "Your booking at $siteName ($dateSummary) has been cancelled. Confirmation ID: ${cancelledReservation.id}.",
                    timestamp = formattedTime,
                    isLotteryWin = false,
                    isSeen = false
                )

                // Persist the confirmation notification to the entrant's Firestore notification log
                db.collection("notifications")
                    .document(notifId)
                    .set(confirmationNotification)
                    .addOnSuccessListener {
                        onResult(
                            Result.success(
                                CancellationOutcome(
                                    cancelledReservation = cancelledReservation,
                                    notificationDelivered = true
                                )
                            )
                        )
                    }
                    .addOnFailureListener { notifError ->
                        Log.e("FirestoreRepo", "Cancellation notification delivery failed for ${target.id}", notifError)
                        onResult(
                            Result.success(
                                CancellationOutcome(
                                    cancelledReservation = cancelledReservation,
                                    notificationDelivered = false,
                                    notificationError = "Reservation cancelled, but the confirmation notification failed to send (${notifError.localizedMessage ?: "network error"}). You can still export your CSV record."
                                )
                            )
                        )
                    }
            }
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Failed to cancel reservation ${target.id}", error)
                onResult(
                    Result.failure(
                        Exception("Could not cancel reservation: ${error.localizedMessage ?: "Please try again."}", error)
                    )
                )
            }
    }

    /**
     * Cancels an upcoming active reservation as the campsite owner (or authorized admin),
     * freeing its booked `reservationSlots` documents atomically and notifying the entrant.
     */
    override fun cancelReservationAsOwner(
        reservationId: String,
        reason: String,
        onResult: (Result<CancellationOutcome>) -> Unit
    ) {
        if (deviceId.isBlank()) {
            onResult(Result.failure(IllegalStateException("Device profile unavailable. Please reopen the app.")))
            return
        }

        val target = _reservations.value.find { it.id == reservationId }
        if (target == null || target.id.isBlank()) {
            onResult(Result.failure(NoSuchElementException("Reservation could not be found.")))
            return
        }

        val profile = _currentProfile.value
        val currentOwnerId = profile.deviceId.ifBlank { deviceId }
        val campsite = _campsites.value.find { it.id == target.campsiteId }
        val isOwner = target.ownerId == currentOwnerId || (campsite != null && campsite.ownerId == currentOwnerId)
        val isAuthorizedAdmin = profile.isAdmin && profile.role == UserRole.ADMIN

        when {
            !isOwner && !isAuthorizedAdmin -> {
                onResult(Result.failure(SecurityException("Only the campsite owner can cancel this reservation.")))
                return
            }
            target.status != ReservationStatus.ACTIVE -> {
                onResult(Result.failure(IllegalStateException("This reservation is already ${target.status.name.lowercase()}.")))
                return
            }
            !target.isUpcomingAndCancellable() -> {
                onResult(Result.failure(IllegalStateException("Only upcoming active reservations can be cancelled.")))
                return
            }
        }

        val cancelledAt = System.currentTimeMillis()
        val cancelledReservation = target.copy(
            status = ReservationStatus.CANCELLED,
            cancelledAtMillis = cancelledAt
        )

        val batch = db.batch()
        val reservationRef = db.collection("reservations").document(target.id)
        batch.update(
            reservationRef,
            mapOf(
                "status" to ReservationStatus.CANCELLED.name,
                "cancelledAtMillis" to cancelledAt
            )
        )
        target.bookedDates.filter { it.isNotBlank() }.forEach { day ->
            val slotRef = db.collection("reservationSlots").document("${target.campsiteId}_$day")
            batch.delete(slotRef)
        }

        batch.commit()
            .addOnSuccessListener {
                _reservations.update { list ->
                    list.map { if (it.id == target.id) cancelledReservation else it }
                }

                val dateSummary = when {
                    cancelledReservation.bookedDates.isEmpty() -> "Dates not specified"
                    cancelledReservation.bookedDates.size == 1 -> cancelledReservation.bookedDates.first()
                    else -> "${cancelledReservation.bookedDates.first()} to ${cancelledReservation.bookedDates.last()}"
                }
                val formattedTime = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault())
                    .format(Date(cancelledAt))
                val siteName = cancelledReservation.campsiteName.ifBlank {
                    campsite?.name?.ifBlank { null } ?: "Campsite Reservation"
                }
                val trimmedReason = reason.trim()
                val reasonSuffix = if (trimmedReason.isNotEmpty()) " Reason: $trimmedReason" else ""
                val notifId = "notif-owner-cancel-${cancelledReservation.id}"

                if (cancelledReservation.entrantId.isBlank()) {
                    onResult(
                        Result.success(
                            CancellationOutcome(
                                cancelledReservation = cancelledReservation,
                                notificationDelivered = false,
                                notificationError = "Reservation cancelled, but the entrant ID was missing so no notification was sent."
                            )
                        )
                    )
                    return@addOnSuccessListener
                }

                val entrantNotification = AppNotification(
                    id = notifId,
                    recipientId = cancelledReservation.entrantId,
                    senderId = currentOwnerId,
                    campsiteId = cancelledReservation.campsiteId,
                    title = "Reservation Cancelled by Owner",
                    message = "The campsite owner cancelled your booking at $siteName ($dateSummary). Confirmation ID: ${cancelledReservation.id}.$reasonSuffix",
                    timestamp = formattedTime,
                    isLotteryWin = false,
                    isSeen = false
                )

                db.collection("notifications")
                    .document(notifId)
                    .set(entrantNotification)
                    .addOnSuccessListener {
                        onResult(
                            Result.success(
                                CancellationOutcome(
                                    cancelledReservation = cancelledReservation,
                                    notificationDelivered = true
                                )
                            )
                        )
                    }
                    .addOnFailureListener { notifError ->
                        Log.e("FirestoreRepo", "Owner cancellation notification failed for ${target.id}", notifError)
                        onResult(
                            Result.success(
                                CancellationOutcome(
                                    cancelledReservation = cancelledReservation,
                                    notificationDelivered = false,
                                    notificationError = "Reservation cancelled, but notifying the entrant failed (${notifError.localizedMessage ?: "network error"})."
                                )
                            )
                        )
                    }
            }
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Failed to cancel reservation as owner ${target.id}", error)
                onResult(
                    Result.failure(
                        Exception("Could not cancel reservation: ${error.localizedMessage ?: "Please try again."}", error)
                    )
                )
            }
    }

    /**
     * Writes one notification per waitlisted recipient and a broadcast record in a single batch,
     * so either every recipient is notified or nothing is saved.
     */
    override fun sendWaitlistNotification(
        lotteryId: String,
        title: String,
        message: String,
        onResult: (Result<BroadcastNotification>) -> Unit
    ) {
        val lottery = _lotteries.value.find { it.id == lotteryId }
        if (lottery == null) {
            onResult(Result.failure(NoSuchElementException("This lottery could not be found.")))
            return
        }
        val recipients = WaitlistNotificationRules.recipients(lottery, _profiles.value)
        WaitlistNotificationRules.sendError(lottery, deviceId, title, message, recipients)?.let { error ->
            onResult(Result.failure(IllegalArgumentException(error)))
            return
        }

        val sentAt = System.currentTimeMillis()
        val campsiteId = lottery.campsiteIds.firstOrNull().orEmpty()
        val broadcast = BroadcastNotification(
            id = "broadcast-${UUID.randomUUID().toString().take(8)}",
            ownerId = deviceId,
            lotteryId = lottery.id,
            lotteryName = lottery.name,
            campsiteId = campsiteId,
            campsiteName = _campsites.value.find { it.id == campsiteId }?.name.orEmpty(),
            title = title.trim(),
            message = message.trim(),
            recipientIds = recipients,
            recipientCount = recipients.size,
            sentAtMillis = sentAt
        )
        val formattedTime = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault())
            .format(Date(sentAt))

        val batch = db.batch()
        recipients.forEach { entrantId ->
            val notifId = "notif-${broadcast.id}-$entrantId"
            batch.set(
                db.collection("notifications").document(notifId),
                AppNotification(
                    id = notifId,
                    recipientId = entrantId,
                    senderId = deviceId,
                    campsiteId = campsiteId,
                    title = broadcast.title,
                    message = broadcast.message,
                    timestamp = formattedTime,
                    broadcastId = broadcast.id
                )
            )
        }
        batch.set(db.collection("broadcasts").document(broadcast.id), broadcast)

        batch.commit()
            .addOnSuccessListener { onResult(Result.success(broadcast)) }
            .addOnFailureListener { error ->
                Log.e("FirestoreRepo", "Failed to send waitlist notification for ${lottery.id}", error)
                onResult(
                    Result.failure(
                        Exception("Could not send the notification: ${error.localizedMessage ?: "Please try again."}", error)
                    )
                )
            }
    }

    /**
     * Marks specified notifications as seen in Firestore and updates the local state.
     *
     * @param notificationIds List of notification IDs to mark as seen.
     */
    override fun markNotificationsAsSeen(notificationIds: List<String>) {
        val validIds = notificationIds.filter { it.isNotBlank() }.toSet()
        if (validIds.isEmpty()) return
        _notifications.update { list ->
            list.map { if (it.id in validIds) it.copy(isSeen = true) else it }
        }
        validIds.forEach { id ->
            db.collection("notifications").document(id)
                .update(mapOf("isSeen" to true, "seen" to true))
        }
    }

    /**
     * Removes consumed lottery win notifications from local state and Firestore once an entrant
     * confirms their reservation.
     *
     * @param campsiteId The unique identifier of the booked campsite.
     * @param lotteryId The unique identifier of the lottery whose invitation was accepted.
     * @param entrantId The device ID of the entrant who confirmed the reservation.
     */
    override fun clearWinningNotifications(campsiteId: String, lotteryId: String, entrantId: String) {
        val matchingIds = _notifications.value
            .filter { notif ->
                notif.id.isNotBlank() &&
                        notif.isLotteryWin &&
                        (notif.recipientId.isBlank() || notif.recipientId == entrantId) &&
                        (notif.campsiteId == campsiteId || notif.id.startsWith("notif-$lotteryId-"))
            }
            .map { it.id }
            .toSet()

        if (matchingIds.isNotEmpty()) {
            _notifications.update { list -> list.filterNot { it.id in matchingIds } }
            matchingIds.forEach { id ->
                db.collection("notifications").document(id).delete()
            }
        }

        // Also clean up any matching Firestore documents directly by recipientId
        db.collection("notifications")
            .whereEqualTo("recipientId", entrantId)
            .get()
            .addOnSuccessListener { snap ->
                snap.documents.forEach { doc ->
                    val isWin = doc.getBoolean("isLotteryWin") ?: doc.getBoolean("lotteryWin") ?: false
                    val docCampsiteId = doc.getString("campsiteId").orEmpty()
                    if (isWin && (docCampsiteId == campsiteId || doc.id.startsWith("notif-$lotteryId-"))) {
                        doc.reference.delete()
                    }
                }
            }
    }

    /**
     * Deletes already-seen informational (non-winning) notifications from local state and Firestore
     * after the entrant has viewed them and left the Notifications tab.
     *
     * @param entrantId The device ID of the entrant whose viewed notifications should be cleared.
     */
    override fun clearViewedInformationalNotifications(entrantId: String) {
        val toDelete = _notifications.value
            .filter { notif ->
                notif.id.isNotBlank() &&
                        !notif.id.startsWith("notif-coowner-") &&
                        !notif.isLotteryWin &&
                        notif.reservationConfirmationId.isBlank() &&
                        notif.isSeen &&
                        (notif.recipientId.isBlank() || notif.recipientId == entrantId)
            }
            .map { it.id }
            .toSet()

        if (toDelete.isEmpty()) return
        _notifications.update { list -> list.filterNot { it.id in toDelete } }
        toDelete.forEach { id ->
            db.collection("notifications").document(id).delete()
        }
    }

}
