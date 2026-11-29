/**
 * BookingRulesAgreementTest.kt
 *
 * Purpose: Instrumented Compose UI tests verifying that winning entrants must read
 * the campsite's rules and policies and check the agreement checkbox before
 * confirming a reservation in both EntrantLotteryPlaceholderScreen and
 * CampsiteReservationScreen, and that Reservation.agreedToRules is persisted as true.
 */
package com.example.solace_temp

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.data.bookingNights
import com.example.solace_temp.data.bookingValidationError
import com.example.solace_temp.models.AppNotification
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.components.DEFAULT_CAMPSITE_RULES_AND_POLICY
import com.example.solace_temp.ui.screens.CampsiteReservationScreen
import com.example.solace_temp.ui.screens.EntrantLotteryPlaceholderScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
class BookingRulesAgreementTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class BookingTestRepository : AppRepository by MockAppRepository {
        val profileFlow = MutableStateFlow(
            Profile(deviceId = "entrant-rules-1", name = "Alex", role = UserRole.ENTRANT)
        )
        val campsiteFlow = MutableStateFlow<List<Campsite>>(emptyList())
        val lotteryFlow = MutableStateFlow<List<Lottery>>(emptyList())
        val reservationFlow = MutableStateFlow<List<Reservation>>(emptyList())
        val notificationFlow = MutableStateFlow<List<AppNotification>>(emptyList())

        var createReservationCalls = 0
        var lastAgreedToRules: Boolean? = null

