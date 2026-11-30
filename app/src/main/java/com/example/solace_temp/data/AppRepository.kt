/**
 * AppRepository.kt
 * 
 * Purpose: Defines the core data repository interface for the application, exposing state flows and actions.
 * It also provides a mocked implementation [MockAppRepository] used for testing or preview purposes.
 * 
 * Needs Change/Issues: 
 * - The file contains both the interface and the mock implementation; these should be separated into their own files.
 */
package com.example.solace_temp.data

import android.content.Context
import android.net.Uri
import com.example.solace_temp.models.*
import com.example.solace_temp.ui.screens.isCampsiteAvailableForLottery
import com.example.solace_temp.validation.WaitingListException
import com.example.solace_temp.validation.WaitingListRules
import com.example.solace_temp.validation.WaitlistNotificationRules
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Interface defining the primary data access and domain operations for the application.
 * Provides streams of data via [StateFlow] and methods for data manipulation.
 */
fun interface WaitingListErrorCallback {
    fun onResult(error: String?)
}

/**
 * Toggles [userId] within `reactions[emoji]` and removes the emoji entry if the list becomes empty.
 */
internal fun toggleReactionMap(
    reactions: Map<String, List<String>>,
    emoji: String,
    userId: String
): Map<String, List<String>> {
    val updated = reactions.mapValues { it.value.toMutableList() }.toMutableMap()
    val users = updated[emoji]?.toMutableList() ?: mutableListOf()
    if (userId in users) {
        users.removeAll { it == userId }
    } else {
        users.add(userId)
    }
    if (users.isEmpty()) {
        updated.remove(emoji)
    } else {
        updated[emoji] = users
    }
    return updated.mapValues { it.value.toList() }
}

interface AppRepository {
    fun readMyRating(campsiteId: String, done: (Result<Int?>) -> Unit) = done(Result.success(null))
    fun submitMyRating(campsiteId: String, score: Int, done: (Result<Unit>) -> Unit) =
        done(Result.failure(UnsupportedOperationException("Ratings are unavailable.")))

    /** The currently active user's profile. */
    val currentProfile: StateFlow<Profile>

    fun watchPublishedReviews(campsiteId: String, onResult: (Result<List<CampsiteReview>>) -> Unit): () -> Unit {
        onResult(Result.success(emptyList()))
        return {}
    }

    fun postReview(campsiteId: String, stars: Int, text: String, photo: Uri?, onResult: (Result<Unit>) -> Unit) {
        onResult(Result.failure(UnsupportedOperationException("Review posting is unavailable.")))
    }

    /** List of all registered profiles in the system. */
    val profiles: StateFlow<List<Profile>>
    
    /** List of all campsites available in the system. */
    val campsites: StateFlow<List<Campsite>>
    
    /** List of all active lotteries for campsites. */
    val lotteries: StateFlow<List<Lottery>>

    /** Null when lottery loading succeeds, otherwise a user-readable database error. */
    val lotteryLoadError: StateFlow<String?>
    
    /** List of reservations made across the platform. */
    val reservations: StateFlow<List<Reservation>>
    
    /** List of notifications intended for the current user. */
    val notifications: StateFlow<List<AppNotification>>

    /** Direct chat messages sent between campsite owners and reserving entrants. */
    val ownerEntrantMessages: StateFlow<List<OwnerEntrantMessage>>
        get() = MutableStateFlow(emptyList())

    /** Administrative audit log recording access to communication logs. */
    val adminAuditLogs: StateFlow<List<AdminAuditAccessLog>>
        get() = MutableStateFlow(emptyList())

    /** System-wide notification logs for administrative review. */
    val systemNotificationLogs: StateFlow<List<SystemNotificationLog>>
        get() = MutableStateFlow(emptyList())

    /** Error state flow for notification logs retrieval. */
    val notificationLogsError: StateFlow<String?>
        get() = MutableStateFlow(null)

    /** Waitlist notifications sent by the current owner, newest first. */
    val sentBroadcasts: StateFlow<List<BroadcastNotification>>
        get() = MutableStateFlow(emptyList())

    /** Null when sent notifications load successfully, otherwise a user-readable error. */
    val sentBroadcastsError: StateFlow<String?>
        get() = MutableStateFlow(null)

    /** Administrative audit logs for user profile removals. */
    val adminProfileRemovalLogs: StateFlow<List<AdminProfileRemovalLog>>
        get() = MutableStateFlow(emptyList())

    /** Administrative audit logs for campsite owner policy enforcement removals. */
    val adminOwnerRemovalLogs: StateFlow<List<AdminOwnerRemovalLog>>
        get() = MutableStateFlow(emptyList())

    /** Uploaded media assets across the platform for administrative moderation. */
    val uploadedMediaAssets: StateFlow<List<UploadedMediaAsset>>
        get() = MutableStateFlow(emptyList())

    /** Administrative audit logs for image removals. */
    val adminImageRemovalLogs: StateFlow<List<AdminImageRemovalLog>>
        get() = MutableStateFlow(emptyList())

    /** Grouped campsite ratings and reviews submitted by entrants. */
    val campsiteReviews: StateFlow<List<CampsiteReview>>
        get() = MutableStateFlow(emptyList())

    /** Administrative audit logs for rating and review removals. */
    val adminRatingRemovalLogs: StateFlow<List<AdminRatingRemovalLog>>
        get() = MutableStateFlow(emptyList())

    /**
     * Soft-deletes/archives a grouped campsite rating & review as an administrator,
     * automatically recalculating the campsite's average rating and total rating count,
     * and recording an administrative audit log.
     */
    fun removeCampsiteRatingReviewAsAdmin(
        adminId: String,
        adminName: String,
        reviewId: String,
        reason: String,
        onResult: (Result<Unit>) -> Unit = {}
    ) {
        onResult(Result.success(Unit))
    }

    /**
     * Permanently deletes an entrant's profile, cleans up any stored profile image,
     * removes the entrant from active waiting lists, and clears local session state (US 01.08.01).
     */
    fun deleteEntrantProfile(
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        onResult(Result.success(Unit))
    }

    /**
     * Removes or deactivates a user profile as an administrator, revoking credentials and resolving dependent relationships.
     */
    fun removeProfileAsAdmin(
        adminId: String,
        adminName: String,
        targetUserId: String,
        reason: String = "Administrative profile removal",
        onResult: (Result<Unit>) -> Unit = {}
    ) {
        onResult(Result.success(Unit))
    }

    /**
     * Removes or bans a campsite owner account for policy violation, delisting campsites,
     * cancelling lotteries/reservations, notifying affected entrants, and revoking credentials.
     */
    fun removeOwnerForPolicyViolation(
        adminId: String,
        adminName: String,
        targetOwnerId: String,
        policyViolationReason: String,
        onResult: (Result<Int>) -> Unit = {}
    ) {
        onResult(Result.success(0))
    }

    /**
     * Removes an uploaded image reference from a campsite or profile and purges the asset.
     */
    fun removeImageAsAdmin(
        adminId: String,
        adminName: String,
        entityId: String,
        entityType: MediaEntityType,
        reason: String = "Administrative image moderation",
        onResult: (Result<Unit>) -> Unit = {}
    ) {
        onResult(Result.success(Unit))
    }

    /** Logs an administrator reviewing a conversation thread. */
    fun logAdminAuditAccess(
        adminId: String,
        adminName: String,
        reservationId: String,
        ownerId: String,
        entrantId: String
    ) {}

    /**
     * Sends a 2-way direct message (text, GIF, or image) between a campsite owner and an entrant.
     */
    fun sendDirectMessage(
        ownerId: String,
        ownerName: String,
        entrantId: String,
        entrantName: String,
        senderId: String,
        senderRole: UserRole,
        campsiteId: String,
        campsiteName: String,
        reservationId: String = "",
        reservationStatus: ReservationStatus = ReservationStatus.ACTIVE,
        messageType: MessageType = MessageType.TEXT,
        messageText: String = "",
        mediaUrl: String? = null,
        mediaPreviewUrl: String? = null,
        onResult: (Result<OwnerEntrantMessage>) -> Unit = {}
    ) {
        onResult(
            Result.failure(
                UnsupportedOperationException("Direct messaging is not supported by this repository.")
            )
        )
    }

    /**
     * Uploads a local chat image URI and returns the hosted download URL.
     */
    fun uploadChatImage(
        context: Context,
        imageUri: Uri,
        onResult: (Result<String>) -> Unit
    ) {
        onResult(Result.success(imageUri.toString()))
    }

    /**
     * Toggles an emoji reaction from [userId] on the specified message.
     */
    fun toggleMessageReaction(
        messageId: String,
        emoji: String,
        userId: String
    ) {}

    /**
     * Marks all unread messages in [conversationId] sent by someone other than [readerId] as READ.
     */
    fun markConversationRead(
        conversationId: String,
        readerId: String
    ) {}

