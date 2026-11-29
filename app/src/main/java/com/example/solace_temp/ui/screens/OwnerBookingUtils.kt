/**
 * OwnerBookingUtils.kt
 * 
 * Purpose: Utility functions and calendar status calculations for owner reservations, calendar date formatting,
 * ISO date parsing, and campsite status determination.
 * 
 * Issues / Outstanding Issues:
 * - Calendar day status checks assume UTC midnight boundaries for ISO date string matching.
 */
package com.example.solace_temp.ui.screens

import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** The reservation model stores individual booked days as yyyy-MM-dd strings. */
internal fun isIsoDate(value: String): Boolean {
    if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(value)) return false
    return try {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(value) != null
    } catch (_: Exception) {
        false
    }
}

internal fun todayIsoDate(): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

enum class OwnerReservationFilter {
    ALL,
    CURRENT,
    PAST,
    CANCELLED
}

enum class OwnerReservationDisplayStatus(val label: String) {
    CURRENT("Current"),
    PAST("Past"),
    CANCELLED("Cancelled")
}

internal fun ownerReservationDisplayStatus(
    reservation: Reservation,
    today: String = todayIsoDate()
): OwnerReservationDisplayStatus = when {
    reservation.status == ReservationStatus.CANCELLED -> OwnerReservationDisplayStatus.CANCELLED
    reservation.status == ReservationStatus.PAST -> OwnerReservationDisplayStatus.PAST
    reservation.status == ReservationStatus.ACTIVE &&
        reservation.bookedDates.any { isIsoDate(it) && it >= today } -> OwnerReservationDisplayStatus.CURRENT
    else -> OwnerReservationDisplayStatus.PAST
}

data class PartitionedOwnerReservations(
    val current: List<Reservation>,
    val past: List<Reservation>,
    val cancelled: List<Reservation>
) {
    val all: List<Reservation>
        get() = current + past + cancelled

    fun forFilter(filter: OwnerReservationFilter): List<Reservation> = when (filter) {
        OwnerReservationFilter.ALL -> all
        OwnerReservationFilter.CURRENT -> current
        OwnerReservationFilter.PAST -> past
        OwnerReservationFilter.CANCELLED -> cancelled
    }
}

/**
 * Partitions an owner's reservations across owned [campsites] (optionally narrowed to [campsiteId])
 * into current/upcoming, past, and cancelled buckets with deterministic ordering.
 */
fun partitionOwnerReservations(
    ownerId: String,
    campsites: List<Campsite>,
    reservations: List<Reservation>,
    campsiteId: String? = null,
    today: String = todayIsoDate()
): PartitionedOwnerReservations {
    val ownedIds = campsites.filter { it.ownerId == ownerId }.map { it.id }.toSet()
    val scopedReservations = reservations.filter { booking ->
        booking.campsiteId in ownedIds && (campsiteId == null || booking.campsiteId == campsiteId)
    }

    val current = scopedReservations
        .filter { booking ->
            booking.status == ReservationStatus.ACTIVE &&
                booking.bookedDates.any { isIsoDate(it) && it >= today }
        }
        .sortedBy { booking ->
            booking.bookedDates.filter(::isIsoDate).minOrNull() ?: "9999-12-31"
        }

    val past = scopedReservations
        .filter { booking ->
            val validDates = booking.bookedDates.filter(::isIsoDate)
            booking.status == ReservationStatus.PAST ||
                (booking.status == ReservationStatus.ACTIVE &&
                    validDates.isNotEmpty() &&
                    validDates.all { it < today })
        }
        .sortedByDescending { booking ->
            booking.bookedDates.filter(::isIsoDate).maxOrNull() ?: ""
        }

    val cancelled = scopedReservations
        .filter { it.status == ReservationStatus.CANCELLED }
        .sortedByDescending { it.cancelledAtMillis ?: 0L }

    return PartitionedOwnerReservations(
        current = current,
        past = past,
        cancelled = cancelled
    )
}

/** Filters and orders an owner's reservations according to [filter] and optional [campsiteId]. */
fun filterOwnerReservations(
    ownerId: String,
    campsites: List<Campsite>,
    reservations: List<Reservation>,
    filter: OwnerReservationFilter = OwnerReservationFilter.ALL,
    campsiteId: String? = null,
    today: String = todayIsoDate()
): List<Reservation> = partitionOwnerReservations(
    ownerId = ownerId,
    campsites = campsites,
    reservations = reservations,
    campsiteId = campsiteId,
    today = today
).forFilter(filter)

/** Only current or future confirmed bookings belonging to this owner. */
internal fun activeOwnerReservations(
    ownerId: String,
    campsites: List<Campsite>,
    reservations: List<Reservation>,
    today: String = todayIsoDate()
): List<Reservation> = filterOwnerReservations(
    ownerId = ownerId,
    campsites = campsites,
    reservations = reservations,
    filter = OwnerReservationFilter.CURRENT,
    campsiteId = null,
    today = today
)

/** The dates shown as booked are exactly the days recorded in a confirmed reservation. */
internal fun campsiteBookingsByDay(
    campsiteId: String,
    reservations: List<Reservation>
): Map<String, List<Reservation>> = reservations
    .filter { it.campsiteId == campsiteId && it.status == ReservationStatus.ACTIVE }
    .flatMap { booking ->
        booking.bookedDates.filter(::isIsoDate).distinct().map { date -> date to booking }
    }
    .groupBy({ it.first }, { it.second })

internal enum class CalendarDayStatus { BOOKED, BLOCKED, AVAILABLE }

internal fun calendarDayStatus(
    campsite: Campsite,
    date: String,
    bookingsByDay: Map<String, List<Reservation>>
): CalendarDayStatus {
    if (bookingsByDay[date].orEmpty().isNotEmpty()) return CalendarDayStatus.BOOKED
    if (campsite.availableDates.isNotEmpty() && date !in campsite.availableDates) {
        return CalendarDayStatus.BLOCKED
    }
    val dayMillis = try {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(date)?.time
    } catch (_: Exception) { null }
    if (dayMillis != null) {
        // Use date boundaries rather than comparing midnight against a timestamp with a time of day.
        val dayEnd = dayMillis + 86_400_000L - 1L
        if (campsite.bookingStartDateMillis?.let { dayEnd < it } == true ||
            campsite.bookingEndDateMillis?.let { dayMillis > it } == true
        ) return CalendarDayStatus.BLOCKED
    }
    return CalendarDayStatus.AVAILABLE
}

internal fun reservationDateRange(reservation: Reservation): String {
    val dates = reservation.bookedDates.filter(::isIsoDate).sorted()
    return when (dates.size) {
        0 -> "Dates not set"
        1 -> dates.first()
        else -> "${dates.first()} to ${dates.last()}"
    }
}
