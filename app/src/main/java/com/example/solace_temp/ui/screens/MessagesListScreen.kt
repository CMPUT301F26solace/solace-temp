/**
 * MessagesListScreen.kt
 *
 * Purpose: Displays the 2-way direct messaging inbox for both Campsite Owners and Entrants,
 * deriving conversation threads from `repository.ownerEntrantMessages`, supporting search by
 * participant or campsite name, unread counts, media message previews, and relative timestamps.
 */
package com.example.solace_temp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.ConversationSummary
import com.example.solace_temp.models.MessageDeliveryStatus
import com.example.solace_temp.models.MessageType
import com.example.solace_temp.models.OwnerEntrantMessage
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.theme.CardSurface
import com.example.solace_temp.ui.theme.HairlineBorder
import com.example.solace_temp.ui.theme.Neutral100
import com.example.solace_temp.ui.theme.Neutral400
import com.example.solace_temp.ui.theme.Neutral500
import com.example.solace_temp.ui.theme.Neutral600
import com.example.solace_temp.ui.theme.Neutral700
import com.example.solace_temp.ui.theme.Neutral900
import com.example.solace_temp.ui.theme.OwnerBackground
import com.example.solace_temp.ui.theme.SolaceCardShape
import com.example.solace_temp.ui.theme.SolaceRed
import com.example.solace_temp.ui.theme.SolaceRedSoft
import com.example.solace_temp.ui.theme.SolaceTokens
import com.example.solace_temp.ui.theme.StatusUpcomingBg
import com.example.solace_temp.ui.theme.StatusUpcomingBlue
import com.example.solace_temp.ui.theme.solaceCardBorder
import com.example.solace_temp.ui.theme.solaceCardColors
import com.example.solace_temp.ui.theme.solaceCardElevation
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Computes total unread incoming direct messages for [currentProfile].
 */
fun computeUnreadMessageCount(
    messages: List<OwnerEntrantMessage>,
    currentProfile: Profile
): Int {
    if (currentProfile.deviceId.isBlank() || currentProfile.role == UserRole.ADMIN) return 0
    val isOwner = currentProfile.role == UserRole.CAMPSITE_OWNER
    return messages.count { msg ->
        val belongsToUser = if (isOwner) {
            msg.ownerId == currentProfile.deviceId
        } else {
            msg.entrantId == currentProfile.deviceId
        }
        belongsToUser &&
            msg.effectiveSenderId() != currentProfile.deviceId &&
            msg.status != MessageDeliveryStatus.READ
    }
}

/**
 * Derives newest-first [ConversationSummary] items scoped to [currentProfile].
 */
fun deriveConversationSummaries(
    messages: List<OwnerEntrantMessage>,
    currentProfile: Profile,
    profiles: List<Profile>,
    campsites: List<Campsite>
): List<ConversationSummary> {
    if (currentProfile.deviceId.isBlank()) return emptyList()
    val isOwnerRole = currentProfile.role == UserRole.CAMPSITE_OWNER
    val profilesById = profiles.associateBy { it.deviceId }
    val campsitesById = campsites.associateBy { it.id }

    val scopedMessages = messages.filter { msg ->
        if (isOwnerRole) {
            msg.ownerId == currentProfile.deviceId
        } else {
            msg.entrantId == currentProfile.deviceId
        }
    }

    return scopedMessages
        .groupBy { it.effectiveConversationId() }
        .mapNotNull { (conversationId, rawThread) ->
            val thread = rawThread.sortedBy { it.timestampMillis }
            val latest = thread.lastOrNull() ?: return@mapNotNull null

            val ownerId = latest.ownerId
            val entrantId = latest.entrantId

            val ownerName = profilesById[ownerId]?.name?.takeIf { it.isNotBlank() }
                ?: thread.lastOrNull { it.ownerName.isNotBlank() }?.ownerName
                ?: ownerId.ifBlank { "Campsite Owner" }

            val entrantName = profilesById[entrantId]?.name?.takeIf { it.isNotBlank() }
                ?: thread.lastOrNull { it.entrantName.isNotBlank() }?.entrantName
                ?: entrantId.ifBlank { "Entrant" }

            val campsiteId = latest.campsiteId.takeIf { it.isNotBlank() }
                ?: thread.lastOrNull { it.campsiteId.isNotBlank() }?.campsiteId.orEmpty()

            val campsiteName = campsitesById[campsiteId]?.name?.takeIf { it.isNotBlank() }
                ?: thread.lastOrNull { it.campsiteName.isNotBlank() }?.campsiteName.orEmpty()

            val previewText = when (latest.messageType) {
                MessageType.GIF -> "Sent a GIF"
                MessageType.IMAGE -> "Sent a photo"
                MessageType.TEXT -> latest.messageText.ifBlank { "New message" }
            }

            val unreadCount = thread.count { msg ->
                msg.effectiveSenderId() != currentProfile.deviceId &&
                    msg.status != MessageDeliveryStatus.READ
            }

            ConversationSummary(
                conversationId = conversationId,
                ownerId = ownerId,
                ownerName = ownerName,
                entrantId = entrantId,
                entrantName = entrantName,
                campsiteId = campsiteId,
                campsiteName = campsiteName,
                lastMessage = previewText,
                lastMessageType = latest.messageType,
                lastTimestampMillis = latest.timestampMillis,
                unreadCount = unreadCount
            )
        }
        .sortedByDescending { it.lastTimestampMillis }
}

