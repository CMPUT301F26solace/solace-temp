package com.example.solace_temp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.solace_temp.data.CloudinaryUploadClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class CloudinaryUploadClientInstrumentedTest {

    @Test
    fun compressAndOrientImage_decodesDownscalesAndAppliesExifRotationFromSingleStream() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tempFile = File.createTempFile("exif_test_", ".jpg", context.cacheDir)
        try {
            // Create a landscape bitmap larger than MAX_DIMENSION_PX (1280) with EXIF rotate 90.
            val srcBitmap = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.BLUE)
            }
            FileOutputStream(tempFile).use { out ->
                assertTrue(srcBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out))
            }
            srcBitmap.recycle()

            ExifInterface(tempFile.absolutePath).apply {
                setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_ROTATE_90.toString()
                )
                saveAttributes()
            }

            val openCount = AtomicInteger(0)
            val jpegBytes = CloudinaryUploadClient.compressAndOrientImage(
                openStream = {
                    if (openCount.incrementAndGet() == 1) {
                        tempFile.inputStream()
                    } else {
                        null
                    }
                }
            )

            assertEquals(1, openCount.get())
            assertTrue(jpegBytes.isNotEmpty())

            val outputBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, outputBounds)
            // After 90-degree rotation and downscaling to <= 1280px max side: 640 x 1280.
            assertEquals(640, outputBounds.outWidth)
            assertEquals(1280, outputBounds.outHeight)

            val outputOrientation = ByteArrayInputStream(jpegBytes).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
            assertTrue(
                "Expected upright EXIF orientation (NORMAL or UNDEFINED), got $outputOrientation",
                outputOrientation == ExifInterface.ORIENTATION_NORMAL ||
                    outputOrientation == ExifInterface.ORIENTATION_UNDEFINED
            )
        } finally {
            tempFile.delete()
        }
    }
}
