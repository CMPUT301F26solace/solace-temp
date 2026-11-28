/**
 * QrScanScreen.kt
 *
 * Purpose: Lets entrants scan a campsite's promotional QR code (US 01.12.01) and opens that
 * campsite's details. Handles the camera permission and invalid or unknown codes.
 *
 * Issues / Outstanding Issues:
 * - Needs a device camera; emulators cannot scan a real printed or on-screen code.
 * - Codes scanned with the phone's own camera app do not open Solace, since the app does not
 *   register the solace:// link with Android.
 */
package com.example.solace_temp.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.solace_temp.QrCaptureActivity
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.ui.theme.Neutral700
import com.example.solace_temp.ui.theme.Neutral900
import com.example.solace_temp.ui.theme.SolaceCardShape
import com.example.solace_temp.ui.theme.SolaceRed
import com.example.solace_temp.ui.theme.SolaceTokens
import com.example.solace_temp.ui.theme.solaceCardBorder
import com.example.solace_temp.ui.theme.solaceCardColors
import com.example.solace_temp.ui.theme.solaceCardElevation
import com.example.solace_temp.validation.CampsiteQrRules
import com.example.solace_temp.validation.QrScanResult
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

/**
 * Screen where an entrant scans a campsite QR code.
 *
 * @param repository The data repository providing the loaded campsites.
 * @param onOpenCampsite Called with the campsite ID after a valid code is scanned.
 * @param rememberScanner Creates the function that starts a scan. It reports the decoded text,
 * or null if the scan was cancelled, and reports when camera access is denied.
 * Tests replace it so no camera is needed.
 */
@Composable
fun QrScanScreen(
    repository: AppRepository,
    onOpenCampsite: (String) -> Unit,
    rememberScanner: @Composable (
        onResult: (String?) -> Unit,
        onPermissionDenied: () -> Unit
    ) -> () -> Unit = { onResult, onPermissionDenied ->
        rememberCameraQrScanner(onResult, onPermissionDenied)
    }
) {
    val context = LocalContext.current
    val campsites by repository.campsites.collectAsState()
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }

    val startScan = rememberScanner(
        { contents ->
            permissionDenied = false
            // A null result means the entrant backed out of the scanner
            if (contents != null) {
                when (val result = CampsiteQrRules.resolve(contents, campsites)) {
                    is QrScanResult.Found -> {
                        errorMessage = null
                        onOpenCampsite(result.campsiteId)
                    }
                    is QrScanResult.Invalid -> errorMessage = result.message
                }
            }
        },
        {
            errorMessage = null
            permissionDenied = true
        }
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFEDE8F8))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Card(
            shape = SolaceCardShape,
            colors = solaceCardColors(),
            border = solaceCardBorder(),
            elevation = solaceCardElevation(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    Icons.Default.QrCodeScanner,
                    contentDescription = null,
                    tint = SolaceRed,
                    modifier = Modifier.size(64.dp)
                )
                Text(
                    text = "Scan a Campsite QR Code",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Neutral900,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Scan a campsite's promotional QR code to see its details.",
                    color = Neutral700,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = {
                        errorMessage = null
                        startScan()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SolaceRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(SolaceTokens.RadiusMD),
                    modifier = Modifier.fillMaxWidth().testTag("qr_scan_button")
                ) {
                    Text("Scan QR Code")
                }
                errorMessage?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("qr_scan_error")
                    )
                }
                if (permissionDenied) {
                    Text(
                        text = "Camera access is needed to scan QR codes. Allow camera access, then tap Scan QR Code again.",
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("qr_permission_message")
                    )
                    TextButton(
                        onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                            )
                        }
                    ) {
                        Text("Open Settings", color = SolaceRed)
                    }
                }
            }
        }
    }
}

/**
 * Remembers a function that asks for camera access if needed, then opens the QR scanner.
 *
 * @param onResult Receives the decoded QR text, or null if the scan was cancelled.
 * @param onPermissionDenied Called when the entrant refuses camera access.
 */
@Composable
fun rememberCameraQrScanner(
    onResult: (String?) -> Unit,
    onPermissionDenied: () -> Unit
): () -> Unit {
    val context = LocalContext.current
    val options = remember {
        ScanOptions()
            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt("Point your camera at a campsite QR code")
            .setBeepEnabled(false)
            .setOrientationLocked(false)
            .setCaptureActivity(QrCaptureActivity::class.java)
    }
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        onResult(result.contents)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) scanLauncher.launch(options) else onPermissionDenied()
    }

    return {
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            scanLauncher.launch(options)
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
}