    /**
     * Switches the active role of the current user profile.
     * @param newRole The new [UserRole] to switch to.
     */
    fun switchRole(newRole: UserRole)

    /**
     * Updates the current user's profile information.
     * @param profile The updated [Profile] data.
     */
    fun setProfilePhoto(image: Uri?, onResult: (Result<Unit>) -> Unit) {
        onResult(Result.failure(UnsupportedOperationException("Profile photos are unavailable.")))
    }

    fun updateProfile(profile: Profile)

    /**
     * Updates a profile and reports the result.
     *
     * Asynchronous repositories override this default implementation.
     *
     * @param profile The updated profile.
     * @param onResult Receives success or failure when saving finishes.
     */
    fun updateProfile(
        profile: Profile,
        onResult: (Result<Unit>) -> Unit
    ) {
        val result = runCatching {
            updateProfile(profile)
        }

        onResult(result)
    }

    /**
     * Creates a new campsite and registers it in the repository.
     * @param campsite The [Campsite] details to register.
     * @return The newly created [Campsite] with its generated ID.
     */
    fun createCampsite(campsite: Campsite): Campsite

    /**
     * Updates an existing campsite's details in the repository.
     * @param campsite The updated [Campsite] details to persist.
     */
    fun updateCampsite(campsite: Campsite) {}

    /**
     * Updates a campsite and reports the result via callback.
     * @param campsite The updated [Campsite] details to persist.
     * @param onResult Receives success or failure when saving finishes.
     */
    fun updateCampsite(
        campsite: Campsite,
        onResult: (Result<Unit>) -> Unit
    ) {
        val result = runCatching {
            updateCampsite(campsite)
        }
        onResult(result)
    }

    /**
     * Uploads a campsite image file/media URI to storage and returns the download URL.
     * @param campsiteId The unique ID of the campsite.
     * @param imageUri The local device Uri of the image file to upload.
     * @param onResult Receives the download URL String on success or Throwable on failure.
     */
    fun uploadCampsiteImage(
        campsiteId: String,
        imageUri: Uri,
        onResult: (Result<String>) -> Unit
    ) {
        onResult(Result.success(imageUri.toString()))
    }

    /**
     * Cancels an active campsite reservation for the current entrant and records a cancellation
     * confirmation notification containing the campsite name, cancelled dates, and confirmation ID.
     *
     * @param reservationId The unique confirmation ID of the reservation to cancel.
     * @param onResult Callback receiving a [CancellationOutcome] on success, or an error if cancellation fails.
     */
    fun cancelReservation(
        reservationId: String,
        onResult: (Result<CancellationOutcome>) -> Unit
    ) {
        onResult(
            Result.failure(
                UnsupportedOperationException("Reservation cancellation is not supported by this repository.")
            )
        )
    }

    /**
     * Cancels an active campsite reservation on behalf of the campsite owner (or authorized admin),
     * freeing its booked dates and notifying the entrant.
     *
     * @param reservationId The unique confirmation ID of the reservation to cancel.
     * @param reason Optional explanation provided by the owner for the cancellation.
     * @param onResult Callback receiving a [CancellationOutcome] on success, or an error if cancellation fails.
     */
    fun cancelReservationAsOwner(
        reservationId: String,
        reason: String = "",
        onResult: (Result<CancellationOutcome>) -> Unit
    ) {
        onResult(
            Result.failure(
                UnsupportedOperationException("Owner reservation cancellation is not supported by this repository.")
            )
        )
    }

    /**
     * Sends an owner-written notification to the entrants on a lottery's waitlist and saves a
     * record of the broadcast. Entrants who opted out of notifications are skipped.
     *
     * @param lotteryId The lottery whose waitlist is notified.
     * @param title The notification title.
     * @param message The notification message.
     * @param onResult Receives the saved [BroadcastNotification], or an error if sending fails.
     */
    fun sendWaitlistNotification(
        lotteryId: String,
        title: String,
        message: String,
        onResult: (Result<BroadcastNotification>) -> Unit
    ) {
        onResult(
            Result.failure(
                UnsupportedOperationException("Waitlist notifications are not supported by this repository.")
            )
        )
    }

    /**
     * Creates a new lottery for one or more campsites.
     * @param lottery The [Lottery] configuration to create.
     * @return The newly created [Lottery].
     */
    fun createLottery(lottery: Lottery): Lottery

    /**
     * Creates a new lottery and reports completion asynchronously when persisted.
     * @param lottery The [Lottery] configuration to create.
     * @param onResult Receives the created [Lottery] or a persistence error.
     */
    fun createLottery(
        lottery: Lottery,
        onResult: (Result<Lottery>) -> Unit
    ) {
        val result = runCatching { createLottery(lottery) }
        onResult(result)
    }

    /**
     * Invites other campsite owners to collaborate on an existing lottery by adding their campsites.
     *
     * @param lotteryId The unique ID of the lottery.
     * @param targetOwnerIds Device IDs of [UserRole.CAMPSITE_OWNER] profiles to invite.
     * @param onResult Callback reporting success or validation/persistence failure.
     */
    fun inviteOwnersToLottery(
        lotteryId: String,
        targetOwnerIds: List<String>,
        onResult: (Result<Unit>) -> Unit
    ) {
        onResult(
            Result.failure(
                UnsupportedOperationException("Co-owner invitations are not supported by this repository.")
            )
        )
    }

    /**
     * Accepts or declines a joint lottery invitation as the current campsite owner.
     *
     * @param lotteryId The unique ID of the lottery.
     * @param accept True to join with [selectedCampsiteIds], false to decline.
     * @param selectedCampsiteIds Campsite IDs owned by the current user to add on acceptance.
     * @param onResult Callback reporting success or validation/persistence failure.
     */
    fun respondToLotteryInvite(
        lotteryId: String,
        accept: Boolean,
        selectedCampsiteIds: List<String> = emptyList(),
        onResult: (Result<Unit>) -> Unit
    ) {
        onResult(
            Result.failure(
                UnsupportedOperationException("Responding to co-owner invitations is not supported by this repository.")
            )
        )
    }

    /**
     * Removes the current co-owner and their campsites from a joint lottery before draw/close.
     *
     * @param lotteryId The unique ID of the joint lottery.
     * @param onResult Callback reporting success or validation/persistence failure.
     */
    fun leaveJointLottery(
        lotteryId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        onResult(
            Result.failure(
                UnsupportedOperationException("Leaving joint lotteries is not supported by this repository.")
            )
        )
    }

    /**
     * Updates an existing lottery configuration in the repository.
     * @param lottery The updated [Lottery] configuration to save.
     */
    fun updateLottery(lottery: Lottery) {}

    /**
     * Updates an existing lottery configuration and reports the result via callback.
     * @param lottery The updated [Lottery] configuration to save.
     * @param onResult Receives success or failure when saving finishes.
     */
    fun updateLottery(
        lottery: Lottery,
        onResult: (Result<Unit>) -> Unit
    ) {
        val result = runCatching {
            updateLottery(lottery)
        }
        onResult(result)
    }
    
    /**
     * Adds an entrant to a lottery's waiting list.
     * @param lotteryId The unique ID of the lottery.
     * @param entrantId The unique ID of the entrant joining the waitlist.
     */
    @Deprecated(
        message = "Use joinWaitingListWithResult instead.",
        replaceWith = ReplaceWith("joinWaitingListWithResult(lotteryId, entrantId) { onResult.onResult(it.exceptionOrNull()?.message) }")
    )
    fun joinWaitingList(lotteryId: String, entrantId: String, onResult: WaitingListErrorCallback = WaitingListErrorCallback { })
    
    /**
     * Removes an entrant from a lottery's waiting list.
     * @param lotteryId The unique ID of the lottery.
     * @param entrantId The unique ID of the entrant leaving the waitlist.
     */
    @Deprecated(
        message = "Use leaveWaitingList with onResult callback instead.",
        replaceWith = ReplaceWith("leaveWaitingList(lotteryId, entrantId) {}")
    )
    fun leaveWaitingList(lotteryId: String, entrantId: String)

    /** Confirms selected camping nights for an invited lottery winner. Null means success. */
    fun confirmBooking(
        campsiteId: String,
        lotteryId: String,
        checkInMillis: Long,
        checkOutMillis: Long,
        agreedToRules: Boolean = true,
        onResult: (String?) -> Unit
    ) {
        onResult("Booking is not supported by this repository.")
    }

    /**
     * Removes consumed lottery win notifications for an entrant once they confirm a booking.
     *
     * @param campsiteId The unique identifier of the booked campsite.
     * @param lotteryId The unique identifier of the lottery whose invitation was accepted.
     * @param entrantId The device ID of the entrant who confirmed the reservation.
     */
    fun clearWinningNotifications(campsiteId: String, lotteryId: String, entrantId: String) {}

    /**
     * Removes already-seen informational (non-pending-invitation) notifications for an entrant
     * once they have viewed the Notifications screen and navigated away.
     *
     * @param entrantId The device ID of the entrant whose viewed notifications should be cleared.
     */
    fun clearViewedInformationalNotifications(entrantId: String) {}

