/**
 * OwnerReservationsScreen.kt
 *
 * Purpose: Composable screen allowing campsite owners to view, filter (by status and campsite),
 * inspect, and cancel reservations across their registered campsites.
 *
 * Outstanding Issues: None currently known.
 */

package com.example.solace_temp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.isUpcomingAndCancellable
import com.example.solace_temp.ui.theme.CardSurface
import com.example.solace_temp.ui.theme.ErrorRed
import com.example.solace_temp.ui.theme.HairlineBorder
import com.example.solace_temp.ui.theme.Neutral500
import com.example.solace_temp.ui.theme.Neutral600
import com.example.solace_temp.ui.theme.Neutral700
import com.example.solace_temp.ui.theme.Neutral900
import com.example.solace_temp.ui.theme.OwnerBackground
import com.example.solace_temp.ui.theme.SolaceCardShape
import com.example.solace_temp.ui.theme.SolaceDivider
import com.example.solace_temp.ui.theme.SolaceRed
import com.example.solace_temp.ui.theme.SolaceRedSoft
import com.example.solace_temp.ui.theme.SolaceTokens
import com.example.solace_temp.ui.theme.StatusActiveBg
import com.example.solace_temp.ui.theme.StatusActiveGreen
import com.example.solace_temp.ui.theme.StatusFinishedBg
import com.example.solace_temp.ui.theme.StatusFinishedGray
import com.example.solace_temp.ui.theme.TabularText
import com.example.solace_temp.ui.theme.solaceCardBorder
import com.example.solace_temp.ui.theme.solaceCardColors
import com.example.solace_temp.ui.theme.solaceCardElevation
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Owner's reservations management screen supporting Current, Past, Cancelled, and All views,
 * per-campsite filtering, detailed inspection, and owner-initiated cancellation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerReservationsScreen(
    repository: AppRepository,
    initialCampsiteId: String? = null,
    onMessageEntrant: (ownerId: String, entrantId: String, campsiteId: String, reservationId: String) -> Unit = { _, _, _, _ -> },
    onBack: () -> Unit
) {
    val profile by repository.currentProfile.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val campsites by repository.campsites.collectAsState()
    val reservations by repository.reservations.collectAsState()

    val normalizedInitialCampsiteId = initialCampsiteId?.takeIf { it.isNotBlank() }
    var selectedCampsiteId by rememberSaveable(normalizedInitialCampsiteId) {
        mutableStateOf(normalizedInitialCampsiteId)
    }
    var selectedFilter by rememberSaveable(normalizedInitialCampsiteId) {
        mutableStateOf(
            if (normalizedInitialCampsiteId != null) {
                OwnerReservationFilter.ALL
            } else {
                OwnerReservationFilter.CURRENT
            }
        )
    }
    var campsiteDropdownExpanded by remember { mutableStateOf(false) }

    var selectedForDetails by remember { mutableStateOf<Reservation?>(null) }
    var bookingPendingCancel by remember { mutableStateOf<Reservation?>(null) }
    var cancelReason by remember { mutableStateOf("") }
    var isCancelling by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val today = remember(reservations) { todayIsoDate() }
    val ownedCampsites = remember(campsites, profile.deviceId) {
        campsites
            .filter { it.ownerId == profile.deviceId }
            .sortedBy { it.name.lowercase() }
    }
    val campsitesById = remember(campsites) { campsites.associateBy { it.id } }
    val profilesById = remember(profiles) { profiles.associateBy { it.deviceId } }

    val partitioned = remember(profile.deviceId, campsites, reservations, selectedCampsiteId, today) {
        partitionOwnerReservations(
            ownerId = profile.deviceId,
            campsites = campsites,
            reservations = reservations,
            campsiteId = selectedCampsiteId,
            today = today
        )
    }
    val displayedReservations = remember(partitioned, selectedFilter) {
        partitioned.forFilter(selectedFilter)
    }

    val selectedCampsiteLabel = remember(selectedCampsiteId, ownedCampsites, reservations) {
        if (selectedCampsiteId == null) {
            "All Campsites"
        } else {
            ownedCampsites.firstOrNull { it.id == selectedCampsiteId }?.name?.ifBlank { "Unnamed Campsite" }
                ?: reservations.firstOrNull { it.campsiteId == selectedCampsiteId }?.campsiteName?.ifBlank { null }
                ?: "Selected Campsite"
        }
    }

    Scaffold(
        containerColor = OwnerBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Reservations",
                        color = Neutral900,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    TextButton(
                        onClick = onBack,
                        colors = ButtonDefaults.textButtonColors(contentColor = Neutral900),
                        modifier = Modifier.testTag("owner_reservations_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        Spacer(Modifier.width(4.dp))
                        Text("Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = OwnerBackground,
                    titleContentColor = Neutral900,
                    navigationIconContentColor = Neutral900
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(OwnerBackground)
                .padding(padding)
                .padding(horizontal = SolaceTokens.SpaceLG, vertical = SolaceTokens.SpaceSM)
                .testTag("owner_reservations"),
            verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceMD)
        ) {
            // ── Status Filter Chips ───────────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceSM)
            ) {
                val filterItems = listOf(
                    Triple(OwnerReservationFilter.ALL, "All (${partitioned.all.size})", "filter_chip_all"),
                    Triple(OwnerReservationFilter.CURRENT, "Current (${partitioned.current.size})", "filter_chip_current"),
                    Triple(OwnerReservationFilter.PAST, "Past (${partitioned.past.size})", "filter_chip_past"),
                    Triple(OwnerReservationFilter.CANCELLED, "Cancelled (${partitioned.cancelled.size})", "filter_chip_cancelled")
                )
                filterItems.forEach { (filter, label, tag) ->
                    val isSelected = selectedFilter == filter
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedFilter = filter },
                        label = {
                            Text(
                                text = label,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = CardSurface,
                            labelColor = Neutral700,
                            selectedContainerColor = SolaceRedSoft,
                            selectedLabelColor = SolaceRed
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = HairlineBorder,
                            selectedBorderColor = SolaceRed.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.testTag(tag)
                    )
                }
            }

            // ── Campsite Filter Dropdown ──────────────────────────────────────
            ExposedDropdownMenuBox(
                expanded = campsiteDropdownExpanded,
                onExpandedChange = { campsiteDropdownExpanded = !campsiteDropdownExpanded },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("campsite_filter_dropdown")
            ) {
                OutlinedTextField(
                    value = selectedCampsiteLabel,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Campsite") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = campsiteDropdownExpanded)
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CardSurface,
                        unfocusedContainerColor = CardSurface,
                        focusedBorderColor = SolaceRed,
                        unfocusedBorderColor = HairlineBorder,
                        focusedLabelColor = SolaceRed,
                        unfocusedLabelColor = Neutral600,
                        focusedTextColor = Neutral900,
                        unfocusedTextColor = Neutral900
                    ),
                    shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true)
                        .fillMaxWidth()
                        .testTag("campsite_filter_field")
                )

                ExposedDropdownMenu(
                    expanded = campsiteDropdownExpanded,
                    onDismissRequest = { campsiteDropdownExpanded = false },
                    containerColor = CardSurface
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "All Campsites",
                                fontWeight = if (selectedCampsiteId == null) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedCampsiteId == null) SolaceRed else Neutral900
                            )
                        },
                        onClick = {
                            selectedCampsiteId = null
                            campsiteDropdownExpanded = false
                        },
                        modifier = Modifier.testTag("campsite_option_all")
                    )
                    ownedCampsites.forEach { site ->
                        val isSelected = selectedCampsiteId == site.id
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = site.name.ifBlank { "Unnamed Campsite" },
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) SolaceRed else Neutral900
                                )
                            },
                            onClick = {
                                selectedCampsiteId = site.id
                                campsiteDropdownExpanded = false
                            },
                            modifier = Modifier.testTag("campsite_option_${site.id}")
                        )
                    }
                }
            }

            // ── Reservation List / Empty State ────────────────────────────────
            if (displayedReservations.isEmpty()) {
                Card(
                    shape = SolaceCardShape,
                    colors = solaceCardColors(),
                    border = solaceCardBorder(),
                    elevation = solaceCardElevation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("owner_reservations_empty")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(SolaceTokens.SpaceXXL),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceSM)
                    ) {
                        Text(
                            text = emptyReservationsMessage(selectedFilter, selectedCampsiteLabel),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Neutral900
                        )
                        Text(
                            text = "Switch status tabs or select another campsite to view other bookings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Neutral600
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceMD),
                    contentPadding = PaddingValues(bottom = SolaceTokens.SpaceXL)
                ) {
                    items(displayedReservations, key = { it.id }) { booking ->
                        val site = campsitesById[booking.campsiteId]
                        val entrantProfile = profilesById[booking.entrantId]
                        val displayStatus = ownerReservationDisplayStatus(booking, today)
                        val isCancellable = displayStatus == OwnerReservationDisplayStatus.CURRENT &&
                            booking.isUpcomingAndCancellable(today)

                        OwnerReservationCard(
                            booking = booking,
                            site = site,
                            entrantProfile = entrantProfile,
                            displayStatus = displayStatus,
                            isCancellable = isCancellable,
                            onCardClick = { selectedForDetails = booking },
                            onMessageClick = {
                                val resolvedOwnerId = site?.ownerId?.ifBlank { null } ?: profile.deviceId
                                onMessageEntrant(
                                    resolvedOwnerId,
                                    booking.entrantId,
                                    booking.campsiteId,
                                    booking.id
                                )
                            },
                            onCancelClick = {
                                cancelReason = ""
                                bookingPendingCancel = booking
                            }
                        )
                    }
                }
            }
        }
    }

    // ── Reservation Detail Dialog ─────────────────────────────────────────────
    selectedForDetails?.let { booking ->
        val site = campsitesById[booking.campsiteId]
        val campsiteName = site?.name?.ifBlank { null } ?: booking.campsiteName.ifBlank { "Campsite" }
        val entrantProfile = profilesById[booking.entrantId]
        val displayStatus = ownerReservationDisplayStatus(booking, today)
        val isCancellable = displayStatus == OwnerReservationDisplayStatus.CURRENT &&
            booking.isUpcomingAndCancellable(today)
        val nightsCount = booking.bookedDates.filter(::isIsoDate).distinct().size

        AlertDialog(
            onDismissRequest = { selectedForDetails = null },
            containerColor = CardSurface,
            titleContentColor = Neutral900,
            textContentColor = Neutral700,
            modifier = Modifier.testTag("reservation_detail_dialog"),
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Reservation Details",
                        fontWeight = FontWeight.Bold,
                        color = Neutral900
                    )
                    OwnerReservationStatusPill(displayStatus)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow(label = "Reservation ID", value = booking.id)
                    DetailRow(label = "Campsite", value = campsiteName)
                    DetailRow(
                        label = "Entrant Name",
                        value = entrantProfile?.name?.ifBlank { null } ?: "Not available"
                    )
                    DetailRow(
                        label = "Entrant ID",
                        value = booking.entrantId.ifBlank { "N/A" }
                    )
                    DetailRow(
                        label = "Entrant Email",
                        value = entrantProfile?.email?.ifBlank { null } ?: "Not provided"
                    )
                    DetailRow(
                        label = "Booked Dates",
                        value = "${reservationDateRange(booking)} (${formatNightsLabel(nightsCount)})"
                    )
                    DetailRow(
                        label = "Status",
                        value = "${displayStatus.label} (${booking.status.name})"
                    )
                    DetailRow(
                        label = "Rules Agreed",
                        value = if (booking.agreedToRules) "Yes" else "No"
                    )
                    booking.cancelledAtMillis?.let { cancelledAt ->
                        DetailRow(
                            label = "Cancelled At",
                            value = formatTimestampMillis(cancelledAt)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = {
                            val resolvedOwnerId = site?.ownerId?.ifBlank { null } ?: profile.deviceId
                            selectedForDetails = null
                            onMessageEntrant(
                                resolvedOwnerId,
                                booking.entrantId,
                                booking.campsiteId,
                                booking.id
                            )
                        },
                        shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                        border = BorderStroke(1.dp, SolaceRed.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SolaceRed),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_message_entrant_${booking.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Message Entrant",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { selectedForDetails = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = SolaceRed)
                ) {
                    Text("Close")
                }
            },
            dismissButton = {
                if (isCancellable) {
                    TextButton(
                        onClick = {
                            selectedForDetails = null
                            cancelReason = ""
                            bookingPendingCancel = booking
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = ErrorRed),
                        modifier = Modifier.testTag("detail_cancel_reservation")
                    ) {
                        Text("Cancel Reservation")
                    }
                }
            }
        )
    }

    // ── Owner Cancellation Confirmation Dialog ────────────────────────────────
    bookingPendingCancel?.let { booking ->
        val site = campsitesById[booking.campsiteId]
        val campsiteName = site?.name?.ifBlank { null } ?: booking.campsiteName.ifBlank { "Campsite" }
        val entrantProfile = profilesById[booking.entrantId]
        val entrantDisplay = formatEntrantDisplay(entrantProfile, booking.entrantId)

        AlertDialog(
            onDismissRequest = {
                if (!isCancelling) {
                    bookingPendingCancel = null
                }
            },
            containerColor = CardSurface,
            titleContentColor = Neutral900,
            textContentColor = Neutral700,
            modifier = Modifier.testTag("cancel_reservation_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = ErrorRed
                )
            },
            title = {
                Text(
                    text = "Cancel Reservation?",
                    fontWeight = FontWeight.Bold,
                    color = Neutral900
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "This will cancel the confirmed stay and notify the entrant.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Neutral700
                    )
                    Surface(
                        shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                        color = SolaceRedSoft.copy(alpha = 0.45f),
                        border = BorderStroke(SolaceTokens.HairlineWidth, SolaceRed.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(SolaceTokens.SpaceMD),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = campsiteName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Neutral900
                            )
                            Text(
                                text = "Entrant: $entrantDisplay",
                                style = MaterialTheme.typography.bodySmall,
                                color = Neutral700
                            )
                            Text(
                                text = "Dates: ${reservationDateRange(booking)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Neutral700
                            )
                        }
                    }
                    OutlinedTextField(
                        value = cancelReason,
                        onValueChange = { cancelReason = it },
                        label = { Text("Cancellation reason (optional)") },
                        placeholder = { Text("e.g., Maintenance or weather closure") },
                        enabled = !isCancelling,
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SolaceRed,
                            unfocusedBorderColor = HairlineBorder,
                            focusedLabelColor = SolaceRed
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cancel_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isCancelling) return@Button
                        isCancelling = true
                        repository.cancelReservationAsOwner(
                            reservationId = booking.id,
                            reason = cancelReason
                        ) { result ->
                            isCancelling = false
                            result.onSuccess { outcome ->
                                bookingPendingCancel = null
                                cancelReason = ""
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = if (outcome.notificationDelivered) {
                                            "Reservation cancelled and entrant notified."
                                        } else {
                                            outcome.notificationError
                                                ?: "Reservation cancelled, but notification delivery failed."
                                        }
                                    )
                                }
                            }.onFailure { error ->
                                bookingPendingCancel = null
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = error.localizedMessage ?: "Failed to cancel reservation."
                                    )
                                }
                            }
                        }
                    },
                    enabled = !isCancelling,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ErrorRed,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("confirm_cancel_reservation")
                ) {
                    if (isCancelling) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Cancelling...")
                    } else {
                        Text("Confirm Cancellation")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { bookingPendingCancel = null },
                    enabled = !isCancelling,
                    colors = ButtonDefaults.textButtonColors(contentColor = Neutral700)
                ) {
                    Text("Keep Reservation")
                }
            }
        )
    }
}

