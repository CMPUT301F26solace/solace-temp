package com.example.solace_temp.data

import com.example.solace_temp.models.Reservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReservationReceiptTest {
    private val booking = Reservation(
        id = "r1", entrantId = "entrant-A", campsiteId = "camp",
        campsiteName = "Banff, \"West\"", bookedDates = listOf("2027-05-01", "2027-05-02"),
        totalPrice = 130.0
    )

    @Test
    fun confirmationIdentifiesTheBookingAndItsEntrant() {
        val receipt = booking.confirmationNotification()
        assertEquals(booking.entrantId, receipt.recipientId)
        assertEquals(booking.id, receipt.reservationConfirmationId)
        assertEquals(receipt.id, booking.confirmationNotification().id)
        assertTrue(receipt.message.contains(booking.campsiteName))
        assertTrue(receipt.message.contains("Confirmation code: r1"))
        assertTrue(booking.bookedDates.all { receipt.message.contains(it) })
    }

    @Test
    fun exportQuotesCampsiteNameAndUsesRecordedPrice() {
        assertEquals(
            "Campsite Name,Dates,Price (CAD),Guests,Status,Confirmation Code\r\n" +
                "\"Banff, \"\"West\"\"\",2027-05-01; 2027-05-02,130.00,Not recorded,ACTIVE,r1\r\n",
            CancellationCsvExporter.reservationCsv(booking)
        )
    }

    @Test
    fun exportHandlesOlderBookingsWithMissingFields() {
        val csv = CancellationCsvExporter.reservationCsv(Reservation(id = "legacy"))
        assertTrue(csv.contains("Campsite Reservation,Not recorded,Not recorded,Not recorded,ACTIVE,legacy"))
    }
}
