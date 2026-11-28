/**
 * CampsiteQrRulesTest.kt
 * Purpose: Unit tests for reading campsite IDs from promotional QR codes (US 01.12.01).
 * Issues: Camera scanning itself is verified on a device.
 */
package com.example.solace_temp.validation

import com.example.solace_temp.models.Campsite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CampsiteQrRulesTest {
    private val campsites = listOf(
        Campsite(id = "camp-banff-01", name = "Banff Valley"),
        Campsite(id = "camp-hinton-02", name = "Hinton Pines")
    )

    @Test
    fun readsIdFromGeneratedCode() {
        assertEquals("camp-banff-01", CampsiteQrRules.parseCampsiteId("solace://campsite/camp-banff-01"))
    }

    @Test
    fun ignoresSurroundingSpacesAndTrailingSlash() {
        assertEquals("camp-banff-01", CampsiteQrRules.parseCampsiteId("  solace://campsite/camp-banff-01/ "))
    }

    @Test
    fun prefixIsNotCaseSensitive() {
        assertEquals("camp-banff-01", CampsiteQrRules.parseCampsiteId("SOLACE://Campsite/camp-banff-01"))
    }

    @Test
    fun rejectsOtherCodes() {
        assertNull(CampsiteQrRules.parseCampsiteId("https://example.com/camp-banff-01"))
        assertNull(CampsiteQrRules.parseCampsiteId("camp-banff-01"))
        assertNull(CampsiteQrRules.parseCampsiteId(""))
        assertNull(CampsiteQrRules.parseCampsiteId(null))
    }

    @Test
    fun rejectsCodesWithoutAValidId() {
        assertNull(CampsiteQrRules.parseCampsiteId("solace://campsite/"))
        assertNull(CampsiteQrRules.parseCampsiteId("solace://campsite/camp/extra"))
        assertNull(CampsiteQrRules.parseCampsiteId("solace://campsite/camp?ref=poster"))
    }

    @Test
    fun existingCampsiteIsFound() {
        assertEquals(
            QrScanResult.Found("camp-hinton-02"),
            CampsiteQrRules.resolve("solace://campsite/camp-hinton-02", campsites)
        )
    }

    @Test
    fun removedCampsiteIsReported() {
        assertEquals(
            QrScanResult.Invalid("This campsite couldn't be found. It may have been removed."),
            CampsiteQrRules.resolve("solace://campsite/camp-deleted-99", campsites)
        )
    }

    @Test
    fun unrelatedCodeIsReported() {
        assertEquals(
            QrScanResult.Invalid("This QR code isn't a Solace campsite code."),
            CampsiteQrRules.resolve("WIFI:S:CampNet;T:WPA;P:secret;;", campsites)
        )
    }
}