    /**
     * Joins after checking the current lottery and reports completion (US 01.02.01).
     * Bridges the existing string-error callback; Firestore overrides it atomically.
     *
     * @param lotteryId The lottery to join.
     * @param entrantId The existing entrant device ID.
     * @param onResult Receives success or the reason entry failed.
     */
    @Suppress("DEPRECATION")
    fun joinWaitingListWithResult(
        lotteryId: String,
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val lottery = lotteries.value.find { it.id == lotteryId }
        val error = WaitingListRules.joinError(lottery, entrantId)

        if (error != null) {
            onResult(Result.failure(WaitingListException(error)))
            return
        }

        joinWaitingList(lotteryId, entrantId) { message ->
            onResult(
                if (message == null) {
                    Result.success(Unit)
                } else {
                    Result.failure(WaitingListException(message))
                }
            )
        }
    }

    /**
     * Leaves the waiting list and reports completion (US 01.02.02).
     * Synchronous repositories use this default; asynchronous repositories override it.
     *
     * @param lotteryId The lottery to leave.
     * @param entrantId The existing entrant device ID.
     * @param onResult Receives success after removal completes, or a failure.
     */
    @Suppress("DEPRECATION")
    fun leaveWaitingList(
        lotteryId: String,
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val result = runCatching {
            val lottery = lotteries.value.find { it.id == lotteryId }

            WaitingListRules.leaveError(lottery, entrantId)?.let {
                throw WaitingListException(it)
            }

            leaveWaitingList(lotteryId, entrantId)
        }

        onResult(result)
    }
    
    /**
     * Triggers the winner draw process for a specific lottery.
     * @param lotteryId The unique ID of the lottery to draw winners for.
     */
    fun drawLotteryWinners(lotteryId: String)

    /**
     * Resolves the effective registration deadline in epoch milliseconds.
     * Falls back to the end of [Lottery.registrationEnd] (UTC) if [Lottery.registrationEndMillis] is null.
     */
    fun Lottery.effectiveRegistrationEndMillis(): Long? {
        registrationEndMillis?.let { return it }
        if (registrationEnd.isBlank()) return null
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val parsed = runCatching { formatter.parse(registrationEnd.trim()) }.getOrNull() ?: return null
        return parsed.time + 86_399_999L
    }

    /**
     * Automatically triggers winner drawing for all lotteries whose registration
     * deadline has passed and winners have not been drawn yet.
     */
    fun triggerExpiredLotteryDraws() {
        val now = System.currentTimeMillis()
        lotteries.value.filter { lottery ->
            val endMillis = lottery.effectiveRegistrationEndMillis()
            endMillis != null && endMillis <= now && !lottery.isDrawn
        }.forEach { lottery ->
            drawLotteryWinners(lottery.id)
        }
    }

    /**
     * Redraws or picks backup winners for a specific lottery.
     * @param lotteryId The unique ID of the lottery.
     */
    fun redrawLottery(lotteryId: String)

    /** Administrative audit log recording campsite deletion events (US 03.01.01). */
    val adminCampsiteDeletionLogs: StateFlow<List<AdminCampsiteDeletionLog>>
        get() = MutableStateFlow(emptyList())

    /**
     * Inspects active reservations, open-window lotteries, unfulfilled waitlists, media, and QR codes
     * linked to a campsite before an admin confirms removal (US 03.01.01).
     *
     * @param campsiteId The unique ID of the campsite being evaluated for deletion.
     * @return A [CampsiteRemovalDependencies] snapshot detailing all impacted records.
     */
    fun getCampsiteRemovalDependencies(campsiteId: String): CampsiteRemovalDependencies {
        val site = campsites.value.find { it.id == campsiteId }

        // Identify currently active reservations that would be disrupted by deletion
        val activeReservations = reservations.value
            .filter { it.campsiteId == campsiteId && it.status == ReservationStatus.ACTIVE }
            .map { it.id }

        // Identify all lotteries referencing this campsite and separate out open registration windows
        val linkedLotteries = lotteries.value.filter { campsiteId in it.campsiteIds }
        val openLotteries = linkedLotteries
            .filter { WaitingListRules.entryError(it) == null }
            .map { it.id }

        // Count unfulfilled waitlist entries across undrawn or active lotteries
        val unfulfilledWaitlistCount = linkedLotteries
            .filter { !it.isDrawn || it.waitingListEntrantIds.isNotEmpty() }
            .sumOf { it.waitingListEntrantIds.size }

        return CampsiteRemovalDependencies(
            activeReservationIds = activeReservations,
            openLotteryIds = openLotteries,
            affectedLotteryIds = linkedLotteries.map { it.id },
            totalWaitlistedEntrants = unfulfilledWaitlistCount,
            hasMediaAsset = !site?.imageUrl.isNullOrBlank(),
            hasQrCode = !site?.qrCodePayload.isNullOrBlank()
        )
    }
    /**
     * Deletes a campsite from the platform. Requires Admin privileges.
     * Kept for backward compatibility with existing callers and test fakes.
     *
     * @param campsiteId The unique ID of the campsite to remove.
     */
    fun removeCampsiteAsAdmin(campsiteId: String)

    /**
     * Removes a campsite as an administrator with full dependency safety checks, cleanup,
     * and audit logging (US 03.01.01).
     *
     * @param campsiteId The unique ID of the campsite to remove.
     * @param forceOverride Must be true to cancel active reservations or close open-window lotteries.
     * @param onResult Callback reporting success or a descriptive failure reason to the UI.
     */
    fun removeCampsiteAsAdmin(
        campsiteId: String,
        forceOverride: Boolean = false,
        onResult: (Result<Unit>) -> Unit
    ) {
        val result = runCatching {
            val profile = currentProfile.value
            require(profile.isAdmin && profile.role == UserRole.ADMIN) {
                "Access Denied: Verified administrator privileges are required."
            }
            val deps = getCampsiteRemovalDependencies(campsiteId)
            if (deps.requiresOverrideWarning && !forceOverride) {
                throw IllegalStateException(
                    "Campsite has active reservations or open lotteries. Explicit override required."
                )
            }
            removeCampsiteAsAdmin(campsiteId)
        }
        onResult(result)
    }

    /**
     * Declines a lottery invitation for an entrant and updates notification state.
     */
    suspend fun declineLotteryInvitation(notificationId: String, campsiteId: String)

    @Deprecated(
        message = "Use confirmBooking instead.",
        replaceWith = ReplaceWith("confirmBooking(campsiteId, lotteryId, checkInMillis, checkOutMillis, agreedToRules, onResult)")
    )
    suspend fun createReservation(
        campsiteId: String,
        notificationId: String,
        startDate: String,
        endDate: String
    ): Boolean

    @Deprecated(
        message = "Use confirmBooking instead.",
        replaceWith = ReplaceWith("confirmBooking(campsiteId, lotteryId, checkInMillis, checkOutMillis, agreedToRules, onResult)")
    )
    @Suppress("DEPRECATION")
    suspend fun createReservation(
        campsiteId: String,
        notificationId: String,
        startDate: String,
        endDate: String,
        agreedToRules: Boolean = true
    ): Boolean = if (!agreedToRules) {
        false
    } else {
        createReservation(campsiteId, notificationId, startDate, endDate)
    }

    /**
     * Marks notifications as seen by the current entrant.
     *
     * @param notificationIds List of notification IDs to update to seen status.
     */
    fun markNotificationsAsSeen(notificationIds: List<String>) {}
}

/**
 * A mock implementation of [AppRepository] used for testing and UI previews.
 * Holds in-memory state and dummy data.
 */
object MockAppRepository : AppRepository {
    private val entrantScores = mutableMapOf<Pair<String, String>, Int>()

    override fun readMyRating(campsiteId: String, done: (Result<Int?>) -> Unit) {
        done(Result.success(entrantScores[campsiteId to currentProfile.value.deviceId]))
    }

    override fun submitMyRating(campsiteId: String, score: Int, done: (Result<Unit>) -> Unit) {
        done(runCatching {
            val profile = currentProfile.value
            requireNotNull(ratingVisit(profile, campsiteId, reservations.value)) { "A past stay is required." }
            val site = campsites.value.first { it.id == campsiteId }
            val key = campsiteId to profile.deviceId
            val totals = RatingTotals(site.rating, site.ratingCount.toLong(), entrantScores[key]?.toLong(), score)
            entrantScores[key] = score
            _campsites.update { sites ->
                sites.map { if (it.id == campsiteId) it.copy(rating = totals.average, ratingCount = totals.count.toInt()) else it }
            }
        })
    }

    
    /** Internal state flow holding the mock profile. */
    private val _currentProfile = MutableStateFlow(
        Profile(
            deviceId = "8F92-A104",
            name = "Alex Morgan",
            email = "alex.morgan@ualberta.ca",
            phone = "(780) 555-0142",
            role = UserRole.ENTRANT,
            isAdmin = true
        )
    )
    
