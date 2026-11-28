/**
 * SentNotificationsTest.kt
 *
 * Intent tests for the campsite owner's list of sent waitlist notifications.
 * Uses an in-memory repository instead of Firestore.
 */
package com.example.solace_temp

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.models.BroadcastNotification
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.screens.OwnerSentNotificationsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SentNotificationsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val gateReminder = BroadcastNotification(
        id = "b-gates",
        ownerId = "owner",
        lotteryId = "lot",
        lotteryName = "Summer Draw",
        campsiteName = "Mountain Camp",
        title = "Gate times",
        message = "Gates open at 9 AM on check-in day. Please bring your confirmation ID and arrive before noon " +
            "so we can walk you through the fire rules.",
        recipientIds = listOf("entrant-1", "entrant-2"),
        recipientCount = 2,
        sentAtMillis = 2_000_000_000_000
    )

    private val drawReminder = BroadcastNotification(
        id = "b-draw",
        ownerId = "owner",
        lotteryId = "lot",
        lotteryName = "Summer Draw",
        campsiteName = "Mountain Camp",
        title = "Draw on Friday",
        message = "Winners are drawn this Friday.",
        recipientIds = listOf("entrant-1"),
        recipientCount = 1,
        sentAtMillis = 1_900_000_000_000
    )

    private val otherOwnersMessage = BroadcastNotification(
        id = "b-other",
        ownerId = "another-owner",
        title = "Not yours",
        message = "Sent by a different owner.",
        recipientCount = 4,
        sentAtMillis = 2_100_000_000_000
    )

    private fun launch(
        broadcasts: List<BroadcastNotification>,
        error: String? = null
    ) {
        val repository = SentTestRepository(broadcasts, error)
        composeRule.setContent {
            MaterialTheme {
                OwnerSentNotificationsScreen(repository = repository, onBack = {})
            }
        }
    }

    @Test
    fun listShowsOnlyTheOwnersNotificationsNewestFirst() {
        launch(listOf(drawReminder, otherOwnersMessage, gateReminder))

        val titles = composeRule.onAllNodesWithTag("sent_notification_title", useUnmergedTree = true)
        titles.assertCountEquals(2)
        titles[0].assertTextEquals("Gate times")
        titles[1].assertTextEquals("Draw on Friday")
        composeRule.onNodeWithText("Not yours").assertDoesNotExist()
    }

    @Test
    fun entryShowsPreviewSourceAndRecipientCount() {
        launch(listOf(gateReminder))

        composeRule.onNodeWithText("Gates open at 9 AM on check-in day.", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("so we can walk you through the fire rules.", substring = true)
            .assertDoesNotExist()
        composeRule.onNodeWithText("Summer Draw · Mountain Camp").assertIsDisplayed()
        composeRule.onNodeWithText("Sent to 2 entrants", substring = true).assertIsDisplayed()
    }

    @Test
    fun selectingEntryShowsFullMessageAndRecipients() {
        launch(listOf(gateReminder))

        composeRule.onNodeWithTag("sent_notification_b-gates").performClick()

        composeRule.onNodeWithText(gateReminder.message).assertIsDisplayed()
        composeRule.onNodeWithText("Recipients: 2 entrants on the Summer Draw waitlist").assertIsDisplayed()
        composeRule.onNodeWithText("• Riley Camper").assertIsDisplayed()
        composeRule.onNodeWithText("• entrant-2").assertIsDisplayed()

        composeRule.onNodeWithText("Close").performClick()
        composeRule.onNodeWithTag("sent_notification_details").assertDoesNotExist()
    }

    @Test
    fun emptyHistoryShowsAnExplanation() {
        launch(listOf(otherOwnersMessage))

        composeRule.onNodeWithTag("sent_notifications_empty").assertIsDisplayed()
        composeRule.onAllNodesWithTag("sent_notification_title", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun loadFailureShowsAnError() {
        launch(listOf(gateReminder), error = "Network unavailable")

        composeRule.onNodeWithTag("sent_notifications_error")
            .assertTextEquals("Could not load your sent notifications: Network unavailable")
        composeRule.onAllNodesWithTag("sent_notification_title", useUnmergedTree = true).assertCountEquals(0)
    }

    /** Serves a fixed owner, sent history and load error. */
    private class SentTestRepository(
        broadcasts: List<BroadcastNotification>,
        error: String?
    ) : AppRepository by MockAppRepository {
        override val currentProfile: StateFlow<Profile> =
            MutableStateFlow(Profile(deviceId = "owner", role = UserRole.CAMPSITE_OWNER, isAdmin = false))
        override val profiles: StateFlow<List<Profile>> =
            MutableStateFlow(listOf(Profile(deviceId = "entrant-1", name = "Riley Camper")))
        override val sentBroadcasts: StateFlow<List<BroadcastNotification>> = MutableStateFlow(broadcasts)
        override val sentBroadcastsError: StateFlow<String?> = MutableStateFlow(error)
    }
}
