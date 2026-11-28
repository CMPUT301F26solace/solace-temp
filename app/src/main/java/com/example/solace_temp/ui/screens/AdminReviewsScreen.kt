/**
 * AdminReviewsScreen.kt
 *
 * Purpose: Provides an administrative rating & review moderation view (US 03.10.01, US 03.09.01).
 * Displays grouped campsite ratings and reviews with context, search/filtering, modal confirmation
 * requiring a policy violation reason, automatic average rating recalculation, soft-delete archiving,
 * audit trail recording, and visual success confirmation feedback.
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
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.models.CampsiteReview
import com.example.solace_temp.models.UserRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminReviewsScreen(
    repository: AppRepository,
    onBack: () -> Unit = {}
) {
    val profile by repository.currentProfile.collectAsState()
    val allReviews by repository.campsiteReviews.collectAsState(initial = emptyList())

    var searchQuery by remember { mutableStateOf("") }
    var selectedRatingFilter by remember { mutableStateOf<Int?>(null) }
    var reviewToRemove by remember { mutableStateOf<CampsiteReview?>(null) }
    var removalReason by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var removalFeedback by remember { mutableStateOf<String?>(null) }

    val isAuthorizedAdmin = profile.isAdmin || profile.role == UserRole.ADMIN

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rating & Review Moderation") },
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
                    .testTag("admin_reviews_access_denied"),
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

        // Filter active (non-removed) reviews by search query and rating filter
        val activeReviews = remember(allReviews, searchQuery, selectedRatingFilter) {
            allReviews.filter { rev ->
                !rev.isRemoved &&
                (searchQuery.isBlank() ||
                    rev.campsiteName.contains(searchQuery, ignoreCase = true) ||
                    rev.authorName.contains(searchQuery, ignoreCase = true) ||
                    rev.authorId.contains(searchQuery, ignoreCase = true) ||
                    rev.reviewText.contains(searchQuery, ignoreCase = true)) &&
                (selectedRatingFilter == null || rev.rating.toInt() == selectedRatingFilter)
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
            // Visual Confirmation Feedback Banner
            removalFeedback?.let { feedback ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth().testTag("review_removal_feedback")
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
                    .testTag("admin_review_search"),
                placeholder = { Text("Search by campsite, author, review text...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )

            // Rating Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Rating Filter:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilterChip(
                    selected = selectedRatingFilter == null,
                    onClick = { selectedRatingFilter = null },
                    label = { Text("All Ratings") },
                    modifier = Modifier.testTag("filter_rating_all")
                )
                listOf(1, 2, 3, 4, 5).forEach { star ->
                    FilterChip(
                        selected = selectedRatingFilter == star,
                        onClick = { selectedRatingFilter = if (selectedRatingFilter == star) null else star },
                        label = { Text("★ $star") },
                        modifier = Modifier.testTag("filter_rating_$star")
                    )
                }
            }

            Text(
                text = "Showing ${activeReviews.size} active campsite ratings & reviews",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Reviews Directory List or Empty State Feedback
            if (activeReviews.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .testTag("admin_reviews_empty_state"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.RateReview,
                            contentDescription = "No Reviews",
                            tint = Color.Gray,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = "No campsite ratings or reviews found.",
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
                    items(activeReviews, key = { it.id }) { review ->
                        ReviewCard(
                            review = review,
                            onRemoveClick = {
                                removalReason = ""
                                validationError = null
                                reviewToRemove = review
                            }
                        )
                    }
                }
            }
        }
    }

    // Modal Confirmation Dialog Requiring Stated Policy Violation Reason
    reviewToRemove?.let { rev ->
        AlertDialog(
            onDismissRequest = {
                reviewToRemove = null
                validationError = null
            },
            title = { Text("Confirm Rating & Review Removal", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Are you sure you want to remove the rating (★ ${rev.rating}) and review from '${rev.campsiteName}'?",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "System moderation will execute the following actions:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text("• Both rating and review will be removed from public view (grouped together).", style = MaterialTheme.typography.bodySmall)
                    Text("• Campsite's average rating and total rating count will automatically recalculate.", style = MaterialTheme.typography.bodySmall)
                    Text("• Administrative action will be recorded in audit logs.", style = MaterialTheme.typography.bodySmall)

                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = removalReason,
                        onValueChange = {
                            removalReason = it
                            validationError = null
                        },
                        label = { Text("Stated Policy Violation Reason (Required)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("review_violation_reason_input"),
                        singleLine = true
                    )

                    validationError?.let { err ->
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("review_violation_error")
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (removalReason.isBlank()) {
                            validationError = "A stated policy violation reason is required."
                            return@Button
                        }

                        val targetRev = rev
                        reviewToRemove = null
                        validationError = null

                        repository.removeCampsiteRatingReviewAsAdmin(
                            adminId = profile.deviceId,
                            adminName = profile.name,
                            reviewId = targetRev.id,
                            reason = removalReason
                        ) { result ->
                            result.fold(
                                onSuccess = {
                                    removalFeedback = "Rating & review for '${targetRev.campsiteName}' successfully removed. Campsite average rating updated."
                                },
                                onFailure = { err ->
                                    removalFeedback = "Error removing review: ${err.localizedMessage}"
                                }
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_remove_review")
                ) {
                    Text("Remove Rating & Review")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    reviewToRemove = null
                    validationError = null
                }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ReviewCard(
    review: CampsiteReview,
    onRemoveClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("review_card_${review.id}")
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Context Header: Campsite Name & Star Rating Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "📍 ${review.campsiteName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFFFF8E1)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Star, contentDescription = "Rating", tint = Color(0xFFFFB300), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${review.rating}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFE65100)
                        )
                    }
                }
            }

            // Author metadata
            Text(
                text = "Author: ${review.authorName.ifBlank { review.authorId }} (ID: ${review.authorId})",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )

            // Grouped Review Text
            if (review.reviewText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "\"${review.reviewText}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatTimestamp(review.timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )

                // Destructive Action: Remove Rating & Review Button
                Button(
                    onClick = onRemoveClick,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("remove_review_${review.id}")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove Rating & Review", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Remove Rating & Review")
                }
            }
        }
    }
}

private fun formatTimestamp(timestampMillis: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return sdf.format(Date(timestampMillis))
}
