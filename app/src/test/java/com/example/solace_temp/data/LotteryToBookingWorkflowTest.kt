package com.example.solace_temp.data

import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.screens.CalendarDayStatus
import com.example.solace_temp.ui.screens.activeOwnerReservations
import com.example.solace_temp.ui.screens.calendarDayStatus
import com.example.solace_temp.ui.screens.campsiteBookingsByDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Exercises the owner/entrant workflow using the app's in-memory repository. */
class LotteryToBookingWorkflowTest {
    @Test
    fun lotteryWinnersCanBookAndOwnerCanSeeTheirDates() {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val ownerId = originalProfile.deviceId
        val suffix = UUID.randomUUID().toString().take(8)
        val firstEntrantId = "test-entrant-1-$suffix"
        val secondEntrantId = "test-entrant-2-$suffix"
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val checkIn = (now / day) * day + 30 * day
        val checkOut = checkIn + 2 * day
        var campsiteId: String? = null

        try {
            val campsite = repo.createCampsite(
                Campsite(
                    ownerId = ownerId,
                    name = "Workflow Test Camp",
                    bookingStartDateMillis = checkIn,
                    bookingEndDateMillis = checkOut + 3 * day
                )
            )
            campsiteId = campsite.id
            val lottery = repo.createLottery(
                Lottery(
                    ownerId = ownerId,
                    campsiteIds = listOf(campsite.id),
                    registrationStartMillis = now - 2 * day,
                    registrationEndMillis = now - day,
                    bookingStartMillis = now - day / 2,
                    bookingEndMillis = now + day,
                    maxWinners = 2,
                    waitlistCapacity = 2
                )
            )

            // Two entrants join the waitlist while the lottery accepts entries.
            for (entrantId in listOf(firstEntrantId, secondEntrantId)) {
                repo.updateProfile(originalProfile.copy(deviceId = entrantId, role = UserRole.ENTRANT))
                var joinError: String? = "Callback not called"
                repo.joinWaitingList(lottery.id, entrantId, com.example.solace_temp.data.WaitingListErrorCallback { joinError = it })
                assertNull(joinError)
            }
            assertEquals(
                setOf(firstEntrantId, secondEntrantId),
                repo.lotteries.value.single { it.id == lottery.id }.waitingListEntrantIds.toSet()
            )

            // Being on the waitlist is not enough to book before the draw.
            repo.updateProfile(originalProfile.copy(deviceId = firstEntrantId, role = UserRole.ENTRANT))
            var bookingError: String? = "Callback not called"
            repo.confirmBooking(campsite.id, lottery.id, checkIn, checkOut) { bookingError = it }
            assertEquals("Only entrants selected in the lottery can confirm a reservation.", bookingError)
            assertTrue(repo.reservations.value.none { it.campsiteId == campsite.id })

            // With two entrants and two winning spots, both must be selected.
            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            repo.drawLotteryWinners(lottery.id)
            val drawn = repo.lotteries.value.single { it.id == lottery.id }
            assertTrue(drawn.isDrawn)
            assertEquals(setOf(firstEntrantId, secondEntrantId), drawn.invitedWinnerIds.toSet())

            // Verify winner notifications were generated for each newly invited winner
            val winnerNotifs = repo.notifications.value.filter {
                it.isLotteryWin && it.campsiteId == campsite.id
            }
            assertEquals(2, winnerNotifs.size)
            assertEquals(setOf(firstEntrantId, secondEntrantId), winnerNotifs.map { it.recipientId }.toSet())

            // Verify duplicate notifications are avoided if drawLotteryWinners is called again
            val notifCountBeforeReDraw = repo.notifications.value.size
            repo.drawLotteryWinners(lottery.id)
            assertEquals(notifCountBeforeReDraw, repo.notifications.value.size)

            // The first winner books two nights; checkout day is not booked.
            repo.updateProfile(originalProfile.copy(deviceId = firstEntrantId, role = UserRole.ENTRANT))
            bookingError = "Callback not called"
            repo.confirmBooking(campsite.id, lottery.id, checkIn, checkOut) { bookingError = it }
            assertNull(bookingError)
            val firstBooking = repo.reservations.value.single {
                it.campsiteId == campsite.id && it.entrantId == firstEntrantId
            }
            assertEquals(ReservationStatus.ACTIVE, firstBooking.status)
            assertEquals(ownerId, firstBooking.ownerId)
            assertEquals(bookingNights(checkIn, checkOut), firstBooking.bookedDates)
            assertEquals(2, firstBooking.bookedDates.size)

            // A second winner cannot reserve one of the same nights.
            repo.updateProfile(originalProfile.copy(deviceId = secondEntrantId, role = UserRole.ENTRANT))
            bookingError = "Callback not called"
            repo.confirmBooking(campsite.id, lottery.id, checkIn + day, checkOut + day) {
                bookingError = it
            }
            assertEquals("One or more selected dates are already booked.", bookingError)
            assertTrue(repo.reservations.value.none {
                it.campsiteId == campsite.id && it.entrantId == secondEntrantId
            })

            // They can book different nights instead.
            bookingError = "Callback not called"
            repo.confirmBooking(campsite.id, lottery.id, checkOut, checkOut + day) { bookingError = it }
            assertNull(bookingError)

            // Both reservations are visible to the owner and shown as booked dates.
            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            val ownerBookings = activeOwnerReservations(
                repo.currentProfile.value.deviceId, repo.campsites.value, repo.reservations.value
            ).filter { it.campsiteId == campsite.id }
            assertEquals(setOf(firstEntrantId, secondEntrantId), ownerBookings.map { it.entrantId }.toSet())
            assertEquals(2, ownerBookings.size)

            val bookingsByDay = campsiteBookingsByDay(campsite.id, repo.reservations.value)
            for (night in bookingNights(checkIn, checkOut + day)) {
                assertEquals(CalendarDayStatus.BOOKED, calendarDayStatus(campsite, night, bookingsByDay))
            }
            val laterNight = bookingNights(checkOut + day, checkOut + 2 * day).single()
            assertEquals(CalendarDayStatus.AVAILABLE, calendarDayStatus(campsite, laterNight, bookingsByDay))
            assertFalse(bookingsByDay.containsKey(laterNight))
        } finally {
            repo.updateProfile(originalProfile)
            campsiteId?.let { repo.removeCampsiteAsAdmin(it) }
        }
    }

