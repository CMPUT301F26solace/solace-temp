package com.example.solace_temp.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.models.Profile

@Composable
internal fun ProfilePhoto(
    repository: AppRepository,
    profile: Profile,
    busy: Boolean,
    enabled: Boolean,
    onBusyChange: (Boolean) -> Unit
) {
    var feedback by remember(profile.deviceId) { mutableStateOf<String?>(null) }
    var imageLoadFailed by remember(profile.profileImageUrl) { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            feedback = null
            onBusyChange(true)
            repository.setProfilePhoto(uri) { result ->
                feedback = if (result.isSuccess) {
                    "Photo saved."
                } else {
                    result.exceptionOrNull()?.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Could not save your photo. Try again."
                }
                onBusyChange(false)
            }
        }
    }
    val hasPhoto = !profile.profileImageUrl.isNullOrBlank()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                if (hasPhoto && !imageLoadFailed) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(profile.profileImageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Profile photo",
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = ContentScale.Crop,
                        onSuccess = { imageLoadFailed = false },
                        onError = { imageLoadFailed = true }
                    )
                } else {
                    Text(profile.name.trim().take(1).uppercase().ifEmpty { "?" })
                }
            }
        }
        Column {
            OutlinedButton(
                enabled = enabled && !busy,
                onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            ) {
                Text(if (hasPhoto) "Change photo" else "Add photo")
            }
            if (hasPhoto) {
                TextButton(enabled = enabled && !busy, onClick = {
                    feedback = null
                    onBusyChange(true)
                    repository.setProfilePhoto(null) { result ->
                        feedback = if (result.isSuccess) {
                            "Photo removed."
                        } else {
                            result.exceptionOrNull()?.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "Could not remove your photo. Try again."
                        }
                        onBusyChange(false)
                    }
                }) { Text("Remove photo") }
            }
        }
    }
    if (busy) Text("Saving photo…")
    feedback?.let { Text(it) }
}
