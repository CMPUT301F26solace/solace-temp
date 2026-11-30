/**
 * CampsiteReservationTest.kt
 *
 * Purpose: Unit tests for confirming date selection, reservation creation,
 * and notification cleanup.
 */
package com.example.solace_temp

import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.models.AppNotification
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.UserRole
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

class CampsiteReservationTest {

    private var originalProfile = MockAppRepository.currentProfile.value
    private var originalNotifications = MockAppRepository.notifications.value
    private var createdCampsiteId: String? = null

    @Before
    fun setUp() {
        originalProfile = MockAppRepository.currentProfile.value
        originalNotifications = MockAppRepository.notifications.value
    }

    @After
    fun tearDown() {
        createdCampsiteId?.let { id ->
            MockAppRepository.updateProfile(originalProfile.copy(role = UserRole.ADMIN, isAdmin = true))
            MockAppRepository.removeCampsiteAsAdmin(id)
        }
        MockAppRepository.updateNotifications(originalNotifications)
        MockAppRepository.updateProfile(originalProfile)
        createdCampsiteId = null
    }

    private fun seedWinningLotteryCampsite(entrantId: String): Campsite {
        val ownerId = originalProfile.deviceId
        val campsite = MockAppRepository.createCampsite(
            Campsite(
                ownerId = ownerId,
                name = "Reservation Test Camp-${UUID.randomUUID().toString().take(6)}"
            )
        )
        createdCampsiteId = campsite.id
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        MockAppRepository.createLottery(
            Lottery(
                ownerId = ownerId,
                campsiteIds = listOf(campsite.id),
                registrationStartMillis = now - 2 * day,
                registrationEndMillis = now - day,
                bookingStartMillis = now - day,
                bookingEndMillis = 1_900_000_000_000L,
                maxWinners = 1,
                waitingListEntrantIds = listOf(entrantId),
                invitedWinnerIds = listOf(entrantId),
                isDrawn = true
            )
        )
        return campsite
    }

    @Test
    fun testCreateReservation_success() = runBlocking {
        val entrantId = "res-entrant-${UUID.randomUUID().toString().take(8)}"
        MockAppRepository.updateProfile(originalProfile.copy(deviceId = entrantId, role = UserRole.ENTRANT))
        val campsite = seedWinningLotteryCampsite(entrantId)
        val notificationId = "notif_win_001"
        val startDate = "2027-07-01"
        val endDate = "2027-07-07"

        @Suppress("DEPRECATION")
        val result = MockAppRepository.createReservation(
            campsiteId = campsite.id,
            notificationId = notificationId,
            startDate = startDate,
            endDate = endDate
        )

        assertTrue("Reservation should be created successfully", result)
        val saved = MockAppRepository.reservations.value.single {
            it.campsiteId == campsite.id && it.entrantId == entrantId
        }
        val receipt = MockAppRepository.notifications.value.single { it.reservationConfirmationId == saved.id }
        assertEquals(entrantId, receipt.recipientId)
        assertTrue(receipt.message.contains(saved.campsiteName))
        assertTrue(saved.bookedDates.all { receipt.message.contains(it) })
        assertEquals(campsite.pricePerNight * 6, saved.totalPrice!!, 0.001)
        assertEquals(6, saved.bookedDates.size)
        assertEquals("2027-07-01", saved.bookedDates.first())
        assertEquals("2027-07-06", saved.bookedDates.last())
    }

    @Test
    fun testCreateReservation_clearsNotification() = runBlocking {
        val entrantId = "res-entrant-${UUID.randomUUID().toString().take(8)}"
        MockAppRepository.updateProfile(originalProfile.copy(deviceId = entrantId, role = UserRole.ENTRANT))
        val campsite = seedWinningLotteryCampsite(entrantId)
        val notificationId = "notif_win_002"
        MockAppRepository.updateNotifications(
            originalNotifications + AppNotification(
                id = notificationId,
                recipientId = entrantId,
                senderId = originalProfile.deviceId,
                campsiteId = campsite.id,
                title = "You won the lottery!",
                message = "Confirm your stay",
                isLotteryWin = true
            )
        )

        @Suppress("DEPRECATION")
        val result = MockAppRepository.createReservation(
            campsiteId = campsite.id,
            notificationId = notificationId,
            startDate = "2027-08-10",
            endDate = "2027-08-15"
        )

        assertTrue("Reservation should be created successfully", result)
        val remainingNotifications = MockAppRepository.notifications.value
        val notificationStillExists = remainingNotifications.any { it.id == notificationId }

        assertFalse("Winning notification should be removed after booking", notificationStillExists)
    }

    @Test
    fun testCreateReservation_rejectsWhenRulesNotAgreed() = runBlocking {
        val entrantId = "res-entrant-${UUID.randomUUID().toString().take(8)}"
        MockAppRepository.updateProfile(originalProfile.copy(deviceId = entrantId, role = UserRole.ENTRANT))
        val campsite = seedWinningLotteryCampsite(entrantId)

        @Suppress("DEPRECATION")
        val result = MockAppRepository.createReservation(
            campsiteId = campsite.id,
            notificationId = "notif_win_003",
            startDate = "2027-09-01",
            endDate = "2027-09-03",
            agreedToRules = false
        )

        assertFalse("Reservation must be rejected when agreedToRules is false", result)
        assertTrue(MockAppRepository.reservations.value.none { it.campsiteId == campsite.id })
    }
}