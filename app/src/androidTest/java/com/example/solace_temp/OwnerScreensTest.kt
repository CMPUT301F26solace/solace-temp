/**
 *
 * OwnerScreensTest.kt
 *
 * Purpose: Comprehensive instrumented UI test suite verifying campsite owner workflows,
 * including lottery waitlist viewing, owner access restrictions, waitlist capacity,
 * reservations filtering/cancellation, and booked dates calendar functionality.
 *
 */
package com.example.solace_temp

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.models.CancellationOutcome
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.screens.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class OwnerScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val site = Campsite(
        id = "camp",
        ownerId = "owner",
        name = "Mountain Camp",
        qrCodePayload = "solace://campsite/camp"
    )

    private class TestRepository : AppRepository by MockAppRepository {
        val profileFlow =
            MutableStateFlow(Profile(deviceId = "owner", role = UserRole.CAMPSITE_OWNER))
        val profilesFlow = MutableStateFlow<List<Profile>>(emptyList())
        val campsiteFlow = MutableStateFlow<List<Campsite>>(emptyList())
        val lotteryFlow = MutableStateFlow<List<Lottery>>(emptyList())
        val reservationFlow = MutableStateFlow<List<Reservation>>(emptyList())
        var lastCancelledReason: String? = null

        override val currentProfile: StateFlow<Profile> = profileFlow
        override val profiles: StateFlow<List<Profile>> = profilesFlow
        override val campsites: StateFlow<List<Campsite>> = campsiteFlow
        override val lotteries: StateFlow<List<Lottery>> = lotteryFlow
        override val reservations: StateFlow<List<Reservation>> = reservationFlow
        override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)

        override fun cancelReservationAsOwner(
            reservationId: String,
            reason: String,
            onResult: (Result<CancellationOutcome>) -> Unit
        ) {
            val target = reservationFlow.value.find { it.id == reservationId }
            if (target == null) {
                onResult(Result.failure(NoSuchElementException("Reservation not found.")))
                return
            }
            lastCancelledReason = reason
            val updated = target.copy(
                status = ReservationStatus.CANCELLED,
                cancelledAtMillis = 1_700_000_000_000L
            )
            reservationFlow.value = reservationFlow.value.map {
                if (it.id == reservationId) updated else it
            }
            onResult(
                Result.success(
                    CancellationOutcome(
                        cancelledReservation = updated,
                        notificationDelivered = true
                    )
                )
            )
        }
    }

    @Test
    fun ownerSeesWaitlistButOtherUserDoesNot() {
        val repo = TestRepository()
        repo.campsiteFlow.value = listOf(site)
        repo.lotteryFlow.value = listOf(
            Lottery(
                id = "lot", ownerId = "owner",
                campsiteIds = listOf("camp"), waitingListEntrantIds = listOf("entrant1"),
                waitlistCapacity = 2
            )
        )
        rule.setContent { MaterialTheme { OwnerWaitlistScreen("lot", repo) {} } }
        rule.onNodeWithText("Entrant ID: entrant1").assertIsDisplayed()
        rule.onNodeWithText("Capacity: 2").assertIsDisplayed()
        rule.runOnIdle { repo.profileFlow.value = Profile(deviceId = "other") }
        rule.onNodeWithText("Only the campsite owner can view this waitlist.").assertIsDisplayed()
        rule.onNodeWithText("Entrant ID: entrant1").assertDoesNotExist()
    }

    @Test
    fun waitlistDisplaysWaitingSelectedAndConfirmed() {
        val repo = TestRepository()
        repo.campsiteFlow.value = listOf(site)
        repo.lotteryFlow.value = listOf(
            Lottery(
                id = "lot", ownerId = "owner",
                campsiteIds = listOf("camp"), waitingListEntrantIds =
                    listOf("waiting-entrant", "selected-entrant", "confirmed-entrant"),
                invitedWinnerIds = listOf("selected-entrant", "confirmed-entrant")
            )
        )
        repo.reservationFlow.value = listOf(
            Reservation(
                id = "reservation", campsiteId = "camp",
                entrantId = "confirmed-entrant", status = ReservationStatus.ACTIVE
            )
        )
        rule.setContent { MaterialTheme { OwnerWaitlistScreen("lot", repo) {} } }
        rule.onNodeWithText("Status: Waiting").assertIsDisplayed()
        rule.onNodeWithText("Status: Selected").assertIsDisplayed()
        rule.onNodeWithText("Status: Confirmed").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun leavingWaitlistRemovesEntrantInsteadOfShowingCancelled() {
        val repo = TestRepository()
        repo.campsiteFlow.value = listOf(site)
        val lottery = Lottery(
            id = "lot", ownerId = "owner", campsiteIds = listOf("camp"),
            waitingListEntrantIds = listOf("entrant1")
        )
        repo.lotteryFlow.value = listOf(lottery)
        rule.setContent { MaterialTheme { OwnerWaitlistScreen("lot", repo) {} } }
        rule.onNodeWithText("Entrant ID: entrant1").assertIsDisplayed()
        rule.runOnIdle { repo.lotteryFlow.value = listOf(lottery.copy(waitingListEntrantIds = emptyList())) }
        rule.onNodeWithText("No entrants have joined the waitlist yet.").assertIsDisplayed()
        rule.onNodeWithText("Entrant ID: entrant1").assertDoesNotExist()
    }

    @Test
    fun fullWaitlistShowsCapacityMessage() {
        val repo = TestRepository()
        repo.profileFlow.value = Profile(deviceId = "entrant", role = UserRole.ENTRANT)
        repo.campsiteFlow.value = listOf(site)
        val now = System.currentTimeMillis()
        repo.lotteryFlow.value = listOf(
            Lottery(
                id = "lot", ownerId = "owner",
                campsiteIds = listOf("camp"), registrationStartMillis = now - 60_000,
                registrationEndMillis = now + 60_000, bookingEndMillis = now + 120_000,
                waitlistCapacity = 1, waitingListEntrantIds = listOf("existing")
            )
        )
        rule.setContent {
            MaterialTheme {
                EntrantLotteryPlaceholderScreen(
                    lotteryId = "lot",
                    repository = repo,
                    onBack = {}
                )
            }
        }
        rule.onNodeWithTag("waitlist_status_lot")
            .performScrollTo()
            .assertTextEquals("This waiting list is full.")
        rule.onNodeWithTag("waitlist_join_lot")
            .performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun reservationsShowOnlyOwnersConfirmedBookings() {
        val repo = TestRepository()
        repo.campsiteFlow.value = listOf(site, Campsite(id = "other", ownerId = "someone-else"))
        repo.profilesFlow.value = listOf(
            Profile(deviceId = "entrant1", name = "Alice Camper", email = "alice@example.com")
        )
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        repo.reservationFlow.value = listOf(
            Reservation(
                id = "owned", campsiteId = "camp", entrantId = "entrant1",
                bookedDates = listOf(today), status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "foreign", campsiteId = "other", entrantId = "entrant2",
                bookedDates = listOf(today), status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "cancelled", campsiteId = "camp", entrantId = "entrant3",
                bookedDates = listOf(today), status = ReservationStatus.CANCELLED
            )
        )
        rule.setContent { MaterialTheme { OwnerReservationsScreen(repo) {} } }
        rule.onNodeWithTag("reservation_owned").assertIsDisplayed()
        rule.onNodeWithText("Alice Camper").assertIsDisplayed()
        rule.onNodeWithText("alice@example.com").assertIsDisplayed()
        rule.onNodeWithTag("reservation_foreign").assertDoesNotExist()
        rule.onNodeWithTag("reservation_cancelled").assertDoesNotExist()
        rule.onNodeWithTag("reservation_owned").performClick()
        rule.onNodeWithText("Reservation Details").assertIsDisplayed()
    }

    @Test
    fun reservationsStatusTabsSwitchBetweenAllCurrentPastAndCancelled() {
        val repo = TestRepository()
        repo.campsiteFlow.value = listOf(site)
        repo.profilesFlow.value = listOf(
            Profile(deviceId = "e-cur", name = "Current Guest", email = "cur@example.com"),
            Profile(deviceId = "e-past", name = "Past Guest", email = "past@example.com"),
            Profile(deviceId = "e-cancel", name = "Cancelled Guest", email = "cancel@example.com")
        )
        repo.reservationFlow.value = listOf(
            Reservation(
                id = "cur", campsiteId = "camp", entrantId = "e-cur",
                bookedDates = listOf("2099-07-10", "2099-07-11"),
                status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "past", campsiteId = "camp", entrantId = "e-past",
                bookedDates = listOf("2020-01-10", "2020-01-11"),
                status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "cancelled", campsiteId = "camp", entrantId = "e-cancel",
                bookedDates = listOf("2099-08-01"),
                status = ReservationStatus.CANCELLED,
                cancelledAtMillis = 1_700_000_000_000L
            )
        )

        rule.setContent { MaterialTheme { OwnerReservationsScreen(repo) {} } }

        // Default tab is Current
        rule.onNodeWithTag("reservation_cur").assertIsDisplayed()
        rule.onNodeWithTag("reservation_past").assertDoesNotExist()
        rule.onNodeWithTag("reservation_cancelled").assertDoesNotExist()

        // Switch to Past tab
        rule.onNodeWithTag("filter_chip_past").performScrollTo().performClick()
        rule.onNodeWithTag("reservation_past").assertIsDisplayed()
        rule.onNodeWithTag("reservation_cur").assertDoesNotExist()

        // Switch to Cancelled tab
        rule.onNodeWithTag("filter_chip_cancelled").performScrollTo().performClick()
        rule.onNodeWithTag("reservation_cancelled").assertIsDisplayed()
        rule.onNodeWithTag("reservation_past").assertDoesNotExist()

        // Switch to All tab
        rule.onNodeWithTag("filter_chip_all").performScrollTo().performClick()
        rule.onNodeWithTag("reservation_cur").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("reservation_past").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("reservation_cancelled").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun reservationsCampsiteDropdownFiltersReservations() {
        val repo = TestRepository()
        val siteTwo = Campsite(id = "camp2", ownerId = "owner", name = "Lakeside Camp")
        repo.campsiteFlow.value = listOf(site, siteTwo)
        repo.reservationFlow.value = listOf(
            Reservation(
                id = "r-mountain", campsiteId = "camp", campsiteName = "Mountain Camp",
                entrantId = "e1", bookedDates = listOf("2099-07-10"), status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "r-lakeside", campsiteId = "camp2", campsiteName = "Lakeside Camp",
                entrantId = "e2", bookedDates = listOf("2099-07-12"), status = ReservationStatus.ACTIVE
            )
        )

        rule.setContent { MaterialTheme { OwnerReservationsScreen(repo) {} } }

        // Initially All Campsites -> both shown
        rule.onNodeWithTag("reservation_r-mountain").assertIsDisplayed()
        rule.onNodeWithTag("reservation_r-lakeside").assertIsDisplayed()

        // Filter to Lakeside Camp
        rule.onNodeWithTag("campsite_filter_field").performClick()
        rule.onNodeWithTag("campsite_option_camp2").performClick()
        rule.onNodeWithTag("reservation_r-lakeside").assertIsDisplayed()
        rule.onNodeWithTag("reservation_r-mountain").assertDoesNotExist()

        // Filter back to All Campsites
        rule.onNodeWithTag("campsite_filter_field").performClick()
        rule.onNodeWithTag("campsite_option_all").performClick()
        rule.onNodeWithTag("reservation_r-mountain").assertIsDisplayed()
        rule.onNodeWithTag("reservation_r-lakeside").assertIsDisplayed()
    }

    @Test
    fun reservationsInitialCampsiteIdPreFiltersAndDefaultsToAllStatuses() {
        val repo = TestRepository()
        val siteTwo = Campsite(id = "camp2", ownerId = "owner", name = "Lakeside Camp")
        repo.campsiteFlow.value = listOf(site, siteTwo)
        repo.reservationFlow.value = listOf(
            Reservation(
                id = "camp1-cur", campsiteId = "camp", campsiteName = "Mountain Camp",
                entrantId = "e1", bookedDates = listOf("2099-07-10"), status = ReservationStatus.ACTIVE
            ),
            Reservation(
                id = "camp1-cancelled", campsiteId = "camp", campsiteName = "Mountain Camp",
                entrantId = "e2", bookedDates = listOf("2099-08-10"), status = ReservationStatus.CANCELLED,
                cancelledAtMillis = 1_700_000_000_000L
            ),
            Reservation(
                id = "camp2-cur", campsiteId = "camp2", campsiteName = "Lakeside Camp",
                entrantId = "e3", bookedDates = listOf("2099-07-15"), status = ReservationStatus.ACTIVE
            )
        )

        rule.setContent {
            MaterialTheme {
                OwnerReservationsScreen(
                    repository = repo,
                    onBack = {},
                    initialCampsiteId = "camp"
                )
            }
        }

        // Pre-filtered to camp and defaulting to All -> shows both current and cancelled for camp, excludes camp2
        rule.onNodeWithTag("reservation_camp1-cur").assertIsDisplayed()
        rule.onNodeWithTag("reservation_camp1-cancelled").assertIsDisplayed()
        rule.onNodeWithTag("reservation_camp2-cur").assertDoesNotExist()
        rule.onNodeWithText("All (2)").assertIsDisplayed()
    }

    @Test
    fun ownerCanCancelCurrentReservationWithReason() {
        val repo = TestRepository()
        repo.campsiteFlow.value = listOf(site)
        repo.profilesFlow.value = listOf(
            Profile(deviceId = "entrant1", name = "Alice Camper", email = "alice@example.com")
        )
        repo.reservationFlow.value = listOf(
            Reservation(
                id = "cur-1", campsiteId = "camp", campsiteName = "Mountain Camp",
                entrantId = "entrant1", bookedDates = listOf("2099-07-10", "2099-07-11"),
                status = ReservationStatus.ACTIVE
            )
        )

        rule.setContent { MaterialTheme { OwnerReservationsScreen(repo) {} } }

        rule.onNodeWithTag("cancel_reservation_cur-1").performClick()
        rule.onNodeWithTag("cancel_reservation_dialog").assertIsDisplayed()
        rule.onNodeWithTag("cancel_reason_input").performTextInput("Storm maintenance")
        rule.onNodeWithTag("confirm_cancel_reservation").performClick()

        rule.runOnIdle {
            assertEquals("Storm maintenance", repo.lastCancelledReason)
        }
        rule.onNodeWithTag("cancel_reservation_dialog").assertDoesNotExist()
        rule.onNodeWithText("Current (0)").assertIsDisplayed()
        rule.onNodeWithText("Cancelled (1)").assertIsDisplayed()

        rule.onNodeWithTag("filter_chip_cancelled").performScrollTo().performClick()
        rule.onNodeWithTag("reservation_cur-1").assertIsDisplayed()
    }

    @Test
    fun calendarMarksAndExplainsBookedDate() {
        val repo = TestRepository()
        repo.campsiteFlow.value = listOf(site)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        repo.reservationFlow.value = listOf(
            Reservation(
                id = "reservation1",
                campsiteId = "camp",
                entrantId = "entrant1",
                bookedDates = listOf(today),
                status = ReservationStatus.ACTIVE
            )
        )
        rule.setContent { MaterialTheme { OwnerCalendarScreen(repo) {} } }
        rule.onNodeWithTag("calendar_day_$today").performScrollTo().performClick()
        rule.onNodeWithTag("calendar_day_details").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Booked", substring = false).assertIsDisplayed()
        rule.onNodeWithText("Entrant ID: entrant1").assertIsDisplayed()
    }
}
