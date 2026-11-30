/**
 * CloudinaryUploadClient.kt
 *
 * Purpose: Handles downscaling, EXIF orientation normalization, JPEG compression, and unsigned
 * multipart upload of local chat images to Cloudinary.
 */
package com.example.solace_temp.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.example.solace_temp.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Client for uploading compressed chat photos to Cloudinary using an unsigned upload preset.
 */
object CloudinaryUploadClient {

    internal const val MAX_DIMENSION_PX = 1280
    internal const val JPEG_QUALITY = 82
    private const val CHAT_FOLDER = "solace_chat"

    internal data class TransformSpec(
        val scale: Float = 1f,
        val rotationDegrees: Float = 0f,
        val flipHorizontal: Boolean = false,
        val flipVertical: Boolean = false
    ) {
        val isIdentity: Boolean
            get() = scale == 1f && rotationDegrees == 0f && !flipHorizontal && !flipVertical
    }

    internal interface ImageDecoder {
        fun decodeBounds(imageBytes: ByteArray): Pair<Int, Int>
        fun readExifOrientation(imageBytes: ByteArray): Int
        fun decodeAndCompress(
            imageBytes: ByteArray,
            inSampleSize: Int,
            orientation: Int
        ): ByteArray
    }

    private object AndroidImageDecoder : ImageDecoder {
        override fun decodeBounds(imageBytes: ByteArray): Pair<Int, Int> {
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            // inJustDecodeBounds = true always returns null and populates outWidth/outHeight.
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, boundsOptions)
            return boundsOptions.outWidth to boundsOptions.outHeight
        }