    /** Exposes the mock current profile state. */
    override val currentProfile: StateFlow<Profile> = _currentProfile.asStateFlow()

    /** Internal state flow holding the mock list of all profiles. */
    private val _profiles = MutableStateFlow(listOf(_currentProfile.value))

    /** Exposes the mock list of profiles. */
    override val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    /** Internal state flow holding mock campsite deletion audit records (US 03.01.01). */
    private val _adminCampsiteDeletionLogs = MutableStateFlow<List<AdminCampsiteDeletionLog>>(emptyList())

    /** Exposes the mock campsite deletion audit logs. */
    override val adminCampsiteDeletionLogs: StateFlow<List<AdminCampsiteDeletionLog>> =
        _adminCampsiteDeletionLogs.asStateFlow()

    /** Internal state flow holding the mock campsites list. */
    private val _campsites = MutableStateFlow(
        listOf(
            Campsite(
                id = "camp-banff-01",
                ownerId = "8F92-A104",
                name = "Tunnel Mountain Village I",
                description = "Prime rock climbing access near Banff townsite with mountain views.",
                location = Geolocation(51.1862, -115.5398, "Banff National Park, AB"),
                maxOccupancy = 6,
                pricePerNight = 55.0,
                rating = 4.9,
                amenities = listOf("Fire pit", "Picnic table", "Potable water", "Flush toilets"),
                tags = listOf("Mountain View", "Rock Climbing", "Pet Friendly"),
                qrCodePayload = "solace://campsite/camp-banff-01",
                availableDates = listOf("2027-05-07", "2027-05-08", "2027-05-14", "2027-05-15")
            ),
            Campsite(
                id = "camp-hinton-02",
                ownerId = "8F92-A104",
                name = "Hinton-Grande Cache Pines",
                description = "Includes an outdoor cookhouse and an on-site tennis court.",
                location = Geolocation(53.4004, -117.5684, "Hinton-Grande Cache, AB"),
                maxOccupancy = 8,
                pricePerNight = 65.0,
                rating = 4.7,
                amenities = listOf("Outdoor cookhouse", "Tennis court", "Showers", "Power hookups"),
                tags = listOf("Family Friendly", "RV Accessible"),
                qrCodePayload = "solace://campsite/camp-hinton-02",
                availableDates = listOf("2027-05-21", "2027-05-22", "2027-05-28", "2027-05-29")
            )
        )
    )
    
    /** Exposes the mock list of campsites. */
    override val campsites: StateFlow<List<Campsite>> = _campsites.asStateFlow()

    /** Internal state flow holding the mock lotteries list. */
    private val _lotteries = MutableStateFlow(
        listOf(
            Lottery(
                id = "lot-01",
                campsiteIds = listOf("camp-banff-01"),
                ownerId = "8F92-A104",
                maxWinners = 5,
                waitlistCapacity = 100,
                waitingListEntrantIds = listOf("user-2", "user-3")
            )
        )
    )
    
    /** Exposes the mock lotteries state. */
    override val lotteries: StateFlow<List<Lottery>> = _lotteries.asStateFlow()

