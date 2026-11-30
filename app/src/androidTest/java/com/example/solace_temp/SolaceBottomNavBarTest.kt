package com.example.solace_temp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.navigation.BottomNavItem
import com.example.solace_temp.ui.navigation.SolaceFloatingBottomBar
import com.example.solace_temp.ui.navigation.getBottomNavItemsForRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SolaceBottomNavBarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun ownerBottomNavBar_rendersAllOwnerItemsAndUpdatesSelection() {
        val ownerItems = getBottomNavItemsForRole(UserRole.CAMPSITE_OWNER, isAdmin = false)
        assertEquals(
            listOf(
                BottomNavItem.OwnerCampsites,
                BottomNavItem.OwnerCreate,
                BottomNavItem.Messages,
                BottomNavItem.OwnerLottery,
                BottomNavItem.ProfileTab
            ),
            ownerItems
        )

        var lastClicked: BottomNavItem? = null

        composeTestRule.setContent {
            var selected by remember { mutableStateOf<BottomNavItem>(BottomNavItem.OwnerCampsites) }
            SolaceFloatingBottomBar(
                navItems = ownerItems,
                selectedItem = selected,
                unseenNotificationCount = 0,
                unreadMessageCount = 2,
                onSelectItem = { item ->
                    selected = item
                    lastClicked = item
                }
            )
        }

        // Verify all 5 Owner pill tabs and unread message badge are displayed
        composeTestRule.onNodeWithText("Campsites").assertIsDisplayed()
        composeTestRule.onNodeWithText("Create").assertIsDisplayed()
        composeTestRule.onNodeWithText("Messages").assertIsDisplayed()
        composeTestRule.onNodeWithText("Lottery").assertIsDisplayed()
        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()
        composeTestRule.onNodeWithText("2").assertIsDisplayed()

        // Verify Messages is positioned in the middle between Create and Lottery
        val createBounds = composeTestRule.onNodeWithTag("bottom_nav_owner_create").getBoundsInRoot()
        val messagesBounds = composeTestRule.onNodeWithTag("bottom_nav_messages_inbox").getBoundsInRoot()
        val lotteryBounds = composeTestRule.onNodeWithTag("bottom_nav_owner_lottery").getBoundsInRoot()
        assertTrue(
            "Expected Messages (${messagesBounds.left}) to be right of Create (${createBounds.left})",
            createBounds.left < messagesBounds.left
        )
        assertTrue(
            "Expected Messages (${messagesBounds.left}) to be left of Lottery (${lotteryBounds.left})",
            messagesBounds.left < lotteryBounds.left
        )

        composeTestRule.onNodeWithTag("bottom_nav_owner_campsites").assertIsSelected()

        // Tap Create + button
        composeTestRule.onNodeWithTag("bottom_nav_owner_create").performClick()
        assertEquals(BottomNavItem.OwnerCreate, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_owner_create").assertIsSelected()

        // Tap Messages tab
        composeTestRule.onNodeWithTag("bottom_nav_messages_inbox").performClick()
        assertEquals(BottomNavItem.Messages, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_messages_inbox").assertIsSelected()

        // Tap Lottery tab
        composeTestRule.onNodeWithTag("bottom_nav_owner_lottery").performClick()
        assertEquals(BottomNavItem.OwnerLottery, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_owner_lottery").assertIsSelected()

        // Tap Profile tab
        composeTestRule.onNodeWithTag("bottom_nav_profile").performClick()
        assertEquals(BottomNavItem.ProfileTab, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_profile").assertIsSelected()
    }

    @Test
    fun entrantBottomNavBar_rendersAllEntrantItemsBadgeAndUpdatesSelection() {
        val entrantItems = getBottomNavItemsForRole(UserRole.ENTRANT, isAdmin = false)
        assertEquals(
            listOf(
                BottomNavItem.EntrantHome,
                BottomNavItem.EntrantQrScan,
                BottomNavItem.Messages,
                BottomNavItem.EntrantNotifications,
                BottomNavItem.ProfileTab
            ),
            entrantItems
        )
        assertFalse(entrantItems.any { it.route == "entrant_search" || it.label == "Search" })

        var lastClicked: BottomNavItem? = null

        composeTestRule.setContent {
            var selected by remember { mutableStateOf<BottomNavItem>(BottomNavItem.EntrantHome) }
            SolaceFloatingBottomBar(
                navItems = entrantItems,
                selectedItem = selected,
                unseenNotificationCount = 3,
                unreadMessageCount = 5,
                onSelectItem = { item ->
                    selected = item
                    lastClicked = item
                }
            )
        }

        // Verify EntrantSearch is removed
        composeTestRule.onNodeWithText("Search").assertDoesNotExist()
        composeTestRule.onNodeWithTag("bottom_nav_entrant_search").assertDoesNotExist()

        // Verify all 5 Entrant pill tabs and badges are displayed
        composeTestRule.onNodeWithText("Home").assertIsDisplayed()
        composeTestRule.onNodeWithText("QR Scan").assertIsDisplayed()
        composeTestRule.onNodeWithText("Messages").assertIsDisplayed()
        composeTestRule.onNodeWithText("Notifications").assertIsDisplayed()
        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()
        composeTestRule.onNodeWithText("3").assertIsDisplayed()
        composeTestRule.onNodeWithText("5").assertIsDisplayed()

        // Verify Messages is positioned in the middle between QR Scan and Notifications
        val qrScanBounds = composeTestRule.onNodeWithTag("bottom_nav_entrant_qr_scan").getBoundsInRoot()
        val messagesBounds = composeTestRule.onNodeWithTag("bottom_nav_messages_inbox").getBoundsInRoot()
        val notificationsBounds = composeTestRule.onNodeWithTag("bottom_nav_entrant_notifications").getBoundsInRoot()
        assertTrue(
            "Expected Messages (${messagesBounds.left}) to be right of QR Scan (${qrScanBounds.left})",
            qrScanBounds.left < messagesBounds.left
        )
        assertTrue(
            "Expected Messages (${messagesBounds.left}) to be left of Notifications (${notificationsBounds.left})",
            messagesBounds.left < notificationsBounds.left
        )

        composeTestRule.onNodeWithTag("bottom_nav_entrant_home").assertIsSelected()

        // Tap QR Scan tab
        composeTestRule.onNodeWithTag("bottom_nav_entrant_qr_scan").performClick()
        assertEquals(BottomNavItem.EntrantQrScan, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_entrant_qr_scan").assertIsSelected()

        // Tap Messages tab
        composeTestRule.onNodeWithTag("bottom_nav_messages_inbox").performClick()
        assertEquals(BottomNavItem.Messages, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_messages_inbox").assertIsSelected()

        // Tap Notifications tab
        composeTestRule.onNodeWithTag("bottom_nav_entrant_notifications").performClick()
        assertEquals(BottomNavItem.EntrantNotifications, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_entrant_notifications").assertIsSelected()

        // Tap Profile tab
        composeTestRule.onNodeWithTag("bottom_nav_profile").performClick()
        assertEquals(BottomNavItem.ProfileTab, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_profile").assertIsSelected()
    }

    @Test
    fun adminBottomNavBar_rendersAllAdminItemsAndUpdatesSelection() {
        val adminItems = getBottomNavItemsForRole(UserRole.ADMIN, isAdmin = true)
        var lastClicked: BottomNavItem? = null

        composeTestRule.setContent {
            var selected by remember { mutableStateOf<BottomNavItem>(BottomNavItem.AdminCampsites) }
            SolaceFloatingBottomBar(
                navItems = adminItems,
                selectedItem = selected,
                unseenNotificationCount = 0,
                onSelectItem = { item ->
                    selected = item
                    lastClicked = item
                }
            )
        }

        // Verify all 4 Admin pill tabs are displayed
        composeTestRule.onNodeWithText("Campsites").assertIsDisplayed()
        composeTestRule.onNodeWithText("Profiles").assertIsDisplayed()
        composeTestRule.onNodeWithText("Logs").assertIsDisplayed()
        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()

        composeTestRule.onNodeWithTag("bottom_nav_admin_campsites").assertIsSelected()

        // Tap Profiles tab
        composeTestRule.onNodeWithTag("bottom_nav_admin_profiles").performClick()
        assertEquals(BottomNavItem.AdminProfiles, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_admin_profiles").assertIsSelected()

        // Tap Logs tab
        composeTestRule.onNodeWithTag("bottom_nav_admin_logs").performClick()
        assertEquals(BottomNavItem.AdminLogs, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_admin_logs").assertIsSelected()

        // Tap Profile tab
        composeTestRule.onNodeWithTag("bottom_nav_profile").performClick()
        assertEquals(BottomNavItem.ProfileTab, lastClicked)
        composeTestRule.onNodeWithTag("bottom_nav_profile").assertIsSelected()
    }
}
