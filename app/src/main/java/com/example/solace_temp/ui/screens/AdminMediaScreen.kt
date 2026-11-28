/**
 * AdminMediaScreen.kt
 *
 * Purpose: Provides a dedicated administrative media moderation screen for browsing,
 * inspecting context, and purging uploaded images (campsite images, profile avatars) across the platform.
 * Implements access restriction, context metadata display, modal confirmation prompts,
 * search/filter controls, and empty-state feedback handling.
 */
package com.example.solace_temp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.models.MediaEntityType
import com.example.solace_temp.models.UploadedMediaAsset
import com.example.solace_temp.models.UserRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminMediaScreen(
    repository: AppRepository,
    onBack: () -> Unit = {}
) {
    val profile by repository.currentProfile.collectAsState()
    val mediaAssets by repository.uploadedMediaAssets.collectAsState(initial = emptyList())

    var searchQuery by remember { mutableStateOf("") }
    var selectedTypeFilter by remember { mutableStateOf<MediaEntityType?>(null) }
    var assetToRemove by remember { mutableStateOf<UploadedMediaAsset?>(null) }
    var removalReason by remember { mutableStateOf("") }
    var removalFeedback by remember { mutableStateOf<String?>(null) }

    val isAuthorizedAdmin = profile.isAdmin || profile.role == UserRole.ADMIN

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Uploaded Media Directory") },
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
                    .testTag("admin_media_access_denied"),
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
                    }
                }
            }
            return@Scaffold
        }

        // Filter media assets by search query and type filter
        val filteredAssets = remember(mediaAssets, searchQuery, selectedTypeFilter) {
            mediaAssets.filter { asset ->
                val matchesQuery = searchQuery.isBlank() ||
                    asset.entityName.contains(searchQuery, ignoreCase = true) ||
                    asset.entityId.contains(searchQuery, ignoreCase = true) ||
                    asset.ownerId.contains(searchQuery, ignoreCase = true)

                val matchesType = selectedTypeFilter == null || asset.entityType == selectedTypeFilter

                matchesQuery && matchesType
            }.sortedByDescending { it.timestampMillis }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Visual Removal Confirmation Feedback Banner
            removalFeedback?.let { feedback ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth().testTag("image_removal_feedback")
                ) {
                    Text(
                        text = feedback,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Search Bar Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_media_search"),
                placeholder = { Text("Search by campsite name, user, ID, or keywords...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )

            // Entity Type Filter Chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Media Type:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilterChip(
                    selected = selectedTypeFilter == null,
                    onClick = { selectedTypeFilter = null },
                    label = { Text("All Assets") },
                    modifier = Modifier.testTag("filter_media_type_all")
                )
                FilterChip(
                    selected = selectedTypeFilter == MediaEntityType.CAMPSITE_IMAGE,
                    onClick = { selectedTypeFilter = if (selectedTypeFilter == MediaEntityType.CAMPSITE_IMAGE) null else MediaEntityType.CAMPSITE_IMAGE },
                    label = { Text("Campsite Cover Images") },
                    modifier = Modifier.testTag("filter_media_type_CAMPSITE_IMAGE")
                )
                FilterChip(
                    selected = selectedTypeFilter == MediaEntityType.PROFILE_AVATAR,
                    onClick = { selectedTypeFilter = if (selectedTypeFilter == MediaEntityType.PROFILE_AVATAR) null else MediaEntityType.PROFILE_AVATAR },
                    label = { Text("Profile Avatars") },
                    modifier = Modifier.testTag("filter_media_type_PROFILE_AVATAR")
                )
            }

            Text(
                text = "Showing ${filteredAssets.size} uploaded media assets",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Media Directory List or Empty State Feedback
            if (filteredAssets.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .testTag("admin_media_empty_state"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = "No Images",
                            tint = Color.Gray,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = "No uploaded media assets found across the platform.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.Gray,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredAssets, key = { it.id }) { asset ->
                        MediaAssetCard(
                            asset = asset,
                            onRemoveClick = {
                                removalReason = ""
                                assetToRemove = asset
                            }
                        )
                    }
                }
            }
        }
    }

    // Modal Confirmation Dialog Before Deletion Proceeds
    assetToRemove?.let { asset ->
        AlertDialog(
            onDismissRequest = { assetToRemove = null },
            title = { Text("Confirm Image Removal", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Are you sure you want to permanently remove this uploaded image from '${asset.entityName}' (ID: ${asset.entityId})?",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "System moderation will execute the following actions:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text("• Image file will be unlinked and purged from cloud storage.", style = MaterialTheme.typography.bodySmall)
                    Text("• Corresponding entity record will revert to standard system placeholder graphic.", style = MaterialTheme.typography.bodySmall)
                    Text("• Views will update immediately across the app without broken image links.", style = MaterialTheme.typography.bodySmall)
                    Text("• Administrative moderation event will be recorded in audit logs.", style = MaterialTheme.typography.bodySmall)

                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = removalReason,
                        onValueChange = { removalReason = it },
                        label = { Text("Reason for removal (optional)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("image_removal_reason_input"),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetAsset = asset
                        assetToRemove = null
                        repository.removeImageAsAdmin(
                            adminId = profile.deviceId,
                            adminName = profile.name,
                            entityId = targetAsset.entityId,
                            entityType = targetAsset.entityType,
                            reason = removalReason
                        ) { result ->
                            result.fold(
                                onSuccess = {
                                    removalFeedback = "Image for '${targetAsset.entityName}' was successfully removed and reverted to default placeholder."
                                },
                                onFailure = { err ->
                                    removalFeedback = "Error removing image: ${err.localizedMessage}"
                                }
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_remove_image")
                ) {
                    Text("Purge & Remove Image")
                }
            },
            dismissButton = {
                TextButton(onClick = { assetToRemove = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MediaAssetCard(
    asset: UploadedMediaAsset,
    onRemoveClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("media_asset_card_${asset.id}")
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Image Preview Container with fallback
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (asset.imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = asset.imageUrl,
                        contentDescription = "Uploaded Media Image",
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.LightGray, shape = RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Image, contentDescription = "Placeholder", tint = Color.Gray, modifier = Modifier.size(40.dp))
                        Text("No Image Asset", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }
            }

            // Entity & Context Metadata
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (asset.entityType == MediaEntityType.CAMPSITE_IMAGE) "Campsite: ${asset.entityName}" else "User Profile: ${asset.entityName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Entity ID: ${asset.entityId} · Owner: ${asset.ownerId}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = asset.entityType.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Uploaded: ${formatTimestamp(asset.timestampMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )

                // Destructive Action: Remove Image Button
                Button(
                    onClick = onRemoveClick,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("remove_image_${asset.id}")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove Image", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Remove Image")
                }
            }
        }
    }
}

private fun formatTimestamp(timestampMillis: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return sdf.format(Date(timestampMillis))
}
