package com.example.solace_temp.data

import com.example.solace_temp.models.AppNotification
import com.example.solace_temp.models.Reservation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Builds the entrant's receipt from the reservation as it was booked. */
internal fun Reservation.confirmationNotification(): AppNotification {
    val dates = bookedDates.joinToString(", ")
    return AppNotification(
        id = "confirmation-$id",
        reservationConfirmationId = id,
        recipientId = entrantId,
        senderId = "system",
        campsiteId = campsiteId,
        title = "Reservation confirmed",
        message = "${campsiteName.ifBlank { "Campsite" }}\nBooked nights: $dates\nConfirmation code: $id",
        timestamp = SimpleDateFormat("MMM dd, yyyy · h:mm a", Locale.getDefault()).format(Date())
    )
}
