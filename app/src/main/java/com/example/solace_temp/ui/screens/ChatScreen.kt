/**
 * ChatScreen.kt
 *
 * Purpose: Implements the 2-way direct messaging screen between a campsite owner and an entrant
 * using the Solace light theme combined with a Discord-inspired message layout, supporting
 * text + emojis, animated Klipy GIFs, gallery/camera photo uploads, full-screen image lightbox,
 * long-press emoji reactions, delivery/read status, and unread read-receipt tracking.
 */
package com.example.solace_temp.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.KlipyGifClient
import com.example.solace_temp.models.MessageDeliveryStatus
import com.example.solace_temp.models.MessageType
import com.example.solace_temp.models.OwnerEntrantMessage
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.models.buildConversationId
import com.example.solace_temp.ui.theme.CardSurface
import com.example.solace_temp.ui.theme.HairlineBorder
import com.example.solace_temp.ui.theme.Neutral100
import com.example.solace_temp.ui.theme.Neutral400
import com.example.solace_temp.ui.theme.Neutral50
import com.example.solace_temp.ui.theme.Neutral500
import com.example.solace_temp.ui.theme.Neutral600
import com.example.solace_temp.ui.theme.Neutral700
import com.example.solace_temp.ui.theme.Neutral900
import com.example.solace_temp.ui.theme.OwnerBackground
import com.example.solace_temp.ui.theme.ScrimDark
import com.example.solace_temp.ui.theme.SolaceDivider
import com.example.solace_temp.ui.theme.SolaceRed
import com.example.solace_temp.ui.theme.SolaceRedSoft
import com.example.solace_temp.ui.theme.SolaceTokens
import com.example.solace_temp.ui.theme.StatusUpcomingBg
import com.example.solace_temp.ui.theme.StatusUpcomingBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val GROUP_THRESHOLD_MILLIS = 5 * 60 * 1000L

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🔥")

private enum class EmojiCategory(val label: String, val icon: String, val emojis: List<String>) {
    RECENTS(
        label = "Recents",
        icon = "🕒",
        emojis = listOf("🏕️", "🔥", "👍", "❤️", "😂", "🌲", "🐻", "✨")
    ),
    SMILEYS(
        label = "Smileys",
        icon = "😀",
        emojis = listOf(
            "😀", "😃", "😄", "😁", "😅", "😂", "🤣", "😊",
            "😇", "🙂", "😉", "😌", "😍", "🥰", "😘", "😋",
            "😎", "🤩", "🥳", "🤔", "🤨", "😮", "😲", "🥹",
            "😢", "😭", "😬", "😴", "🤯", "🤗", "🤭", "🫡"
        )
    ),
    CAMPING_NATURE(
        label = "Camping",
        icon = "🏕️",
        emojis = listOf(
            "🏕️", "⛺", "🌲", "🌳", "🔥", "🪵", "🐻", "🦌",
            "🦊", "🦉", "🦅", "🏔️", "⛰️", "🌄", "🌅", "🌌",
            "🌙", "⭐", "☀️", "☁️", "🌧️", "❄️", "🌊", "🏞️",
            "🥾", "🎒", "🧭", "🔦", "🛶", "🎣", "🍁", "🌿"
        )
    ),
    GESTURES(
        label = "Gestures",
        icon = "👍",
        emojis = listOf(
            "👍", "👎", "👏", "🙌", "🤝", "✌️", "🤞", "🤙",
            "👌", "🤌", "👋", "🤚", "🖐️", "✋", "🙏", "💪",
            "🫶", "☝️", "👆", "👇", "👈", "👉", "✊", "👊"
        )
    ),
    HEARTS(
        label = "Hearts",
        icon = "❤️",
        emojis = listOf(
            "❤️", "🧡", "💛", "💚", "💙", "💜", "🤎", "🖤",
            "🤍", "💖", "💗", "💓", "💕", "💞", "💘", "💝",
            "❣️", "❤️‍🔥", "🫶", "✨", "🌟", "💫", "🎉", "🎊"
        )
    ),
    OBJECTS(
        label = "Objects",
        icon = "📸",
        emojis = listOf(
            "📸", "🗺️", "☕", "🍳", "🌭", "🍔", "🥨", "🍎",
            "💧", "🧊", "🎸", "🪑", "🚗", "🚐", "⛽", "🧰",
            "🔑", "🔒", "📱", "💡", "🕯️", "🧺", "🛏️", "✅",
            "⚠️", "📌", "📅", "⏰", "🎟️", "🧾", "💬", "🔔"
        )
    )
}

private sealed interface EmojiPickerMode {
    data object Composer : EmojiPickerMode
    data class Reaction(val messageId: String) : EmojiPickerMode
}

private sealed interface ChatListItem {
    val stableKey: String

    data class DateDivider(
        override val stableKey: String,
        val label: String
    ) : ChatListItem

    data class MessageRow(
        override val stableKey: String,
        val message: OwnerEntrantMessage,
        val isFirstInGroup: Boolean,
        val isLastOutgoing: Boolean
    ) : ChatListItem
}