    @Test
    fun declineLotteryInvitationRemovesEntrantAndRedrawPicksReplacement() = kotlinx.coroutines.runBlocking {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val ownerId = originalProfile.deviceId
        val suffix = UUID.randomUUID().toString().take(8)
        val entrant1 = "entrant-decline-1-$suffix"
        val entrant2 = "entrant-decline-2-$suffix"
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        var campsiteId: String? = null

        try {
            val campsite = repo.createCampsite(
                Campsite(ownerId = ownerId, name = "Decline Test Camp")
            )
            campsiteId = campsite.id
            val lottery = repo.createLottery(
                Lottery(
                    ownerId = ownerId,
                    campsiteIds = listOf(campsite.id),
                    registrationStartMillis = now - 2 * day,
                    registrationEndMillis = now - day,
                    bookingStartMillis = now - day / 2,
                    bookingEndMillis = now + 10 * day,
                    maxWinners = 1
                )
            )

            // Both entrants join waitlist
            for (id in listOf(entrant1, entrant2)) {
                repo.updateProfile(originalProfile.copy(deviceId = id, role = UserRole.ENTRANT))
                repo.joinWaitingList(lottery.id, id) {}
            }

            // Draw 1 winner (with maxWinners = 1, one of them will win)
            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            repo.drawLotteryWinners(lottery.id)
            val initialDrawn = repo.lotteries.value.single { it.id == lottery.id }
            assertEquals(1, initialDrawn.invitedWinnerIds.size)
            val winnerId = initialDrawn.invitedWinnerIds.first()
            val remainingId = if (winnerId == entrant1) entrant2 else entrant1

            // Winner declines invitation
            repo.updateProfile(originalProfile.copy(deviceId = winnerId, role = UserRole.ENTRANT))
            val notif = repo.notifications.value.first { it.recipientId == winnerId && it.isLotteryWin }
            repo.declineLotteryInvitation(notif.id, campsite.id)

            val updatedAfterDecline = repo.lotteries.value.single { it.id == lottery.id }
            assertFalse(winnerId in updatedAfterDecline.invitedWinnerIds)
            assertFalse(winnerId in updatedAfterDecline.waitingListEntrantIds)

            // Owner triggers redraw
            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            repo.redrawLottery(lottery.id)

            val redrawn = repo.lotteries.value.single { it.id == lottery.id }
            assertEquals(listOf(remainingId), redrawn.invitedWinnerIds)
            assertFalse(winnerId in redrawn.invitedWinnerIds)
        } finally {
            repo.updateProfile(originalProfile)
            campsiteId?.let { repo.removeCampsiteAsAdmin(it) }
        }
    }

