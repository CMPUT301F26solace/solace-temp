package com.example.solace_temp.data

import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val DAY = 86_400_000L

/** Today's Alberta calendar date, represented at UTC midnight like the booking picker dates. */
internal fun campsiteCalendarDay(now: Long = System.currentTimeMillis()): Long {
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.CANADA).apply {
        timeZone = TimeZone.getTimeZone("America/Edmonton")
    }
    return requireNotNull(parseUtcIsoDateMillis(format.format(Date(now))))
}

internal fun checkoutMillis(reservation: Reservation): Long? {
    val nights = reservation.bookedDates.map { parseUtcIsoDateMillis(it) ?: return null }
    return nights.maxOrNull()?.plus(DAY)
}

internal fun pastReservations(
    reservations: List<Reservation>, entrantId: String, today: Long
): List<Reservation> {
    if (entrantId.isBlank()) return emptyList()
    return reservations.mapNotNull { reservation ->
        if (reservation.entrantId != entrantId ||
            reservation.status !in setOf(ReservationStatus.ACTIVE, ReservationStatus.PAST)) return@mapNotNull null
        val checkout = checkoutMillis(reservation) ?: return@mapNotNull null
        if (checkout < today) checkout to reservation else null
    }.sortedByDescending { it.first }.map { it.second }
}

/** Legacy records store check-in and exclusive checkout instead of individual nights. */
internal fun legacyBookingNights(start: String?, end: String?): List<String> {
    val first = start?.let(::parseUtcIsoDateMillis) ?: return emptyList()
    val checkout = end?.let(::parseUtcIsoDateMillis) ?: return emptyList()
    return bookingNights(first, checkout)
}
