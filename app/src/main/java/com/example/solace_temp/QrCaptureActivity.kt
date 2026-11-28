/**
 * QrCaptureActivity.kt
 *
 * Purpose: Full-screen camera view used to scan campsite QR codes (US 01.12.01), with a Cancel
 * button so entrants can leave the scanner without the system back gesture.
 *
 * Issues / Outstanding Issues:
 * - Uses ZXing Android Embedded's view-based scanner, so this screen is an XML layout, not Compose.
 */
package com.example.solace_temp

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Button
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import com.journeyapps.barcodescanner.CaptureManager
import com.journeyapps.barcodescanner.DecoratedBarcodeView

/** Camera scanner opened from the QR Scan tab. Returns the scanned text, or nothing if cancelled. */
class QrCaptureActivity : Activity() {
    private lateinit var capture: CaptureManager
    private lateinit var barcodeView: DecoratedBarcodeView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qr_capture)
        barcodeView = findViewById(R.id.zxing_barcode_scanner)

        val cancelButton = findViewById<Button>(R.id.qr_capture_cancel)
        cancelButton.setOnClickListener { finish() }

        // Keep the button clear of the status bar and camera cutout
        val baseMargin = (cancelButton.layoutParams as FrameLayout.LayoutParams).topMargin
        ViewCompat.setOnApplyWindowInsetsListener(cancelButton) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updateLayoutParams<FrameLayout.LayoutParams> {
                topMargin = baseMargin + bars.top
                marginStart = baseMargin + bars.left
            }
            insets
        }

        capture = CaptureManager(this, barcodeView)
        capture.initializeFromIntent(intent, savedInstanceState)
        capture.decode()
    }

    override fun onResume() {
        super.onResume()
        capture.onResume()
    }

    override fun onPause() {
        super.onPause()
        capture.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        capture.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        capture.onSaveInstanceState(outState)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        barcodeView.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event)
}