    override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)

    /** Internal state flow holding the mock reservations list. */
    private val _reservations = MutableStateFlow<List<Reservation>>(emptyList())
    
    /** Exposes the mock reservations state. */
    override val reservations: StateFlow<List<Reservation>> = _reservations.asStateFlow()

    /** Internal state flow holding the mock notifications list. */
    private val _notifications = MutableStateFlow(
        listOf(
            AppNotification(
                id = "notif-1",
                recipientId = "8F92-A104",
                senderId = "8F92-A104",
                campsiteId = "camp-banff-01",
                title = "You won the lottery!",
                message = "Tunnel Mountain Village I · A spot is yours! Accept your invitation to confirm your campsite dates.",
                isLotteryWin = true
            )
        )
    )
    
    /** Exposes the mock notifications state. */
    override val notifications: StateFlow<List<AppNotification>> = _notifications.asStateFlow()

    private val _ownerEntrantMessages = MutableStateFlow(
        listOf(
            OwnerEntrantMessage(
                id = "msg-101",
                ownerId = "owner-8F92",
                ownerName = "John Campground Owner",
                entrantId = "entrant-123",
                entrantName = "Alex Morgan",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                reservationId = "res-banff-1001",
                reservationStatus = ReservationStatus.ACTIVE,
                messageText = "Hi Alex, your campsite booking for Tunnel Mountain is confirmed. Please let us know if you need bear locker instructions.",
                timestampMillis = System.currentTimeMillis() - 86400000L * 2,
                status = MessageDeliveryStatus.READ
            ),
            OwnerEntrantMessage(
                id = "msg-102",
                ownerId = "owner-8F92",
                ownerName = "John Campground Owner",
                entrantId = "entrant-123",
                entrantName = "Alex Morgan",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                reservationId = "res-banff-1001",
                reservationStatus = ReservationStatus.ACTIVE,
                messageText = "Thanks John! What time is check-in on the first day?",
                timestampMillis = System.currentTimeMillis() - 86400000L * 2 + 3600000L,
                status = MessageDeliveryStatus.READ
            ),
            OwnerEntrantMessage(
                id = "msg-103",
                ownerId = "owner-8F92",
                ownerName = "John Campground Owner",
                entrantId = "entrant-123",
                entrantName = "Alex Morgan",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                reservationId = "res-banff-1001",
                reservationStatus = ReservationStatus.ACTIVE,
                messageText = "Check-in starts at 2:00 PM. Gate code is 4821.",
                timestampMillis = System.currentTimeMillis() - 86400000L * 2 + 7200000L,
                status = MessageDeliveryStatus.READ
            ),
            OwnerEntrantMessage(
                id = "msg-201",
                ownerId = "owner-9999",
                ownerName = "Sarah Connor",
                entrantId = "entrant-456",
                entrantName = "David Miller",
                campsiteId = "camp-hinton-02",
                campsiteName = "Hinton-Grande Cache Pines",
                reservationId = "res-hinton-2002",
                reservationStatus = ReservationStatus.CANCELLED,
                messageText = "Notice: Your reservation #res-hinton-2002 was cancelled per your request.",
                timestampMillis = System.currentTimeMillis() - 86400000L * 5,
                status = MessageDeliveryStatus.DELIVERED
            ),
            OwnerEntrantMessage(
                id = "msg-301",
                ownerId = "owner-8F92",
                ownerName = "John Campground Owner",
                entrantId = "entrant-789",
                entrantName = "Emily Watson",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                reservationId = "res-banff-3003",
                reservationStatus = ReservationStatus.INVITED,
                messageText = "Invitation details for your upcoming stay at Tunnel Mountain Village.",
                timestampMillis = System.currentTimeMillis() - 86400000L * 10,
                status = MessageDeliveryStatus.SENT
            )
        )
    )

    override val ownerEntrantMessages: StateFlow<List<OwnerEntrantMessage>> = _ownerEntrantMessages.asStateFlow()

    private val _systemNotificationLogs = MutableStateFlow(
        listOf(
            SystemNotificationLog(
                id = "notif-log-101",
                senderId = "owner-8F92",
                senderName = "John Campground Owner",
                senderRole = UserRole.CAMPSITE_OWNER,
                recipientIds = listOf("user-101", "user-102", "user-103", "user-104"),
                targetAudienceGroup = "Waitlist Entrants",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                title = "Tunnel Mountain Draw Results Released",
                messageBody = "Congratulations to all selected winners! Please check your invitation to confirm booking before the 48-hour deadline.",
                type = NotificationType.LOTTERY_DRAW,
                deliveryStatus = NotificationDeliveryStatus.SENT,
                channel = NotificationChannel.BOTH,
                timestampMillis = System.currentTimeMillis() - 3600000L * 3
            ),
            SystemNotificationLog(
                id = "notif-log-102",
                senderId = "owner-9999",
                senderName = "Sarah Connor",
                senderRole = UserRole.CAMPSITE_OWNER,
                recipientIds = listOf("user-201", "user-202"),
                targetAudienceGroup = "Registered Entrants",
                campsiteId = "camp-hinton-02",
                campsiteName = "Hinton-Grande Cache Pines",
                title = "Weather Advisory & Cookhouse Maintenance",
                messageBody = "Important update: The outdoor cookhouse will be under maintenance this Friday morning.",
                type = NotificationType.OWNER_BROADCAST,
                deliveryStatus = NotificationDeliveryStatus.SENT,
                channel = NotificationChannel.IN_APP,
                timestampMillis = System.currentTimeMillis() - 86400000L * 2
            ),
            SystemNotificationLog(
                id = "notif-log-103",
                senderId = "admin-sys-01",
                senderName = "Solace Platform Admin",
                senderRole = UserRole.ADMIN,
                recipientIds = listOf("ALL_USERS"),
                targetAudienceGroup = "All Platform Users",
                campsiteId = "",
                campsiteName = "",
                title = "System Maintenance & Terms Update",
                messageBody = "Solace platform scheduled maintenance will occur on Sunday between 2:00 AM and 4:00 AM MST.",
                type = NotificationType.SYSTEM_UPDATE,
                deliveryStatus = NotificationDeliveryStatus.SENT,
                channel = NotificationChannel.PUSH_NOTIFICATION,
                timestampMillis = System.currentTimeMillis() - 86400000L * 4
            ),
            SystemNotificationLog(
                id = "notif-log-104",
                senderId = "owner-8F92",
                senderName = "John Campground Owner",
                senderRole = UserRole.CAMPSITE_OWNER,
                recipientIds = listOf("user-305"),
                targetAudienceGroup = "Individual User",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                title = "Reservation Cancellation Notice",
                messageBody = "Your reservation #res-banff-1001 status changed to CANCELLED.",
                type = NotificationType.RESERVATION_ALERT,
                deliveryStatus = NotificationDeliveryStatus.FAILED,
                channel = NotificationChannel.PUSH_NOTIFICATION,
                timestampMillis = System.currentTimeMillis() - 86400000L * 6
            )
        )
    )

    override val systemNotificationLogs: StateFlow<List<SystemNotificationLog>> = _systemNotificationLogs.asStateFlow()

    private val _notificationLogsError = MutableStateFlow<String?>(null)
    override val notificationLogsError: StateFlow<String?> = _notificationLogsError.asStateFlow()

    /** Waitlist notifications sent from this mock profile. */
    private val _sentBroadcasts = MutableStateFlow<List<BroadcastNotification>>(emptyList())
    override val sentBroadcasts: StateFlow<List<BroadcastNotification>> = _sentBroadcasts.asStateFlow()

    private val _adminAuditLogs = MutableStateFlow<List<AdminAuditAccessLog>>(emptyList())
    override val adminAuditLogs: StateFlow<List<AdminAuditAccessLog>> = _adminAuditLogs.asStateFlow()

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

            // Unlink campsite image URL (reverting to placeholder)
            _campsites.update { list ->
                list.map {
                    if (it.id == entityId) it.copy(imageUrl = null) else it
                }
            }
        } else if (entityType == MediaEntityType.PROFILE_AVATAR) {
            val profile = _profiles.value.find { it.deviceId == entityId }
            entityName = profile?.name ?: entityId
            targetImageUrl = profile?.profileImageUrl ?: ""

            // Unlink profile avatar URL (reverting to default graphic)
            _profiles.update { list ->
                list.map {
                    if (it.deviceId == entityId) it.copy(profileImageUrl = null) else it
                }
            }
        }

        // Record audit trail entry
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

    private val _campsiteReviews = MutableStateFlow(
        listOf(
            CampsiteReview(
                id = "review-101",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                authorId = "user-2",
                authorName = "Jordan Reed",
                rating = 5.0,
                reviewText = "Incredible mountain views and very clean bear lockers. Loved our stay!",
                timestampMillis = System.currentTimeMillis() - 86400000L * 3
            ),
            CampsiteReview(
                id = "review-102",
                campsiteId = "camp-banff-01",
                campsiteName = "Tunnel Mountain Village I",
                authorId = "user-3",
                authorName = "Chris Taylor",
                rating = 1.0,
                reviewText = "Fake spam rating: terrible site don't go here!!!",
                timestampMillis = System.currentTimeMillis() - 86400000L * 1
            ),
            CampsiteReview(
                id = "review-201",
                campsiteId = "camp-hinton-02",
                campsiteName = "Hinton-Grande Cache Pines",
                authorId = "user-4",
                authorName = "Morgan Lee",
                rating = 4.5,
                reviewText = "Great RV accessibility and warm showers. Tennis court was a nice bonus.",
                timestampMillis = System.currentTimeMillis() - 86400000L * 5
            )
        )
    )

    override val campsiteReviews: StateFlow<List<CampsiteReview>> = _campsiteReviews.asStateFlow()

    private val _adminRatingRemovalLogs = MutableStateFlow<List<AdminRatingRemovalLog>>(emptyList())
    override val adminRatingRemovalLogs: StateFlow<List<AdminRatingRemovalLog>> = _adminRatingRemovalLogs.asStateFlow()

    override fun removeCampsiteRatingReviewAsAdmin(
        adminId: String,
        adminName: String,
        reviewId: String,
        reason: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val targetReview = _campsiteReviews.value.find { it.id == reviewId }
        if (targetReview == null) {
            onResult(Result.failure(IllegalArgumentException("Rating/review not found.")))
            return
        }

        // 1. Soft-delete / archive grouped rating & review for audit tracking
        _campsiteReviews.update { list ->
            list.map {
                if (it.id == reviewId) {
                    it.copy(isRemoved = true, removalReason = reason)
                } else it
            }
        }

        // 2. Automatically recalculate campsite's average rating and total rating count
        val campsiteId = targetReview.campsiteId
        val activeReviews = _campsiteReviews.value.filter { it.campsiteId == campsiteId && !it.isRemoved }

        val newCount = activeReviews.size
        val newAverage = if (newCount > 0) {
            (activeReviews.sumOf { it.rating } / newCount * 10.0).let { Math.round(it) / 10.0 }
        } else {
            4.8 // Default fallback rating if no active reviews remain
        }

        _campsites.update { list ->
            list.map { site ->
                if (site.id == campsiteId) {
                    site.copy(rating = newAverage, ratingCount = newCount)
                } else site
            }
        }

        // 3. Log administrative audit action
        val audit = AdminRatingRemovalLog(
            id = "rate-rem-${UUID.randomUUID().toString().take(8)}",
            adminId = adminId,
            adminName = adminName.ifBlank { "Admin" },
            campsiteId = targetReview.campsiteId,
            campsiteName = targetReview.campsiteName,
            reviewId = targetReview.id,
            authorId = targetReview.authorId,
            authorName = targetReview.authorName,
            rating = targetReview.rating,
            reviewText = targetReview.reviewText,
            reason = reason.ifBlank { "Policy violation" },
            timestampMillis = System.currentTimeMillis()
        )
        _adminRatingRemovalLogs.update { it + audit }

        onResult(Result.success(Unit))
    }

    override fun deleteEntrantProfile(
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val targetId = entrantId.ifBlank { _currentProfile.value.deviceId }
        _profiles.update { list -> list.filterNot { it.deviceId == targetId } }
        _lotteries.update { list ->
            list.map { lot ->
                lot.copy(
                    waitingListEntrantIds = lot.waitingListEntrantIds.filterNot { it == targetId },
                    waitlistJoinedAtMillis = lot.waitlistJoinedAtMillis - targetId
                )
            }
        }
        if (_currentProfile.value.deviceId == targetId) {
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
        _adminAuditLogs.update { it + entry }
    }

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

        val message = OwnerEntrantMessage(
            id = "msg-${UUID.randomUUID().toString().take(12)}",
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
            if (list.none { it.id == message.id }) list + message else list
        }
        onResult(Result.success(message))
    }

    override fun uploadChatImage(
        context: Context,
        imageUri: Uri,
        onResult: (Result<String>) -> Unit
    ) {
        onResult(Result.success(imageUri.toString()))
    }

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
    }

    override fun markConversationRead(
        conversationId: String,
        readerId: String
    ) {
        if (conversationId.isBlank() || readerId.isBlank()) return
        _ownerEntrantMessages.update { list ->
            list.map { msg ->
                if (msg.effectiveConversationId() == conversationId &&
                    msg.effectiveSenderId() != readerId &&
                    msg.status != MessageDeliveryStatus.READ
                ) {
                    msg.copy(status = MessageDeliveryStatus.READ)
                } else msg
            }
        }
    }


    /** Switches the user's role in the mock profile state. */
    override fun switchRole(newRole: UserRole) {
        if (newRole == UserRole.ADMIN && !_currentProfile.value.isAdmin) {
            return
        }
        _currentProfile.update { it.copy(role = newRole) }
    }

    /** Updates the mock user profile. */
    override fun setProfilePhoto(image: Uri?, onResult: (Result<Unit>) -> Unit) {
        val url = image?.toString()
        _currentProfile.update { it.copy(profileImageUrl = url) }
        val current = _currentProfile.value
        if (current.deviceId.isNotBlank()) {
            _profiles.update { list ->
                if (list.any { it.deviceId == current.deviceId }) {
                    list.map { if (it.deviceId == current.deviceId) it.copy(profileImageUrl = url) else it }
                } else {
                    list + current
                }
            }
        }
        onResult(Result.success(Unit))
    }

    /** Updates the mock user profile and keeps the mock profile directory synchronized. */
    override fun updateProfile(profile: Profile) {
        _currentProfile.value = profile
        if (profile.deviceId.isNotBlank()) {
            _profiles.update { list ->
                if (list.any { it.deviceId == profile.deviceId }) {
                    list.map { if (it.deviceId == profile.deviceId) profile else it }
                } else {
                    list + profile
                }
            }
        }
    }

    /** Creates a new mock campsite and appends it to the mock state list. */
    override fun createCampsite(campsite: Campsite): Campsite {
        val newId = if (campsite.id.isBlank()) "camp-${UUID.randomUUID().toString().take(6)}" else campsite.id
        val newSite = campsite.copy(
            id = newId,
            qrCodePayload = "solace://campsite/$newId"
        )
        _campsites.update { it + newSite }
        return newSite
    }

    /** Updates an existing campsite in the mock state list. */
    override fun updateCampsite(campsite: Campsite) {
        _campsites.update { list ->
            list.map { if (it.id == campsite.id) campsite else it }
        }
    }

    /** Simulates uploading a campsite image in mock mode by returning the URI string. */
    override fun uploadCampsiteImage(
        campsiteId: String,
        imageUri: Uri,
        onResult: (Result<String>) -> Unit
    ) {
        onResult(Result.success(imageUri.toString()))
    }

    /** Creates a new mock lottery and appends it to the mock state list. */
    override fun createLottery(lottery: Lottery): Lottery {
        val newId = if (lottery.id.isBlank()) "lot-${UUID.randomUUID().toString().take(6)}" else lottery.id
        val owner = lottery.ownerId
        val cleanCoOwners = lottery.coOwnerIds.filter { it.isNotBlank() && it != owner }.distinct()
        val cleanInvited = lottery.invitedOwnerIds
            .filter { it.isNotBlank() && it != owner && it !in cleanCoOwners }
            .distinct()
        val newLottery = lottery.copy(
            id = newId,
            campsiteIds = lottery.campsiteIds.filter { it.isNotBlank() }.distinct(),
            coOwnerIds = cleanCoOwners,
            invitedOwnerIds = cleanInvited
        )
        _lotteries.update { it + newLottery }
        return newLottery
    }

    /** Updates an existing mock lottery in the mock state list while preserving co-owner state. */
    override fun updateLottery(lottery: Lottery) {
        _lotteries.update { list ->
            list.map { existing ->
                if (existing.id == lottery.id) {
                    val cleanCoOwners = lottery.coOwnerIds
                        .filter { it.isNotBlank() && it != lottery.ownerId }
                        .distinct()
                    val cleanInvited = lottery.invitedOwnerIds
                        .filter { it.isNotBlank() && it != lottery.ownerId && it !in cleanCoOwners }
                        .distinct()
                    val partnerSiteIds = _campsites.value
                        .filter { it.id in existing.campsiteIds && it.ownerId in cleanCoOwners }
                        .map { it.id }
                    lottery.copy(
                        campsiteIds = (lottery.campsiteIds + partnerSiteIds).filter { it.isNotBlank() }.distinct(),
                        coOwnerIds = cleanCoOwners,
                        invitedOwnerIds = cleanInvited
                    )
                } else {
                    existing
                }
            }
        }
    }

    /** Invites other campsite owners to join an existing mock lottery and notifies them. */
    override fun inviteOwnersToLottery(
        lotteryId: String,
        targetOwnerIds: List<String>,
        onResult: (Result<Unit>) -> Unit
    ) {
        val lottery = _lotteries.value.find { it.id == lotteryId }
        if (lottery == null) {
            onResult(Result.failure(NoSuchElementException("Lottery not found.")))
            return
        }
        val now = System.currentTimeMillis()
        if (lottery.isDrawn || (lottery.registrationEndMillis != null && lottery.registrationEndMillis <= now)) {
            onResult(Result.failure(IllegalStateException("Cannot invite co-owners after registration closes or draw completes.")))
            return
        }
        val cleanTargets = targetOwnerIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanTargets.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("Select at least one campsite owner to invite.")))
            return
        }
        val profilesById = _profiles.value.associateBy { it.deviceId }
        for (targetId in cleanTargets) {
            val targetProfile = profilesById[targetId]
            if (targetProfile == null || targetProfile.role != UserRole.CAMPSITE_OWNER) {
                onResult(Result.failure(IllegalArgumentException("Target owner $targetId does not have an active campsite owner profile.")))
                return
            }
            if (targetId == lottery.ownerId || targetId in lottery.coOwnerIds) {
                onResult(Result.failure(IllegalArgumentException("Owner $targetId is already participating in this lottery.")))
                return
            }
        }

        val newlyInvited = cleanTargets.filter { it !in lottery.invitedOwnerIds }
        _lotteries.update { list ->
            list.map {
                if (it.id == lotteryId) {
                    it.copy(invitedOwnerIds = (it.invitedOwnerIds + cleanTargets).distinct())
                } else {
                    it
                }
            }
        }

        if (newlyInvited.isNotEmpty()) {
            val formattedTime = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault())
                .format(Date(now))
            val primaryCampsiteId = lottery.campsiteIds.firstOrNull().orEmpty()
            val inviteNotifications = newlyInvited.map { targetId ->
                AppNotification(
                    id = "notif-coowner-${lottery.id}-$targetId",
                    recipientId = targetId,
                    senderId = lottery.ownerId,
                    campsiteId = primaryCampsiteId,
                    title = "Joint Lottery Invitation",
                    message = "${lottery.name} · You've been invited to collaborate (${lottery.registrationStart} to ${lottery.registrationEnd}).",
                    timestamp = formattedTime,
                    isLotteryWin = false,
                    isSeen = false
                )
            }
            val newIds = inviteNotifications.map { it.id }.toSet()
            _notifications.update { list -> inviteNotifications + list.filterNot { it.id in newIds } }
        }

        onResult(Result.success(Unit))
    }

    /** Accepts or declines a pending joint lottery invitation for the current mock owner. */
    override fun respondToLotteryInvite(
        lotteryId: String,
        accept: Boolean,
        selectedCampsiteIds: List<String>,
        onResult: (Result<Unit>) -> Unit
    ) {
        val currentUserId = _currentProfile.value.deviceId
        val lottery = _lotteries.value.find { it.id == lotteryId }
        if (currentUserId.isBlank() || lottery == null) {
            onResult(Result.failure(NoSuchElementException("Lottery not found.")))
            return
        }
        if (currentUserId !in lottery.invitedOwnerIds) {
            onResult(Result.failure(IllegalStateException("You do not have a pending invitation for this lottery.")))
            return
        }
        val now = System.currentTimeMillis()
        if (lottery.isDrawn || (lottery.registrationEndMillis != null && lottery.registrationEndMillis <= now)) {
            onResult(Result.failure(IllegalStateException("This lottery is no longer accepting co-owner responses.")))
            return
        }

        val notifId = "notif-coowner-${lottery.id}-$currentUserId"
        if (!accept) {
            _lotteries.update { list ->
                list.map {
                    if (it.id == lotteryId) {
                        it.copy(invitedOwnerIds = it.invitedOwnerIds.filterNot { id -> id == currentUserId })
                    } else {
                        it
                    }
                }
            }
            _notifications.update { list -> list.filterNot { it.id == notifId } }
            onResult(Result.success(Unit))
            return
        }

        val cleanSiteIds = selectedCampsiteIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanSiteIds.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("Select at least one of your available campsites to join.")))
            return
        }

        val campsitesById = _campsites.value.associateBy { it.id }
        val otherLotteries = _lotteries.value.filter { it.id != lotteryId }
        for (siteId in cleanSiteIds) {
            val site = campsitesById[siteId]
            if (site == null) {
                onResult(Result.failure(NoSuchElementException("Selected campsite could not be found.")))
                return
            }
            if (site.ownerId != currentUserId) {
                onResult(Result.failure(SecurityException("You can only add campsites that you own.")))
                return
            }
            if (!isCampsiteAvailableForLottery(site, otherLotteries)) {
                onResult(Result.failure(IllegalStateException("${site.name} is already part of an ongoing lottery.")))
                return
            }
        }

        _lotteries.update { list ->
            list.map {
                if (it.id == lotteryId) {
                    it.copy(
                        invitedOwnerIds = it.invitedOwnerIds.filterNot { id -> id == currentUserId },
                        coOwnerIds = (it.coOwnerIds + currentUserId).distinct(),
                        campsiteIds = (it.campsiteIds + cleanSiteIds).distinct()
                    )
                } else {
                    it
                }
            }
        }
        _notifications.update { list -> list.filterNot { it.id == notifId } }
        onResult(Result.success(Unit))
    }

    /** Removes the current co-owner and their campsites from a mock joint lottery. */
    override fun leaveJointLottery(
        lotteryId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val currentUserId = _currentProfile.value.deviceId
        val lottery = _lotteries.value.find { it.id == lotteryId }
        if (currentUserId.isBlank() || lottery == null) {
            onResult(Result.failure(NoSuchElementException("Lottery not found.")))
            return
        }
        if (currentUserId !in lottery.coOwnerIds) {
            onResult(Result.failure(IllegalStateException("Only participating co-owners can leave a joint lottery.")))
            return
        }
        val now = System.currentTimeMillis()
        if (lottery.isDrawn || (lottery.registrationEndMillis != null && lottery.registrationEndMillis <= now)) {
            onResult(Result.failure(IllegalStateException("Cannot leave a joint lottery after registration closes or draw completes.")))
            return
        }
        val mySiteIds = _campsites.value
            .filter { it.ownerId == currentUserId }
            .map { it.id }
            .toSet()
        val remainingSites = lottery.campsiteIds.filterNot { it in mySiteIds }
        if (remainingSites.isEmpty()) {
            onResult(Result.failure(IllegalStateException("Cannot leave because at least one campsite must remain in the lottery.")))
            return
        }
        _lotteries.update { list ->
            list.map {
                if (it.id == lotteryId) {
                    it.copy(
                        coOwnerIds = it.coOwnerIds.filterNot { id -> id == currentUserId },
                        campsiteIds = remainingSites
                    )
                } else {
                    it
                }
            }
        }
        onResult(Result.success(Unit))
    }

    /** Joins after checking [WaitingListRules] and reports the result. */
    override fun joinWaitingListWithResult(
        lotteryId: String,
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val lottery = _lotteries.value.find { it.id == lotteryId }
        val error = WaitingListRules.joinError(lottery, entrantId)
        if (error != null) {
            onResult(Result.failure(WaitingListException(error)))
            return
        }
        _lotteries.update { list ->
            list.map {
                if (it.id == lotteryId) {
                    it.copy(
                        waitingListEntrantIds = (it.waitingListEntrantIds + entrantId).distinct(),
                        waitlistJoinedAtMillis = it.waitlistJoinedAtMillis +
                            (entrantId to System.currentTimeMillis())
                    )
                } else {
                    it
                }
            }
        }
        onResult(Result.success(Unit))
    }

    /** Simulates a user joining the waiting list for a mock lottery. */
    @Deprecated(
        message = "Use joinWaitingListWithResult instead.",
        replaceWith = ReplaceWith("joinWaitingListWithResult(lotteryId, entrantId) { onResult.onResult(it.exceptionOrNull()?.message) }")
    )
    override fun joinWaitingList(lotteryId: String, entrantId: String, onResult: WaitingListErrorCallback) {
        joinWaitingListWithResult(lotteryId, entrantId) { result ->
            onResult.onResult(result.exceptionOrNull()?.let(WaitingListRules::failureMessage))
        }
    }

    /** Leaves the waiting list after checking [WaitingListRules] and reports the result. */
    override fun leaveWaitingList(
        lotteryId: String,
        entrantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val lottery = _lotteries.value.find { it.id == lotteryId }
        val error = WaitingListRules.leaveError(lottery, entrantId)
        if (error != null) {
            onResult(Result.failure(WaitingListException(error)))
            return
        }
        _lotteries.update { list ->
            list.map {
                if (it.id == lotteryId) {
                    it.copy(
                        waitingListEntrantIds =
                            it.waitingListEntrantIds - entrantId,
                        waitlistJoinedAtMillis =
                            it.waitlistJoinedAtMillis - entrantId
                    )
                } else {
                    it
                }
            }
        }
        onResult(Result.success(Unit))
    }

    /** Simulates a user leaving the waiting list for a mock lottery. */
    @Deprecated(
        message = "Use leaveWaitingList with onResult callback instead.",
        replaceWith = ReplaceWith("leaveWaitingList(lotteryId, entrantId) {}")
    )
    override fun leaveWaitingList(lotteryId: String, entrantId: String) {
        leaveWaitingList(lotteryId, entrantId) {}
    }

    /**
     * Simulates cancelling an active reservation in memory and appending a cancellation
     * confirmation notification to the entrant's in-app notification history.
     */
    override fun cancelReservation(
        reservationId: String,
        onResult: (Result<CancellationOutcome>) -> Unit
    ) {
        val currentUserId = _currentProfile.value.deviceId
        val target = _reservations.value.find { it.id == reservationId }

        // Validate that the reservation exists, belongs to this entrant, and is still active
        when {
            target == null -> {
                onResult(Result.failure(NoSuchElementException("Reservation not found.")))
                return
            }
            target.entrantId != currentUserId -> {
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

        // Update in-memory reservation state to CANCELLED
        _reservations.update { list ->
            list.map { if (it.id == reservationId) cancelledReservation else it }
        }

        // Format dates and timestamp for the in-app cancellation confirmation notification
        val dateSummary = when {
            cancelledReservation.bookedDates.isEmpty() -> "Dates not specified"
            cancelledReservation.bookedDates.size == 1 -> cancelledReservation.bookedDates.first()
            else -> "${cancelledReservation.bookedDates.first()} to ${cancelledReservation.bookedDates.last()}"
        }
        val formattedTime = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault())
            .format(Date(cancelledAt))
        val siteName = cancelledReservation.campsiteName.ifBlank { "Campsite Reservation" }

        // Record the cancellation confirmation in the entrant's notification log
        val confirmationNotification = AppNotification(
            id = "notif-cancel-${cancelledReservation.id}",
            recipientId = currentUserId,
            senderId = cancelledReservation.ownerId.ifBlank { "system" },
            campsiteId = cancelledReservation.campsiteId,
            title = "Reservation Cancelled",
            message = "Your booking at $siteName ($dateSummary) has been cancelled. Confirmation ID: ${cancelledReservation.id}.",
            timestamp = formattedTime,
            isLotteryWin = false,
            isSeen = false
        )
        _notifications.update { list ->
            // Prepend so the newest cancellation confirmation appears at the top of the log
            listOf(confirmationNotification) + list.filterNot { it.id == confirmationNotification.id }
        }

        onResult(
            Result.success(
                CancellationOutcome(
                    cancelledReservation = cancelledReservation,
                    notificationDelivered = true
                )
            )
        )
    }

    /**
     * Simulates an owner (or authorized admin) cancelling an upcoming active reservation,
     * freeing its booked dates and notifying the entrant.
     */
    override fun cancelReservationAsOwner(
        reservationId: String,
        reason: String,
        onResult: (Result<CancellationOutcome>) -> Unit
    ) {
        val currentProfile = _currentProfile.value
        val currentUserId = currentProfile.deviceId
        val target = _reservations.value.find { it.id == reservationId }
        if (target == null) {
            onResult(Result.failure(NoSuchElementException("Reservation not found.")))
            return
        }

        val campsite = _campsites.value.find { it.id == target.campsiteId }
        val isOwner = target.ownerId == currentUserId || (campsite != null && campsite.ownerId == currentUserId)
        val isAuthorizedAdmin = currentProfile.isAdmin && currentProfile.role == UserRole.ADMIN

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

        _reservations.update { list ->
            list.map { if (it.id == reservationId) cancelledReservation else it }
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

        val notificationDelivered = if (cancelledReservation.entrantId.isNotBlank()) {
            val entrantNotification = AppNotification(
                id = "notif-owner-cancel-${cancelledReservation.id}",
                recipientId = cancelledReservation.entrantId,
                senderId = currentUserId,
                campsiteId = cancelledReservation.campsiteId,
                title = "Reservation Cancelled by Owner",
                message = "The campsite owner cancelled your booking at $siteName ($dateSummary). Confirmation ID: ${cancelledReservation.id}.$reasonSuffix",
                timestamp = formattedTime,
                isLotteryWin = false,
                isSeen = false
            )
            _notifications.update { list ->
                listOf(entrantNotification) + list.filterNot { it.id == entrantNotification.id }
            }
            true
        } else {
            false
        }

        onResult(
            Result.success(
                CancellationOutcome(
                    cancelledReservation = cancelledReservation,
                    notificationDelivered = notificationDelivered,
                    notificationError = if (notificationDelivered) null else "Entrant ID missing; notification not sent."
                )
            )
        )
    }

    /** Adds an owner's waitlist notification to the in-memory notification list. */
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
        val senderId = _currentProfile.value.deviceId
        val recipients = WaitlistNotificationRules.recipients(lottery, _profiles.value)
        WaitlistNotificationRules.sendError(lottery, senderId, title, message, recipients)?.let { error ->
            onResult(Result.failure(IllegalArgumentException(error)))
            return
        }

        val sentAt = System.currentTimeMillis()
        val campsiteId = lottery.campsiteIds.firstOrNull().orEmpty()
        val broadcast = BroadcastNotification(
            id = "broadcast-${UUID.randomUUID().toString().take(8)}",
            ownerId = senderId,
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
        val newNotifications = recipients.map { entrantId ->
            AppNotification(
                id = "notif-${broadcast.id}-$entrantId",
                recipientId = entrantId,
                senderId = senderId,
                campsiteId = campsiteId,
                title = broadcast.title,
                message = broadcast.message,
                timestamp = formattedTime,
                broadcastId = broadcast.id
            )
        }
        _notifications.update { list -> newNotifications + list }
        _sentBroadcasts.update { list -> listOf(broadcast) + list }
        onResult(Result.success(broadcast))
    }

    /** Stores a confirmed booking in memory for UI tests and previews. */
    override fun confirmBooking(
        campsiteId: String,
        lotteryId: String,
        checkInMillis: Long,
        checkOutMillis: Long,
        agreedToRules: Boolean,
        onResult: (String?) -> Unit
    ) {
        val site = _campsites.value.find { it.id == campsiteId }
        val lottery = _lotteries.value.find { it.id == lotteryId }
        val entrantId = _currentProfile.value.deviceId
        if (site == null || lottery == null) {
            onResult("Campsite or lottery not found.")
            return
        }
        val dates = bookingNights(checkInMillis, checkOutMillis)
        val error = bookingValidationError(
            site,
            lottery,
            entrantId,
            checkInMillis,
            checkOutMillis,
            _reservations.value,
            agreedToRules = agreedToRules
        )
        if (error != null) {
            onResult(error)
            return
        }
        val booking = Reservation(
            id = "res-${UUID.randomUUID().toString().take(8)}",
            campsiteId = site.id,
            campsiteName = site.name,
            entrantId = entrantId,
            ownerId = site.ownerId,
            bookedDates = dates,
            totalPrice = site.pricePerNight * dates.size,
            status = ReservationStatus.ACTIVE,
            agreedToRules = agreedToRules
        )
        _reservations.update { it + booking }
        _notifications.update { list -> list + booking.confirmationNotification() }
        onResult(null)
    }

    /** Simulates drawing winners for a mock lottery. */
    override fun drawLotteryWinners(lotteryId: String) {
        val targetLottery = _lotteries.value.find { it.id == lotteryId } ?: return
        if (targetLottery.isDrawn && targetLottery.invitedWinnerIds.isNotEmpty()) {
            return
        }
        val count = minOf(targetLottery.waitingListEntrantIds.size, targetLottery.maxWinners)
        val winners = targetLottery.waitingListEntrantIds.shuffled().take(count)

        _lotteries.update { list ->
            list.map {
                if (it.id == lotteryId) {
                    it.copy(invitedWinnerIds = winners, isDrawn = true)
                } else it
            }
        }

        sendWinnerNotifications(targetLottery, winners)
    }

    /** Simulates redrawing winners from backup or remaining waitlist for a mock lottery. */
    override fun redrawLottery(lotteryId: String) {
        val targetLottery = _lotteries.value.find { it.id == lotteryId } ?: return
        val remaining = targetLottery.waitingListEntrantIds.filter { id -> id !in targetLottery.invitedWinnerIds }
        val needed = targetLottery.maxWinners - targetLottery.invitedWinnerIds.size
        if (needed <= 0) return
        val newWinners = remaining.shuffled().take(needed)

        _lotteries.update { list ->
            list.map {
                if (it.id == lotteryId) {
                    it.copy(invitedWinnerIds = it.invitedWinnerIds + newWinners, isDrawn = true)
                } else it
            }
        }

        sendWinnerNotifications(targetLottery, newWinners)
    }

    private fun sendWinnerNotifications(lottery: Lottery, winnerIds: List<String>) {
        if (winnerIds.isEmpty()) return
        val campsiteId = lottery.campsiteIds.firstOrNull().orEmpty()
        val campsiteName = _campsites.value.find { it.id == campsiteId }?.name ?: lottery.name

        val newNotifications = winnerIds.mapNotNull { winnerId ->
            val notifId = "notif-${lottery.id}-$winnerId"
            if (_notifications.value.any { it.id == notifId }) {
                null
            } else {
                AppNotification(
                    id = notifId,
                    recipientId = winnerId,
                    senderId = lottery.ownerId,
                    campsiteId = campsiteId,
                    title = "You won the lottery!",
                    message = "$campsiteName · A spot is yours! Accept your invitation to confirm your campsite dates.",
                    timestamp = "Just now",
                    isLotteryWin = true
                )
            }
        }
        if (newNotifications.isNotEmpty()) {
            _notifications.update { current ->
                val existingIds = current.map { it.id }.toSet()
                current + newNotifications.filter { it.id !in existingIds }
            }
        }
    }

    /** delegates to the full admin removal pipeline. */
    override fun removeCampsiteAsAdmin(campsiteId: String) {
        removeCampsiteAsAdmin(campsiteId, forceOverride = true) {}
    }

    /**
     * Simulates verified admin campsite removal in memory, including dependency checks,
     * waitlist/lottery cleanup, active reservation cancellation, and audit logging (US 03.01.01).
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

        val targetSite = _campsites.value.find { it.id == campsiteId }
        if (targetSite == null) {
            onResult(Result.failure(NoSuchElementException("Campsite not found.")))
            return
        }

        // Guard against deleting a campsite with active reservations or open lotteries without override
        val deps = getCampsiteRemovalDependencies(campsiteId)
        if (deps.requiresOverrideWarning && !forceOverride) {
            onResult(
                Result.failure(
                    IllegalStateException(
                        "Cannot remove campsite while active reservations or open lotteries exist without override."
                    )
                )
            )
            return
        }

        // 1. Cancel any active reservations linked to this campsite when override is confirmed
        if (deps.activeReservationIds.isNotEmpty()) {
            _reservations.update { list ->
                list.map { res ->
                    if (res.id in deps.activeReservationIds) {
                        res.copy(status = ReservationStatus.CANCELLED)
                    } else res
                }
            }
        }

        // 2. Clean up associated lotteries and unfulfilled waitlists
        _lotteries.update { list ->
            list.mapNotNull { lottery ->
                if (campsiteId !in lottery.campsiteIds) {
                    lottery
                } else if (lottery.campsiteIds.size <= 1) {
                    // Single-campsite lottery: remove it completely along with its unfulfilled waitlist
                    null
                } else {
                    // Multi-campsite lottery: detach only the deleted campsite
                    lottery.copy(campsiteIds = lottery.campsiteIds - campsiteId)
                }
            }
        }

        // 3. Remove pending notifications tied to the removed campsite
        _notifications.update { list -> list.filterNot { it.campsiteId == campsiteId } }

        // 4. Delete the campsite record (invalidates QR deep link and removes from all listings)
        _campsites.update { list -> list.filterNot { it.id == campsiteId } }

        // 5. Record the administrative deletion in the audit log
        val auditEntry = AdminCampsiteDeletionLog(
            id = "del-${UUID.randomUUID().toString().take(8)}",
            adminId = admin.deviceId,
            adminName = admin.name.ifBlank { "Admin" },
            campsiteId = targetSite.id,
            campsiteName = targetSite.name,
            ownerId = targetSite.ownerId,
            timestampMillis = System.currentTimeMillis(),
            overrideUsed = deps.requiresOverrideWarning && forceOverride,
            cancelledReservationIds = deps.activeReservationIds,
            cleanedLotteryIds = deps.affectedLotteryIds
        )
        _adminCampsiteDeletionLogs.update { it + auditEntry }

        onResult(Result.success(Unit))
    }

    override suspend fun declineLotteryInvitation(notificationId: String, campsiteId: String) {
        val currentDeviceId = _currentProfile.value.deviceId
        _notifications.update { list -> list.filterNot { it.id == notificationId } }
        _lotteries.update { list ->
            list.map { lot ->
                if (campsiteId in lot.campsiteIds) {
                    lot.copy(
                        invitedWinnerIds = lot.invitedWinnerIds.filterNot { it == currentDeviceId },
                        waitingListEntrantIds = lot.waitingListEntrantIds.filterNot { it == currentDeviceId },
                        waitlistJoinedAtMillis = lot.waitlistJoinedAtMillis - currentDeviceId
                    )
                } else lot
            }
        }
    }
    fun updateNotifications(newList: List<AppNotification>) {
        _notifications.value = newList
    }

    /** Marks specified notifications as seen in the mock state. */
    override fun markNotificationsAsSeen(notificationIds: List<String>) {
        val targetIds = notificationIds.toSet()
        _notifications.update { list ->
            list.map { if (it.id in targetIds) it.copy(isSeen = true) else it }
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
        val checkInMillis = parseUtcIsoDateMillis(startDate) ?: return false
        val checkOutMillis = parseUtcIsoDateMillis(endDate) ?: return false
        val entrantId = _currentProfile.value.deviceId
        val winningLottery = _lotteries.value.firstOrNull {
            campsiteId in it.campsiteIds && entrantId in it.invitedWinnerIds
        } ?: return false

        val error = suspendCancellableCoroutine { cont ->
            confirmBooking(
                campsiteId = campsiteId,
                lotteryId = winningLottery.id,
                checkInMillis = checkInMillis,
                checkOutMillis = checkOutMillis,
                agreedToRules = agreedToRules
            ) { bookingError ->
                if (cont.isActive) cont.resume(bookingError)
            }
        }
        if (error != null) return false

        if (notificationId.isNotBlank()) {
            _notifications.update { list -> list.filterNot { it.id == notificationId } }
        }
        return true
    }
}