/**
 * Shared holder for a Coil [ImageLoader] configured with animated GIF decoding.
 */
private object AnimatedGifImageLoaderHolder {
    @Volatile
    private var instance: ImageLoader? = null

    fun getOrCreate(context: Context): ImageLoader {
        val appContext = context.applicationContext
        return instance ?: synchronized(this) {
            instance ?: createAnimatedGifImageLoader(appContext).also { instance = it }
        }
    }
}

/**
 * Builds a Coil [ImageLoader] supporting animated GIFs via [ImageDecoderDecoder] on API 28+
 * and [GifDecoder] on older Android versions.
 */
fun createAnimatedGifImageLoader(context: Context): ImageLoader {
    return ImageLoader.Builder(context.applicationContext)
        .components {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                add(ImageDecoderDecoder.Factory())
            } else {
                add(GifDecoder.Factory())
            }
        }
        .crossfade(true)
        .build()
}

/**
 * Returns a remembered, shared Coil [ImageLoader] that decodes animated GIFs smoothly.
 */
@Composable
fun rememberAnimatedGifImageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        AnimatedGifImageLoaderHolder.getOrCreate(context)
    }
}

/**
 * 2-way direct messaging screen between a campsite owner and an entrant.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    ownerId: String,
    entrantId: String,
    campsiteId: String? = null,
    reservationId: String? = null,
    repository: AppRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val gifImageLoader = rememberAnimatedGifImageLoader()

    val currentProfile by repository.currentProfile.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val campsites by repository.campsites.collectAsState()
    val reservations by repository.reservations.collectAsState()
    val allMessages by repository.ownerEntrantMessages.collectAsState()

    val conversationId = remember(ownerId, entrantId) {
        buildConversationId(ownerId, entrantId)
    }

    val conversationMessages = remember(allMessages, conversationId, ownerId, entrantId) {
        allMessages
            .filter { msg ->
                msg.effectiveConversationId() == conversationId ||
                    (msg.ownerId == ownerId && msg.entrantId == entrantId)
            }
            .sortedBy { it.timestampMillis }
    }

    val ownerProfile = remember(profiles, currentProfile, ownerId) {
        currentProfile.takeIf { it.deviceId == ownerId }
            ?: profiles.firstOrNull { it.deviceId == ownerId }
    }
    val entrantProfile = remember(profiles, currentProfile, entrantId) {
        currentProfile.takeIf { it.deviceId == entrantId }
            ?: profiles.firstOrNull { it.deviceId == entrantId }
    }

    val resolvedReservationId = remember(reservationId, conversationMessages) {
        reservationId?.takeIf { it.isNotBlank() }
            ?: conversationMessages.lastOrNull { it.reservationId.isNotBlank() }?.reservationId.orEmpty()
    }
    val reservation = remember(reservations, resolvedReservationId) {
        if (resolvedReservationId.isNotBlank()) {
            reservations.firstOrNull { it.id == resolvedReservationId }
        } else {
            null
        }
    }

    val resolvedCampsiteId = remember(campsiteId, reservation, conversationMessages) {
        campsiteId?.takeIf { it.isNotBlank() }
            ?: reservation?.campsiteId?.takeIf { it.isNotBlank() }
            ?: conversationMessages.lastOrNull { it.campsiteId.isNotBlank() }?.campsiteId.orEmpty()
    }
    val campsite = remember(campsites, resolvedCampsiteId) {
        if (resolvedCampsiteId.isNotBlank()) {
            campsites.firstOrNull { it.id == resolvedCampsiteId }
        } else {
            null
        }
    }

    val isCurrentUserOwner = remember(currentProfile.deviceId, currentProfile.role, ownerId, entrantId) {
        when {
            currentProfile.deviceId == ownerId && currentProfile.deviceId != entrantId -> true
            currentProfile.deviceId == entrantId && currentProfile.deviceId != ownerId -> false
            else -> currentProfile.role == UserRole.CAMPSITE_OWNER
        }
    }

    val ownerDisplayName = remember(ownerProfile, conversationMessages) {
        ownerProfile?.name?.takeIf { it.isNotBlank() }
            ?: conversationMessages.lastOrNull { it.ownerName.isNotBlank() }?.ownerName
            ?: "Campsite Owner"
    }
    val entrantDisplayName = remember(entrantProfile, conversationMessages) {
        entrantProfile?.name?.takeIf { it.isNotBlank() }
            ?: conversationMessages.lastOrNull { it.entrantName.isNotBlank() }?.entrantName
            ?: "Entrant"
    }

    val otherProfile = if (isCurrentUserOwner) entrantProfile else ownerProfile
    val otherName = if (isCurrentUserOwner) entrantDisplayName else ownerDisplayName
    val otherRoleLabel = if (isCurrentUserOwner) "Entrant" else "Owner"

    val effectiveSenderId = remember(currentProfile.deviceId, isCurrentUserOwner, ownerId, entrantId) {
        currentProfile.deviceId.ifBlank { if (isCurrentUserOwner) ownerId else entrantId }
    }
    val effectiveSenderRole = if (isCurrentUserOwner) UserRole.CAMPSITE_OWNER else UserRole.ENTRANT
    val readerId = currentProfile.deviceId.ifBlank { effectiveSenderId }

    val resolvedCampsiteName = remember(campsite, reservation, conversationMessages) {
        campsite?.name?.takeIf { it.isNotBlank() }
            ?: reservation?.campsiteName?.takeIf { it.isNotBlank() }
            ?: conversationMessages.lastOrNull { it.campsiteName.isNotBlank() }?.campsiteName.orEmpty()
    }

    // Mark incoming messages as READ on entry and whenever new incoming messages arrive.
    val unreadIncomingCount = remember(conversationMessages, readerId) {
        conversationMessages.count { msg ->
            msg.effectiveSenderId() != readerId && msg.status != MessageDeliveryStatus.READ
        }
    }
    LaunchedEffect(conversationId, readerId, unreadIncomingCount, conversationMessages.size) {
        if (readerId.isNotBlank()) {
            repository.markConversationRead(conversationId, readerId)
        }
    }

    // UI states
    var messageInput by rememberSaveable { mutableStateOf("") }
    var emojiPickerMode by remember { mutableStateOf<EmojiPickerMode?>(null) }
    var recentEmojis by remember { mutableStateOf(EmojiCategory.RECENTS.emojis) }
    var selectedEmojiCategory by remember { mutableStateOf(EmojiCategory.SMILEYS) }
    var showGifPicker by remember { mutableStateOf(false) }
    var reactionTargetMessage by remember { mutableStateOf<OwnerEntrantMessage?>(null) }
    var lightboxImage by remember { mutableStateOf<Pair<String, String>?>(null) } // url to caption
    var isUploadingImage by remember { mutableStateOf(false) }
    var statusErrorMessage by remember { mutableStateOf<String?>(null) }
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    fun recordRecentEmoji(emoji: String) {
        recentEmojis = (listOf(emoji) + recentEmojis.filterNot { it == emoji }).take(24)
    }

    fun sendMessage(
        type: MessageType,
        text: String = "",
        mediaUrl: String? = null,
        mediaPreviewUrl: String? = null,
        onComplete: () -> Unit = {}
    ) {
        statusErrorMessage = null
        repository.sendDirectMessage(
            ownerId = ownerId,
            ownerName = ownerDisplayName,
            entrantId = entrantId,
            entrantName = entrantDisplayName,
            senderId = effectiveSenderId,
            senderRole = effectiveSenderRole,
            campsiteId = resolvedCampsiteId,
            campsiteName = resolvedCampsiteName,
            reservationId = resolvedReservationId,
            reservationStatus = reservation?.status ?: ReservationStatus.ACTIVE,
            messageType = type,
            messageText = text,
            mediaUrl = mediaUrl,
            mediaPreviewUrl = mediaPreviewUrl
        ) { result ->
            coroutineScope.launch(Dispatchers.Main) {
                try {
                    result.onFailure { error ->
                        statusErrorMessage = error.message ?: "Failed to send message."
                    }
                } finally {
                    onComplete()
                }
            }
        }
    }

    fun handleLocalImageUpload(uri: Uri) {
        isUploadingImage = true
        statusErrorMessage = null
        repository.uploadChatImage(context, uri) { uploadResult ->
            coroutineScope.launch(Dispatchers.Main) {
                uploadResult.onSuccess { downloadUrl ->
                    sendMessage(
                        type = MessageType.IMAGE,
                        text = "",
                        mediaUrl = downloadUrl,
                        mediaPreviewUrl = downloadUrl,
                        onComplete = {
                            isUploadingImage = false
                        }
                    )
                }.onFailure { error ->
                    isUploadingImage = false
                    statusErrorMessage = error.message ?: "Could not upload image."
                }
            }
        }
    }

    // Gallery photo picker launcher
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            handleLocalImageUpload(uri)
        }
    }

    // Camera capture launcher
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUriString?.let { Uri.parse(it) }
        pendingCameraUriString = null
        if (success && uri != null) {
            handleLocalImageUpload(uri)
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val imagesDir = File(context.cacheDir, "images").apply { mkdirs() }
            val photoFile = File.createTempFile("chat_photo_", ".jpg", imagesDir)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                photoFile
            )
            pendingCameraUriString = uri.toString()
            takePictureLauncher.launch(uri)
        }.onFailure { error ->
            statusErrorMessage = error.message ?: "Unable to launch camera."
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            statusErrorMessage = "Camera permission is required to take a photo."
        }
    }

    // Build chronological list items with date divider pills and 5-minute sender grouping
    val listItems = remember(conversationMessages, effectiveSenderId) {
        buildChatListItems(conversationMessages, effectiveSenderId)
    }

    val listState = rememberLazyListState()
    val lastMessageId = conversationMessages.lastOrNull()?.id
    LaunchedEffect(listItems.size, lastMessageId) {
        if (listItems.isNotEmpty()) {
            listState.animateScrollToItem(listItems.lastIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OwnerBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            ChatTopBar(
                otherName = otherName,
                otherRoleLabel = otherRoleLabel,
                otherProfile = otherProfile,
                campsiteName = resolvedCampsiteName,
                reservation = reservation,
                reservationId = resolvedReservationId,
                onBack = onBack
            )

            // Main message list
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (listItems.isEmpty()) {
                    EmptyChatPlaceholder(
                        otherName = otherName,
                        campsiteName = resolvedCampsiteName,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 12.dp,
                            bottom = 16.dp
                        )
                    ) {
                        items(
                            items = listItems,
                            key = { it.stableKey }
                        ) { item ->
                            when (item) {
                                is ChatListItem.DateDivider -> {
                                    DateDividerPill(label = item.label)
                                }

                                is ChatListItem.MessageRow -> {
                                    val msg = item.message
                                    val senderId = msg.effectiveSenderId()
                                    val senderProfile = when (senderId) {
                                        ownerId -> ownerProfile
                                        entrantId -> entrantProfile
                                        else -> currentProfile.takeIf { it.deviceId == senderId }
                                            ?: profiles.firstOrNull { it.deviceId == senderId }
                                    }
                                    val isSenderOwner = msg.senderRole == UserRole.CAMPSITE_OWNER || senderId == ownerId
                                    val senderName = when {
                                        senderProfile?.name?.isNotBlank() == true -> senderProfile.name
                                        isSenderOwner -> ownerDisplayName
                                        else -> entrantDisplayName
                                    }
                                    val senderRoleText = if (isSenderOwner) "Owner" else "Entrant"
                                    val isOwnMessage = senderId == effectiveSenderId

                                    DiscordStyleMessageItem(
                                        message = msg,
                                        senderName = senderName,
                                        senderRoleLabel = senderRoleText,
                                        isSenderOwner = isSenderOwner,
                                        senderProfile = senderProfile,
                                        isOwnMessage = isOwnMessage,
                                        isFirstInGroup = item.isFirstInGroup,
                                        isLastOutgoing = item.isLastOutgoing,
                                        currentUserId = readerId,
                                        gifImageLoader = gifImageLoader,
                                        onLongPress = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            reactionTargetMessage = msg
                                        },
                                        onImageClick = { url ->
                                            lightboxImage = url to msg.messageText
                                        },
                                        onToggleReaction = { emoji ->
                                            repository.toggleMessageReaction(msg.id, emoji, readerId)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Uploading / Error status strip above composer
            AnimatedVisibility(visible = isUploadingImage || statusErrorMessage != null) {
                Surface(
                    color = if (statusErrorMessage != null) SolaceRedSoft else CardSurface,
                    border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isUploadingImage) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = SolaceRed
                            )
                            Text(
                                text = "Uploading photo...",
                                style = MaterialTheme.typography.bodySmall,
                                color = Neutral700,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (statusErrorMessage != null) {
                            Text(
                                text = statusErrorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = SolaceRed,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { statusErrorMessage = null },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss error",
                                    tint = SolaceRed,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Composer Bar
            ChatComposerBar(
                messageText = messageInput,
                otherName = otherName,
                isEmojiPanelOpen = emojiPickerMode == EmojiPickerMode.Composer,
                isUploadingImage = isUploadingImage,
                onMessageChange = { messageInput = it },
                onInputFocused = {
                    if (emojiPickerMode != null) {
                        emojiPickerMode = null
                    }
                },
                onToggleEmojiPanel = {
                    if (emojiPickerMode == EmojiPickerMode.Composer) {
                        emojiPickerMode = null
                    } else {
                        keyboardController?.hide()
                        emojiPickerMode = EmojiPickerMode.Composer
                    }
                },
                onOpenGifPicker = {
                    keyboardController?.hide()
                    emojiPickerMode = null
                    showGifPicker = true
                },
                onPickImage = {
                    emojiPickerMode = null
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onTakePhoto = {
                    emojiPickerMode = null
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        launchCameraCapture()
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                onSend = {
                    val trimmed = messageInput.trim()
                    if (trimmed.isNotEmpty()) {
                        messageInput = ""
                        sendMessage(type = MessageType.TEXT, text = trimmed)
                    }
                }
            )

            // Inline Emoji Picker Panel (Composer or Reaction mode)
            AnimatedVisibility(visible = emojiPickerMode != null) {
                val activeMode = emojiPickerMode
                if (activeMode != null) {
                    InlineEmojiPickerPanel(
                        isReactionMode = activeMode is EmojiPickerMode.Reaction,
                        selectedCategory = selectedEmojiCategory,
                        recentEmojis = recentEmojis,
                        onSelectCategory = { selectedEmojiCategory = it },
                        onClose = { emojiPickerMode = null },
                        onEmojiSelected = { emoji ->
                            recordRecentEmoji(emoji)
                            when (activeMode) {
                                EmojiPickerMode.Composer -> {
                                    messageInput += emoji
                                }
                                is EmojiPickerMode.Reaction -> {
                                    repository.toggleMessageReaction(
                                        messageId = activeMode.messageId,
                                        emoji = emoji,
                                        userId = readerId
                                    )
                                    emojiPickerMode = null
                                }
                            }
                        }
                    )
                }
            }
        }

        // Long-Press Floating Quick-Reaction Overlay
        AnimatedVisibility(
            visible = reactionTargetMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            val target = reactionTargetMessage
            if (target != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { reactionTargetMessage = null },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { /* consume tap inside card */ }
                    ) {
                        // Floating Quick Reaction Pill
                        AnimatedVisibility(
                            visible = true,
                            enter = scaleIn() + fadeIn(),
                            exit = scaleOut() + fadeOut()
                        ) {
                            Surface(
                                shape = RoundedCornerShape(SolaceTokens.RadiusPill),
                                color = CardSurface,
                                border = BorderStroke(1.dp, HairlineBorder),
                                shadowElevation = 8.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    QUICK_REACTIONS.forEach { emoji ->
                                        val alreadyReacted = readerId in (target.reactions[emoji] ?: emptyList())
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(if (alreadyReacted) SolaceRedSoft else Color.Transparent)
                                                .clickable {
                                                    recordRecentEmoji(emoji)
                                                    repository.toggleMessageReaction(target.id, emoji, readerId)
                                                    reactionTargetMessage = null
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(text = emoji, fontSize = 22.sp)
                                        }
                                    }

                                    // '+' button opens full emoji picker in reaction mode
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Neutral100)
                                            .clickable {
                                                val targetId = target.id
                                                reactionTargetMessage = null
                                                keyboardController?.hide()
                                                emojiPickerMode = EmojiPickerMode.Reaction(targetId)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = "More reactions",
                                            tint = Neutral900,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Compact snippet of selected message
                        Surface(
                            shape = RoundedCornerShape(SolaceTokens.RadiusLG),
                            color = CardSurface,
                            border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder),
                            shadowElevation = 4.dp,
                            modifier = Modifier.widthIn(max = 300.dp)
                        ) {
                            val previewText = when (target.messageType) {
                                MessageType.TEXT -> target.messageText
                                MessageType.GIF -> "GIF${target.messageText.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}"
                                MessageType.IMAGE -> "Photo attachment"
                            }
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.bodySmall,
                                color = Neutral700,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Klipy GIF Picker ModalBottomSheet
    if (showGifPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showGifPicker = false },
            sheetState = sheetState,
            containerColor = CardSurface,
            shape = RoundedCornerShape(topStart = SolaceTokens.RadiusSheet, topEnd = SolaceTokens.RadiusSheet)
        ) {
            KlipyGifPickerContent(
                customerId = readerId,
                gifImageLoader = gifImageLoader,
                onSelectGif = { gif ->
                    showGifPicker = false
                    sendMessage(
                        type = MessageType.GIF,
                        text = gif.title,
                        mediaUrl = gif.fullUrl,
                        mediaPreviewUrl = gif.previewUrl
                    )
                },
                onDismiss = { showGifPicker = false }
            )
        }
    }

    // Full-Screen Image Lightbox Dialog
    lightboxImage?.let { (imageUrl, caption) ->
        ImageLightboxDialog(
            imageUrl = imageUrl,
            caption = caption,
            onDismiss = { lightboxImage = null }
        )
    }
}