        override fun readExifOrientation(imageBytes: ByteArray): Int {
            return runCatching {
                ByteArrayInputStream(imageBytes).use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        }

        override fun decodeAndCompress(
            imageBytes: ByteArray,
            inSampleSize: Int,
            orientation: Int
        ): ByteArray {
            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
            }
            val decodedBitmap = BitmapFactory.decodeByteArray(
                imageBytes,
                0,
                imageBytes.size,
                decodeOptions
            ) ?: throw IOException("Unable to decode image.")

            var finalBitmap = decodedBitmap
            try {
                val spec = calculateTransformSpec(
                    width = decodedBitmap.width,
                    height = decodedBitmap.height,
                    orientation = orientation
                )
                if (!spec.isIdentity) {
                    val matrix = Matrix().apply {
                        if (spec.scale != 1f) {
                            postScale(spec.scale, spec.scale)
                        }
                        if (spec.rotationDegrees != 0f) {
                            postRotate(spec.rotationDegrees)
                        }
                        if (spec.flipHorizontal || spec.flipVertical) {
                            postScale(
                                if (spec.flipHorizontal) -1f else 1f,
                                if (spec.flipVertical) -1f else 1f
                            )
                        }
                    }
                    val transformed = Bitmap.createBitmap(
                        decodedBitmap,
                        0,
                        0,
                        decodedBitmap.width,
                        decodedBitmap.height,
                        matrix,
                        true
                    )
                    if (transformed !== decodedBitmap) {
                        decodedBitmap.recycle()
                        finalBitmap = transformed
                    }
                }

                return ByteArrayOutputStream().use { out ->
                    if (!finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                        throw IOException("Unable to compress image.")
                    }
                    out.toByteArray()
                }
            } finally {
                if (!finalBitmap.isRecycled) {
                    finalBitmap.recycle()
                }
            }
        }
    }

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Downscales and compresses the image at [imageUri] on [Dispatchers.IO] and uploads it to
     * Cloudinary, returning the resulting `secure_url`.
     */
    suspend fun uploadImage(
        context: Context,
        imageUri: Uri,
        cloudName: String = BuildConfig.CLOUDINARY_CLOUD_NAME,
        uploadPreset: String = BuildConfig.CLOUDINARY_UPLOAD_PRESET,
        client: OkHttpClient = defaultClient,
        folder: String = CHAT_FOLDER
    ): Result<String> = withContext(Dispatchers.IO) {
        if (cloudName.isBlank() || uploadPreset.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Cloudinary upload configuration is missing.")
            )
        }

        try {
            val jpegBytes = compressAndOrientImage(context, imageUri)
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("upload_preset", uploadPreset)
                .addFormDataPart("folder", folder.ifBlank { CHAT_FOLDER })
                .addFormDataPart(
                    "file",
                    "chat_${System.currentTimeMillis()}.jpg",
                    jpegBytes.toRequestBody("image/jpeg".toMediaType())
                )
                .build()

            val endpoint = "https://api.cloudinary.com/v1_1/$cloudName/image/upload"
            val request = Request.Builder()
                .url(endpoint)
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val cloudinaryMessage = runCatching {
                        JSONObject(bodyString).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty()
                    val detail = cloudinaryMessage.ifBlank { bodyString.take(200) }
                    throw IOException("Cloudinary upload failed (${response.code}): $detail")
                }

                val json = JSONObject(bodyString)
                val secureUrl = json.optString("secure_url", "")
                if (secureUrl.isBlank()) {
                    throw IOException("Cloudinary response did not contain secure_url.")
                }
                Result.success(secureUrl)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun compressAndOrientImage(context: Context, imageUri: Uri): ByteArray {
        val resolver = context.contentResolver
        return compressAndOrientImage(
            openStream = { resolver.openInputStream(imageUri) }
        )
    }

    internal fun compressAndOrientImage(
        openStream: () -> InputStream?,
        imageDecoder: ImageDecoder = AndroidImageDecoder
    ): ByteArray {
        val stream = openStream() ?: throw IOException("Unable to open image stream.")
        val imageBytes = stream.use { it.readBytes() }
        if (imageBytes.isEmpty()) {
            throw IOException("Selected file is not a valid image.")
        }

        val (srcWidth, srcHeight) = imageDecoder.decodeBounds(imageBytes)
        if (srcWidth <= 0 || srcHeight <= 0) {
            throw IOException("Selected file is not a valid image.")
        }

        val inSampleSize = calculateInSampleSize(srcWidth, srcHeight, MAX_DIMENSION_PX)
        val orientation = imageDecoder.readExifOrientation(imageBytes)
        return imageDecoder.decodeAndCompress(
            imageBytes = imageBytes,
            inSampleSize = inSampleSize,
            orientation = orientation
        )
    }

    internal fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        maxDimensionPx: Int = MAX_DIMENSION_PX
    ): Int {
        var inSampleSize = 1
        while (srcWidth / (inSampleSize * 2) >= maxDimensionPx ||
            srcHeight / (inSampleSize * 2) >= maxDimensionPx
        ) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    internal fun calculateTransformSpec(
        width: Int,
        height: Int,
        orientation: Int,
        maxDimensionPx: Int = MAX_DIMENSION_PX
    ): TransformSpec {
        val maxSide = max(width, height)
        val scale = if (maxSide > maxDimensionPx && maxSide > 0) {
            maxDimensionPx.toFloat() / maxSide.toFloat()
        } else {
            1f
        }
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 ->
                TransformSpec(scale = scale, rotationDegrees = 90f)
            ExifInterface.ORIENTATION_ROTATE_180 ->
                TransformSpec(scale = scale, rotationDegrees = 180f)
            ExifInterface.ORIENTATION_ROTATE_270 ->
                TransformSpec(scale = scale, rotationDegrees = 270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                TransformSpec(scale = scale, flipHorizontal = true)
            ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                TransformSpec(scale = scale, flipVertical = true)
            ExifInterface.ORIENTATION_TRANSPOSE ->
                TransformSpec(scale = scale, rotationDegrees = 90f, flipHorizontal = true)
            ExifInterface.ORIENTATION_TRANSVERSE ->
                TransformSpec(scale = scale, rotationDegrees = 270f, flipHorizontal = true)
            else -> TransformSpec(scale = scale)
        }
    }
}
