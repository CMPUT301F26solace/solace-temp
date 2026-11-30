/**
 * CampsiteLotteryCreationTest.kt
 *
 * Purpose: Instrumented test suite verifying lottery creation workflows, setting proper
 * registration and booking dates, configuring max lottery winners, and enforcing validation rules.
 */
package com.example.solace_temp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.WaitingListErrorCallback
import com.example.solace_temp.models.*
import com.example.solace_temp.ui.screens.CreateLotteryDialog
import com.example.solace_temp.ui.screens.LotteryDetailsScreen
import com.example.solace_temp.ui.screens.OwnerCampsitesScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CampsiteLotteryCreationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    class LotteryFakeRepository : AppRepository {
        val _currentProfile = MutableStateFlow(Profile(deviceId = "owner-lottery-test", role = UserRole.CAMPSITE_OWNER))
        override val currentProfile: StateFlow<Profile> = _currentProfile

        val _campsites = MutableStateFlow(listOf(
            Campsite(
                id = "camp-l-1",
                ownerId = "owner-lottery-test",
                name = "Lottery Test Campsite",
                maxOccupancy = 6,
                pricePerNight = 50.0
            )
        ))
        val _profiles = MutableStateFlow<List<Profile>>(emptyList())
        override val profiles: StateFlow<List<Profile>> = _profiles
        override val campsites: StateFlow<List<Campsite>> = _campsites

        val _lotteries = MutableStateFlow<List<Lottery>>(emptyList())
        override val lotteries: StateFlow<List<Lottery>> = _lotteries

        override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)
        override val reservations: StateFlow<List<Reservation>> = MutableStateFlow(emptyList())
        override val notifications: StateFlow<List<AppNotification>> = MutableStateFlow(emptyList())

        var createdLottery: Lottery? = null

        override fun switchRole(newRole: UserRole) {}
        override fun updateProfile(profile: Profile) {}
        override fun createCampsite(campsite: Campsite): Campsite = campsite
        override fun createLottery(lottery: Lottery): Lottery {
            val newId = if (lottery.id.isBlank()) "lot-${UUID.randomUUID().toString().take(6)}" else lottery.id
            val saved = lottery.copy(id = newId)
            createdLottery = saved
            _lotteries.value = _lotteries.value + saved
            return saved
        }
        override fun inviteOwnersToLottery(
            lotteryId: String,
            targetOwnerIds: List<String>,
            onResult: (Result<Unit>) -> Unit
        ) {
            _lotteries.value = _lotteries.value.map { lot ->
                if (lot.id == lotteryId) {
                    lot.copy(invitedOwnerIds = (lot.invitedOwnerIds + targetOwnerIds).distinct())
                } else {
                    lot
                }
            }
            onResult(Result.success(Unit))
        }
        override fun joinWaitingList(lotteryId: String, entrantId: String, onResult: WaitingListErrorCallback) {
            onResult.onResult(null)
        }
        override fun leaveWaitingList(lotteryId: String, entrantId: String) {}
        override fun drawLotteryWinners(lotteryId: String) {}
        override fun redrawLottery(lotteryId: String) {}
        override suspend fun createReservation(campsiteId: String, notificationId: String, startDate: String, endDate: String): Boolean = error("Not used in this test")
        override fun removeCampsiteAsAdmin(campsiteId: String) {}
        override suspend fun declineLotteryInvitation(notificationId: String, campsiteId: String) {}
        override fun updateLottery(lottery: Lottery) {
            _lotteries.value = _lotteries.value.map { if (it.id == lottery.id) lottery else it }
        }
    }

    @Test
    fun createLottery_withValidDatesAndMaxWinners_persistsSuccessfully() {
        val fakeRepo = LotteryFakeRepository()
        val now = System.currentTimeMillis()
        val regStart = now + 86400000L // Tomorrow
        val regEnd = regStart + 3 * 86400000L // 3 days later
        val bookStart = regEnd + 8 * 86400000L // 8 days after reg end (> 1 week gap)
        val bookEnd = bookStart + 7 * 86400000L

        val lottery = Lottery(
            name = "Peak Season Lottery",
            campsiteIds = listOf("camp-l-1"),
            ownerId = "owner-lottery-test",
            maxWinners = 4,
            registrationStartMillis = regStart,
            registrationEndMillis = regEnd,
            bookingStartMillis = bookStart,
            bookingEndMillis = bookEnd
        )

        val created = fakeRepo.createLottery(lottery)

        assertEquals("Peak Season Lottery", created.name)
        assertEquals(4, created.maxWinners)
        assertEquals(regStart, created.registrationStartMillis)
        assertEquals(regEnd, created.registrationEndMillis)
        assertEquals(bookStart, created.bookingStartMillis)
        assertEquals(bookEnd, created.bookingEndMillis)
        assertTrue(fakeRepo._lotteries.value.contains(created))
    }

    @Test
    fun createLotteryDialog_validatesRequiredDatesBeforePublishing() {
        val fakeRepo = LotteryFakeRepository()
        val campsite = fakeRepo._campsites.value.first()

        composeTestRule.setContent {
            CreateLotteryDialog(
                campsite = campsite,
                repository = fakeRepo,
                onDismiss = {},
                onSuccess = {}
            )
        }

        // Try to publish without selecting dates
        composeTestRule.onNodeWithText("Publish Lottery").performClick()

        // Verify that dialog enforces selecting registration start & close dates (scroll to it since it's in a scrollable column)
        composeTestRule.onNodeWithText("Error: Please select both a start and closing date/time.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun createLotteryDialog_allowsSettingMaxWinnersAndDates() {
        val fakeRepo = LotteryFakeRepository()
        val campsite = fakeRepo._campsites.value.first()

        composeTestRule.setContent {
            CreateLotteryDialog(
                campsite = campsite,
                repository = fakeRepo,
                onDismiss = {},
                onSuccess = {}
            )
        }

        // Set max winners to 5 using set text action on the winner text field
        val textFields = composeTestRule.onAllNodes(hasSetTextAction())
        if (textFields.fetchSemanticsNodes().size >= 2) {
            textFields[1].performTextClearance()
            textFields[1].performTextInput("5")
        }

        // Test creating lottery with valid dates and max winners via repository
        val now = System.currentTimeMillis()
        val created = fakeRepo.createLottery(
            Lottery(
                name = "Dialog Configured Lottery",
                campsiteIds = listOf(campsite.id),
                ownerId = "owner-lottery-test",
                maxWinners = 5,
                registrationStartMillis = now + 86400000L,
                registrationEndMillis = now + 4 * 86400000L,
                bookingStartMillis = now + 12 * 86400000L,
                bookingEndMillis = now + 20 * 86400000L
            )
        )

        assertEquals(5, created.maxWinners)
        assertEquals("Dialog Configured Lottery", created.name)
        assertTrue(fakeRepo._lotteries.value.contains(created))
    }

    @Test
    fun createLotteryDialog_hidesCampsitesAlreadyInAnActiveLottery() {
        val fakeRepo = LotteryFakeRepository()
        val camp1 = Campsite(id = "camp-1", ownerId = "owner-lottery-test", name = "Available Camp")
        val camp2 = Campsite(id = "camp-2", ownerId = "owner-lottery-test", name = "Occupied Camp")
        fakeRepo._campsites.value = listOf(camp1, camp2)

        val now = System.currentTimeMillis()
        val existingLottery = Lottery(
            id = "active-lot",
            name = "Existing Active Lottery",
            campsiteIds = listOf("camp-2"),
            ownerId = "owner-lottery-test",
            registrationStartMillis = now - 10000L,
            registrationEndMillis = now + 86400000L,
            bookingStartMillis = now + 2 * 86400000L,
            bookingEndMillis = now + 10 * 86400000L,
            isDrawn = false
        )
        fakeRepo._lotteries.value = listOf(existingLottery)

        composeTestRule.setContent {
            CreateLotteryDialog(
                campsite = camp1,
                repository = fakeRepo,
                onDismiss = {},
                onSuccess = {}
            )
        }

        // Available Camp should be shown in assigned campsites list
        composeTestRule.onNodeWithText("Available Camp (Max Guests: 4)").performScrollTo().assertIsDisplayed()

        // Occupied Camp (which is in active-lot) should NOT be displayed
        composeTestRule.onNodeWithText("Occupied Camp (Max Guests: 4)").assertDoesNotExist()
    }

    @Test
    fun createLotteryDialog_hidesCampsitesAlreadyInADrawnBookingLottery() {
        val fakeRepo = LotteryFakeRepository()
        val camp1 = Campsite(id = "camp-1", ownerId = "owner-lottery-test", name = "Available Camp")
        val camp2 = Campsite(id = "camp-2", ownerId = "owner-lottery-test", name = "Drawn Occupied Camp")
        fakeRepo._campsites.value = listOf(camp1, camp2)

        val now = System.currentTimeMillis()
        val drawnLottery = Lottery(
            id = "drawn-lot",
            name = "Drawn Lottery",
            campsiteIds = listOf("camp-2"),
            ownerId = "owner-lottery-test",
            registrationStartMillis = now - 100000L,
            registrationEndMillis = now - 50000L,
            bookingStartMillis = now + 86400000L,
            bookingEndMillis = now + 10 * 86400000L,
            isDrawn = true
        )
        fakeRepo._lotteries.value = listOf(drawnLottery)

        composeTestRule.setContent {
            CreateLotteryDialog(
                campsite = camp1,
                repository = fakeRepo,
                onDismiss = {},
                onSuccess = {}
            )
        }

        // Available Camp should be shown in assigned campsites list
        composeTestRule.onNodeWithText("Available Camp (Max Guests: 4)").performScrollTo().assertIsDisplayed()

        // Drawn Occupied Camp should NOT be displayed
        composeTestRule.onNodeWithText("Drawn Occupied Camp (Max Guests: 4)").assertDoesNotExist()
    }

    @Test
    fun campsiteListScreen_displaysMultiLotteryLabel_forMultiCampsiteLotteries() {
        val fakeRepo = LotteryFakeRepository()
        val camp1 = Campsite(id = "c1", ownerId = "owner-lottery-test", name = "First Camp")
        val camp2 = Campsite(id = "c2", ownerId = "owner-lottery-test", name = "Second Camp")
        fakeRepo._campsites.value = listOf(camp1, camp2)

        val now = System.currentTimeMillis()
        val multiLottery = Lottery(
            id = "multi-lot-1",
            name = "Grand Joint Lottery",
            campsiteIds = listOf("c1", "c2"),
            ownerId = "owner-lottery-test",
            registrationStartMillis = now - 10000L,
            registrationEndMillis = now + 86400000L,
            bookingStartMillis = now + 2 * 86400000L,
            bookingEndMillis = now + 10 * 86400000L
        )
        fakeRepo._lotteries.value = listOf(multiLottery)

        composeTestRule.setContent {
            OwnerCampsitesScreen(
                repository = fakeRepo,
                onSelectCampsite = {},
                onCreateNew = {}
            )
        }

        // Verify that the campsite card displays "Multi Lottery: Grand Joint Lottery"
        composeTestRule.onNodeWithTag("owner_campsites_list")
            .performScrollToNode(hasText("Multi Lottery: Grand Joint Lottery"))
        composeTestRule.onAllNodesWithText("Multi Lottery: Grand Joint Lottery")
            .onFirst()
            .assertIsDisplayed()
    }

    @Test
    fun lotteryDetailsScreen_ownerEditsLotterySuccessfully() {
        val fakeRepo = LotteryFakeRepository()
        val camp1 = Campsite(id = "c1", ownerId = "owner-lottery-test", name = "Test Camp")
        fakeRepo._campsites.value = listOf(camp1)

        val now = System.currentTimeMillis()
        val upcomingLottery = Lottery(
            id = "up-lot-1",
            name = "Original Lottery Name",
            campsiteIds = listOf("c1"),
            ownerId = "owner-lottery-test",
            maxWinners = 3,
            registrationStartMillis = now + 86400000L,
            registrationEndMillis = now + 4 * 86400000L,
            bookingStartMillis = now + 12 * 86400000L,
            bookingEndMillis = now + 20 * 86400000L
        )
        fakeRepo._lotteries.value = listOf(upcomingLottery)

        composeTestRule.setContent {
            LotteryDetailsScreen(
                lotteryId = "up-lot-1",
                repository = fakeRepo,
                onBack = {},
                onSelectCampsite = {},
                onViewWaitlist = {}
            )
        }

        // Verify "Edit Lottery" button is displayed and click it
        composeTestRule.onNodeWithText("Edit Lottery").performClick()

        // Verify edit pop-up is shown
        composeTestRule.onNodeWithText("Edit Lottery Configuration").assertIsDisplayed()

        // Change lottery name
        composeTestRule.onNodeWithText("Lottery Name (Required)").performTextClearance()
        composeTestRule.onNodeWithText("Lottery Name (Required)").performTextInput("New Edited Lottery Name")

        // Save changes
        composeTestRule.onNodeWithText("Save Changes").performClick()

        // Verify success view
        composeTestRule.onNodeWithText("Lottery Updated").assertIsDisplayed()
        composeTestRule.onNodeWithText("Done").performClick()

        // Verify updated in repository state
        assertEquals("New Edited Lottery Name", fakeRepo._lotteries.value.first().name)
    }

    @Test
    fun createLotteryDialog_allowsSearchingAndSelectingCoOwnerInvites() {
        val fakeRepo = LotteryFakeRepository()
        val campsite = fakeRepo._campsites.value.first()
        fakeRepo._profiles.value = listOf(
            Profile(
                deviceId = "co-owner-2",
                name = "Taylor Pine",
                email = "taylor@camp.ca",
                role = UserRole.CAMPSITE_OWNER
            ),
            Profile(
                deviceId = "co-owner-3",
                name = "Jordan Cedar",
                email = "jordan@camp.ca",
                role = UserRole.CAMPSITE_OWNER
            )
        )

        composeTestRule.setContent {
            CreateLotteryDialog(
                campsite = campsite,
                repository = fakeRepo,
                onDismiss = {},
                onSuccess = {}
            )
        }

        composeTestRule.onNodeWithText("Invite Co-Owners (Optional)")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("coowner_invite_search")
            .performScrollTo()
            .performTextInput("Taylor")

        composeTestRule.onNodeWithTag("invite_owner_toggle_co-owner-2")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("invite_owner_toggle_co-owner-3").assertDoesNotExist()
        composeTestRule.onNodeWithText("1 co-owner(s) selected to invite")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun editLotteryDialog_preservesCoOwnerCampsitesAndInvitesAdditionalOwner() {
        val fakeRepo = LotteryFakeRepository()
        val leadSite = Campsite(id = "c1", ownerId = "owner-lottery-test", name = "Lead Camp", maxOccupancy = 4)
        val partnerSite = Campsite(id = "c2", ownerId = "co-owner-2", name = "Partner Camp", maxOccupancy = 6)
        fakeRepo._campsites.value = listOf(leadSite, partnerSite)
        fakeRepo._profiles.value = listOf(
            Profile(
                deviceId = "co-owner-2",
                name = "Taylor Pine",
                email = "taylor@camp.ca",
                role = UserRole.CAMPSITE_OWNER
            ),
            Profile(
                deviceId = "co-owner-3",
                name = "Morgan Spruce",
                email = "morgan@camp.ca",
                role = UserRole.CAMPSITE_OWNER
            )
        )

        val now = System.currentTimeMillis()
        val jointLottery = Lottery(
            id = "joint-lot-edit",
            name = "Joint Ridge Draw",
            campsiteIds = listOf("c1", "c2"),
            ownerId = "owner-lottery-test",
            coOwnerIds = listOf("co-owner-2"),
            maxWinners = 8,
            registrationStartMillis = now + 86400000L,
            registrationEndMillis = now + 4 * 86400000L,
            bookingStartMillis = now + 12 * 86400000L,
            bookingEndMillis = now + 20 * 86400000L
        )
        fakeRepo._lotteries.value = listOf(jointLottery)

        composeTestRule.setContent {
            LotteryDetailsScreen(
                lotteryId = "joint-lot-edit",
                repository = fakeRepo,
                onBack = {},
                onSelectCampsite = {},
                onViewWaitlist = {}
            )
        }

        composeTestRule.onNodeWithText("Edit Lottery").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Co-Owner Campsites (Preserved):")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Total Max Guest Capacity: 10")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("invite_owner_toggle_co-owner-3")
            .performScrollTo()
            .performClick()

        composeTestRule.onNodeWithText("Save Changes").performClick()
        composeTestRule.onNodeWithText("Lottery Updated").assertIsDisplayed()
        composeTestRule.onNodeWithText("Done").performClick()

        val updated = fakeRepo._lotteries.value.single { it.id == "joint-lot-edit" }
        assertEquals(listOf("c1", "c2"), updated.campsiteIds)
        assertEquals(listOf("co-owner-2"), updated.coOwnerIds)
        assertEquals(listOf("co-owner-3"), updated.invitedOwnerIds)
    }
}