    @Test
    fun redrawLotteryDoesNotAddWinnersWhenMaxWinnersCapacityFull() {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val ownerId = originalProfile.deviceId
        val suffix = UUID.randomUUID().toString().take(8)
        val entrant1 = "entrant-full-1-$suffix"
        val entrant2 = "entrant-full-2-$suffix"
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        var campsiteId: String? = null

        try {
            val campsite = repo.createCampsite(
                Campsite(ownerId = ownerId, name = "Capacity Test Camp")
            )
            campsiteId = campsite.id
            val lottery = repo.createLottery(
                Lottery(
                    ownerId = ownerId,
                    campsiteIds = listOf(campsite.id),
                    registrationStartMillis = now - 2 * day,
                    registrationEndMillis = now - day,
                    bookingStartMillis = now - day / 2,
                    bookingEndMillis = now + 10 * day,
                    maxWinners = 1
                )
            )

            for (id in listOf(entrant1, entrant2)) {
                repo.updateProfile(originalProfile.copy(deviceId = id, role = UserRole.ENTRANT))
                repo.joinWaitingList(lottery.id, id) {}
            }

            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            repo.drawLotteryWinners(lottery.id)
            val initialWinners = repo.lotteries.value.single { it.id == lottery.id }.invitedWinnerIds

            // Attempting to redraw when maxWinners (1) is already satisfied should be a no-op
            repo.redrawLottery(lottery.id)
            val winnersAfterRedraw = repo.lotteries.value.single { it.id == lottery.id }.invitedWinnerIds
            assertEquals(initialWinners, winnersAfterRedraw)
        } finally {
            repo.updateProfile(originalProfile)
            campsiteId?.let { repo.removeCampsiteAsAdmin(it) }
        }
    }

    @Test
    fun drawLotteryWinnersHandlesEmptyWaitlistGracefully() {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val ownerId = originalProfile.deviceId
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        var campsiteId: String? = null

        try {
            val campsite = repo.createCampsite(
                Campsite(ownerId = ownerId, name = "Empty Waitlist Camp")
            )
            campsiteId = campsite.id
            val lottery = repo.createLottery(
                Lottery(
                    ownerId = ownerId,
                    campsiteIds = listOf(campsite.id),
                    registrationStartMillis = now - 2 * day,
                    registrationEndMillis = now - day,
                    bookingStartMillis = now - day / 2,
                    bookingEndMillis = now + 10 * day,
                    maxWinners = 3
                )
            )

            repo.drawLotteryWinners(lottery.id)
            val drawn = repo.lotteries.value.single { it.id == lottery.id }
            assertTrue(drawn.isDrawn)
            assertTrue(drawn.invitedWinnerIds.isEmpty())
        } finally {
            repo.updateProfile(originalProfile)
            campsiteId?.let { repo.removeCampsiteAsAdmin(it) }
        }
    }

    @Test
    fun waitlistCapacityEnforcementAndLeaveReopensSlot() {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val suffix = UUID.randomUUID().toString().take(8)
        val entrant1 = "capacity-entrant-1-$suffix"
        val entrant2 = "capacity-entrant-2-$suffix"
        val now = System.currentTimeMillis()
        val day = 86_400_000L

        val lottery = repo.createLottery(
            Lottery(
                ownerId = originalProfile.deviceId,
                registrationStartMillis = now - day,
                bookingEndMillis = now + 10 * day,
                waitlistCapacity = 1
            )
        )

        // First entrant joins
        repo.updateProfile(originalProfile.copy(deviceId = entrant1, role = UserRole.ENTRANT))
        var error1: String? = "Not set"
        repo.joinWaitingList(lottery.id, entrant1, com.example.solace_temp.data.WaitingListErrorCallback { error1 = it })
        assertNull(error1)

        // Second entrant tries to join -> blocked because capacity = 1
        repo.updateProfile(originalProfile.copy(deviceId = entrant2, role = UserRole.ENTRANT))
        var error2: String? = "Not set"
        repo.joinWaitingList(lottery.id, entrant2, com.example.solace_temp.data.WaitingListErrorCallback { error2 = it })
        assertEquals("This waiting list is full.", error2)

        // First entrant leaves
        repo.updateProfile(originalProfile.copy(deviceId = entrant1, role = UserRole.ENTRANT))
        repo.leaveWaitingList(lottery.id, entrant1)
        assertFalse(entrant1 in repo.lotteries.value.single { it.id == lottery.id }.waitingListEntrantIds)

        // Second entrant joins again -> succeeds now that slot opened
        repo.updateProfile(originalProfile.copy(deviceId = entrant2, role = UserRole.ENTRANT))
        var error3: String? = "Not set"
        repo.joinWaitingList(lottery.id, entrant2, com.example.solace_temp.data.WaitingListErrorCallback { error3 = it })
        assertNull(error3)
        assertTrue(entrant2 in repo.lotteries.value.single { it.id == lottery.id }.waitingListEntrantIds)
    }