@Composable
private fun OwnerReservationCard(
    booking: Reservation,
    site: Campsite?,
    entrantProfile: Profile?,
    displayStatus: OwnerReservationDisplayStatus,
    isCancellable: Boolean,
    onCardClick: () -> Unit,
    onMessageClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    val campsiteName = site?.name?.ifBlank { null } ?: booking.campsiteName.ifBlank { "Campsite" }
    val nightsCount = booking.bookedDates.filter(::isIsoDate).distinct().size
    val entrantPrimary = entrantProfile?.name?.ifBlank { null }
        ?: booking.entrantId.ifBlank { "Unknown Entrant" }
    val entrantEmail = entrantProfile?.email?.takeIf { it.isNotBlank() }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reservation_${booking.id}")
            .clickable(onClick = onCardClick),
        shape = SolaceCardShape,
        colors = solaceCardColors(),
        border = solaceCardBorder(),
        elevation = solaceCardElevation()
    ) {
        Column(
            modifier = Modifier.padding(SolaceTokens.SpaceLG),
            verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceSM)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = campsiteName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Neutral900,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(SolaceTokens.SpaceSM))
                OwnerReservationStatusPill(displayStatus)
            }

            // Entrant details + Message button (available for Current, Past, and Cancelled)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceXS)
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = Neutral500,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = entrantPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Neutral900,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (entrantProfile != null && entrantProfile.name.isNotBlank() && booking.entrantId.isNotBlank()) {
                        Text(
                            text = "(${booking.entrantId})",
                            style = MaterialTheme.typography.bodySmall,
                            color = Neutral500,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(SolaceTokens.SpaceSM))
                OutlinedButton(
                    onClick = onMessageClick,
                    shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                    border = BorderStroke(1.dp, SolaceRed.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SolaceRed),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("message_entrant_${booking.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Message",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (entrantEmail != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceXS)
                ) {
                    Icon(
                        imageVector = Icons.Default.Email,
                        contentDescription = null,
                        tint = Neutral500,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = entrantEmail,
                        style = MaterialTheme.typography.bodySmall,
                        color = Neutral600
                    )
                }
            }

            // Date range and nights
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceXS)
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarToday,
                    contentDescription = null,
                    tint = SolaceRed,
                    modifier = Modifier.size(16.dp)
                )
                TabularText(
                    text = "${reservationDateRange(booking)} · ${formatNightsLabel(nightsCount)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Neutral700,
                    maxLines = 2
                )
            }

            // Rules agreed indicator & cancellation timestamp if applicable
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceXS)
                ) {
                    Icon(
                        imageVector = if (booking.agreedToRules) Icons.Default.VerifiedUser else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (booking.agreedToRules) StatusActiveGreen else Neutral500,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (booking.agreedToRules) "Rules agreed" else "Rules not agreed",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (booking.agreedToRules) StatusActiveGreen else Neutral600
                    )
                }

                if (displayStatus == OwnerReservationDisplayStatus.CANCELLED && booking.cancelledAtMillis != null) {
                    Text(
                        text = "Cancelled ${formatTimestampMillis(booking.cancelledAtMillis)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRed
                    )
                }
            }

            SolaceDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tap for details",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SolaceRed
                )

                if (isCancellable) {
                    OutlinedButton(
                        onClick = onCancelClick,
                        shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                        border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = ErrorRed
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("cancel_reservation_${booking.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cancel,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Cancel Reservation",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OwnerReservationStatusPill(status: OwnerReservationDisplayStatus) {
    val (bg, fg) = when (status) {
        OwnerReservationDisplayStatus.CURRENT -> StatusActiveBg to StatusActiveGreen
        OwnerReservationDisplayStatus.PAST -> StatusFinishedBg to StatusFinishedGray
        OwnerReservationDisplayStatus.CANCELLED -> SolaceRedSoft to ErrorRed
    }
    Surface(
        shape = RoundedCornerShape(SolaceTokens.RadiusSM),
        color = bg
    ) {
        Text(
            text = status.label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Neutral500,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = Neutral900
        )
    }
}

private fun emptyReservationsMessage(
    filter: OwnerReservationFilter,
    campsiteLabel: String
): String {
    val scope = if (campsiteLabel == "All Campsites") "your campsites" else campsiteLabel
    return when (filter) {
        OwnerReservationFilter.ALL -> "No reservations found for $scope."
        OwnerReservationFilter.CURRENT -> "No current reservations for $scope."
        OwnerReservationFilter.PAST -> "No past reservations for $scope."
        OwnerReservationFilter.CANCELLED -> "No cancelled reservations for $scope."
    }
}

private fun formatNightsLabel(nights: Int): String = when (nights) {
    0 -> "0 nights"
    1 -> "1 night"
    else -> "$nights nights"
}

private fun formatEntrantDisplay(profile: Profile?, entrantId: String): String {
    val name = profile?.name?.trim().orEmpty()
    val email = profile?.email?.trim().orEmpty()
    return when {
        name.isNotBlank() && email.isNotBlank() -> "$name ($email)"
        name.isNotBlank() -> "$name ($entrantId)"
        entrantId.isNotBlank() -> entrantId
        else -> "Unknown Entrant"
    }
}

private fun formatTimestampMillis(millis: Long): String =
    SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault()).format(Date(millis))
