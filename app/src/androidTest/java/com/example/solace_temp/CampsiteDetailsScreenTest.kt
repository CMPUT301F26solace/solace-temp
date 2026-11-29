/**
 * CampsiteDetailsScreenTest.kt
 *
 * Purpose: Instrumented UI test suite focused exclusively on testing Campsite Owner role views
 * and management options on the CampsiteDetailsScreen.
 */
package com.example.solace_temp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.WaitingListErrorCallback
import com.example.solace_temp.models.*
import com.example.solace_temp.ui.screens.CampsiteDetailsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.compose.ui.test.performScrollTo

@RunWith(AndroidJUnit4::class)
class CampsiteDetailsScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    class FakeAppRepository : AppRepository {
        val _currentProfile = MutableStateFlow(Profile())
        override val currentProfile: StateFlow<Profile> = _currentProfile
        override val profiles: StateFlow<List<Profile>> = MutableStateFlow(emptyList())

        val _campsites = MutableStateFlow<List<Campsite>>(emptyList())
        override val campsites: StateFlow<List<Campsite>> = _campsites

        override val lotteries: StateFlow<List<Lottery>> = MutableStateFlow(emptyList())
        override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)
        override val reservations: StateFlow<List<Reservation>> = MutableStateFlow(emptyList())
        override val notifications: StateFlow<List<AppNotification>> = MutableStateFlow(emptyList())

        override fun switchRole(newRole: UserRole) {}
        override fun updateProfile(profile: Profile) {}
        override fun createCampsite(campsite: Campsite): Campsite = campsite
        override fun createLottery(lottery: Lottery): Lottery = lottery
        override fun joinWaitingList(lotteryId: String, entrantId: String, onResult: WaitingListErrorCallback) {
            onResult.onResult(null)
        }
        override fun leaveWaitingList(lotteryId: String, entrantId: String) {}
        override fun drawLotteryWinners(lotteryId: String) {}
        override fun redrawLottery(lotteryId: String) {}
        override suspend fun createReservation(campsiteId: String, notificationId: String, startDate: String, endDate: String): Boolean = error("Not used in this test")
        override fun removeCampsiteAsAdmin(campsiteId: String) {}
        override suspend fun declineLotteryInvitation(notificationId: String, campsiteId: String) {}
        override fun updateCampsite(campsite: Campsite) {
            _campsites.value = _campsites.value.map { if (it.id == campsite.id) campsite else it }
        }
    }

    @Test
    fun ownerViewsCampsiteDetails_displaysAllInfoAndManagementOptions() {
        val fakeRepo = FakeAppRepository()
        
        // Setup owner profile
        fakeRepo._currentProfile.value = Profile(
            deviceId = "owner-123",
            role = UserRole.CAMPSITE_OWNER,
            isAdmin = false
        )
        
        // Setup campsite owned by owner-123
        val campsite = Campsite(
            id = "camp-1",
            ownerId = "owner-123",
            name = "Test Campsite Owner View",
            description = "A beautiful test campsite managed by owner.",
            location = Geolocation(50.0, -110.0, "Test Park"),
            maxOccupancy = 4,
            pricePerNight = 45.0,
            rating = 4.5,
            qrCodePayload = "solace://campsite/camp-1",
            amenities = listOf("Fire pit", "Showers"),
            tags = listOf("Mountain View", "Pet Friendly")
        )
        fakeRepo._campsites.value = listOf(campsite)

        composeTestRule.setContent {
            CampsiteDetailsScreen(
                campsiteId = "camp-1",
                repository = fakeRepo,
                onBack = {}
            )
        }

        // Verify basic details
        composeTestRule.onNodeWithText("Test Campsite Owner View").assertIsDisplayed()
        composeTestRule.onNodeWithText("$45/night").assertIsDisplayed()
        composeTestRule.onNodeWithText("📍 Test Park").assertIsDisplayed()
        composeTestRule.onNodeWithText("🌐 Coordinates: 50.0, -110.0").assertIsDisplayed()
        composeTestRule.onNodeWithText("A beautiful test campsite managed by owner.").assertIsDisplayed()
        
        // Verify amenities and tags
        composeTestRule.onNodeWithText("• Fire pit").assertIsDisplayed()
        composeTestRule.onNodeWithText("• Showers").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mountain View").assertIsDisplayed()
        composeTestRule.onNodeWithText("Pet Friendly").assertIsDisplayed()
        
        // Verify image placeholder
        composeTestRule.onNodeWithText("No Image Available").assertIsDisplayed()
        
        // Verify owner management options & QR code section
        composeTestRule.onNodeWithText("Owner Management")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Edit")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Lottery")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Reservations")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("View Reservations")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("Promotional QR Code")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("Unique Link: solace://campsite/camp-1")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Campsite QR Code")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("Share / Save QR Code")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun ownerEditsCampsite_showsPopUpValidatesAndDisplaysSuccess() {
        val fakeRepo = FakeAppRepository()
        fakeRepo._currentProfile.value = Profile(
            deviceId = "owner-123",
            role = UserRole.CAMPSITE_OWNER,
            isAdmin = false
        )
        val campsite = Campsite(
            id = "camp-1",
            ownerId = "owner-123",
            name = "Original Campsite Name",
            description = "Original description",
            location = Geolocation(50.0, -110.0, "Banff"),
            maxOccupancy = 4,
            pricePerNight = 50.0
        )
        fakeRepo._campsites.value = listOf(campsite)

        composeTestRule.setContent {
            CampsiteDetailsScreen(
                campsiteId = "camp-1",
                repository = fakeRepo,
                onBack = {}
            )
        }

        // Click Edit button under Owner Management
        composeTestRule.onNodeWithContentDescription("Edit Details").performScrollTo().performClick()

        // Verify pop-up is displayed
        composeTestRule.onNodeWithText("Edit Campsite Details").assertIsDisplayed()

        // Test validation: clear name field
        composeTestRule.onNodeWithText("Campsite Name (Required)").performTextClearance()
        composeTestRule.onNodeWithText("Save Changes").performClick()
        composeTestRule.onNodeWithText("Error: Campsite name cannot be empty.").assertIsDisplayed()

        // Enter valid new details
        composeTestRule.onNodeWithText("Campsite Name (Required)").performTextInput("Updated Campsite Name")
        composeTestRule.onNodeWithText("Save Changes").performClick()

        // Verify pop-up transitions to success view
        composeTestRule.onNodeWithText("Campsite Updated").assertIsDisplayed()
        composeTestRule.onNodeWithText("All campsite information for \"Updated Campsite Name\" has been successfully edited and updated.").assertIsDisplayed()

        // Click Done
        composeTestRule.onNodeWithText("Done").performClick()

        // Verify repository state updated
        assertEquals("Updated Campsite Name", fakeRepo._campsites.value.first().name)
    }

    @Test
    fun ownerQrAccessPass_revealInstantlyButtonRevealsPass() {
        val fakeRepo = FakeAppRepository()
        fakeRepo._currentProfile.value = Profile(
            deviceId = "owner-123",
            role = UserRole.CAMPSITE_OWNER,
            isAdmin = false
        )
        val campsite = Campsite(
            id = "camp-qr-reveal",
            ownerId = "owner-123",
            name = "Reveal Pass Camp",
            qrCodePayload = "solace://campsite/camp-qr-reveal"
        )
        fakeRepo._campsites.value = listOf(campsite)

        composeTestRule.setContent {
            CampsiteDetailsScreen(
                campsiteId = "camp-qr-reveal",
                repository = fakeRepo,
                onBack = {}
            )
        }

        composeTestRule.onNodeWithText("Scratch to Reveal").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_reveal_qr_instantly").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Revealed").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun ownerEditsCampsite_updatesGpsPricingOccupancyAndPolicy() {
        val fakeRepo = FakeAppRepository()
        fakeRepo._currentProfile.value = Profile(
            deviceId = "owner-123",
            role = UserRole.CAMPSITE_OWNER,
            isAdmin = false
        )
        val campsite = Campsite(
            id = "camp-2",
            ownerId = "owner-123",
            name = "Pine Grove",
            description = "Original pine description",
            location = Geolocation(51.1784, -115.5708, "Banff"),
            maxOccupancy = 4,
            pricePerNight = 50.0,
            rulesAndPolicy = "Original rules"
        )
        fakeRepo._campsites.value = listOf(campsite)

        composeTestRule.setContent {
            CampsiteDetailsScreen(
                campsiteId = "camp-2",
                repository = fakeRepo,
                onBack = {}
            )
        }

        composeTestRule.onNodeWithContentDescription("Edit Details").performScrollTo().performClick()
        composeTestRule.onNodeWithText("CAMPSITE SETTINGS").assertIsDisplayed()

        // Update GPS coordinates
        composeTestRule.onNodeWithText("Latitude").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithText("Latitude").performTextInput("52.8737")
        composeTestRule.onNodeWithText("Longitude").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithText("Longitude").performTextInput("-118.0814")

        // Update pricing and occupancy
        composeTestRule.onNodeWithText("Price per Night ($) (Required)").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithText("Price per Night ($) (Required)").performTextInput("85")
        composeTestRule.onNodeWithText("Maximum Occupancy (Required)").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithText("Maximum Occupancy (Required)").performTextInput("8")

        // Update rules & policy
        composeTestRule.onNodeWithText("Rules & Cancellation Policy (Optional)").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithText("Rules & Cancellation Policy (Optional)").performTextInput("No campfires after 10 PM.")

        composeTestRule.onNodeWithText("Save Changes").performClick()
        composeTestRule.onNodeWithText("Campsite Updated").assertIsDisplayed()
        composeTestRule.onNodeWithText("Done").performClick()

        val updated = fakeRepo._campsites.value.first()
        assertEquals(52.8737, updated.location.latitude, 0.0001)
        assertEquals(-118.0814, updated.location.longitude, 0.0001)
        assertEquals(85.0, updated.pricePerNight, 0.01)
        assertEquals(8, updated.maxOccupancy)
        assertEquals("No campfires after 10 PM.", updated.rulesAndPolicy)
    }

    @Test
    fun ownerClicksReservationsButton_invokesCallbackEvenWithoutLottery() {
        val fakeRepo = FakeAppRepository()
        fakeRepo._currentProfile.value = Profile(
            deviceId = "owner-123",
            role = UserRole.CAMPSITE_OWNER,
            isAdmin = false
        )
        val campsite = Campsite(
            id = "camp-res-1",
            ownerId = "owner-123",
            name = "Pine Needle Site"
        )
        fakeRepo._campsites.value = listOf(campsite)

        var openedCampsiteId: String? = null
        composeTestRule.setContent {
            CampsiteDetailsScreen(
                campsiteId = "camp-res-1",
                repository = fakeRepo,
                onBack = {},
                onOpenReservations = { openedCampsiteId = it }
            )
        }

        composeTestRule.onNodeWithContentDescription("View Reservations")
            .performScrollTo()
            .performClick()

        assertEquals("camp-res-1", openedCampsiteId)
    }
}
