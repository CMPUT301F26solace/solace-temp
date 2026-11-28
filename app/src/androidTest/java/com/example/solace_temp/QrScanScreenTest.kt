/**
 * QrScanScreenTest.kt
 *
 * Intent tests for scanning a campsite promotional QR code (US 01.12.01).
 * Replaces the camera scanner with a fake that returns a chosen result, so no camera is needed.
 */
package com.example.solace_temp

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.models.Campsite
import com.example.solace_temp.ui.screens.QrScanScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QrScanScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    /**
     * Shows the scan screen with a fake scanner.
     *
     * @param scanned Text the fake scanner returns, or null to act as a cancelled scan.
     * @param denyCamera True to act as if the entrant refused camera access.
     * @return IDs of campsites the screen asked to open.
     */
    private fun launch(scanned: String?, denyCamera: Boolean = false): List<String> {
        val opened = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                QrScanScreen(
                    repository = QrTestRepository(),
                    onOpenCampsite = { opened += it },
                    rememberScanner = { onResult, onPermissionDenied ->
                        { if (denyCamera) onPermissionDenied() else onResult(scanned) }
                    }
                )
            }
        }
        return opened
    }

    private fun tapScan() {
        composeRule.onNodeWithTag("qr_scan_button").performClick()
    }

    @Test
    fun validCodeOpensCampsiteDetails() {
        val opened = launch("solace://campsite/camp-banff-01")
        tapScan()

        composeRule.runOnIdle { assertEquals(listOf("camp-banff-01"), opened) }
        composeRule.onNodeWithTag("qr_scan_error").assertDoesNotExist()
    }

    @Test
    fun unknownCampsiteShowsAnError() {
        val opened = launch("solace://campsite/camp-deleted-99")
        tapScan()

        composeRule.onNodeWithTag("qr_scan_error")
            .assertTextEquals("This campsite couldn't be found. It may have been removed.")
        composeRule.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test
    fun unrelatedCodeShowsAnError() {
        val opened = launch("https://example.com/menu")
        tapScan()

        composeRule.onNodeWithTag("qr_scan_error")
            .assertTextEquals("This QR code isn't a Solace campsite code.")
        composeRule.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test
    fun cancelledScanStaysOnScreenWithoutAnError() {
        val opened = launch(null)
        tapScan()

        composeRule.onNodeWithTag("qr_scan_error").assertDoesNotExist()
        composeRule.onNodeWithTag("qr_scan_button").assertIsDisplayed()
        composeRule.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test
    fun deniedCameraAccessExplainsWhyItIsNeeded() {
        val opened = launch("solace://campsite/camp-banff-01", denyCamera = true)
        tapScan()

        composeRule.onNodeWithTag("qr_permission_message").assertIsDisplayed()
        composeRule.onNodeWithText("Open Settings").assertIsDisplayed()
        composeRule.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    /** Serves two known campsites. */
    private class QrTestRepository : AppRepository by MockAppRepository {
        override val campsites: StateFlow<List<Campsite>> = MutableStateFlow(
            listOf(
                Campsite(id = "camp-banff-01", name = "Banff Valley"),
                Campsite(id = "camp-hinton-02", name = "Hinton Pines")
            )
        )
    }
}
