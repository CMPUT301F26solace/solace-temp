package com.example.solace_temp.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.ratingVisit

@Composable
internal fun CampsiteRatingForm(repository: AppRepository, campsiteId: String) {
    val profile by repository.currentProfile.collectAsState()
    val reservations by repository.reservations.collectAsState()
    if (ratingVisit(profile, campsiteId, reservations) == null) return

    key(repository, campsiteId, profile.deviceId) {
        var selected by remember { mutableStateOf<Int?>(null) }
        var saved by remember { mutableStateOf<Int?>(null) }
        var loading by remember { mutableStateOf(true) }
        var saving by remember { mutableStateOf(false) }
        var feedback by remember { mutableStateOf("") }

        LaunchedEffect(Unit) {
            repository.readMyRating(campsiteId) { result ->
                result.onSuccess { saved = it; selected = it }
                    .onFailure { feedback = "Could not load your previous rating." }
                loading = false
            }
        }

        Column {
            Text(saved?.let { "Your rating: $it out of 5 stars" } ?: "Rate your stay")
            Row {
                (1..5).forEach { stars ->
                    FilterChip(
                        selected = selected == stars,
                        enabled = !loading && !saving,
                        onClick = { selected = stars; feedback = "" },
                        label = { Text(stars.toString()) }
                    )
                }
            }
            Button(
                enabled = !loading && !saving && selected != null && selected != saved,
                onClick = {
                    val score = selected ?: return@Button
                    saving = true
                    feedback = ""
                    repository.submitMyRating(campsiteId, score) { result ->
                        saving = false
                        result.onSuccess {
                            saved = score
                            feedback = "Your rating was recorded."
                        }.onFailure { feedback = it.localizedMessage ?: "Could not save your rating. Try again." }
                    }
                }
            ) { Text(if (saving) "Saving…" else if (saved == null) "Submit rating" else "Update rating") }
            if (feedback.isNotEmpty()) Text(feedback)
        }
    }
}