    @Test
    fun bookingRequiresRulesAgreementAndPersistsAgreedToRules() = kotlinx.coroutines.runBlocking {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val ownerId = originalProfile.deviceId
        val suffix = UUID.randomUUID().toString().take(8)
        val entrantId = "rules-entrant-$suffix"
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val checkIn = (now / day) * day + 25 * day
        val checkOut = checkIn + 2 * day
        var campsiteId: String? = null

        try {
            val campsite = repo.createCampsite(
                Campsite(
                    ownerId = ownerId,
                    name = "Rules Test Camp",
                    bookingStartDateMillis = checkIn,
                    bookingEndDateMillis = checkOut + 2 * day
                )
            )
            campsiteId = campsite.id
            val lottery = repo.createLottery(
                Lottery(
                    ownerId = ownerId,
                    campsiteIds = listOf(campsite.id),
                    registrationStartMillis = now - 2 * day,
                    registrationEndMillis = now - day,
                    bookingStartMillis = now - day,
                    bookingEndMillis = now + day,
                    maxWinners = 1,
                    waitingListEntrantIds = listOf(entrantId),
                    invitedWinnerIds = listOf(entrantId),
                    isDrawn = true
                )
            )

            repo.updateProfile(originalProfile.copy(deviceId = entrantId, role = UserRole.ENTRANT))
            var errorWhenNotAgreed: String? = "Callback not called"
            repo.confirmBooking(
                campsiteId = campsite.id,
                lotteryId = lottery.id,
                checkInMillis = checkIn,
                checkOutMillis = checkOut,
                agreedToRules = false
            ) { errorWhenNotAgreed = it }
            assertEquals(
                "You must agree to the campsite rules and policy before confirming your booking.",
                errorWhenNotAgreed
            )
            assertTrue(repo.reservations.value.none { it.campsiteId == campsite.id })

            // Direct createReservation must also reject when agreedToRules is false
            assertFalse(
                repo.createReservation(
                    campsiteId = campsite.id,
                    notificationId = "notif-1",
                    startDate = "2027-07-01",
                    endDate = "2027-07-03",
                    agreedToRules = false
                )
            )

            var errorWhenAgreed: String? = "Callback not called"
            repo.confirmBooking(
                campsiteId = campsite.id,
                lotteryId = lottery.id,
                checkInMillis = checkIn,
                checkOutMillis = checkOut,
                agreedToRules = true
            ) { errorWhenAgreed = it }
            assertNull(errorWhenAgreed)

            val saved = repo.reservations.value.single {
                it.campsiteId == campsite.id && it.entrantId == entrantId
            }
            assertTrue(saved.agreedToRules)
        } finally {
            repo.updateProfile(originalProfile)
            campsiteId?.let { repo.removeCampsiteAsAdmin(it) }
        }
    }

