/**
 * CampsiteListScreen.kt
 * 
 * Purpose: Composable screen rendering the list of available campsites with search, filter, and tag chips for entrants and admins.
 * 
 * Issues / Outstanding Issues:
 * - Advanced multi-criteria filters combine iteratively on the current in-memory flow.
 */
package com.example.solace_temp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.CampsiteFilter
import com.example.solace_temp.ui.theme.CardSurface
import com.example.solace_temp.ui.theme.HairlineBorder
import com.example.solace_temp.ui.theme.Neutral500
import com.example.solace_temp.ui.theme.Neutral600
import com.example.solace_temp.ui.theme.Neutral700
import com.example.solace_temp.ui.theme.Neutral900
import com.example.solace_temp.ui.theme.OwnerBackground
import com.example.solace_temp.ui.theme.SolaceCardShape
import com.example.solace_temp.ui.theme.SolaceDivider
import com.example.solace_temp.ui.theme.SolaceRed
import com.example.solace_temp.ui.theme.SolaceTokens
import com.example.solace_temp.ui.theme.TabularText
import com.example.solace_temp.ui.theme.solaceCardBorder
import com.example.solace_temp.ui.theme.solaceCardColors
import com.example.solace_temp.ui.theme.solaceCardElevation

// =========================================================================
// CAMPSITE LIST SCREEN (Used by Entrant Search & Owner My Campsites)
// =========================================================================
/**
 * Composable screen to display a list of campsites with location, date, and guest filters.
 *
 * @param title The title text for this screen.
 * @param repository The data repository for fetching campsite data.
 * @param onSelectCampsite Callback invoked when a campsite is tapped, receiving the campsite ID.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampsiteListScreen(
    title: String,
    repository: AppRepository,
    onSelectCampsite: (String) -> Unit
) {
    val campsites by repository.campsites.collectAsState()
    var locationQuery by remember { mutableStateOf("") }
    var guestCountInput by remember { mutableStateOf("") }
    var startDateMillis by remember { mutableStateOf<Long?>(null) }
    var endDateMillis by remember { mutableStateOf<Long?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    val minGuests = guestCountInput.toIntOrNull()
    val hasActiveFilters = locationQuery.isNotBlank() ||
            minGuests != null ||
            startDateMillis != null ||
            endDateMillis != null

    val filtered = remember(campsites, locationQuery, startDateMillis, endDateMillis, minGuests) {
        CampsiteFilter.filter(
            campsites = campsites,
            locationQuery = locationQuery,
            startDateMillis = startDateMillis,
            endDateMillis = endDateMillis,
            minGuests = minGuests
        )
    }

    if (showDatePicker) {
        val dateRangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = startDateMillis,
            initialSelectedEndDateMillis = endDateMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        startDateMillis = dateRangeState.selectedStartDateMillis
                        endDateMillis = dateRangeState.selectedEndDateMillis
                        showDatePicker = false
                    }
                ) {
                    Text("Apply Dates", color = SolaceRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", color = Neutral700)
                }
            }
        ) {
            DateRangePicker(
                state = dateRangeState,
                modifier = Modifier.weight(1f)
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OwnerBackground)
            .padding(SolaceTokens.SpaceLG)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Neutral900,
                modifier = Modifier.weight(1f)
            )
            if (hasActiveFilters) {
                TextButton(
                    onClick = {
                        locationQuery = ""
                        guestCountInput = ""
                        startDateMillis = null
                        endDateMillis = null
                    },
                    modifier = Modifier.testTag("clear_filters_button")
                ) {
                    Text("Clear Filters", color = SolaceRed, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = CardSurface,
            unfocusedContainerColor = CardSurface,
            focusedBorderColor = SolaceRed,
            unfocusedBorderColor = HairlineBorder,
            focusedLabelColor = SolaceRed,
            unfocusedLabelColor = Neutral600,
            focusedTextColor = Neutral900,
            unfocusedTextColor = Neutral900
        )

        OutlinedTextField(
            value = locationQuery,
            onValueChange = { locationQuery = it },
            label = { Text("Location or Alberta park...") },
            shape = RoundedCornerShape(SolaceTokens.RadiusMD),
            colors = fieldColors,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("filter_location_input"),
            singleLine = true
        )

        Spacer(Modifier.height(SolaceTokens.SpaceSM))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceSM),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { showDatePicker = true },
                shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                border = solaceCardBorder(),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CardSurface,
                    contentColor = Neutral900
                ),
                modifier = Modifier
                    .weight(1.4f)
                    .height(56.dp)
                    .testTag("filter_date_button")
            ) {
                Icon(
                    Icons.Default.DateRange,
                    contentDescription = "Select Dates",
                    tint = SolaceRed,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                val dateLabel = when {
                    startDateMillis != null && endDateMillis != null ->
                        "${formatDateMillis(startDateMillis)} - ${formatDateMillis(endDateMillis)}"
                    startDateMillis != null -> formatDateMillis(startDateMillis)
                    else -> "Any Dates"
                }
                Text(text = dateLabel, maxLines = 1, color = Neutral900)
            }

            OutlinedTextField(
                value = guestCountInput,
                onValueChange = { input ->
                    if (input.all { it.isDigit() } && input.length <= 2) {
                        guestCountInput = input
                    }
                },
                label = { Text("Guests") },
                shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                colors = fieldColors,
                modifier = Modifier
                    .weight(0.8f)
                    .testTag("filter_guests_input"),
                singleLine = true
            )
        }

        Spacer(Modifier.height(SolaceTokens.SpaceMD))

        if (filtered.isEmpty()) {
            Card(
                shape = SolaceCardShape,
                colors = solaceCardColors(),
                border = solaceCardBorder(),
                elevation = solaceCardElevation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("empty_filter_message")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(SolaceTokens.SpaceXXL),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceSM)
                ) {
                    Text(
                        text = if (hasActiveFilters) {
                            "No campsites match your selected filters."
                        } else {
                            "No campsites available."
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Neutral900,
                        textAlign = TextAlign.Center
                    )
                    if (hasActiveFilters) {
                        Text(
                            text = "Try adjusting your location, dates, or guest count, or clear all filters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Neutral600,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceMD)) {
                items(filtered, key = { it.id }) { site ->
                    val ratingLabel = if (site.rating > 0.0) {
                        "★ ${site.rating}"
                    } else {
                        "Not yet rated"
                    }
                    Card(
                        shape = SolaceCardShape,
                        colors = solaceCardColors(),
                        border = solaceCardBorder(),
                        elevation = solaceCardElevation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectCampsite(site.id) }
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!site.imageUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = site.imageUrl,
                                        contentDescription = "Campsite Image",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    TopographicImageFallback(
                                        modifier = Modifier.fillMaxSize(),
                                        showLabel = false
                                    )
                                }
                            }

                            SolaceDivider()

                            Column(
                                modifier = Modifier.padding(SolaceTokens.SpaceLG),
                                verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceXS)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = site.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Neutral900,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(SolaceTokens.SpaceSM))
                                    TabularText(
                                        text = "$${site.pricePerNight.toInt()}/night",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = SolaceRed,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "📍 ${site.location.locationName} · Max ${site.maxOccupancy} guests · $ratingLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Neutral600
                                )
                                Text(
                                    text = "Tap to view details & QR code →",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Neutral500
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
