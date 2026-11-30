package com.example.solace_temp.data

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger

class CloudinaryUploadClientTest {

    @Test
    fun compressAndOrientImage_whenOpenStreamReturnsNull_throwsUnableToOpenImageStream() {
        try {
            CloudinaryUploadClient.compressAndOrientImage(
                openStream = { null }
            )
            fail("Expected IOException when stream cannot be opened")
        } catch (expected: IOException) {
            assertEquals("Unable to open image stream.", expected.message)
        }
    }

    @Test
    fun compressAndOrientImage_singleUseStream_readsOnceAndCompletesDecodingAndOrientation() {
        val sampleImageBytes = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val expectedCompressedBytes = byteArrayOf(0x10, 0x20, 0x30)
        val openCalls = AtomicInteger(0)

        var decodedSampleSize = -1
        var decodedOrientation = -1
        var capturedBoundsInput: ByteArray? = null
        var capturedExifInput: ByteArray? = null
        var capturedDecodeInput: ByteArray? = null

        val fakeDecoder = object : CloudinaryUploadClient.ImageDecoder {
            override fun decodeBounds(imageBytes: ByteArray): Pair<Int, Int> {
                capturedBoundsInput = imageBytes
                return 3200 to 2400
            }

            override fun readExifOrientation(imageBytes: ByteArray): Int {
                capturedExifInput = imageBytes
                return ExifInterface.ORIENTATION_ROTATE_90
            }

            override fun decodeAndCompress(
                imageBytes: ByteArray,
                inSampleSize: Int,
                orientation: Int
            ): ByteArray {
                capturedDecodeInput = imageBytes
                decodedSampleSize = inSampleSize
                decodedOrientation = orientation
                return expectedCompressedBytes
            }
        }

        val result = CloudinaryUploadClient.compressAndOrientImage(
            openStream = {
                val count = openCalls.incrementAndGet()
                if (count == 1) {
                    ByteArrayInputStream(sampleImageBytes)
                } else {
                    // Simulate a content provider URI that only permits a single stream open.
                    null
                }
            },
            imageDecoder = fakeDecoder
        )

        assertEquals(1, openCalls.get())
        assertArrayEquals(sampleImageBytes, capturedBoundsInput)
        assertArrayEquals(sampleImageBytes, capturedExifInput)
        assertArrayEquals(sampleImageBytes, capturedDecodeInput)
        assertEquals(2, decodedSampleSize)
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, decodedOrientation)
        assertArrayEquals(expectedCompressedBytes, result)
    }

    @Test
    fun compressAndOrientImage_emptyStreamOrInvalidBounds_throwsInvalidImageException() {
        try {
            CloudinaryUploadClient.compressAndOrientImage(
                openStream = { ByteArrayInputStream(ByteArray(0)) }
            )
            fail("Expected IOException for empty image stream")
        } catch (expected: IOException) {
            assertEquals("Selected file is not a valid image.", expected.message)
        }

        val zeroBoundsDecoder = object : CloudinaryUploadClient.ImageDecoder {
            override fun decodeBounds(imageBytes: ByteArray): Pair<Int, Int> = 0 to 0
            override fun readExifOrientation(imageBytes: ByteArray): Int = ExifInterface.ORIENTATION_NORMAL
            override fun decodeAndCompress(
                imageBytes: ByteArray,
                inSampleSize: Int,
                orientation: Int
            ): ByteArray {
                fail("decodeAndCompress should not be called for invalid bounds")
                return ByteArray(0)
            }
        }

        try {
            CloudinaryUploadClient.compressAndOrientImage(
                openStream = { ByteArrayInputStream(byteArrayOf(1, 2, 3)) },
                imageDecoder = zeroBoundsDecoder
            )
            fail("Expected IOException for invalid image bounds")
        } catch (expected: IOException) {
            assertEquals("Selected file is not a valid image.", expected.message)
        }
    }

    @Test
    fun calculateInSampleSize_computesPowerOfTwoDownsampling() {
        assertEquals(1, CloudinaryUploadClient.calculateInSampleSize(800, 600, 1280))
        assertEquals(1, CloudinaryUploadClient.calculateInSampleSize(1280, 960, 1280))
        assertEquals(2, CloudinaryUploadClient.calculateInSampleSize(2560, 1920, 1280))
        assertEquals(2, CloudinaryUploadClient.calculateInSampleSize(4000, 3000, 1280))
        assertEquals(4, CloudinaryUploadClient.calculateInSampleSize(5120, 3840, 1280))
    }

    @Test
    fun calculateTransformSpec_appliesScaleAndExifOrientations() {
        val normalSmall = CloudinaryUploadClient.calculateTransformSpec(
            width = 1024,
            height = 768,
            orientation = ExifInterface.ORIENTATION_NORMAL,
            maxDimensionPx = 1280
        )
        assertTrue(normalSmall.isIdentity)

        val rotated90Oversized = CloudinaryUploadClient.calculateTransformSpec(
            width = 2560,
            height = 1280,
            orientation = ExifInterface.ORIENTATION_ROTATE_90,
            maxDimensionPx = 1280
        )
        assertFalse(rotated90Oversized.isIdentity)
        assertEquals(0.5f, rotated90Oversized.scale, 0.0001f)
        assertEquals(90f, rotated90Oversized.rotationDegrees, 0.0001f)
        assertFalse(rotated90Oversized.flipHorizontal)
        assertFalse(rotated90Oversized.flipVertical)

        val rotated180 = CloudinaryUploadClient.calculateTransformSpec(
            width = 800,
            height = 600,
            orientation = ExifInterface.ORIENTATION_ROTATE_180
        )
        assertEquals(180f, rotated180.rotationDegrees, 0.0001f)

        val rotated270 = CloudinaryUploadClient.calculateTransformSpec(
            width = 800,
            height = 600,
            orientation = ExifInterface.ORIENTATION_ROTATE_270
        )
        assertEquals(270f, rotated270.rotationDegrees, 0.0001f)

        val flipH = CloudinaryUploadClient.calculateTransformSpec(
            width = 800,
            height = 600,
            orientation = ExifInterface.ORIENTATION_FLIP_HORIZONTAL
        )
        assertTrue(flipH.flipHorizontal)
        assertFalse(flipH.flipVertical)

        val flipV = CloudinaryUploadClient.calculateTransformSpec(
            width = 800,
            height = 600,
            orientation = ExifInterface.ORIENTATION_FLIP_VERTICAL
        )
        assertFalse(flipV.flipHorizontal)
        assertTrue(flipV.flipVertical)

        val transpose = CloudinaryUploadClient.calculateTransformSpec(
            width = 800,
            height = 600,
            orientation = ExifInterface.ORIENTATION_TRANSPOSE
        )
        assertEquals(90f, transpose.rotationDegrees, 0.0001f)
        assertTrue(transpose.flipHorizontal)

        val transverse = CloudinaryUploadClient.calculateTransformSpec(
            width = 800,
            height = 600,
            orientation = ExifInterface.ORIENTATION_TRANSVERSE
        )
        assertEquals(270f, transverse.rotationDegrees, 0.0001f)
        assertTrue(transverse.flipHorizontal)
    }

    @Test
    fun openStreamThrowingIOException_propagatesException() {
        try {
            CloudinaryUploadClient.compressAndOrientImage(
                openStream = {
                    object : InputStream() {
                        override fun read(): Int = throw IOException("Stream read failed")
                    }
                }
            )
            fail("Expected IOException from broken stream")
        } catch (expected: IOException) {
            assertEquals("Stream read failed", expected.message)
        }
    }
}