    @Test
    fun ownerCancellationFreesSlotsNotifiesEntrantAndRejectsInvalidStates() {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val ownerId = originalProfile.deviceId
        val suffix = UUID.randomUUID().toString().take(8)
        val firstEntrantId = "cancel-entrant-1-$suffix"
        val secondEntrantId = "cancel-entrant-2-$suffix"
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val checkIn = (now / day) * day + 20 * day
        val checkOut = checkIn + 2 * day
        var campsiteId: String? = null

        try {
            val campsite = repo.createCampsite(
                Campsite(
                    ownerId = ownerId,
                    name = "Owner Cancel Camp",
                    bookingStartDateMillis = checkIn,
                    bookingEndDateMillis = checkOut + 2 * day
                )
            )
            campsiteId = campsite.id
            val lottery = repo.createLottery(
                Lottery(
                    ownerId = ownerId,
                    campsiteIds = listOf(campsite.id),
                    registrationStartMillis = now - 2 * day,
                    registrationEndMillis = now - day,
                    bookingStartMillis = now - day,
                    bookingEndMillis = now + day,
                    maxWinners = 2,
                    waitingListEntrantIds = listOf(firstEntrantId, secondEntrantId),
                    invitedWinnerIds = listOf(firstEntrantId, secondEntrantId),
                    isDrawn = true
                )
            )

            // First entrant confirms booking
            repo.updateProfile(originalProfile.copy(deviceId = firstEntrantId, role = UserRole.ENTRANT))
            var bookingError: String? = "Not set"
            repo.confirmBooking(campsite.id, lottery.id, checkIn, checkOut) { bookingError = it }
            assertNull(bookingError)

            val reservation = repo.reservations.value.single {
                it.campsiteId == campsite.id && it.entrantId == firstEntrantId
            }

            // Non-owner cannot cancel as owner
            repo.updateProfile(originalProfile.copy(deviceId = secondEntrantId, role = UserRole.ENTRANT, isAdmin = false))
            var nonOwnerResult: Result<com.example.solace_temp.models.CancellationOutcome>? = null
            repo.cancelReservationAsOwner(reservation.id, "Unauthorized") { nonOwnerResult = it }
            val nonOwnerOutcome = requireNotNull(nonOwnerResult)
            assertTrue(nonOwnerOutcome.isFailure)
            assertTrue(nonOwnerOutcome.exceptionOrNull() is SecurityException)

            // Owner cancels the reservation with a reason
            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            var ownerResult: Result<com.example.solace_temp.models.CancellationOutcome>? = null
            repo.cancelReservationAsOwner(reservation.id, "Storm damage cleanup") { ownerResult = it }
            val ownerOutcome = requireNotNull(ownerResult)
            assertTrue(ownerOutcome.isSuccess)

            val outcome = ownerOutcome.getOrThrow()
            assertEquals(ReservationStatus.CANCELLED, outcome.cancelledReservation.status)
            assertTrue((outcome.cancelledReservation.cancelledAtMillis ?: 0L) > 0L)
            assertTrue(outcome.notificationDelivered)

            // Entrant received a notification explaining owner cancellation with details & reason
            val entrantNotif = repo.notifications.value.firstOrNull {
                it.recipientId == firstEntrantId && it.campsiteId == campsite.id
            }
            assertTrue(entrantNotif != null)
            assertEquals(ownerId, entrantNotif!!.senderId)
            assertTrue(entrantNotif.message.contains("Owner Cancel Camp"))
            assertTrue(entrantNotif.message.contains(reservation.id))
            assertTrue(entrantNotif.message.contains("Storm damage cleanup"))
            for (night in reservation.bookedDates) {
                assertTrue(entrantNotif.message.contains(night))
            }

            // Re-cancelling an already cancelled reservation is rejected
            var doubleCancelResult: Result<com.example.solace_temp.models.CancellationOutcome>? = null
            repo.cancelReservationAsOwner(reservation.id) { doubleCancelResult = it }
            assertTrue(doubleCancelResult!!.isFailure)

            // Slots are now free: calendar shows AVAILABLE and second entrant can book those same dates
            val bookingsByDay = campsiteBookingsByDay(campsite.id, repo.reservations.value)
            for (night in reservation.bookedDates) {
                assertEquals(CalendarDayStatus.AVAILABLE, calendarDayStatus(campsite, night, bookingsByDay))
            }
            repo.updateProfile(originalProfile.copy(deviceId = secondEntrantId, role = UserRole.ENTRANT))
            var rebookError: String? = "Not set"
            repo.confirmBooking(campsite.id, lottery.id, checkIn, checkOut) { rebookError = it }
            assertNull(rebookError)
        } finally {
            repo.updateProfile(originalProfile)
            campsiteId?.let { repo.removeCampsiteAsAdmin(it) }
        }
    }

