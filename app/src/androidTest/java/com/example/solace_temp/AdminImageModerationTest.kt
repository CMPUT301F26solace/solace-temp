/**
 * AdminImageModerationTest.kt
 *
 * Purpose: Comprehensive instrumented UI test suite verifying administrative media browsing
 * and image removal functionality for US 03.09.01 & image moderation user stories.
 * Tests access control restriction, context metadata display, modal confirmation prompts,
 * asset purging & reference unlinking, placeholder reversion, audit logging, and empty state feedback.
 */
package com.example.solace_temp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.WaitingListErrorCallback
import com.example.solace_temp.models.*
import com.example.solace_temp.ui.screens.AdminMediaScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdminImageModerationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    class ImageModerationFakeRepository(
        currentRole: UserRole = UserRole.ADMIN,
        isAdminUser: Boolean = true,
        hasUploadedImages: Boolean = true
    ) : AppRepository {

        private val _currentProfile = MutableStateFlow(
            Profile(
                deviceId = "admin-media-device",
                name = "Media Moderation Admin",
                email = "admin@solace.ca",
                role = currentRole,
                isAdmin = isAdminUser
            )
        )
        override val currentProfile: StateFlow<Profile> = _currentProfile

        val campsiteWithImage = Campsite(
            id = "camp-media-1",
            ownerId = "owner-alex",
            name = "Banff Mountain Resort",
            imageUrl = if (hasUploadedImages) "http://example.com/banff_cover.jpg" else null,
            dateCreatedMillis = System.currentTimeMillis() - 100000L
        )

        private val _campsites = MutableStateFlow(listOf(campsiteWithImage))
        override val campsites: StateFlow<List<Campsite>> = _campsites

        private val profileWithAvatar = Profile(
            deviceId = "user-profile-99",
            name = "Sarah Explorer",
            profileImageUrl = if (hasUploadedImages) "http://example.com/sarah_avatar.jpg" else null,
            registrationDateMillis = System.currentTimeMillis() - 500000L
        )

        private val _profiles = MutableStateFlow(listOf(_currentProfile.value, profileWithAvatar))
        override val profiles: StateFlow<List<Profile>> = _profiles

        override val lotteries: StateFlow<List<Lottery>> = MutableStateFlow(emptyList())
        override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)
        override val reservations: StateFlow<List<Reservation>> = MutableStateFlow(emptyList())
        override val notifications: StateFlow<List<AppNotification>> = MutableStateFlow(emptyList())

        private val _adminImageRemovalLogs = MutableStateFlow<List<AdminImageRemovalLog>>(emptyList())
        override val adminImageRemovalLogs: StateFlow<List<AdminImageRemovalLog>> = _adminImageRemovalLogs

        override val uploadedMediaAssets: StateFlow<List<UploadedMediaAsset>> = MutableStateFlow(
            if (hasUploadedImages) {
                listOf(
                    UploadedMediaAsset(
                        id = "asset-camp-1",
                        entityId = "camp-media-1",
                        entityType = MediaEntityType.CAMPSITE_IMAGE,
                        entityName = "Banff Mountain Resort",
                        ownerId = "owner-alex",
                        imageUrl = "http://example.com/banff_cover.jpg",
                        timestampMillis = System.currentTimeMillis() - 100000L
                    ),
                    UploadedMediaAsset(
                        id = "asset-prof-99",
                        entityId = "user-profile-99",
                        entityType = MediaEntityType.PROFILE_AVATAR,
                        entityName = "Sarah Explorer",
                        ownerId = "user-profile-99",
                        imageUrl = "http://example.com/sarah_avatar.jpg",
                        timestampMillis = System.currentTimeMillis() - 500000L
                    )
                )
            } else emptyList()
        )

        override fun removeImageAsAdmin(
            adminId: String,
            adminName: String,
            entityId: String,
            entityType: MediaEntityType,
            reason: String,
            onResult: (Result<Unit>) -> Unit
        ) {
            if (entityType == MediaEntityType.CAMPSITE_IMAGE) {
                _campsites.value = _campsites.value.map {
                    if (it.id == entityId) it.copy(imageUrl = null) else it
                }
            } else if (entityType == MediaEntityType.PROFILE_AVATAR) {
                _profiles.value = _profiles.value.map {
                    if (it.deviceId == entityId) it.copy(profileImageUrl = null) else it
                }
            }

            val audit = AdminImageRemovalLog(
                id = "audit-img-1",
                adminId = adminId,
                adminName = adminName,
                entityId = entityId,
                entityType = entityType,
                entityName = "Banff Mountain Resort",
                imageUrl = "http://example.com/banff_cover.jpg",
                reason = reason
            )
            _adminImageRemovalLogs.value = _adminImageRemovalLogs.value + audit

            onResult(Result.success(Unit))
        }

        override fun switchRole(newRole: UserRole) {}
        override fun updateProfile(profile: Profile) {}
        override fun createCampsite(campsite: Campsite): Campsite = campsite
        override fun createLottery(lottery: Lottery): Lottery = lottery
        override fun joinWaitingList(lotteryId: String, entrantId: String, onResult: WaitingListErrorCallback) { onResult.onResult(null) }
        override fun leaveWaitingList(lotteryId: String, entrantId: String) {}
        override fun drawLotteryWinners(lotteryId: String) {}
        override fun redrawLottery(lotteryId: String) {}
        override suspend fun createReservation(campsiteId: String, notificationId: String, startDate: String, endDate: String): Boolean = error("Not used")
        override fun removeCampsiteAsAdmin(campsiteId: String) {}
        override suspend fun declineLotteryInvitation(notificationId: String, campsiteId: String) {}
    }

    @Test
    fun nonAdminUser_cannotAccessAdminMediaDirectory() {
        val repo = ImageModerationFakeRepository(currentRole = UserRole.ENTRANT, isAdminUser = false)

        composeTestRule.setContent {
            AdminMediaScreen(repository = repo, onBack = {})
        }

        // Acceptance Criteria: Delete or remove option is visible to verified administrators
        composeTestRule.onNodeWithTag("admin_media_access_denied").assertIsDisplayed()
        composeTestRule.onNodeWithText("Access Denied: Admin Permissions Required").assertIsDisplayed()
    }

    @Test
    fun adminUser_browsesUploadedMediaDirectory_displaysContextMetadata() {
        val repo = ImageModerationFakeRepository()

        composeTestRule.setContent {
            AdminMediaScreen(repository = repo, onBack = {})
        }

        // Acceptance Criteria: Admin can navigate to a dedicated screen that displays all images uploaded to the app
        composeTestRule.onNodeWithText("Uploaded Media Directory").assertIsDisplayed()

        // Acceptance Criteria: Each displayed image shows its context (campsite name or user profile)
        composeTestRule.onNodeWithText("Campsite: Banff Mountain Resort").assertIsDisplayed()
        composeTestRule.onNodeWithText("User Profile: Sarah Explorer").assertIsDisplayed()
        composeTestRule.onNodeWithText("CAMPSITE_IMAGE").assertIsDisplayed()
        composeTestRule.onNodeWithText("PROFILE_AVATAR").assertIsDisplayed()
    }

    @Test
    fun adminUser_initiatesImageRemoval_presentsModalConfirmationPrompt() {
        val repo = ImageModerationFakeRepository()

        composeTestRule.setContent {
            AdminMediaScreen(repository = repo, onBack = {})
        }

        // Click Remove Image button on card
        composeTestRule.onNodeWithTag("remove_image_asset-camp-1").performClick()

        // Acceptance Criteria: System presents a confirmation dialog before proceeding with deletion
        composeTestRule.onNodeWithText("Confirm Image Removal").assertIsDisplayed()
        composeTestRule.onNodeWithText("• Image file will be unlinked and purged from cloud storage.", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("• Corresponding entity record will revert to standard system placeholder graphic.", substring = true).assertIsDisplayed()
    }

    @Test
    fun confirmingImageRemoval_purgesAsset_unlinksReference_andRevertsToPlaceholder() {
        val repo = ImageModerationFakeRepository()

        composeTestRule.setContent {
            AdminMediaScreen(repository = repo, onBack = {})
        }

        // Open modal confirmation prompt
        composeTestRule.onNodeWithTag("remove_image_asset-camp-1").performClick()

        // Type optional removal reason
        composeTestRule.onNodeWithTag("image_removal_reason_input").performTextInput("Policy moderation")

        // Confirm purge & remove image
        composeTestRule.onNodeWithTag("confirm_remove_image").performClick()

        // Acceptance Criteria: Corresponding image URL/reference is removed from associated entity record (reverting to placeholder)
        val updatedCampsite = repo.campsites.value.find { it.id == "camp-media-1" }
        assertNull(updatedCampsite?.imageUrl)

        // Acceptance Criteria: Audit log records the image deletion event with admin ID, entity ID, and timestamp
        assertEquals(1, repo.adminImageRemovalLogs.value.size)
        assertEquals("admin-media-device", repo.adminImageRemovalLogs.value.first().adminId)
        assertEquals("camp-media-1", repo.adminImageRemovalLogs.value.first().entityId)

        // Acceptance Criteria: Admin receives clear visual confirmation feedback that the image was successfully removed
        composeTestRule.onNodeWithTag("image_removal_feedback").assertIsDisplayed()
        composeTestRule.onNodeWithText("Image for 'Banff Mountain Resort' was successfully removed and reverted to default placeholder.", substring = true).assertIsDisplayed()
    }

    @Test
    fun emptyMediaDirectory_displaysClearEmptyStateMessage() {
        val repo = ImageModerationFakeRepository(hasUploadedImages = false)

        composeTestRule.setContent {
            AdminMediaScreen(repository = repo, onBack = {})
        }

        // Acceptance Criteria: If no images have been uploaded, a clear empty-state message is displayed
        composeTestRule.onNodeWithTag("admin_media_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithText("No uploaded media assets found across the platform.").assertIsDisplayed()
    }
}
