package com.example.solace_temp

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.WaitingListErrorCallback
import com.example.solace_temp.models.AppNotification
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Geolocation
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.MessageDeliveryStatus
import com.example.solace_temp.models.MessageType
import com.example.solace_temp.models.OwnerEntrantMessage
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.models.buildConversationId
import com.example.solace_temp.ui.screens.CampsiteDetailsScreen
import com.example.solace_temp.ui.screens.ChatScreen
import com.example.solace_temp.ui.screens.MessagesListScreen
import com.example.solace_temp.ui.screens.OwnerReservationsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MessagingFeatureTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private class MessagingFakeRepository(
        initialProfile: Profile,
        initialProfiles: List<Profile> = emptyList(),
        initialCampsites: List<Campsite> = emptyList(),
        initialReservations: List<Reservation> = emptyList(),
        initialMessages: List<OwnerEntrantMessage> = emptyList(),
        private val sendMessageFailure: Throwable? = null
    ) : AppRepository {
        val _currentProfile = MutableStateFlow(initialProfile)
        override val currentProfile: StateFlow<Profile> = _currentProfile

        val _profiles = MutableStateFlow(initialProfiles)
        override val profiles: StateFlow<List<Profile>> = _profiles

        val _campsites = MutableStateFlow(initialCampsites)
        override val campsites: StateFlow<List<Campsite>> = _campsites

        override val lotteries: StateFlow<List<Lottery>> = MutableStateFlow(emptyList())
        override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)

        val _reservations = MutableStateFlow(initialReservations)
        override val reservations: StateFlow<List<Reservation>> = _reservations

        override val notifications: StateFlow<List<AppNotification>> = MutableStateFlow(emptyList())

        val _ownerEntrantMessages = MutableStateFlow(initialMessages)
        override val ownerEntrantMessages: StateFlow<List<OwnerEntrantMessage>> = _ownerEntrantMessages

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
            sendMessageFailure?.let { failure ->
                onResult(Result.failure(failure))
                return
            }
            val trimmedText = messageText.trim()
            if (messageType == MessageType.TEXT && trimmedText.isEmpty()) {
                onResult(Result.failure(IllegalArgumentException("Message text cannot be empty.")))
                return
            }
            val msg = OwnerEntrantMessage(
                id = "msg-${UUID.randomUUID().toString().take(8)}",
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
                hasReservationContext = reservationId.isNotBlank()
            )
            _ownerEntrantMessages.update { it + msg }
            onResult(Result.success(msg))
        }

        override fun toggleMessageReaction(messageId: String, emoji: String, userId: String) {
            _ownerEntrantMessages.update { list ->
                list.map { msg ->
                    if (msg.id == messageId) {
                        val updated = msg.reactions.mapValues { it.value.toMutableList() }.toMutableMap()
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
                        msg.copy(reactions = updated.mapValues { it.value.toList() })
                    } else {
                        msg
                    }
                }
            }
        }

        override fun markConversationRead(conversationId: String, readerId: String) {
            _ownerEntrantMessages.update { list ->
                list.map { msg ->
                    if (msg.effectiveConversationId() == conversationId &&
                        msg.effectiveSenderId() != readerId &&
                        msg.status != MessageDeliveryStatus.READ
                    ) {
                        msg.copy(status = MessageDeliveryStatus.READ)
                    } else {
                        msg
                    }
                }
            }
        }

        override fun uploadChatImage(context: Context, imageUri: Uri, onResult: (Result<String>) -> Unit) {
            onResult(Result.success(imageUri.toString()))
        }

        override fun switchRole(newRole: UserRole) {}
        override fun updateProfile(profile: Profile) {}
        override fun createCampsite(campsite: Campsite): Campsite = campsite
        override fun createLottery(lottery: Lottery): Lottery = lottery
        @Suppress("OVERRIDE_DEPRECATION")
        override fun joinWaitingList(lotteryId: String, entrantId: String, onResult: WaitingListErrorCallback) {
            onResult.onResult(null)
        }
        override fun leaveWaitingList(lotteryId: String, entrantId: String) {}
        override fun drawLotteryWinners(lotteryId: String) {}
        override fun redrawLottery(lotteryId: String) {}
        override suspend fun createReservation(
            campsiteId: String,
            notificationId: String,
            startDate: String,
            endDate: String
        ): Boolean = false
        override fun removeCampsiteAsAdmin(campsiteId: String) {}
        override suspend fun declineLotteryInvitation(notificationId: String, campsiteId: String) {}
    }

    @Test
    fun campsiteDetails_showsMessageButtonForEntrantAndInvokesCallback() {
        val owner = Profile(deviceId = "owner-1", name = "John Owner", role = UserRole.CAMPSITE_OWNER)
        val entrant = Profile(deviceId = "entrant-1", name = "Alex Entrant", role = UserRole.ENTRANT)
        val campsite = Campsite(
            id = "camp-1",
            ownerId = "owner-1",
            name = "Banff Alpine Sanctuary",
            location = Geolocation(51.1784, -115.5708, "Banff National Park")
        )
        val repo = MessagingFakeRepository(
            initialProfile = entrant,
            initialProfiles = listOf(owner, entrant),
            initialCampsites = listOf(campsite)
        )

        var clickedParams: Triple<String, String, String>? = null

        composeTestRule.setContent {
            MaterialTheme {
                CampsiteDetailsScreen(
                    campsiteId = "camp-1",
                    repository = repo,
                    onBack = {},
                    onMessageOwner = { ownerId, entrantId, campsiteId ->
                        clickedParams = Triple(ownerId, entrantId, campsiteId)
                    }
                )
            }
        }

        composeTestRule.onNodeWithText("Owner Details")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("campsite_details_message_owner_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(Triple("owner-1", "entrant-1", "camp-1"), clickedParams)
    }

    @Test
    fun campsiteDetails_hidesMessageButtonForOwner() {
        val owner = Profile(deviceId = "owner-1", name = "John Owner", role = UserRole.CAMPSITE_OWNER)
        val campsite = Campsite(
            id = "camp-1",
            ownerId = "owner-1",
            name = "Banff Alpine Sanctuary",
            location = Geolocation(51.1784, -115.5708, "Banff National Park")
        )
        val repo = MessagingFakeRepository(
            initialProfile = owner,
            initialProfiles = listOf(owner),
            initialCampsites = listOf(campsite)
        )

        composeTestRule.setContent {
            MaterialTheme {
                CampsiteDetailsScreen(
                    campsiteId = "camp-1",
                    repository = repo,
                    onBack = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Owner Details")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("campsite_details_message_owner_btn")
            .assertDoesNotExist()
    }

    @Test
    fun ownerReservations_showsClickableMessageButtonForCurrentPastAndCancelled() {
        val owner = Profile(deviceId = "owner-1", name = "John Owner", role = UserRole.CAMPSITE_OWNER)
        val entrantCur = Profile(deviceId = "e-cur", name = "Current Guest", email = "cur@example.com")
        val entrantPast = Profile(deviceId = "e-past", name = "Past Guest", email = "past@example.com")
        val entrantCancelled = Profile(deviceId = "e-cancel", name = "Cancelled Guest", email = "cancel@example.com")

        val campsite = Campsite(id = "camp-1", ownerId = "owner-1", name = "Mountain Camp")
        val reservations = listOf(
            Reservation(
                id = "res-cur",
                campsiteId = "camp-1",
                campsiteName = "Mountain Camp",
                entrantId = "e-cur",
                ownerId = "owner-1",
                bookedDates = listOf("2099-07-10", "2099-07-11"),
                status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "res-past",
                campsiteId = "camp-1",
                campsiteName = "Mountain Camp",
                entrantId = "e-past",
                ownerId = "owner-1",
                bookedDates = listOf("2020-01-10", "2020-01-11"),
                status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "res-cancel",
                campsiteId = "camp-1",
                campsiteName = "Mountain Camp",
                entrantId = "e-cancel",
                ownerId = "owner-1",
                bookedDates = listOf("2099-08-01"),
                status = ReservationStatus.CANCELLED,
                cancelledAtMillis = 1_700_000_000_000L
            )
        )

        val repo = MessagingFakeRepository(
            initialProfile = owner,
            initialProfiles = listOf(owner, entrantCur, entrantPast, entrantCancelled),
            initialCampsites = listOf(campsite),
            initialReservations = reservations
        )

        val clickedEvents = mutableListOf<List<String>>()

        composeTestRule.setContent {
            MaterialTheme {
                OwnerReservationsScreen(
                    repository = repo,
                    onMessageEntrant = { oId, eId, cId, rId ->
                        clickedEvents.add(listOf(oId, eId, cId, rId))
                    },
                    onBack = {}
                )
            }
        }

        // CURRENT tab (default)
        composeTestRule.onNodeWithTag("message_entrant_res-cur")
            .assertIsDisplayed()
            .performClick()

        // PAST tab
        composeTestRule.onNodeWithTag("filter_chip_past")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("message_entrant_res-past")
            .assertIsDisplayed()
            .performClick()

        // CANCELLED tab
        composeTestRule.onNodeWithTag("filter_chip_cancelled")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("message_entrant_res-cancel")
            .assertIsDisplayed()
            .performClick()

        assertEquals(
            listOf(
                listOf("owner-1", "e-cur", "camp-1", "res-cur"),
                listOf("owner-1", "e-past", "camp-1", "res-past"),
                listOf("owner-1", "e-cancel", "camp-1", "res-cancel")
            ),
            clickedEvents
        )
    }

    @Test
    fun messagesListScreen_sortsNewestFirstFiltersBySearchAndNavigatesOnClick() {
        val now = System.currentTimeMillis()
        val entrant = Profile(deviceId = "entrant-1", name = "Alex Entrant", role = UserRole.ENTRANT)
        val ownerOld = Profile(deviceId = "owner-old", name = "Alice Pines", role = UserRole.CAMPSITE_OWNER)
        val ownerNew = Profile(deviceId = "owner-new", name = "Bob Ridge", role = UserRole.CAMPSITE_OWNER)

        val campOld = Campsite(id = "camp-old", ownerId = "owner-old", name = "Pine Valley")
        val campNew = Campsite(id = "camp-new", ownerId = "owner-new", name = "Alpine Peak")

        val messages = listOf(
            OwnerEntrantMessage(
                id = "m-old",
                ownerId = "owner-old",
                ownerName = "Alice Pines",
                entrantId = "entrant-1",
                entrantName = "Alex Entrant",
                campsiteId = "camp-old",
                campsiteName = "Pine Valley",
                senderId = "owner-old",
                senderRole = UserRole.CAMPSITE_OWNER,
                messageText = "Older message here",
                timestampMillis = now - 600_000L,
                status = MessageDeliveryStatus.READ
            ),
            OwnerEntrantMessage(
                id = "m-new",
                ownerId = "owner-new",
                ownerName = "Bob Ridge",
                entrantId = "entrant-1",
                entrantName = "Alex Entrant",
                campsiteId = "camp-new",
                campsiteName = "Alpine Peak",
                senderId = "owner-new",
                senderRole = UserRole.CAMPSITE_OWNER,
                messageText = "Newer message here",
                timestampMillis = now - 10_000L,
                status = MessageDeliveryStatus.SENT
            )
        )

        val repo = MessagingFakeRepository(
            initialProfile = entrant,
            initialProfiles = listOf(entrant, ownerOld, ownerNew),
            initialCampsites = listOf(campOld, campNew),
            initialMessages = messages
        )

        var openedChat: Triple<String, String, String>? = null

        composeTestRule.setContent {
            MaterialTheme {
                MessagesListScreen(
                    repository = repo,
                    onOpenChat = { ownerId, entrantId, campsiteId ->
                        openedChat = Triple(ownerId, entrantId, campsiteId)
                    }
                )
            }
        }

        // Verify newest-first ordering
        val newBounds = composeTestRule.onNodeWithTag("conversation_card_owner-new_entrant-1").getBoundsInRoot()
        val oldBounds = composeTestRule.onNodeWithTag("conversation_card_owner-old_entrant-1").getBoundsInRoot()
        assertTrue(
            "Expected newer thread (${newBounds.top}) above older thread (${oldBounds.top})",
            newBounds.top < oldBounds.top
        )

        // Filter by campsite name "Alpine"
        composeTestRule.onNodeWithTag("messages_search_input").performTextInput("Alpine")
        composeTestRule.onNodeWithTag("conversation_card_owner-new_entrant-1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("conversation_card_owner-old_entrant-1").assertDoesNotExist()

        // Click conversation card to navigate
        composeTestRule.onNodeWithTag("conversation_card_owner-new_entrant-1").performClick()
        assertEquals(Triple("owner-new", "entrant-1", "camp-new"), openedChat)
    }

    @Test
    fun chatScreen_sendTextInsertEmojiAndOpenGifSheet() {
        val entrant = Profile(deviceId = "entrant-1", name = "Alex Entrant", role = UserRole.ENTRANT)
        val owner = Profile(deviceId = "owner-1", name = "John Owner", role = UserRole.CAMPSITE_OWNER)
        val campsite = Campsite(id = "camp-1", ownerId = "owner-1", name = "Banff Alpine Sanctuary")

        val repo = MessagingFakeRepository(
            initialProfile = entrant,
            initialProfiles = listOf(entrant, owner),
            initialCampsites = listOf(campsite)
        )

        composeTestRule.setContent {
            MaterialTheme {
                ChatScreen(
                    ownerId = "owner-1",
                    entrantId = "entrant-1",
                    campsiteId = "camp-1",
                    repository = repo,
                    onBack = {}
                )
            }
        }

        // 1. Send a text message
        composeTestRule.onNode(hasSetTextAction()).performTextInput("Are campfires allowed?")
        composeTestRule.onNodeWithContentDescription("Send message").performClick()
        composeTestRule.onNodeWithText("Are campfires allowed?").assertIsDisplayed()
        assertEquals(1, repo.ownerEntrantMessages.value.size)

        // 2. Open left Emoji Picker and insert an emoji
        composeTestRule.onNodeWithContentDescription("Toggle emoji picker").performClick()
        composeTestRule.onNodeWithText("Smileys").assertIsDisplayed()
        composeTestRule.onNodeWithText("😃").performClick()
        composeTestRule.onNode(hasSetTextAction()).assertTextContains("😃")

        // Send the inserted emoji message as well
        composeTestRule.onNodeWithContentDescription("Send message").performClick()
        assertEquals(2, repo.ownerEntrantMessages.value.size)

        // 3. Open the Klipy GIF sheet
        composeTestRule.onNodeWithText("GIF").performClick()
        composeTestRule.onNodeWithText("Send a GIF").assertIsDisplayed()
        composeTestRule.onNodeWithText("KLIPY").assertIsDisplayed()
        composeTestRule.onNodeWithText("Powered by KLIPY").assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()
    }

    @Test
    fun chatScreen_longPressMessageOpensReactionPopupAndTogglesReactionPill() {
        val entrant = Profile(deviceId = "entrant-1", name = "Alex Entrant", role = UserRole.ENTRANT)
        val owner = Profile(deviceId = "owner-1", name = "John Owner", role = UserRole.CAMPSITE_OWNER)
        val campsite = Campsite(id = "camp-1", ownerId = "owner-1", name = "Banff Alpine Sanctuary")

        val existingMessage = OwnerEntrantMessage(
            id = "msg-react-target",
            ownerId = "owner-1",
            ownerName = "John Owner",
            entrantId = "entrant-1",
            entrantName = "Alex Entrant",
            campsiteId = "camp-1",
            campsiteName = "Banff Alpine Sanctuary",
            conversationId = "owner-1_entrant-1",
            senderId = "owner-1",
            senderRole = UserRole.CAMPSITE_OWNER,
            messageType = MessageType.TEXT,
            messageText = "Welcome to Banff!",
            timestampMillis = System.currentTimeMillis() - 5_000L,
            status = MessageDeliveryStatus.SENT
        )

        val repo = MessagingFakeRepository(
            initialProfile = entrant,
            initialProfiles = listOf(entrant, owner),
            initialCampsites = listOf(campsite),
            initialMessages = listOf(existingMessage)
        )

        composeTestRule.setContent {
            MaterialTheme {
                ChatScreen(
                    ownerId = "owner-1",
                    entrantId = "entrant-1",
                    campsiteId = "camp-1",
                    repository = repo,
                    onBack = {}
                )
            }
        }

        // Long-press the message to open the floating quick-reaction popup
        composeTestRule.onNodeWithText("Welcome to Banff!").performTouchInput { longClick() }
        composeTestRule.onNodeWithContentDescription("More reactions").assertIsDisplayed()

        // Tap 🔥 reaction in the popup
        composeTestRule.onNodeWithText("🔥").performClick()

        // Verify reaction pill is displayed with count "1" and stored in repo
        composeTestRule.onNodeWithText("🔥").assertIsDisplayed()
        composeTestRule.onNodeWithText("1").assertIsDisplayed()
        assertEquals(
            listOf("entrant-1"),
            repo.ownerEntrantMessages.value.first().reactions["🔥"]
        )

        // Tap the reaction pill to toggle it off
        composeTestRule.onNodeWithText("🔥").performClick()
        composeTestRule.onNodeWithText("🔥").assertDoesNotExist()
        assertTrue(repo.ownerEntrantMessages.value.first().reactions.isEmpty())
    }

    @Test
    fun chatScreen_sendMessageFailureAfterImageUpload_resetsUploadingStateAndShowsError() {
        val entrant = Profile(deviceId = "entrant-1", name = "Alex Entrant", role = UserRole.ENTRANT)
        val owner = Profile(deviceId = "owner-1", name = "John Owner", role = UserRole.CAMPSITE_OWNER)
        val campsite = Campsite(id = "camp-1", ownerId = "owner-1", name = "Banff Alpine Sanctuary")

        val repo = MessagingFakeRepository(
            initialProfile = entrant,
            initialProfiles = listOf(entrant, owner),
            initialCampsites = listOf(campsite),
            sendMessageFailure = IllegalStateException("Firestore write failed")
        )

        val fakeRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?
                    ) {
                        @Suppress("UNCHECKED_CAST")
                        dispatchResult(requestCode, Uri.parse("content://test/photo.jpg") as O)
                    }
                }
        }

        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeRegistryOwner) {
                    ChatScreen(
                        ownerId = "owner-1",
                        entrantId = "entrant-1",
                        campsiteId = "camp-1",
                        repository = repo,
                        onBack = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Attach picture").performClick()

        composeTestRule.onNodeWithText("Uploading photo...").assertDoesNotExist()
        composeTestRule.onNodeWithText("Firestore write failed").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Attach picture").assertIsEnabled()
        composeTestRule.onNodeWithContentDescription("Take photo").assertIsEnabled()
    }
}