    @Test
    fun jointLotteryInviteAcceptBookAttributesReservationToCampsiteOwner() {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val suffix = UUID.randomUUID().toString().take(8)
        val leadOwnerId = originalProfile.deviceId
        val coOwnerId = "co-owner-$suffix"
        val winnerId = "joint-winner-$suffix"
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val checkIn = (now / day) * day + 35 * day
        val checkOut = checkIn + 2 * day
        var leadSiteId: String? = null
        var coSiteId: String? = null

        try {
            // Register co-owner profile and both owners' campsites
            repo.updateProfile(
                originalProfile.copy(
                    deviceId = coOwnerId,
                    name = "Co-Owner Sam",
                    role = UserRole.CAMPSITE_OWNER,
                    isAdmin = false
                )
            )
            val coSite = repo.createCampsite(
                Campsite(
                    ownerId = coOwnerId,
                    name = "Co-Owner Ridge",
                    bookingStartDateMillis = checkIn,
                    bookingEndDateMillis = checkOut + 2 * day
                )
            )
            coSiteId = coSite.id

            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            val leadSite = repo.createCampsite(
                Campsite(
                    ownerId = leadOwnerId,
                    name = "Lead Pine Site",
                    bookingStartDateMillis = checkIn,
                    bookingEndDateMillis = checkOut + 2 * day
                )
            )
            leadSiteId = leadSite.id

            val lottery = repo.createLottery(
                Lottery(
                    name = "Joint Mountain Draw",
                    ownerId = leadOwnerId,
                    campsiteIds = listOf(leadSite.id),
                    registrationStartMillis = now - 60_000L,
                    registrationEndMillis = now + 5 * day,
                    bookingStartMillis = checkIn - day,
                    bookingEndMillis = checkOut + 3 * day,
                    maxWinners = 2
                )
            )

            // Lead owner invites co-owner
            var inviteResult: Result<Unit>? = null
            repo.inviteOwnersToLottery(lottery.id, listOf(coOwnerId)) { inviteResult = it }
            assertTrue(inviteResult?.isSuccess == true)

            val afterInvite = repo.lotteries.value.single { it.id == lottery.id }
            assertEquals(listOf(coOwnerId), afterInvite.invitedOwnerIds)
            assertTrue(
                repo.notifications.value.any {
                    it.recipientId == coOwnerId && it.title == "Joint Lottery Invitation"
                }
            )

            // Co-owner accepts and adds their campsite
            repo.updateProfile(
                originalProfile.copy(
                    deviceId = coOwnerId,
                    name = "Co-Owner Sam",
                    role = UserRole.CAMPSITE_OWNER
                )
            )
            var acceptResult: Result<Unit>? = null
            repo.respondToLotteryInvite(
                lotteryId = lottery.id,
                accept = true,
                selectedCampsiteIds = listOf(coSite.id)
            ) { acceptResult = it }
            assertTrue(acceptResult?.isSuccess == true)

            val afterAccept = repo.lotteries.value.single { it.id == lottery.id }
            assertFalse(coOwnerId in afterAccept.invitedOwnerIds)
            assertTrue(coOwnerId in afterAccept.coOwnerIds)
            assertEquals(setOf(leadSite.id, coSite.id), afterAccept.campsiteIds.toSet())
            assertTrue(afterAccept.isManagedBy(leadOwnerId))
            assertTrue(afterAccept.isManagedBy(coOwnerId))

            // Entrant joins waitlist and wins draw
            repo.updateProfile(originalProfile.copy(deviceId = winnerId, role = UserRole.ENTRANT))
            var joinErr: String? = "Not set"
            repo.joinWaitingList(lottery.id, winnerId, com.example.solace_temp.data.WaitingListErrorCallback { joinErr = it })
            assertNull(joinErr)

            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            repo.drawLotteryWinners(lottery.id)

            // Winner books the co-owner's campsite
            repo.updateProfile(originalProfile.copy(deviceId = winnerId, role = UserRole.ENTRANT))
            var bookErr: String? = "Not set"
            repo.confirmBooking(coSite.id, lottery.id, checkIn, checkOut) { bookErr = it }
            assertNull(bookErr)

            val savedReservation = repo.reservations.value.single {
                it.campsiteId == coSite.id && it.entrantId == winnerId
            }
            // Reservation ownerId must match the booked campsite's owner, NOT the lead lottery owner
            assertEquals(coOwnerId, savedReservation.ownerId)
            assertTrue(savedReservation.ownerId != leadOwnerId)

            val coOwnerBookings = activeOwnerReservations(
                coOwnerId,
                repo.campsites.value,
                repo.reservations.value
            )
            assertTrue(coOwnerBookings.any { it.id == savedReservation.id })
        } finally {
            repo.updateProfile(originalProfile.copy(role = UserRole.ADMIN, isAdmin = true))
            leadSiteId?.let { repo.removeCampsiteAsAdmin(it) }
            coSiteId?.let { repo.removeCampsiteAsAdmin(it) }
            repo.updateProfile(originalProfile)
        }
    }

