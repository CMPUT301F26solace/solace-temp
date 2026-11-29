/**
 * CampsiteQrRules.kt
 * Purpose: Reads the campsite ID out of a scanned promotional QR code (US 01.12.01) and checks
 * that it belongs to an existing campsite.
 * Issues: Only codes in the app's own "solace://campsite/{id}" format are recognised.
 */
package com.example.solace_temp.validation

import com.example.solace_temp.models.Campsite

/** Outcome of checking a scanned QR code against the loaded campsites. */
sealed class QrScanResult {
    /** The code points to an existing campsite. */
    data class Found(val campsiteId: String) : QrScanResult()

    /** The code cannot be opened; [message] explains why. */
    data class Invalid(val message: String) : QrScanResult()
}

/** Parsing and validation rules for campsite promotional QR codes. */
object CampsiteQrRules {
    /** Prefix of every promotional QR code generated for a campsite. */
    const val PAYLOAD_PREFIX = "solace://campsite/"

    /**
     * Returns the campsite ID encoded in a QR code, or null if the text is not a campsite code.
     *
     * @param payload The decoded QR code text.
     */
    fun parseCampsiteId(payload: String?): String? {
        val text = payload?.trim().orEmpty()
        if (!text.startsWith(PAYLOAD_PREFIX, ignoreCase = true)) return null
        val id = text.substring(PAYLOAD_PREFIX.length).trimEnd('/')
        return id.takeIf { candidate ->
            candidate.isNotBlank() && candidate.none { it == '/' || it == '?' || it.isWhitespace() }
        }
    }

    /**
     * Checks a scanned QR code against the loaded campsites.
     *
     * @param payload The decoded QR code text.
     * @param campsites All campsites currently loaded in the app.
     */
    fun resolve(payload: String?, campsites: List<Campsite>): QrScanResult {
        val campsiteId = parseCampsiteId(payload)
            ?: return QrScanResult.Invalid("This QR code isn't a Solace campsite code.")
        return if (campsites.any { it.id == campsiteId }) {
            QrScanResult.Found(campsiteId)
        } else {
            QrScanResult.Invalid("This campsite couldn't be found. It may have been removed.")
        }
    }
}
