package com.example.solace_temp.data

import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import org.junit.Assert.*
import org.junit.Test

class PastReservationsTest {
    private val today = requireNotNull(parseUtcIsoDateMillis("2026-11-29"))
    private val stay = Reservation(id = "mine", entrantId = "A", bookedDates = listOf("2026-11-26"))
    private fun history(vararg rows: Reservation) = pastReservations(rows.toList(), "A", today)

    @Test fun onlyCompletedStaysForThisEntrant() {
        val rows = listOf(stay, stay.copy(entrantId = "B")) +
            listOf(ReservationStatus.CANCELLED, ReservationStatus.REJECTED, ReservationStatus.INVITED)
                .map { stay.copy(status = it) }
        assertEquals(listOf(stay), history(*rows.toTypedArray()))
        assertTrue(pastReservations(rows, "", today).isEmpty())
    }

    @Test fun checkoutTodayAndFutureEndDatesStayOutOfHistory() {
        for (date in listOf("2026-11-28", "2026-11-29", "2026-12-01")) {
            assertTrue(history(stay.copy(bookedDates = listOf(date), status = ReservationStatus.PAST)).isEmpty())
        }
    }

    @Test fun sortsByLastNightEvenWhenDatesAreUnordered() {
        val newer = stay.copy(id = "new", bookedDates = listOf("2026-11-27", "2026-11-26"), status = ReservationStatus.PAST)
        assertEquals(listOf(newer, stay), history(stay, newer))
    }

    @Test fun missingOrMalformedDatesCannotProveAStayEnded() {
        assertTrue(history(stay.copy(bookedDates = emptyList()), stay.copy(bookedDates = listOf("2026-02-30"))).isEmpty())
    }

    @Test fun legacyCheckoutIsExclusive() {
        assertEquals(listOf("2026-11-26", "2026-11-27"), legacyBookingNights("2026-11-26", "2026-11-28"))
    }

    @Test fun usesAlbertaCalendarDayAtUtcMidnight() {
        assertEquals(today, campsiteCalendarDay(today + 86_400_000L))
    }
}