/**
 * Messages Inbox screen displaying all owner-entrant conversation threads for the active user role.
 */
@Composable
fun MessagesListScreen(
    repository: AppRepository,
    onOpenChat: (ownerId: String, entrantId: String, campsiteId: String) -> Unit
) {
    val currentProfile by repository.currentProfile.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val campsites by repository.campsites.collectAsState()
    val allMessages by repository.ownerEntrantMessages.collectAsState()

    var searchQuery by rememberSaveable { mutableStateOf("") }

    val isOwnerRole = currentProfile.role == UserRole.CAMPSITE_OWNER
    val profilesById = remember(profiles) { profiles.associateBy { it.deviceId } }

    val summaries = remember(allMessages, currentProfile, profiles, campsites) {
        deriveConversationSummaries(
            messages = allMessages,
            currentProfile = currentProfile,
            profiles = profiles,
            campsites = campsites
        )
    }

    val totalUnreadCount = remember(summaries) {
        summaries.sumOf { it.unreadCount }
    }

    val filteredSummaries = remember(summaries, searchQuery, isOwnerRole) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            summaries
        } else {
            summaries.filter { summary ->
                val participantName = if (isOwnerRole) summary.entrantName else summary.ownerName
                participantName.contains(query, ignoreCase = true) ||
                    summary.ownerName.contains(query, ignoreCase = true) ||
                    summary.entrantName.contains(query, ignoreCase = true) ||
                    summary.campsiteName.contains(query, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OwnerBackground)
            .padding(horizontal = SolaceTokens.SpaceLG, vertical = SolaceTokens.SpaceMD)
            .testTag("messages_inbox_screen"),
        verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceMD)
    ) {
        // ── Header ────────────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Messages",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Neutral900
                )
                Text(
                    text = if (isOwnerRole) {
                        "Direct messages with entrants"
                    } else {
                        "Direct messages with campsite owners"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Neutral600
                )
            }

            if (totalUnreadCount > 0) {
                Surface(
                    shape = RoundedCornerShape(SolaceTokens.RadiusPill),
                    color = SolaceRedSoft,
                    border = BorderStroke(SolaceTokens.HairlineWidth, SolaceRed.copy(alpha = 0.28f))
                ) {
                    Text(
                        text = "$totalUnreadCount unread",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = SolaceRed,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // ── Search Bar ────────────────────────────────────────────────────────
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    text = "Search by name or campsite...",
                    color = Neutral400
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search conversations",
                    tint = Neutral500
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = Neutral500
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(SolaceTokens.RadiusLG),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CardSurface,
                unfocusedContainerColor = CardSurface,
                focusedBorderColor = SolaceRed,
                unfocusedBorderColor = HairlineBorder,
                focusedTextColor = Neutral900,
                unfocusedTextColor = Neutral900,
                cursorColor = SolaceRed
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("messages_search_input")
        )

        // ── Content / Empty States ────────────────────────────────────────────
        when {
            summaries.isEmpty() -> {
                MessagesEmptyStateCard(
                    title = "No messages yet",
                    subtitle = if (isOwnerRole) {
                        "Conversations with entrants will appear here. You can also message a guest directly from Reservations."
                    } else {
                        "Ask a campsite owner a question from any campsite details page to start a conversation."
                    },
                    showClearButton = false,
                    onClearSearch = {},
                    modifier = Modifier.testTag("messages_empty_state")
                )
            }

            filteredSummaries.isEmpty() -> {
                MessagesEmptyStateCard(
                    title = "No matching conversations",
                    subtitle = "No conversations matched \"$searchQuery\". Try a different name or campsite.",
                    showClearButton = true,
                    onClearSearch = { searchQuery = "" },
                    modifier = Modifier.testTag("messages_search_empty_state")
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceMD),
                    contentPadding = PaddingValues(bottom = SolaceTokens.SpaceXL)
                ) {
                    items(
                        items = filteredSummaries,
                        key = { it.conversationId }
                    ) { summary ->
                        val otherId = if (isOwnerRole) summary.entrantId else summary.ownerId
                        val otherName = if (isOwnerRole) summary.entrantName else summary.ownerName
                        val otherProfile = profilesById[otherId]
                        val isOtherOwner = !isOwnerRole

                        ConversationSummaryCard(
                            summary = summary,
                            participantName = otherName,
                            participantAvatarUrl = otherProfile?.profileImageUrl,
                            isParticipantOwner = isOtherOwner,
                            onClick = {
                                onOpenChat(
                                    summary.ownerId,
                                    summary.entrantId,
                                    summary.campsiteId
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationSummaryCard(
    summary: ConversationSummary,
    participantName: String,
    participantAvatarUrl: String?,
    isParticipantOwner: Boolean,
    onClick: () -> Unit
) {
    val hasUnread = summary.unreadCount > 0

    Card(
        shape = SolaceCardShape,
        colors = solaceCardColors(),
        border = if (hasUnread) {
            BorderStroke(1.dp, SolaceRed.copy(alpha = 0.35f))
        } else {
            solaceCardBorder()
        },
        elevation = solaceCardElevation(),
        modifier = Modifier
            .fillMaxWidth()
            .clip(SolaceCardShape)
            .clickable(onClick = onClick)
            .testTag("conversation_card_${summary.conversationId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(SolaceTokens.SpaceLG),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceMD)
        ) {
            InboxAvatarCircle(
                name = participantName,
                imageUrl = participantAvatarUrl,
                isOwner = isParticipantOwner
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Participant name + relative timestamp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = participantName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Neutral900,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(SolaceTokens.SpaceSM))
                    Text(
                        text = formatRelativeTimestamp(summary.lastTimestampMillis),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.Medium,
                        color = if (hasUnread) SolaceRed else Neutral500
                    )
                }

                // Campsite context pill
                if (summary.campsiteName.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(SolaceTokens.RadiusSM),
                        color = Neutral100,
                        border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Terrain,
                                contentDescription = null,
                                tint = SolaceRed,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = summary.campsiteName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Neutral700,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Last message preview + unread badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = summary.lastMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (hasUnread) Neutral900 else Neutral600,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (hasUnread) {
                        Spacer(modifier = Modifier.width(SolaceTokens.SpaceSM))
                        Surface(
                            shape = RoundedCornerShape(SolaceTokens.RadiusPill),
                            color = SolaceRed,
                            modifier = Modifier
                                .widthIn(min = 22.dp)
                                .testTag("unread_badge_${summary.conversationId}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (summary.unreadCount > 99) "99+" else summary.unreadCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxAvatarCircle(
    name: String,
    imageUrl: String?,
    isOwner: Boolean
) {
    val bgColor = if (isOwner) SolaceRedSoft else StatusUpcomingBg
    val fgColor = if (isOwner) SolaceRed else StatusUpcomingBlue
    val initials = remember(name) {
        name.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifBlank { "?" }
    }
    var loadFailed by remember(imageUrl) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(SolaceTokens.HairlineWidth, HairlineBorder, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (!imageUrl.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(imageUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = "$name avatar",
                contentScale = ContentScale.Crop,
                onSuccess = { loadFailed = false },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initials,
                color = fgColor,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        }
    }
}

@Composable
private fun MessagesEmptyStateCard(
    title: String,
    subtitle: String,
    showClearButton: Boolean,
    onClearSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = SolaceCardShape,
        colors = solaceCardColors(),
        border = solaceCardBorder(),
        elevation = solaceCardElevation(),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(SolaceTokens.SpaceXXL),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceSM)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(SolaceRedSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    tint = SolaceRed,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.height(SolaceTokens.SpaceXXS))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Neutral900,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Neutral600,
                textAlign = TextAlign.Center
            )
            if (showClearButton) {
                TextButton(onClick = onClearSearch) {
                    Text(
                        text = "Clear Search",
                        color = SolaceRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

private fun formatRelativeTimestamp(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return ""
    val now = System.currentTimeMillis()
    val diff = now - timestampMillis
    if (diff < 0L) {
        return SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMillis))
    }

    val minuteMillis = 60_000L
    val hourMillis = 60 * minuteMillis
    val dayMillis = 24 * hourMillis

    return when {
        diff < minuteMillis -> "Just now"
        diff < hourMillis -> "${diff / minuteMillis}m ago"
        diff < dayMillis -> "${diff / hourMillis}h ago"
        else -> {
            val targetCal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
            val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
            if (targetCal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
                targetCal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR)
            ) {
                "Yesterday"
            } else {
                SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMillis))
            }
        }
    }
}
