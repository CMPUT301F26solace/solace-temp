/**
 * AdminRatingReviewRemovalTest.kt
 *
 * Purpose: Comprehensive instrumented UI test suite verifying campsite rating and review moderation
 * for US 03.10.01 & US 03.09.01.
 * Tests access control restriction, grouped rating & review display, required policy violation reason,
 * soft-delete archiving, automatic average rating & count recalculation, audit log recording,
 * visual confirmation feedback, and empty state feedback.
 */
package com.example.solace_temp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.WaitingListErrorCallback
import com.example.solace_temp.models.*
import com.example.solace_temp.ui.screens.AdminReviewsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdminRatingReviewRemovalTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    class ReviewModerationFakeRepository(
        currentRole: UserRole = UserRole.ADMIN,
        isAdminUser: Boolean = true,
        hasReviews: Boolean = true
    ) : AppRepository {

        private val _currentProfile = MutableStateFlow(
            Profile(
                deviceId = "admin-review-device",
                name = "Rating Auditor Admin",
                email = "admin@solace.ca",
                role = currentRole,
                isAdmin = isAdminUser
            )
        )
        override val currentProfile: StateFlow<Profile> = _currentProfile

        val testCampsite = Campsite(
            id = "camp-banff-01",
            ownerId = "owner-1",
            name = "Tunnel Mountain Sanctuary",
            rating = 3.0,
            ratingCount = 2
        )

        private val _campsites = MutableStateFlow(listOf(testCampsite))
        override val campsites: StateFlow<List<Campsite>> = _campsites

        override val profiles: StateFlow<List<Profile>> = MutableStateFlow(emptyList())
        override val lotteries: StateFlow<List<Lottery>> = MutableStateFlow(emptyList())
        override val lotteryLoadError: StateFlow<String?> = MutableStateFlow(null)
        override val reservations: StateFlow<List<Reservation>> = MutableStateFlow(emptyList())
        override val notifications: StateFlow<List<AppNotification>> = MutableStateFlow(emptyList())

        private val _campsiteReviews = MutableStateFlow(
            if (hasReviews) {
                listOf(
                    CampsiteReview(
                        id = "review-1",
                        campsiteId = "camp-banff-01",
                        campsiteName = "Tunnel Mountain Sanctuary",
                        authorId = "user-good",
                        authorName = "Jordan Reed",
                        rating = 5.0,
                        reviewText = "Incredible mountain views and very clean bear lockers. Loved our stay!",
                        timestampMillis = System.currentTimeMillis() - 100000L
                    ),
                    CampsiteReview(
                        id = "review-2",
                        campsiteId = "camp-banff-01",
                        campsiteName = "Tunnel Mountain Sanctuary",
                        authorId = "user-spam",
                        authorName = "Spam User",
                        rating = 1.0,
                        reviewText = "Fake spam review and policy violation content!",
                        timestampMillis = System.currentTimeMillis() - 500000L
                    )
                )
            } else emptyList()
        )
        override val campsiteReviews: StateFlow<List<CampsiteReview>> = _campsiteReviews

        private val _adminRatingRemovalLogs = MutableStateFlow<List<AdminRatingRemovalLog>>(emptyList())
        override val adminRatingRemovalLogs: StateFlow<List<AdminRatingRemovalLog>> = _adminRatingRemovalLogs

        override fun removeCampsiteRatingReviewAsAdmin(
            adminId: String,
            adminName: String,
            reviewId: String,
            reason: String,
            onResult: (Result<Unit>) -> Unit
        ) {
            if (reason.isBlank()) {
                onResult(Result.failure(IllegalArgumentException("A stated policy violation reason is required.")))
                return
            }

            val target = _campsiteReviews.value.find { it.id == reviewId } ?: return

            // 1. Soft-delete / archive grouped rating & review
            _campsiteReviews.value = _campsiteReviews.value.map {
                if (it.id == reviewId) it.copy(isRemoved = true, removalReason = reason) else it
            }

            // 2. Automatically recalculate campsite average rating & total rating count
            val active = _campsiteReviews.value.filter { it.campsiteId == target.campsiteId && !it.isRemoved }
            val newCount = active.size
            val newAvg = if (newCount > 0) active.sumOf { it.rating } / newCount else 4.8

            _campsites.value = _campsites.value.map {
                if (it.id == target.campsiteId) it.copy(rating = newAvg, ratingCount = newCount) else it
            }

            // 3. Record audit trail
            val audit = AdminRatingRemovalLog(
                id = "audit-rate-1",
                adminId = adminId,
                adminName = adminName,
                campsiteId = target.campsiteId,
                campsiteName = target.campsiteName,
                reviewId = target.id,
                authorId = target.authorId,
                authorName = target.authorName,
                rating = target.rating,
                reviewText = target.reviewText,
                reason = reason
            )
            _adminRatingRemovalLogs.value = _adminRatingRemovalLogs.value + audit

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
    fun nonAdminUser_cannotAccessAdminReviewsScreen() {
        val repo = ReviewModerationFakeRepository(currentRole = UserRole.ENTRANT, isAdminUser = false)

        composeTestRule.setContent {
            AdminReviewsScreen(repository = repo, onBack = {})
        }

        // Acceptance Criteria: Delete or remove option is accessible exclusively to verified administrators
        composeTestRule.onNodeWithTag("admin_reviews_access_denied").assertIsDisplayed()
        composeTestRule.onNodeWithText("Access Denied: Admin Permissions Required").assertIsDisplayed()
    }

    @Test
    fun adminUser_browsesRatingsAndReviews_displaysGroupedRatingAndReview() {
        val repo = ReviewModerationFakeRepository()

        composeTestRule.setContent {
            AdminReviewsScreen(repository = repo, onBack = {})
        }

        // Acceptance Criteria: Admin can view and select a specific campsite rating for removal
        composeTestRule.onNodeWithText("Rating & Review Moderation").assertIsDisplayed()

        // Acceptance Criteria: Reviews and ratings should be grouped together so removing one should remove the other
        composeTestRule.onNode(
            hasText("📍 Tunnel Mountain Sanctuary") and
                hasAnyAncestor(hasTestTag("review_card_review-2"))
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasText("1.0") and
                hasAnyAncestor(hasTestTag("review_card_review-2"))
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText("\"Fake spam review and policy violation content!\"").assertIsDisplayed()
    }

    @Test
    fun adminUser_initiatesRemoval_requiresStatedPolicyViolationReason() {
        val repo = ReviewModerationFakeRepository()

        composeTestRule.setContent {
            AdminReviewsScreen(repository = repo, onBack = {})
        }

        // Click Remove Rating & Review button
        composeTestRule.onNodeWithTag("remove_review_review-2").performClick()

        // Acceptance Criteria: Admin must confirm the action and provide or select a policy violation reason
        composeTestRule.onNodeWithText("Confirm Rating & Review Removal").assertIsDisplayed()

        // Try to confirm without policy violation reason
        composeTestRule.onNodeWithTag("confirm_remove_review").performClick()

        composeTestRule.onNodeWithTag("review_violation_error").assertIsDisplayed()
        composeTestRule.onNodeWithText("A stated policy violation reason is required.").assertIsDisplayed()
    }

    @Test
    fun confirmingRemoval_softDeletesRatingReview_recalculatesCampsiteAverage_andLogsAuditEntry() {
        val repo = ReviewModerationFakeRepository()

        composeTestRule.setContent {
            AdminReviewsScreen(repository = repo, onBack = {})
        }

        // Open modal confirmation prompt
        composeTestRule.onNodeWithTag("remove_review_review-2").performClick()

        // State explicit policy violation reason
        composeTestRule.onNodeWithTag("review_violation_reason_input").performTextInput("Spam and inappropriate content policy breach")

        // Confirm removal
        composeTestRule.onNodeWithTag("confirm_remove_review").performClick()

        // Acceptance Criteria: System removes the rating from public view (soft-delete/archive for audit tracking)
        val removedReview = repo.campsiteReviews.value.find { it.id == "review-2" }
        assertTrue(removedReview?.isRemoved == true)
        assertEquals("Spam and inappropriate content policy breach", removedReview?.removalReason)

        // Acceptance Criteria: System automatically recalculates the campsite's average rating and total rating count
        val updatedCampsite = repo.campsites.value.find { it.id == "camp-banff-01" }
        assertEquals(5.0, updatedCampsite?.rating ?: 0.0, 0.01)
        assertEquals(1, updatedCampsite?.ratingCount)

        // Acceptance Criteria: System logs the moderation action (admin ID, timestamp, and reason)
        assertEquals(1, repo.adminRatingRemovalLogs.value.size)
        assertEquals("admin-review-device", repo.adminRatingRemovalLogs.value.first().adminId)
        assertEquals("Spam and inappropriate content policy breach", repo.adminRatingRemovalLogs.value.first().reason)

        // Acceptance Criteria: System provides confirmation to the admin
        composeTestRule.onNodeWithTag("review_removal_feedback").assertIsDisplayed()
        composeTestRule.onNodeWithText("Rating & review for 'Tunnel Mountain Sanctuary' successfully removed. Campsite average rating updated.", substring = true).assertIsDisplayed()
    }

    @Test
    fun emptyReviewsDirectory_displaysClearEmptyStateMessage() {
        val repo = ReviewModerationFakeRepository(hasReviews = false)

        composeTestRule.setContent {
            AdminReviewsScreen(repository = repo, onBack = {})
        }

        // Acceptance Criteria: Displays clear empty-state message if no reviews exist or match criteria
        composeTestRule.onNodeWithTag("admin_reviews_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithText("No campsite ratings or reviews found.").assertIsDisplayed()
    }
}