@Composable
private fun ChatTopBar(
    otherName: String,
    otherRoleLabel: String,
    otherProfile: Profile?,
    campsiteName: String,
    reservation: Reservation?,
    reservationId: String,
    onBack: () -> Unit
) {
    val isOtherOwner = otherRoleLabel == "Owner"
    val subtitleParts = buildList {
        if (campsiteName.isNotBlank()) add(campsiteName)
        if (reservation != null) {
            val statusLabel = reservation.status.name.lowercase()
                .replaceFirstChar { it.uppercase() }
            val dateRange = when {
                reservation.bookedDates.size > 1 ->
                    "${reservation.bookedDates.first()} – ${reservation.bookedDates.last()}"
                reservation.bookedDates.size == 1 -> reservation.bookedDates.first()
                else -> ""
            }
            if (dateRange.isNotBlank()) {
                add("$statusLabel · $dateRange")
            } else {
                add("Reservation #$reservationId ($statusLabel)")
            }
        } else if (reservationId.isNotBlank()) {
            add("Reservation #${reservationId.take(10)}")
        }
    }

    Surface(
        color = CardSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Neutral900
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                UserAvatarCircle(
                    name = otherName,
                    imageUrl = otherProfile?.profileImageUrl,
                    isOwner = isOtherOwner,
                    size = 40.dp
                )

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = otherName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Neutral900,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        RoleBadgePill(
                            roleLabel = otherRoleLabel,
                            isOwner = isOtherOwner
                        )
                    }

                    if (subtitleParts.isNotEmpty()) {
                        Text(
                            text = subtitleParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = Neutral500,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            SolaceDivider()
        }
    }
}

