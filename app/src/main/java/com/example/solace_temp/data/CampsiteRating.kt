package com.example.solace_temp.data

import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.UserRole

internal fun ratingVisit(
    profile: Profile,
    campsiteId: String,
    reservations: List<Reservation>,
    today: Long = campsiteCalendarDay()
): Reservation? {
    if (profile.role != UserRole.ENTRANT || campsiteId.isBlank()) return null
    return pastReservations(reservations.filter { it.campsiteId == campsiteId }, profile.deviceId, today)
        .firstOrNull()
}
