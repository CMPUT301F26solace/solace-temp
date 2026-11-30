package com.example.solace_temp

import com.example.solace_temp.data.CancellationCsvExporter
import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.models.CancellationOutcome
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Geolocation
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.models.isUpcomingAndCancellable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class EntrantCancellationAndCsvTest {

    private val entrantId = "8F92-A104"
    private val campsiteId = "camp-cancel-test"
    private val lotteryId = "lot-cancel-test"
    private lateinit var originalProfile: Profile

    private fun utcMillis(isoDate: String): Long {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.parse(isoDate)!!.time
    }

    @Before
    fun setUp() {
        originalProfile = MockAppRepository.currentProfile.value
        MockAppRepository.updateProfile(
            Profile(
                deviceId = entrantId,
                name = "Alex Morgan",
                email = "alex.morgan@ualberta.ca",
                phone = "(780) 555-0142",
                role = UserRole.ENTRANT,
                isAdmin = false
            )
        )

        MockAppRepository.createCampsite(
            Campsite(
                id = campsiteId,
                ownerId = "owner-01",
                name = "Lake Louise Alpine Site",
                description = "Scenic alpine site",
                location = Geolocation(51.4254, -116.1773, "Lake Louise, AB"),
                maxOccupancy = 4,
                pricePerNight = 60.0
            )
        )

        MockAppRepository.createLottery(
            Lottery(
                id = lotteryId,
                campsiteIds = listOf(campsiteId),
                ownerId = "owner-01",
                maxWinners = 1,
                waitingListEntrantIds = listOf(entrantId)
            )
        )
        MockAppRepository.drawLotteryWinners(lotteryId)
    }

    @After
    fun tearDown() {
        MockAppRepository.updateProfile(originalProfile)
    }

    private fun createActiveUpcomingReservation(): Reservation {
        var bookingError: String? = "not-called"
        MockAppRepository.confirmBooking(
            campsiteId = campsiteId,
            lotteryId = lotteryId,
            checkInMillis = utcMillis("2099-08-10"),
            checkOutMillis = utcMillis("2099-08-12"),
            agreedToRules = true
        ) { err ->
            bookingError = err
        }
        assertEquals(null, bookingError)

        return MockAppRepository.reservations.value.first {
            it.campsiteId == campsiteId && it.entrantId == entrantId && it.status == ReservationStatus.ACTIVE
        }
    }

    // =========================================================================
    // US 01.07.01 — Entrant Reservation Cancellation & Availability Release
    // =========================================================================

    @Test
    fun isUpcomingAndCancellable_onlyAllowsActiveUpcomingReservations() {
        val activeFuture = Reservation(
            id = "res-1",
            campsiteId = campsiteId,
            campsiteName = "Lake Louise Alpine Site",
            entrantId = entrantId,
            bookedDates = listOf("2099-08-10", "2099-08-11"),
            status = ReservationStatus.ACTIVE
        )
        val pastActive = activeFuture.copy(
            id = "res-2",
            bookedDates = listOf("2020-08-10", "2020-08-11")
        )
        val cancelledFuture = activeFuture.copy(
            id = "res-3",
            status = ReservationStatus.CANCELLED
        )

        assertTrue(activeFuture.isUpcomingAndCancellable(todayIso = "2026-11-29"))
        assertFalse(pastActive.isUpcomingAndCancellable(todayIso = "2026-11-29"))
        assertFalse(cancelledFuture.isUpcomingAndCancellable(todayIso = "2026-11-29"))
    }

    @Test
    fun cancelReservation_changesStatusToCancelledAndMovesOutOfActiveHistory() {
        val activeRes = createActiveUpcomingReservation()
        var outcomeResult: Result<CancellationOutcome>? = null

        MockAppRepository.cancelReservation(activeRes.id) { result ->
            outcomeResult = result
        }

        assertNotNull(outcomeResult)
        assertTrue(outcomeResult!!.isSuccess)

        val outcome = outcomeResult!!.getOrThrow()
        assertEquals(ReservationStatus.CANCELLED, outcome.cancelledReservation.status)
        assertNotNull(outcome.cancelledReservation.cancelledAtMillis)

        // Verify reservation moves out of active list and updates in repository history
        val updatedInRepo = MockAppRepository.reservations.value.first { it.id == activeRes.id }
        assertEquals(ReservationStatus.CANCELLED, updatedInRepo.status)
        assertFalse(updatedInRepo.isUpcomingAndCancellable())
    }

    @Test
    fun cancelReservation_rejectsAlreadyCancelledReservation() {
        val activeRes = createActiveUpcomingReservation()
        MockAppRepository.cancelReservation(activeRes.id) {}

        var secondAttempt: Result<CancellationOutcome>? = null
        MockAppRepository.cancelReservation(activeRes.id) { result ->
            secondAttempt = result
        }

        assertNotNull(secondAttempt)
        assertTrue(secondAttempt!!.isFailure)
        assertTrue(secondAttempt!!.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun cancelReservation_rejectsAnotherEntrantsReservation() {
        val activeRes = createActiveUpcomingReservation()

        // Switch active session to a different entrant
        MockAppRepository.updateProfile(
            Profile(
                deviceId = "different-entrant-77",
                name = "Other User",
                email = "other@ualberta.ca",
                role = UserRole.ENTRANT
            )
        )

        var outcomeResult: Result<CancellationOutcome>? = null
        MockAppRepository.cancelReservation(activeRes.id) { result ->
            outcomeResult = result
        }

        assertNotNull(outcomeResult)
        assertTrue(outcomeResult!!.isFailure)
        assertTrue(outcomeResult!!.exceptionOrNull() is SecurityException)
    }

    // =========================================================================
    // US 01.07.02 — Cancellation Confirmation Notification & CSV Export
    // =========================================================================

    @Test
    fun cancelReservation_deliversConfirmationNotificationWithDetails() {
        val activeRes = createActiveUpcomingReservation()
        var outcomeResult: Result<CancellationOutcome>? = null

        MockAppRepository.cancelReservation(activeRes.id) { result ->
            outcomeResult = result
        }

        val outcome = outcomeResult!!.getOrThrow()
        assertTrue(outcome.notificationDelivered)

        val cancelNotif = MockAppRepository.notifications.value.firstOrNull {
            it.id == "notif-cancel-${activeRes.id}"
        }
        assertNotNull(cancelNotif)
        assertEquals("Reservation Cancelled", cancelNotif!!.title)
        assertTrue(cancelNotif.message.contains("Lake Louise Alpine Site"))
        assertTrue(cancelNotif.message.contains("2099-08-10"))
        assertTrue(cancelNotif.message.contains(activeRes.id))
    }

    @Test
    fun cancellationCsvExporter_exportsCancelledReservationDetails() {
        val activeRes = createActiveUpcomingReservation()
        var outcomeResult: Result<CancellationOutcome>? = null
        MockAppRepository.cancelReservation(activeRes.id) { result ->
            outcomeResult = result
        }

        val cancelled = outcomeResult!!.getOrThrow().cancelledReservation
        val csv = CancellationCsvExporter.buildCsvContent(cancelled)

        assertTrue(csv.startsWith("Campsite Name,Dates,Status,Cancellation Date,Confirmation ID\n"))
        assertTrue(csv.contains(cancelled.id))
        assertTrue(csv.contains("Lake Louise Alpine Site"))
        assertTrue(csv.contains("2099-08-10 to 2099-08-11"))
        assertTrue(csv.contains("CANCELLED"))
        assertEquals(
            "cancellation_${cancelled.id}.csv",
            CancellationCsvExporter.suggestedFileName(cancelled)
        )
    }
}