@Composable
private fun UserAvatarCircle(
    name: String,
    imageUrl: String?,
    isOwner: Boolean,
    size: Dp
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
            .size(size)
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
                fontSize = if (size >= 38.dp) 14.sp else 12.sp
            )
        }
    }
}

@Composable
private fun RoleBadgePill(
    roleLabel: String,
    isOwner: Boolean
) {
    val bgColor = if (isOwner) SolaceRedSoft else StatusUpcomingBg
    val fgColor = if (isOwner) SolaceRed else StatusUpcomingBlue

    Surface(
        shape = RoundedCornerShape(SolaceTokens.RadiusSM),
        color = bgColor
    ) {
        Text(
            text = roleLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun DateDividerPill(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(SolaceTokens.RadiusPill),
            color = CardSurface,
            border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Neutral600,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun DiscordStyleMessageItem(
    message: OwnerEntrantMessage,
    senderName: String,
    senderRoleLabel: String,
    isSenderOwner: Boolean,
    senderProfile: Profile?,
    isOwnMessage: Boolean,
    isFirstInGroup: Boolean,
    isLastOutgoing: Boolean,
    currentUserId: String,
    gifImageLoader: ImageLoader,
    onLongPress: () -> Unit,
    onImageClick: (String) -> Unit,
    onToggleReaction: (String) -> Unit
) {
    val context = LocalContext.current
    val formattedTime = remember(message.timestampMillis) {
        formatMessageTime(message.timestampMillis)
    }

    val bubbleContainerColor = if (isOwnMessage) Color(0xFFFFF8FA) else CardSurface
    val bubbleBorderColor = if (isOwnMessage) SolaceRed.copy(alpha = 0.22f) else HairlineBorder

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirstInGroup) 12.dp else 3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            if (isFirstInGroup) {
                UserAvatarCircle(
                    name = senderName,
                    imageUrl = senderProfile?.profileImageUrl,
                    isOwner = isSenderOwner,
                    size = 36.dp
                )
            } else {
                Spacer(modifier = Modifier.width(36.dp))
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isFirstInGroup) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = senderName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Neutral900,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        RoleBadgePill(
                            roleLabel = senderRoleLabel,
                            isOwner = isSenderOwner
                        )
                        Text(
                            text = formattedTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = Neutral500
                        )
                    }
                }

                // Message Body (supports long-press for reactions on every message)
                when (message.messageType) {
                    MessageType.TEXT -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = bubbleContainerColor,
                            border = BorderStroke(SolaceTokens.HairlineWidth, bubbleBorderColor),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = onLongPress
                                )
                        ) {
                            Text(
                                text = message.messageText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Neutral900,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    MessageType.GIF -> {
                        val gifUrl = message.mediaUrl?.takeIf { it.isNotBlank() }
                            ?: message.mediaPreviewUrl.orEmpty()
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CardSurface,
                            border = BorderStroke(SolaceTokens.HairlineWidth, bubbleBorderColor),
                            modifier = Modifier
                                .widthIn(max = 240.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = onLongPress
                                )
                        ) {
                            Box {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(gifUrl)
                                        .crossfade(true)
                                        .build(),
                                    imageLoader = gifImageLoader,
                                    contentDescription = message.messageText.ifBlank { "Animated GIF" },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 120.dp, max = 210.dp)
                                        .background(Neutral100)
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color.Black.copy(alpha = 0.55f),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                ) {
                                    Text(
                                        text = "GIF",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    MessageType.IMAGE -> {
                        val imageUrl = message.mediaUrl?.takeIf { it.isNotBlank() }
                            ?: message.mediaPreviewUrl.orEmpty()
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CardSurface,
                            border = BorderStroke(SolaceTokens.HairlineWidth, bubbleBorderColor),
                            modifier = Modifier
                                .widthIn(max = 240.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (imageUrl.isNotBlank()) onImageClick(imageUrl)
                                    },
                                    onLongClick = onLongPress
                                )
                        ) {
                            Column {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(imageUrl)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = message.messageText.ifBlank { "Photo message" },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 140.dp, max = 230.dp)
                                        .background(Neutral100)
                                )
                                if (message.messageText.isNotBlank()) {
                                    Text(
                                        text = message.messageText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Neutral900,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Reaction chips directly beneath message
                val activeReactions = message.reactions.filterValues { it.isNotEmpty() }
                if (activeReactions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        activeReactions.forEach { (emoji, users) ->
                            val isSelected = currentUserId in users
                            Surface(
                                shape = RoundedCornerShape(SolaceTokens.RadiusPill),
                                color = if (isSelected) SolaceRedSoft else CardSurface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) SolaceRed else HairlineBorder
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(SolaceTokens.RadiusPill))
                                    .clickable { onToggleReaction(emoji) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(text = emoji, fontSize = 13.sp)
                                    Text(
                                        text = users.size.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSelected) SolaceRed else Neutral700
                                    )
                                }
                            }
                        }
                    }
                }

                // Delivery status on the latest outgoing message
                if (isLastOutgoing) {
                    val (statusText, statusColor) = when (message.status) {
                        MessageDeliveryStatus.SENT -> "Sent" to Neutral500
                        MessageDeliveryStatus.DELIVERED -> "Delivered" to Neutral600
                        MessageDeliveryStatus.READ -> "✓✓ Read" to SolaceRed
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (message.status == MessageDeliveryStatus.READ) FontWeight.SemiBold else FontWeight.Medium,
                        color = statusColor,
                        modifier = Modifier.padding(top = 1.dp, start = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyChatPlaceholder(
    otherName: String,
    campsiteName: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(SolaceTokens.RadiusXL),
        color = CardSurface,
        border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "🏕️",
                fontSize = 36.sp
            )
            Text(
                text = "Start chatting with $otherName",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Neutral900,
                textAlign = TextAlign.Center
            )
            val description = if (campsiteName.isNotBlank()) {
                "Ask questions or share updates about $campsiteName. You can send messages, emojis, GIFs, or photos."
            } else {
                "Send a message, emoji, GIF, or photo to get the conversation started."
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = Neutral500,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ChatComposerBar(
    messageText: String,
    otherName: String,
    isEmojiPanelOpen: Boolean,
    isUploadingImage: Boolean,
    onMessageChange: (String) -> Unit,
    onInputFocused: () -> Unit,
    onToggleEmojiPanel: () -> Unit,
    onOpenGifPicker: () -> Unit,
    onPickImage: () -> Unit,
    onTakePhoto: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        color = CardSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            SolaceDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // 1. Emoji Icon Button
                IconButton(
                    onClick = onToggleEmojiPanel,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (isEmojiPanelOpen) SolaceRedSoft else Color.Transparent)
                ) {
                    Icon(
                        imageVector = Icons.Default.SentimentSatisfiedAlt,
                        contentDescription = "Toggle emoji picker",
                        tint = if (isEmojiPanelOpen) SolaceRed else Neutral600,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 2. GIF Badge Button
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Neutral100,
                    border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder),
                    modifier = Modifier
                        .height(34.dp)
                        .width(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenGifPicker)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "GIF",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Neutral700,
                            letterSpacing = 0.4.sp
                        )
                    }
                }

                // Center: Multi-line Rounded Input
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Neutral50,
                    border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 36.dp, max = 110.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (messageText.isEmpty()) {
                            Text(
                                text = "Message $otherName...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Neutral400,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = messageText,
                            onValueChange = onMessageChange,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Neutral900),
                            cursorBrush = SolidColor(SolaceRed),
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    if (state.isFocused) onInputFocused()
                                }
                        )
                    }
                }

                // 3. Attach Picture (Gallery) Button
                IconButton(
                    onClick = onPickImage,
                    enabled = !isUploadingImage,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = "Attach picture",
                        tint = if (isUploadingImage) Neutral400 else Neutral600,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 4. Camera Button
                IconButton(
                    onClick = onTakePhoto,
                    enabled = !isUploadingImage,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = "Take photo",
                        tint = if (isUploadingImage) Neutral400 else Neutral600,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 5. Send Button (appears when text is non-blank)
                val canSend = messageText.isNotBlank()
                AnimatedVisibility(visible = canSend) {
                    Surface(
                        shape = CircleShape,
                        color = SolaceRed,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onSend)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send message",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineEmojiPickerPanel(
    isReactionMode: Boolean,
    selectedCategory: EmojiCategory,
    recentEmojis: List<String>,
    onSelectCategory: (EmojiCategory) -> Unit,
    onClose: () -> Unit,
    onEmojiSelected: (String) -> Unit
) {
    val displayedEmojis = if (selectedCategory == EmojiCategory.RECENTS) {
        recentEmojis
    } else {
        selectedCategory.emojis
    }

    Surface(
        color = CardSurface,
        modifier = Modifier
            .fillMaxWidth()
            .height(250.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SolaceDivider()

            if (isReactionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Choose a reaction",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = SolaceRed
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close reaction picker",
                            tint = Neutral600,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Category Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EmojiCategory.entries.forEach { category ->
                    val selected = category == selectedCategory
                    Surface(
                        shape = RoundedCornerShape(SolaceTokens.RadiusPill),
                        color = if (selected) SolaceRedSoft else Neutral100,
                        border = if (selected) BorderStroke(1.dp, SolaceRed) else null,
                        modifier = Modifier
                            .clip(RoundedCornerShape(SolaceTokens.RadiusPill))
                            .clickable { onSelectCategory(category) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(text = category.icon, fontSize = 13.sp)
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) SolaceRed else Neutral700
                            )
                        }
                    }
                }
            }

            SolaceDivider()

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 44.dp),
                contentPadding = PaddingValues(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(displayedEmojis, key = { "${selectedCategory.name}_$it" }) { emoji ->
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onEmojiSelected(emoji) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = emoji, fontSize = 24.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun KlipyGifPickerContent(
    customerId: String,
    gifImageLoader: ImageLoader,
    onSelectGif: (com.example.solace_temp.data.KlipyGifItem) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var gifs by remember { mutableStateOf<List<com.example.solace_temp.data.KlipyGifItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryToken by remember { mutableStateOf(0) }

    LaunchedEffect(searchQuery, retryToken) {
        if (searchQuery.isNotBlank()) {
            delay(350.milliseconds)
        }
        isLoading = true
        errorMessage = null
        val result = withContext(Dispatchers.IO) {
            if (searchQuery.isBlank()) {
                KlipyGifClient.fetchTrendingGifs(customerId = customerId)
            } else {
                KlipyGifClient.searchGifs(query = searchQuery, customerId = customerId)
            }
        }
        result.onSuccess { items ->
            gifs = items
            errorMessage = null
        }.onFailure { error ->
            gifs = emptyList()
            errorMessage = error.message ?: "Unable to load GIFs from KLIPY."
        }
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 380.dp, max = 560.dp)
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Send a GIF",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Neutral900
                )
                Surface(
                    shape = RoundedCornerShape(SolaceTokens.RadiusSM),
                    color = SolaceRedSoft
                ) {
                    Text(
                        text = "KLIPY",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = SolaceRed,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            TextButton(onClick = onDismiss) {
                Text("Close", color = Neutral600)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search KLIPY", color = Neutral400) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search KLIPY",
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
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SolaceRed,
                unfocusedBorderColor = HairlineBorder,
                focusedContainerColor = Neutral50,
                unfocusedContainerColor = Neutral50
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(10.dp))

        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(color = SolaceRed)
                        Text(
                            text = if (searchQuery.isBlank()) "Loading trending GIFs..." else "Searching KLIPY...",
                            style = MaterialTheme.typography.bodySmall,
                            color = Neutral500
                        )
                    }
                }
            }

            errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SolaceRed,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = { retryToken++ },
                            colors = ButtonDefaults.buttonColors(containerColor = SolaceRed)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                }
            }

            gifs.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No GIFs found for \"$searchQuery\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Neutral500,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(gifs, key = { it.id }) { gif ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Neutral100,
                            border = BorderStroke(SolaceTokens.HairlineWidth, HairlineBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.25f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectGif(gif) }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(gif.previewUrl)
                                    .crossfade(true)
                                    .build(),
                                imageLoader = gifImageLoader,
                                contentDescription = gif.title.ifBlank { "KLIPY GIF" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "Powered by KLIPY",
            style = MaterialTheme.typography.labelSmall,
            color = Neutral400,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ImageLightboxDialog(
    imageUrl: String,
    caption: String,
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
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(imageUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = caption.ifBlank { "Full-screen chat photo" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .align(Alignment.Center)
            )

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
                        contentDescription = "Close full-screen photo",
                        tint = Color.White
                    )
                }
            }

            if (caption.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScrimDark,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(20.dp)
                ) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

private fun buildChatListItems(
    messages: List<OwnerEntrantMessage>,
    currentSenderId: String
): List<ChatListItem> {
    if (messages.isEmpty()) return emptyList()

    val lastOutgoingId = messages.lastOrNull { it.effectiveSenderId() == currentSenderId }?.id
    val items = ArrayList<ChatListItem>(messages.size + 4)

    var previousDayKey: String? = null
    var previousMsg: OwnerEntrantMessage? = null

    for (msg in messages) {
        val dayKey = dayKeyForTimestamp(msg.timestampMillis)
        val newDay = dayKey != previousDayKey
        if (newDay) {
            items.add(
                ChatListItem.DateDivider(
                    stableKey = "divider_$dayKey",
                    label = formatDateDividerLabel(msg.timestampMillis)
                )
            )
            previousDayKey = dayKey
        }

        val prev = previousMsg
        val isFirstInGroup = newDay ||
            prev == null ||
            prev.effectiveSenderId() != msg.effectiveSenderId() ||
            (msg.timestampMillis - prev.timestampMillis) > GROUP_THRESHOLD_MILLIS

        items.add(
            ChatListItem.MessageRow(
                stableKey = msg.id.ifBlank { "msg_${msg.timestampMillis}_${items.size}" },
                message = msg,
                isFirstInGroup = isFirstInGroup,
                isLastOutgoing = msg.id.isNotBlank() && msg.id == lastOutgoingId
            )
        )
        previousMsg = msg
    }

    return items
}

private fun dayKeyForTimestamp(timestampMillis: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
    return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
}

private fun formatDateDividerLabel(timestampMillis: Long): String {
    val target = Calendar.getInstance().apply { timeInMillis = timestampMillis }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }

    return when {
        target.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
            target.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) -> "Today"

        target.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
            target.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR) -> "Yesterday"

        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestampMillis))
    }
}

private fun formatMessageTime(timestampMillis: Long): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestampMillis))
