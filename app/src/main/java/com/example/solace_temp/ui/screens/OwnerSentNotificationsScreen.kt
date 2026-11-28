/**
 * OwnerSentNotificationsScreen.kt
 *
 * Purpose: Lists the waitlist notifications a campsite owner has sent, newest first, and shows
 * the full message and recipients for a selected notification.
 *
 * Issues / Outstanding Issues:
 * - Recipient count is how many entrants the message was saved for, not whether each one opened it.
 */
package com.example.solace_temp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.models.BroadcastNotification
import com.example.solace_temp.models.Profile
import com.example.solace_temp.ui.theme.Neutral700
import com.example.solace_temp.ui.theme.Neutral900
import com.example.solace_temp.ui.theme.OwnerBackground
import com.example.solace_temp.ui.theme.SolaceCardShape
import com.example.solace_temp.ui.theme.solaceCardBorder
import com.example.solace_temp.ui.theme.solaceCardColors
import com.example.solace_temp.ui.theme.solaceCardElevation
import com.example.solace_temp.validation.WaitlistNotificationRules
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shows the notifications the current owner has sent to their lottery waitlists.
 *
 * @param repository The data repository providing the owner's sent notifications.
 * @param onBack Called when the owner leaves the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerSentNotificationsScreen(
    repository: AppRepository,
    onBack: () -> Unit
) {
    val profile by repository.currentProfile.collectAsState()
    val broadcasts by repository.sentBroadcasts.collectAsState()
    val loadError by repository.sentBroadcastsError.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val sent = WaitlistNotificationRules.sentBy(profile.deviceId, broadcasts)
    var selected by remember { mutableStateOf<BroadcastNotification?>(null) }

    Scaffold(
        containerColor = OwnerBackground,
        topBar = {
            TopAppBar(
                title = { Text("Sent Notifications", color = Neutral900) },
                navigationIcon = {
                    TextButton(
                        onClick = onBack,
                        colors = ButtonDefaults.textButtonColors(contentColor = Neutral900)
                    ) { Text("Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = OwnerBackground,
                    titleContentColor = Neutral900,
                    navigationIconContentColor = Neutral900
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(OwnerBackground)
                .padding(padding)
                .padding(16.dp)
        ) {
            when {
                loadError != null -> Text(
                    text = "Could not load your sent notifications: $loadError",
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).testTag("sent_notifications_error")
                )
                sent.isEmpty() -> Text(
                    text = "You haven't sent any notifications yet. Use Notify Waitlist on a lottery's waitlist to send one.",
                    color = Neutral700,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).testTag("sent_notifications_empty")
                )
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(sent, key = { it.id }) { broadcast ->
                        SentNotificationCard(broadcast = broadcast, onClick = { selected = broadcast })
                    }
                }
            }
        }
    }

    selected?.let { broadcast ->
        SentNotificationDetailsDialog(
            broadcast = broadcast,
            profiles = profiles,
            onDismiss = { selected = null }
        )
    }
}

/** Summary card for one sent notification. */
@Composable
private fun SentNotificationCard(
    broadcast: BroadcastNotification,
    onClick: () -> Unit
) {
    Card(
        shape = SolaceCardShape,
        colors = solaceCardColors(),
        border = solaceCardBorder(),
        elevation = solaceCardElevation(),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("sent_notification_${broadcast.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = broadcast.title,
                fontWeight = FontWeight.Bold,
                color = Neutral900,
                modifier = Modifier.testTag("sent_notification_title")
            )
            Text(WaitlistNotificationRules.preview(broadcast.message), color = Neutral700)
            Text(sourceLabel(broadcast), style = MaterialTheme.typography.bodySmall, color = Neutral700)
            Text(
                text = "${formatSentTime(broadcast.sentAtMillis)} · Sent to ${recipientLabel(broadcast.recipientCount)}",
                style = MaterialTheme.typography.bodySmall,
                color = Neutral700
            )
        }
    }
}

/** Full message and recipient details for one sent notification. */
@Composable
private fun SentNotificationDetailsDialog(
    broadcast: BroadcastNotification,
    profiles: List<Profile>,
    onDismiss: () -> Unit
) {
    val recipientNames = broadcast.recipientIds.map { id ->
        profiles.firstOrNull { it.deviceId == id }?.name?.takeIf { it.isNotBlank() } ?: id
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(broadcast.title) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("sent_notification_details"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(broadcast.message)
                Text(sourceLabel(broadcast), style = MaterialTheme.typography.bodySmall)
                Text("Sent ${formatSentTime(broadcast.sentAtMillis)}", style = MaterialTheme.typography.bodySmall)
                Text(
                    text = "Recipients: ${recipientLabel(broadcast.recipientCount)} on the " +
                        "${broadcast.lotteryName.ifBlank { "lottery" }} waitlist",
                    fontWeight = FontWeight.Bold
                )
                recipientNames.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun sourceLabel(broadcast: BroadcastNotification): String =
    listOf(broadcast.lotteryName, broadcast.campsiteName)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { "Lottery waitlist" }

private fun recipientLabel(count: Int): String =
    if (count == 1) "1 entrant" else "$count entrants"

private fun formatSentTime(millis: Long): String =
    SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date(millis))