    @Test
    fun jointLotteryDeclineAndLeaveRemoveOwnerAndCampsitesCleanly() {
        val repo = MockAppRepository
        val originalProfile = repo.currentProfile.value
        val suffix = UUID.randomUUID().toString().take(8)
        val leadOwnerId = originalProfile.deviceId
        val coOwnerA = "co-owner-a-$suffix"
        val coOwnerB = "co-owner-b-$suffix"
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        var leadSiteId: String? = null
        var coSiteIdA: String? = null

        try {
            repo.updateProfile(originalProfile.copy(deviceId = coOwnerA, role = UserRole.CAMPSITE_OWNER))
            val coSiteA = repo.createCampsite(Campsite(ownerId = coOwnerA, name = "Co Site A"))
            coSiteIdA = coSiteA.id

            repo.updateProfile(originalProfile.copy(deviceId = coOwnerB, role = UserRole.CAMPSITE_OWNER))
            repo.updateProfile(originalProfile.copy(role = UserRole.CAMPSITE_OWNER))
            val leadSite = repo.createCampsite(Campsite(ownerId = leadOwnerId, name = "Lead Site"))
            leadSiteId = leadSite.id

            val lottery = repo.createLottery(
                Lottery(
                    name = "Joint Leave & Decline Test",
                    ownerId = leadOwnerId,
                    campsiteIds = listOf(leadSite.id),
                    registrationStartMillis = now - 60_000L,
                    registrationEndMillis = now + 5 * day,
                    bookingStartMillis = now + 15 * day,
                    bookingEndMillis = now + 20 * day,
                    maxWinners = 2
                )
            )

            var inviteRes: Result<Unit>? = null
            repo.inviteOwnersToLottery(lottery.id, listOf(coOwnerA, coOwnerB)) { inviteRes = it }
            assertTrue(inviteRes?.isSuccess == true)

            // coOwnerB declines
            repo.updateProfile(originalProfile.copy(deviceId = coOwnerB, role = UserRole.CAMPSITE_OWNER))
            var declineRes: Result<Unit>? = null
            repo.respondToLotteryInvite(lottery.id, accept = false) { declineRes = it }
            assertTrue(declineRes?.isSuccess == true)

            val afterDecline = repo.lotteries.value.single { it.id == lottery.id }
            assertFalse(coOwnerB in afterDecline.invitedOwnerIds)
            assertFalse(coOwnerB in afterDecline.coOwnerIds)
            assertEquals(listOf(leadSite.id), afterDecline.campsiteIds)

            // coOwnerA accepts, then leaves before registration closes
            repo.updateProfile(originalProfile.copy(deviceId = coOwnerA, role = UserRole.CAMPSITE_OWNER))
            var acceptRes: Result<Unit>? = null
            repo.respondToLotteryInvite(lottery.id, accept = true, selectedCampsiteIds = listOf(coSiteA.id)) {
                acceptRes = it
            }
            assertTrue(acceptRes?.isSuccess == true)
            assertTrue(coSiteA.id in repo.lotteries.value.single { it.id == lottery.id }.campsiteIds)

            var leaveRes: Result<Unit>? = null
            repo.leaveJointLottery(lottery.id) { leaveRes = it }
            assertTrue(leaveRes?.isSuccess == true)

            val afterLeave = repo.lotteries.value.single { it.id == lottery.id }
            assertFalse(coOwnerA in afterLeave.coOwnerIds)
            assertEquals(listOf(leadSite.id), afterLeave.campsiteIds)
        } finally {
            repo.updateProfile(originalProfile.copy(role = UserRole.ADMIN, isAdmin = true))
            leadSiteId?.let { repo.removeCampsiteAsAdmin(it) }
            coSiteIdA?.let { repo.removeCampsiteAsAdmin(it) }
            repo.updateProfile(originalProfile)
        }
    }
}
