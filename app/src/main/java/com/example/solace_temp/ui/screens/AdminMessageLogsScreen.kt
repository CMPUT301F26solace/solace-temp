/**
 * AdminMessageLogsScreen.kt
 *
 * Purpose: Provides a dedicated administrative communication audit log view (US 03.08.01, US 03.12.01)
 * allowing verified administrators to review logs of direct messages sent between campsite owners
 * and reserving entrants. Implements access restriction, metadata display, thread inspection,
 * search/filter capabilities, admin audit logging, and lazy loading performance.
 */
package com.example.solace_temp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.models.MessageDeliveryStatus
import com.example.solace_temp.models.MessageType
import com.example.solace_temp.models.OwnerEntrantMessage
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.theme.Neutral100
import com.example.solace_temp.ui.theme.ScrimDark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class DateRangeFilter(val label: String) {
    ALL_TIME("All Time"),
    LAST_7_DAYS("Last 7 Days"),
    LAST_30_DAYS("Last 30 Days")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminMessageLogsScreen(
    repository: AppRepository,
    onBack: () -> Unit = {}
) {
    val profile by repository.currentProfile.collectAsState()
    val allMessages by repository.ownerEntrantMessages.collectAsState()
    val auditLogs by repository.adminAuditLogs.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedStatusFilter by remember { mutableStateOf<ReservationStatus?>(null) }
    var selectedCampsiteFilter by remember { mutableStateOf("All") }
    var selectedDateRange by remember { mutableStateOf(DateRangeFilter.ALL_TIME) }

    var selectedThreadMessage by remember { mutableStateOf<OwnerEntrantMessage?>(null) }
    var lightboxMedia by remember { mutableStateOf<AdminLightboxMedia?>(null) }
    val gifImageLoader = rememberAnimatedGifImageLoader()

    // Access Restriction: Only authenticated users with verified administrator permissions
    val isAuthorizedAdmin = profile.isAdmin && profile.role == UserRole.ADMIN

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Communication Audit Logs") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (!isAuthorizedAdmin) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(24.dp)
                    .testTag("admin_logs_access_denied"),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = "Access Denied",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = "Access Denied: Admin Permissions Required",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "This owner-to-entrant communication audit log view is restricted exclusively to authenticated users with verified administrator permissions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            return@Scaffold
        }

        // Filter messages based on search query, campsite, reservation status, and date range
        val filteredMessages = remember(
            allMessages, searchQuery, selectedStatusFilter, selectedCampsiteFilter, selectedDateRange
        ) {
            val now = System.currentTimeMillis()
            val minTimestamp = when (selectedDateRange) {
                DateRangeFilter.ALL_TIME -> 0L
                DateRangeFilter.LAST_7_DAYS -> now - 7 * 86400000L
                DateRangeFilter.LAST_30_DAYS -> now - 30 * 86400000L
            }

            allMessages.filter { msg ->
                val matchesQuery = searchQuery.isBlank() ||
                    msg.ownerId.contains(searchQuery, ignoreCase = true) ||
                    msg.ownerName.contains(searchQuery, ignoreCase = true) ||
                    msg.entrantId.contains(searchQuery, ignoreCase = true) ||
                    msg.entrantName.contains(searchQuery, ignoreCase = true) ||
                    msg.reservationId.contains(searchQuery, ignoreCase = true) ||
                    msg.messageText.contains(searchQuery, ignoreCase = true) ||
                    msg.campsiteName.contains(searchQuery, ignoreCase = true)

                val matchesCampsite = selectedCampsiteFilter == "All" || msg.campsiteName.equals(selectedCampsiteFilter, ignoreCase = true)
                val matchesStatus = selectedStatusFilter == null || msg.reservationStatus == selectedStatusFilter
                val matchesDate = msg.timestampMillis >= minTimestamp

                matchesQuery && matchesCampsite && matchesStatus && matchesDate
            }.sortedByDescending { it.timestampMillis }
        }

        val availableCampsites = remember(allMessages) {
            listOf("All") + allMessages.map { it.campsiteName }.distinct().filter { it.isNotBlank() }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Admin Compliance & Audit Trail Banner
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Audited",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "🔒 Admin Audit Active",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Access to communication logs is audited (${auditLogs.size} review access logs recorded).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            // Search Bar Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_log_search"),
                placeholder = { Text("Search by owner, entrant, reservation ID, or keyword...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )

            var statusDropdownExpanded by remember { mutableStateOf(false) }
            var dateDropdownExpanded by remember { mutableStateOf(false) }
            var campsiteDropdownExpanded by remember { mutableStateOf(false) }

            // Single-line Dropdown Filters Bar (Leaves majority of screen for actual logs)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Status Filter Dropdown
                Box {
                    FilterChip(
                        selected = selectedStatusFilter != null,
                        onClick = { statusDropdownExpanded = true },
                        label = { Text("Status: ${selectedStatusFilter?.name ?: "All"} ▾") },
                        modifier = Modifier.testTag("filter_status_dropdown")
                    )
                    DropdownMenu(
                        expanded = statusDropdownExpanded,
                        onDismissRequest = { statusDropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Statuses") },
                            onClick = {
                                selectedStatusFilter = null
                                statusDropdownExpanded = false
                            },
                            modifier = Modifier.testTag("filter_status_all")
                        )
                        ReservationStatus.entries.forEach { statusOption ->
                            DropdownMenuItem(
                                text = { Text(statusOption.name) },
                                onClick = {
                                    selectedStatusFilter = statusOption
                                    statusDropdownExpanded = false
                                },
                                modifier = Modifier.testTag("filter_status_${statusOption.name}")
                            )
                        }
                    }
                }

                // Date Range Filter Dropdown
                Box {
                    FilterChip(
                        selected = selectedDateRange != DateRangeFilter.ALL_TIME,
                        onClick = { dateDropdownExpanded = true },
                        label = { Text("Range: ${selectedDateRange.label} ▾") },
                        modifier = Modifier.testTag("filter_date_dropdown")
                    )
                    DropdownMenu(
                        expanded = dateDropdownExpanded,
                        onDismissRequest = { dateDropdownExpanded = false }
                    ) {
                        DateRangeFilter.entries.forEach { range ->
                            DropdownMenuItem(
                                text = { Text(range.label) },
                                onClick = {
                                    selectedDateRange = range
                                    dateDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                // Campsite Filter Dropdown
                Box {
                    FilterChip(
                        selected = selectedCampsiteFilter != "All",
                        onClick = { campsiteDropdownExpanded = true },
                        label = { Text("Campsite: $selectedCampsiteFilter ▾") },
                        modifier = Modifier.testTag("filter_campsite_dropdown")
                    )
                    DropdownMenu(
                        expanded = campsiteDropdownExpanded,
                        onDismissRequest = { campsiteDropdownExpanded = false }
                    ) {
                        availableCampsites.forEach { siteName ->
                            DropdownMenuItem(
                                text = { Text(siteName) },
                                onClick = {
                                    selectedCampsiteFilter = siteName
                                    campsiteDropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            Text(
                text = "Showing ${filteredMessages.size} message log entries",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Communication Logs List or Empty State
            if (filteredMessages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .testTag("admin_logs_empty_state"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ReceiptLong,
                            contentDescription = "No Logs",
                            tint = Color.Gray,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "No communication logs found matching your search or filter criteria.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.Gray,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredMessages, key = { it.id }) { msg ->
                        MessageLogCard(
                            message = msg,
                            onClick = {
                                selectedThreadMessage = msg
                                repository.logAdminAuditAccess(
                                    adminId = profile.deviceId,
                                    adminName = profile.name,
                                    reservationId = msg.reservationId,
                                    ownerId = msg.ownerId,
                                    entrantId = msg.entrantId
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    // Thread Conversation Detail Dialog
    selectedThreadMessage?.let { selectedMsg ->
        val threadMessages = remember(allMessages, selectedMsg) {
            allMessages.filter {
                (selectedMsg.reservationId.isNotBlank() && it.reservationId == selectedMsg.reservationId) ||
                    it.effectiveConversationId() == selectedMsg.effectiveConversationId()
            }.sortedBy { it.timestampMillis }
        }
        val contextLabel = if (selectedMsg.reservationId.isBlank()) {
            "Direct Inquiry"
        } else {
            "Reservation #${selectedMsg.reservationId}"
        }
        val siteSuffix = selectedMsg.campsiteName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()

        AlertDialog(
            onDismissRequest = { selectedThreadMessage = null },
            title = {
                Column {
                    Text("Full Conversation History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("$contextLabel$siteSuffix", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "🔒 Log review recorded for admin Audit Trail.",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(8.dp),
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(threadMessages, key = { it.id.ifBlank { it.timestampMillis.toString() } }) { msg ->
                            AuditThreadMessageCard(
                                msg = msg,
                                gifImageLoader = gifImageLoader,
                                onOpenMedia = { media -> lightboxMedia = media }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedThreadMessage = null }) {
                    Text("Close")
                }
            }
        )
    }

    // Full-screen media viewer for audited GIFs and photos
    lightboxMedia?.let { media ->
        AdminMediaLightboxDialog(
            media = media,
            gifImageLoader = gifImageLoader,
            onDismiss = { lightboxMedia = null }
        )
    }
}

private data class AdminLightboxMedia(
    val url: String,
    val isGif: Boolean,
    val caption: String
)

private data class MessageDirection(
    val senderDisplay: String,
    val senderRoleLabel: String,
    val recipientDisplay: String,
    val recipientRoleLabel: String
)

private fun resolveMessageDirection(msg: OwnerEntrantMessage): MessageDirection {
    val ownerDisplay = msg.ownerName.ifBlank { msg.ownerId }
    val entrantDisplay = msg.entrantName.ifBlank { msg.entrantId }
    val isEntrantSender = when {
        msg.senderId.isNotBlank() && msg.senderId == msg.entrantId -> true
        msg.senderId.isNotBlank() && msg.senderId == msg.ownerId -> false
        else -> msg.senderRole == UserRole.ENTRANT
    }
    return if (isEntrantSender) {
        MessageDirection(
            senderDisplay = entrantDisplay,
            senderRoleLabel = "Entrant",
            recipientDisplay = ownerDisplay,
            recipientRoleLabel = "Owner"
        )
    } else {
        MessageDirection(
            senderDisplay = ownerDisplay,
            senderRoleLabel = "Owner",
            recipientDisplay = entrantDisplay,
            recipientRoleLabel = "Entrant"
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuditThreadMessageCard(
    msg: OwnerEntrantMessage,
    gifImageLoader: ImageLoader,
    onOpenMedia: (AdminLightboxMedia) -> Unit
) {
    val context = LocalContext.current
    val direction = remember(msg) { resolveMessageDirection(msg) }
    val mediaUrl = msg.mediaUrl?.takeIf { it.isNotBlank() } ?: msg.mediaPreviewUrl.orEmpty()
    val previewUrl = msg.mediaPreviewUrl?.takeIf { it.isNotBlank() } ?: mediaUrl

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "From: ${direction.senderDisplay}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = direction.senderRoleLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatTimestamp(msg.timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }
            Text(
                text = "To: ${direction.recipientDisplay}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.Gray
            )
            Spacer(Modifier.height(6.dp))

            when (msg.messageType) {
                MessageType.GIF -> {
                    if (previewUrl.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 110.dp, max = 180.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Neutral100)
                                .clickable {
                                    onOpenMedia(
                                        AdminLightboxMedia(
                                            url = mediaUrl.ifBlank { previewUrl },
                                            isGif = true,
                                            caption = msg.messageText
                                        )
                                    )
                                }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(previewUrl)
                                    .crossfade(true)
                                    .build(),
                                imageLoader = gifImageLoader,
                                contentDescription = msg.messageText.ifBlank { "Audited GIF attachment" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Black.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = "GIF · Tap to expand",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (msg.messageText.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = msg.messageText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                MessageType.IMAGE -> {
                    if (previewUrl.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 200.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Neutral100)
                                .clickable {
                                    onOpenMedia(
                                        AdminLightboxMedia(
                                            url = mediaUrl.ifBlank { previewUrl },
                                            isGif = false,
                                            caption = msg.messageText
                                        )
                                    )
                                }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(previewUrl)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = msg.messageText.ifBlank { "Audited photo attachment" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Black.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = "Photo · Tap to expand",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (msg.messageText.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = msg.messageText,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                MessageType.TEXT -> {
                    Text(
                        text = msg.messageText,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            // Emoji reactions pills on audited messages
            val activeReactions = msg.reactions.filterValues { it.isNotEmpty() }
            if (activeReactions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    activeReactions.forEach { (emoji, users) ->
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(text = emoji, fontSize = 12.sp)
                                Text(
                                    text = users.size.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold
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
private fun AdminMediaLightboxDialog(
    media: AdminLightboxMedia,
    gifImageLoader: ImageLoader,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            if (media.isGif) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(media.url)
                        .crossfade(true)
                        .build(),
                    imageLoader = gifImageLoader,
                    contentDescription = media.caption.ifBlank { "Full-screen audited GIF" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .align(Alignment.Center)
                )
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(media.url)
                        .crossfade(true)
                        .build(),
                    contentDescription = media.caption.ifBlank { "Full-screen audited photo" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .align(Alignment.Center)
                )
            }

            Surface(
                shape = CircleShape,
                color = ScrimDark,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close media viewer",
                        tint = Color.White
                    )
                }
            }

            if (media.caption.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScrimDark,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(20.dp)
                ) {
                    Text(
                        text = media.caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageLogCard(
    message: OwnerEntrantMessage,
    onClick: () -> Unit
) {
    val isDirectInquiry = message.reservationId.isBlank()
    val direction = remember(message) { resolveMessageDirection(message) }
    val statusColor = if (isDirectInquiry) {
        Color(0xFF1976D2)
    } else {
        when (message.reservationStatus) {
            ReservationStatus.ACTIVE -> Color(0xFF2E7D32)
            ReservationStatus.CANCELLED -> MaterialTheme.colorScheme.error
            ReservationStatus.PAST -> Color(0xFF757575)
            ReservationStatus.INVITED -> Color(0xFF1976D2)
            ReservationStatus.REJECTED -> Color(0xFFC62828)
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("message_log_item_${message.id}")
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header Row 1: Campsite Name & Reservation ID / Direct Inquiry
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "📍 ${message.campsiteName.ifBlank { "Campsite" }}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (isDirectInquiry) "Direct Inquiry" else "Reservation #${message.reservationId}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Header Row 2: Status Badge on its own row, left-aligned so it isn't shoved to the right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = if (isDirectInquiry) "DIRECT INQUIRY" else message.reservationStatus.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Owner & Entrant Metadata
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Owner: ${message.ownerName.ifBlank { message.ownerId }}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "ID: ${message.ownerId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "Entrant: ${message.entrantName.ifBlank { message.entrantId }}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End
                    )
                    Text(
                        text = "ID: ${message.entrantId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray,
                        textAlign = TextAlign.End
                    )
                }
            }

            // Explicit Sender -> Recipient Direction Indicator
            Text(
                text = "From: ${direction.senderDisplay} (${direction.senderRoleLabel}) → To: ${direction.recipientDisplay} (${direction.recipientRoleLabel})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))

            // Message Preview & Delivery Status
            val previewText = when (message.messageType) {
                MessageType.GIF -> if (message.messageText.isNotBlank()) "🎞️ GIF · ${message.messageText}" else "🎞️ Sent a GIF"
                MessageType.IMAGE -> if (message.messageText.isNotBlank()) "📷 Photo · ${message.messageText}" else "📷 Sent a photo"
                MessageType.TEXT -> message.messageText
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = previewText,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatTimestamp(message.timestampMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                    val deliveryLabel = when (message.status) {
                        MessageDeliveryStatus.READ -> "✓✓ READ"
                        MessageDeliveryStatus.DELIVERED -> "✓ DELIVERED"
                        MessageDeliveryStatus.SENT -> "SENT"
                    }
                    Text(
                        text = deliveryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (message.status == MessageDeliveryStatus.READ) MaterialTheme.colorScheme.primary else Color.Gray
                    )
                }
            }

            Text(
                text = "Tap to view full thread history →",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

private fun formatTimestamp(timestampMillis: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return sdf.format(Date(timestampMillis))
}
