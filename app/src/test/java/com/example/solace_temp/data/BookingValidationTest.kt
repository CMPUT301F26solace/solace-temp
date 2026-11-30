package com.example.solace_temp.data

import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class BookingValidationTest {
    private fun date(value: String): Long = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.parse(value)!!.time

    private val campsite = Campsite(id = "camp", ownerId = "owner")
    private val lottery = Lottery(
        id = "lottery", ownerId = "owner", campsiteIds = listOf("camp"),
        invitedWinnerIds = listOf("winner")
    )

    @Test fun bookedNightsExcludeCheckoutDay() {
        assertEquals(
            listOf("2027-05-07", "2027-05-08"),
            bookingNights(date("2027-05-07"), date("2027-05-09"))
        )
    }

    @Test fun rejectsEntrantsWhoDidNotWin() {
        assertEquals(
            "Only entrants selected in the lottery can confirm a reservation.",
            bookingValidationError(campsite, lottery, "not-winner", date("2027-05-07"),
                date("2027-05-09"), emptyList())
        )
    }

    @Test fun rejectsOverlappingConfirmedNights() {
        val reserved = Reservation(
            id = "existing", campsiteId = "camp", entrantId = "another",
            bookedDates = listOf("2027-05-08"), status = ReservationStatus.ACTIVE
        )
        assertEquals(
            "One or more selected dates are already booked.",
            bookingValidationError(campsite, lottery, "winner", date("2027-05-07"),
                date("2027-05-09"), listOf(reserved))
        )
    }

    @Test fun winnerCanBookAvailableNights() {
        assertNull(bookingValidationError(
            campsite, lottery, "winner", date("2027-05-07"), date("2027-05-09"), emptyList()
        ))
    }

    @Test fun rejectsCheckInInThePast() {
        assertEquals(
            "Check-in date cannot be in the past.",
            bookingValidationError(campsite, lottery, "winner", date("2027-05-07"),
                date("2027-05-09"), emptyList(), nowMillis = date("2027-05-10"))
        )
    }

    @Test fun winnerCanBookDatesWithinFutureBookingWindow() {
        val future = lottery.copy(
            bookingStartMillis = date("2027-05-01"),
            bookingEndMillis = date("2027-05-31")
        )
        assertNull(
            bookingValidationError(
                campsite = campsite,
                lottery = future,
                entrantId = "winner",
                checkInMillis = date("2027-05-07"),
                checkOutMillis = date("2027-05-09"),
                reservations = emptyList(),
                nowMillis = date("2027-04-01")
            )
        )
    }

    @Test fun rejectsBookingDatesOutsideAllowedBookingWindow() {
        val bounded = lottery.copy(
            bookingStartMillis = date("2027-05-01"),
            bookingEndMillis = date("2027-05-31")
        )
        assertEquals(
            "Selected dates are outside the allowed campsite booking dates.",
            bookingValidationError(
                campsite = campsite,
                lottery = bounded,
                entrantId = "winner",
                checkInMillis = date("2027-06-01"),
                checkOutMillis = date("2027-06-03"),
                reservations = emptyList(),
                nowMillis = date("2027-04-01")
            )
        )
    }

    @Test fun rejectsNightsNotListedAsAvailable() {
        val limited = campsite.copy(availableDates = listOf("2027-05-07"))
        assertEquals(
            "One or more selected nights are unavailable.",
            bookingValidationError(limited, lottery, "winner", date("2027-05-07"),
                date("2027-05-09"), emptyList())
        )
    }

    @Test fun rejectsBookingWhenRulesNotAgreed() {
        assertEquals(
            "You must agree to the campsite rules and policy before confirming your booking.",
            bookingValidationError(
                campsite = campsite,
                lottery = lottery,
                entrantId = "winner",
                checkInMillis = date("2027-05-07"),
                checkOutMillis = date("2027-05-09"),
                reservations = emptyList(),
                agreedToRules = false
            )
        )
    }

    @Test fun winnerCanBookCoOwnerCampsiteInJointLottery() {
        val coCampsite = Campsite(id = "co-camp", ownerId = "co-owner")
        val jointLottery = lottery.copy(
            coOwnerIds = listOf("co-owner"),
            campsiteIds = listOf("camp", "co-camp")
        )
        assertNull(
            bookingValidationError(
                campsite = coCampsite,
                lottery = jointLottery,
                entrantId = "winner",
                checkInMillis = date("2027-05-07"),
                checkOutMillis = date("2027-05-09"),
                reservations = emptyList()
            )
        )
    }

    @Test fun rejectsNonMemberCampsitesInJointLottery() {
        val jointLottery = lottery.copy(
            coOwnerIds = listOf("co-owner"),
            campsiteIds = listOf("camp", "co-camp")
        )
        val outsiderSiteInList = Campsite(id = "co-camp", ownerId = "stranger")
        assertEquals(
            "This campsite is not part of the selected lottery.",
            bookingValidationError(
                campsite = outsiderSiteInList,
                lottery = jointLottery,
                entrantId = "winner",
                checkInMillis = date("2027-05-07"),
                checkOutMillis = date("2027-05-09"),
                reservations = emptyList()
            )
        )

        val coOwnerUnlistedSite = Campsite(id = "unlisted-camp", ownerId = "co-owner")
        assertEquals(
            "This campsite is not part of the selected lottery.",
            bookingValidationError(
                campsite = coOwnerUnlistedSite,
                lottery = jointLottery,
                entrantId = "winner",
                checkInMillis = date("2027-05-07"),
                checkOutMillis = date("2027-05-09"),
                reservations = emptyList()
            )
        )
    }

    @Test fun rejectsBookingSecondCampsiteInSameJointLotteryWhenActiveReservationExists() {
        val coCampsite = Campsite(id = "co-camp", ownerId = "co-owner")
        val jointLottery = lottery.copy(
            coOwnerIds = listOf("co-owner"),
            campsiteIds = listOf("camp", "co-camp")
        )
        val existingReservation = Reservation(
            id = "res-1",
            campsiteId = "camp",
            entrantId = "winner",
            bookedDates = listOf("2027-05-07"),
            status = ReservationStatus.ACTIVE
        )

        assertEquals(
            "You already have a confirmed reservation for this lottery.",
            bookingValidationError(
                campsite = coCampsite,
                lottery = jointLottery,
                entrantId = "winner",
                checkInMillis = date("2027-05-10"),
                checkOutMillis = date("2027-05-12"),
                reservations = listOf(existingReservation)
            )
        )
    }

    @Test fun allowsBookingSecondCampsiteInJointLotteryIfPriorReservationCancelled() {
        val coCampsite = Campsite(id = "co-camp", ownerId = "co-owner")
        val jointLottery = lottery.copy(
            coOwnerIds = listOf("co-owner"),
            campsiteIds = listOf("camp", "co-camp")
        )
        val cancelledReservation = Reservation(
            id = "res-cancelled",
            campsiteId = "camp",
            entrantId = "winner",
            bookedDates = listOf("2027-05-07"),
            status = ReservationStatus.CANCELLED
        )

        assertNull(
            bookingValidationError(
                campsite = coCampsite,
                lottery = jointLottery,
                entrantId = "winner",
                checkInMillis = date("2027-05-10"),
                checkOutMillis = date("2027-05-12"),
                reservations = listOf(cancelledReservation)
            )
        )
    }
}
