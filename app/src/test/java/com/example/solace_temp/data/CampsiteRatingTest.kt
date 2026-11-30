package com.example.solace_temp.data

import com.example.solace_temp.models.*
import org.junit.Assert.*
import org.junit.Test

class CampsiteRatingTest {
    private val camper = Profile(deviceId = "a")
    private val stay = Reservation(entrantId = "a", campsiteId = "site", bookedDates = listOf("2026-05-02"))
    private val today = requireNotNull(parseUtcIsoDateMillis("2026-05-04"))

    @Test fun entrantCanRateAfterCheckoutDay() {
        assertEquals(stay, ratingVisit(camper, "site", listOf(stay), today))
        assertNull(ratingVisit(camper, "site", listOf(stay), today - 86_400_000L))
    }

    @Test fun requiresOwnConfirmedVisitAtThisCampsite() {
        listOf(ReservationStatus.CANCELLED, ReservationStatus.REJECTED, ReservationStatus.INVITED).forEach {
            assertNull(ratingVisit(camper, "site", listOf(stay.copy(status = it)), today))
        }
        assertNull(ratingVisit(camper, "other", listOf(stay), today))
        assertNull(ratingVisit(camper.copy(deviceId = "b"), "site", listOf(stay), today))
        assertNull(ratingVisit(camper.copy(role = UserRole.CAMPSITE_OWNER), "site", listOf(stay), today))
    }

    @Test fun secondEntrantAndEditedScoreUpdateAverage() {
        val first = RatingTotals(0.0, 0, null, 5)
        val second = RatingTotals(first.average, first.count, null, 3)
        assertEquals(4.0, second.average, 0.00001)
        val edited = RatingTotals(second.average, second.count, 5L, 1)
        assertEquals(2L, edited.count)
        assertEquals(2.0, edited.average, 0.00001)
    }

    @Test fun rejectsInvalidScores() {
        for (invalid in listOf(0, 6)) {
            assertTrue(runCatching { RatingTotals(0.0, 0, null, invalid) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
