package com.example.solace_temp.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.REVIEW_TEXT_LIMIT

@Composable
internal fun CampsiteReviewForm(repository: AppRepository, siteId: String, alreadyPosted: Boolean) {
    var stars by rememberSaveable { mutableStateOf(0) }
    var draft by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var posting by remember { mutableStateOf(false) }
    var posted by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            photo = uri
            error = null
        }
    }

    if (alreadyPosted || posted) {
        Text(if (posted) "Review published." else "You’ve already reviewed this campsite.")
        return
    }

    Text("Post a review", style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (1..5).forEach { score ->
            FilterChip(
                selected = stars == score,
                onClick = { stars = score },
                enabled = !posting,
                label = { Text(score.toString()) }
            )
        }
    }
    Text(if (stars == 0) "Choose a star rating" else "$stars out of 5 stars")
    OutlinedTextField(
        value = draft,
        onValueChange = { draft = it },
        enabled = !posting,
        isError = draft.length > REVIEW_TEXT_LIMIT,
        label = { Text("Review (optional)") },
        supportingText = { Text("${draft.length}/$REVIEW_TEXT_LIMIT characters") },
        modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !posting, onClick = { picker.launch(arrayOf("image/*")) }) {
            Text(if (photo == null) "Add photo (up to 5 MB)" else "Change photo")
        }
        if (photo != null) {
            TextButton(enabled = !posting, onClick = { photo = null }) { Text("Remove photo") }
        }
    }
    Button(
        enabled = !posting && stars in 1..5 && draft.length <= REVIEW_TEXT_LIMIT,
        onClick = {
            posting = true
            error = null
            repository.postReview(siteId, stars, draft, photo) { result ->
                posting = false
                if (result.isSuccess) {
                    posted = true
                    stars = 0
                    draft = ""
                    photo = null
                } else {
                    error = result.exceptionOrNull()?.localizedMessage ?: "Could not publish your review. Try again."
                }
            }
        }
    ) { Text(if (posting) "Publishing…" else "Publish review") }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