        override val currentProfile: StateFlow<Profile> = profileFlow
        override val campsites: StateFlow<List<Campsite>> = campsiteFlow
        override val lotteries: StateFlow<List<Lottery>> = lotteryFlow
        override val reservations: StateFlow<List<Reservation>> = reservationFlow
        override val notifications: StateFlow<List<AppNotification>> = notificationFlow
        override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)

        override fun confirmBooking(
            campsiteId: String,
            lotteryId: String,
            checkInMillis: Long,
            checkOutMillis: Long,
            agreedToRules: Boolean,
            onResult: (String?) -> Unit
        ) {
            val site = campsiteFlow.value.find { it.id == campsiteId }
            val lottery = lotteryFlow.value.find { it.id == lotteryId }
            val entrantId = profileFlow.value.deviceId
            if (site == null || lottery == null) {
                onResult("Campsite or lottery not found.")
                return
            }
            val nights = bookingNights(checkInMillis, checkOutMillis)
            val err = bookingValidationError(
                campsite = site,
                lottery = lottery,
                entrantId = entrantId,
                checkInMillis = checkInMillis,
                checkOutMillis = checkOutMillis,
                reservations = reservationFlow.value,
                agreedToRules = agreedToRules
            )
            if (err != null) {
                onResult(err)
                return
            }
            val booking = Reservation(
                id = "res-test-${reservationFlow.value.size + 1}",
                campsiteId = site.id,
                campsiteName = site.name,
                entrantId = entrantId,
                ownerId = site.ownerId,
                bookedDates = nights,
                status = ReservationStatus.ACTIVE,
                agreedToRules = agreedToRules
            )
            reservationFlow.value = reservationFlow.value + booking
            onResult(null)
        }

        override suspend fun createReservation(
            campsiteId: String,
            notificationId: String,
            startDate: String,
            endDate: String
        ): Boolean = createReservation(campsiteId, notificationId, startDate, endDate, true)

        override suspend fun createReservation(
            campsiteId: String,
            notificationId: String,
            startDate: String,
            endDate: String,
            agreedToRules: Boolean
        ): Boolean {
            createReservationCalls++
            lastAgreedToRules = agreedToRules
            if (!agreedToRules) return false
            val site = campsiteFlow.value.find { it.id == campsiteId }
            reservationFlow.value = reservationFlow.value + Reservation(
                id = "res-direct-${reservationFlow.value.size + 1}",
                campsiteId = campsiteId,
                campsiteName = site?.name.orEmpty(),
                entrantId = profileFlow.value.deviceId,
                ownerId = site?.ownerId.orEmpty(),
                bookedDates = listOf(startDate, endDate),
                status = ReservationStatus.ACTIVE,
                agreedToRules = agreedToRules
            )
            return true
        }
    }

    private fun selectFutureDatesInDateRangePicker(startMillis: Long, endMillis: Long) {
        // Switch DateRangePicker to text input mode so date selection is deterministic regardless of viewport height
        composeRule.onNodeWithContentDescription("Switch to text input mode").performClick()

        val format = SimpleDateFormat("MMddyyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startText = format.format(startMillis)
        val endText = format.format(endMillis)

        composeRule.onNodeWithText("Start date").performClick().performTextInput(startText)
        composeRule.onNodeWithText("End date").performClick().performTextInput(endText)
        composeRule.onNodeWithText("Continue").performClick()
    }

    @Test
    fun entrantLotteryBooking_requiresRulesCheckbox_displaysPolicy_resetsOnReopen_andSavesAgreedToRules() {
        val repo = BookingTestRepository()
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, 10)
        }
        val checkInMillis = cal.timeInMillis
        cal.add(Calendar.DAY_OF_MONTH, 2)
        val checkOutMillis = cal.timeInMillis

        val dayMillis = 86_400_000L
        val customRules = "Bear-proof food storage required. Quiet hours 10 PM - 7 AM."

        val campsite = Campsite(
            id = "camp-rules-1",
            ownerId = "owner-1",
            name = "Jasper Pine Ridge",
            rulesAndPolicy = customRules,
            bookingStartDateMillis = checkInMillis - 5 * dayMillis,
            bookingEndDateMillis = checkOutMillis + 15 * dayMillis
        )
        val lottery = Lottery(
            id = "lot-rules-1",
            name = "Summer Pine Draw",
            ownerId = "owner-1",
            campsiteIds = listOf(campsite.id),
            registrationStartMillis = System.currentTimeMillis() - 10 * dayMillis,
            registrationEndMillis = System.currentTimeMillis() - 2 * dayMillis,
            bookingStartMillis = campsite.bookingStartDateMillis,
            bookingEndMillis = campsite.bookingEndDateMillis,
            maxWinners = 1,
            waitingListEntrantIds = listOf("entrant-rules-1"),
            invitedWinnerIds = listOf("entrant-rules-1"),
            isDrawn = true
        )
        repo.campsiteFlow.value = listOf(campsite)
        repo.lotteryFlow.value = listOf(lottery)

        composeRule.setContent {
            MaterialTheme {
                EntrantLotteryPlaceholderScreen(
                    lotteryId = lottery.id,
                    repository = repo,
                    onBack = {}
                )
            }
        }

        // Open booking date picker and pick valid dates
        composeRule.onNodeWithText("Select Dates & Book").performScrollTo().performClick()
        selectFutureDatesInDateRangePicker(checkInMillis, checkOutMillis)

        // Confirmation dialog shows custom rules and keeps Confirm Booking disabled until checked
        composeRule.onNodeWithTag("rules_policy_box").assertIsDisplayed()
        composeRule.onNodeWithText(customRules).assertIsDisplayed()
        composeRule.onNodeWithTag("checkbox_agree_rules").assertIsOff()
        composeRule.onNodeWithText("Confirm Booking").assertIsNotEnabled()
        assertTrue(repo.reservationFlow.value.isEmpty())

        // Check the box, then cancel and reopen to ensure checkbox state resets
        composeRule.onNodeWithTag("checkbox_agree_rules").performClick()
        composeRule.onNodeWithTag("checkbox_agree_rules").assertIsOn()
        composeRule.onNodeWithText("Confirm Booking").assertIsEnabled()

        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(repo.reservationFlow.value.isEmpty())

        // Reopen booking flow and verify checkbox starts unchecked again
        composeRule.onNodeWithText("Select Dates & Book").performScrollTo().performClick()
        selectFutureDatesInDateRangePicker(checkInMillis, checkOutMillis)

        composeRule.onNodeWithTag("checkbox_agree_rules").assertIsOff()
        composeRule.onNodeWithText("Confirm Booking").assertIsNotEnabled()

        // Agree to rules and confirm booking
        composeRule.onNodeWithTag("checkbox_agree_rules").performClick()
        composeRule.onNodeWithTag("checkbox_agree_rules").assertIsOn()
        composeRule.onNodeWithText("Confirm Booking").assertIsEnabled().performClick()

        composeRule.waitForIdle()
        assertEquals(1, repo.reservationFlow.value.size)
        val saved = repo.reservationFlow.value.single()
        assertTrue(saved.agreedToRules)
        assertEquals(campsite.id, saved.campsiteId)
    }

    @Test
    fun campsiteReservationScreen_displaysRules_blocksSubmitUntilChecked_andPersistsAgreedToRules() {
        val repo = BookingTestRepository()
        val customRules = "No generators allowed. Pack out all trash."
        val campsite = Campsite(
            id = "camp-direct-1",
            ownerId = "owner-2",
            name = "Spray Lakes Meadow",
            rulesAndPolicy = customRules
        )
        repo.campsiteFlow.value = listOf(campsite)

        var confirmed = false
        composeRule.setContent {
            MaterialTheme {
                CampsiteReservationScreen(
                    campsiteId = campsite.id,
                    notificationId = "notif-1",
                    repository = repo,
                    onReservationConfirmed = { startDate, endDate, onError ->
                        runBlocking {
                            val ok = repo.createReservation(
                                campsiteId = campsite.id,
                                notificationId = "notif-1",
                                startDate = startDate,
                                endDate = endDate,
                                agreedToRules = true
                            )
                            if (ok) confirmed = true else onError("Failed")
                        }
                    },
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("rules_policy_box").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(customRules).assertIsDisplayed()
        composeRule.onNodeWithTag("checkbox_agree_rules").performScrollTo().assertIsOff()
        composeRule.onNodeWithText("Confirm Booking").performScrollTo().assertIsNotEnabled()
        assertFalse(confirmed)
        assertEquals(0, repo.createReservationCalls)

        // Agree via checkbox and submit
        composeRule.onNodeWithTag("checkbox_agree_rules").performClick()
        composeRule.onNodeWithTag("checkbox_agree_rules").assertIsOn()
        composeRule.onNodeWithText("Confirm Booking").assertIsEnabled().performClick()

        composeRule.waitForIdle()
        assertTrue(confirmed)
        assertEquals(1, repo.createReservationCalls)
        assertEquals(true, repo.lastAgreedToRules)
        assertTrue(repo.reservationFlow.value.single().agreedToRules)
    }

    @Test
    fun campsiteReservationScreen_blankRules_showsDefaultPolicy_andClickableLabelTogglesCheckbox() {
        val repo = BookingTestRepository()
        val campsite = Campsite(
            id = "camp-default-rules",
            ownerId = "owner-3",
            name = "Default Policy Site",
            rulesAndPolicy = ""
        )
        repo.campsiteFlow.value = listOf(campsite)

        composeRule.setContent {
            MaterialTheme {
                CampsiteReservationScreen(
                    campsiteId = campsite.id,
                    notificationId = "notif-2",
                    repository = repo,
                    onReservationConfirmed = { _, _, _ -> },
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText(DEFAULT_CAMPSITE_RULES_AND_POLICY).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("checkbox_agree_rules").performScrollTo().assertIsOff()
        composeRule.onNodeWithText("Confirm Booking").performScrollTo().assertIsNotEnabled()

        // Tapping the clickable label toggles the agreement checkbox
        composeRule.onNodeWithText("I have read and agree to the campsite rules and policies.")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithTag("checkbox_agree_rules").assertIsOn()
        composeRule.onNodeWithText("Confirm Booking").assertIsEnabled()
    }
}
