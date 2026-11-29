package com.example.solace_temp.ui.screens

import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.isUpcomingAndCancellable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerBookingUtilsTest {
    private val site = Campsite(id = "owned", ownerId = "owner", name = "Test Site",
        availableDates = listOf("2027-05-10", "2027-05-11", "2027-05-12"))
    private val otherSite = Campsite(id = "other", ownerId = "someone-else")

    @Test fun onlyShowsFutureConfirmedReservationsForOwnedCampsites() {
        val reservations = listOf(
            Reservation(id = "good", campsiteId = "owned", bookedDates = listOf("2027-05-10"),
                status = ReservationStatus.ACTIVE),
            Reservation(id = "other", campsiteId = "other", bookedDates = listOf("2027-05-11"),
                status = ReservationStatus.ACTIVE),
            Reservation(id = "old", campsiteId = "owned", bookedDates = listOf("2025-01-01"),
                status = ReservationStatus.ACTIVE),
            Reservation(id = "cancel", campsiteId = "owned", bookedDates = listOf("2027-05-12"),
                status = ReservationStatus.CANCELLED)
        )
        assertEquals(listOf("good"), activeOwnerReservations("owner", listOf(site, otherSite),
            reservations, today = "2026-11-05").map { it.id })
    }

    @Test fun bookedDatesTakePriorityOverAvailableDates() {
        val booking = Reservation(id = "r1", campsiteId = "owned", entrantId = "e1",
            bookedDates = listOf("2027-05-10", "2027-05-11"))
        val byDay = campsiteBookingsByDay("owned", listOf(booking))
        assertEquals(CalendarDayStatus.BOOKED, calendarDayStatus(site, "2027-05-10", byDay))
        assertEquals(CalendarDayStatus.BOOKED, calendarDayStatus(site, "2027-05-11", byDay))
        assertEquals(CalendarDayStatus.AVAILABLE, calendarDayStatus(site, "2027-05-12", byDay))
        assertEquals(CalendarDayStatus.BLOCKED, calendarDayStatus(site, "2027-05-13", byDay))
        assertEquals("2027-05-10 to 2027-05-11", reservationDateRange(booking))
    }

    @Test fun ignoresCancelledAndInvalidBookedDays() {
        val cancelled = Reservation(campsiteId = "owned", status = ReservationStatus.CANCELLED,
            bookedDates = listOf("2027-05-10"))
        val invalid = Reservation(campsiteId = "owned", status = ReservationStatus.ACTIVE,
            bookedDates = listOf("not-a-date"))
        assertTrue(campsiteBookingsByDay("owned", listOf(cancelled, invalid)).isEmpty())
    }

    @Test fun partitionsCurrentPastAndCancelledWithExpectedSorting() {
        val siteTwo = Campsite(id = "owned-2", ownerId = "owner", name = "Second Site")
        val campsites = listOf(site, siteTwo, otherSite)
        val today = "2026-11-05"

        val currentSoon = Reservation(
            id = "cur-soon", campsiteId = "owned",
            bookedDates = listOf("2026-11-04", "2026-11-05"), status = ReservationStatus.ACTIVE
        )
        val currentLater = Reservation(
            id = "cur-later", campsiteId = "owned-2",
            bookedDates = listOf("2026-12-01", "2026-12-02"), status = ReservationStatus.ACTIVE
        )
        val pastActive = Reservation(
            id = "past-active", campsiteId = "owned",
            bookedDates = listOf("2026-10-01", "2026-10-03"), status = ReservationStatus.ACTIVE
        )
        val pastExplicit = Reservation(
            id = "past-explicit", campsiteId = "owned-2",
            bookedDates = listOf("2026-10-15", "2026-10-20"), status = ReservationStatus.PAST
        )
        val activeInvalidDates = Reservation(
            id = "invalid-active", campsiteId = "owned",
            bookedDates = listOf("not-a-date"), status = ReservationStatus.ACTIVE
        )
        val cancelledOld = Reservation(
            id = "cancel-old", campsiteId = "owned",
            bookedDates = listOf("2026-11-20"), status = ReservationStatus.CANCELLED,
            cancelledAtMillis = 1_000L
        )
        val cancelledNew = Reservation(
            id = "cancel-new", campsiteId = "owned-2",
            bookedDates = listOf("2026-11-22"), status = ReservationStatus.CANCELLED,
            cancelledAtMillis = 5_000L
        )
        val invited = Reservation(
            id = "invited", campsiteId = "owned",
            bookedDates = listOf("2026-11-25"), status = ReservationStatus.INVITED
        )
        val unowned = Reservation(
            id = "unowned", campsiteId = "other",
            bookedDates = listOf("2026-11-10"), status = ReservationStatus.ACTIVE
        )

        val allReservations = listOf(
            currentLater, currentSoon,
            pastActive, pastExplicit, activeInvalidDates,
            cancelledOld, cancelledNew,
            invited, unowned
        )

        val partitioned = partitionOwnerReservations("owner", campsites, allReservations, today = today)
        assertEquals(listOf("cur-soon", "cur-later"), partitioned.current.map { it.id })
        assertEquals(listOf("past-explicit", "past-active"), partitioned.past.map { it.id })
        assertEquals(listOf("cancel-new", "cancel-old"), partitioned.cancelled.map { it.id })
        assertEquals(
            listOf("cur-soon", "cur-later", "past-explicit", "past-active", "cancel-new", "cancel-old"),
            partitioned.all.map { it.id }
        )

        assertEquals(
            listOf("cur-soon", "cur-later"),
            filterOwnerReservations("owner", campsites, allReservations, OwnerReservationFilter.CURRENT, today = today).map { it.id }
        )
        assertEquals(
            listOf("past-explicit", "past-active"),
            filterOwnerReservations("owner", campsites, allReservations, OwnerReservationFilter.PAST, today = today).map { it.id }
        )
        assertEquals(
            listOf("cancel-new", "cancel-old"),
            filterOwnerReservations("owner", campsites, allReservations, OwnerReservationFilter.CANCELLED, today = today).map { it.id }
        )
        assertEquals(
            listOf("cur-soon", "cur-later", "past-explicit", "past-active", "cancel-new", "cancel-old"),
            filterOwnerReservations("owner", campsites, allReservations, OwnerReservationFilter.ALL, today = today).map { it.id }
        )
    }

    @Test fun filtersOwnerReservationsBySpecificCampsiteId() {
        val siteTwo = Campsite(id = "owned-2", ownerId = "owner", name = "Second Site")
        val campsites = listOf(site, siteTwo, otherSite)
        val today = "2026-11-05"

        val reservations = listOf(
            Reservation(id = "r-site1-cur", campsiteId = "owned", bookedDates = listOf("2026-11-10"), status = ReservationStatus.ACTIVE),
            Reservation(id = "r-site1-past", campsiteId = "owned", bookedDates = listOf("2026-10-01"), status = ReservationStatus.ACTIVE),
            Reservation(id = "r-site2-cur", campsiteId = "owned-2", bookedDates = listOf("2026-11-12"), status = ReservationStatus.ACTIVE),
            Reservation(id = "r-site2-cancel", campsiteId = "owned-2", bookedDates = listOf("2026-11-15"), status = ReservationStatus.CANCELLED, cancelledAtMillis = 2_000L),
            Reservation(id = "r-other", campsiteId = "other", bookedDates = listOf("2026-11-10"), status = ReservationStatus.ACTIVE)
        )

        assertEquals(
            listOf("r-site1-cur", "r-site1-past"),
            filterOwnerReservations("owner", campsites, reservations, OwnerReservationFilter.ALL, campsiteId = "owned", today = today).map { it.id }
        )
        assertEquals(
            listOf("r-site2-cancel"),
            filterOwnerReservations("owner", campsites, reservations, OwnerReservationFilter.CANCELLED, campsiteId = "owned-2", today = today).map { it.id }
        )
        assertTrue(
            filterOwnerReservations("owner", campsites, reservations, OwnerReservationFilter.ALL, campsiteId = "other", today = today).isEmpty()
        )
    }

    @Test fun pastAndCancelledReservationsAreNotUpcomingOrCancellable() {
        val pastActive = Reservation(
            id = "past-active", campsiteId = "owned",
            bookedDates = listOf("2025-01-01"), status = ReservationStatus.ACTIVE
        )
        val pastStatus = Reservation(
            id = "past-status", campsiteId = "owned",
            bookedDates = listOf("2027-05-10"), status = ReservationStatus.PAST
        )
        val cancelled = Reservation(
            id = "cancelled", campsiteId = "owned",
            bookedDates = listOf("2027-05-10"), status = ReservationStatus.CANCELLED
        )
        val upcoming = Reservation(
            id = "upcoming", campsiteId = "owned",
            bookedDates = listOf("2027-05-10"), status = ReservationStatus.ACTIVE
        )

        assertFalse(pastActive.isUpcomingAndCancellable(todayIso = "2026-11-05"))
        assertFalse(pastStatus.isUpcomingAndCancellable(todayIso = "2026-11-05"))
        assertFalse(cancelled.isUpcomingAndCancellable(todayIso = "2026-11-05"))
        assertTrue(upcoming.isUpcomingAndCancellable(todayIso = "2026-11-05"))
    }
}
