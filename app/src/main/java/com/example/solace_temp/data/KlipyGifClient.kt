/**
 * KlipyGifClient.kt
 *
 * Purpose: Lightweight OkHttp client for fetching trending and searched GIFs from the Klipy API.
 */
package com.example.solace_temp.data

import com.example.solace_temp.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Represents a GIF item returned by the Klipy API.
 */
data class KlipyGifItem(
    val id: String,
    val title: String,
    val previewUrl: String,
    val fullUrl: String,
    val width: Int,
    val height: Int
)

/**
 * Client for querying Klipy trending and search GIF endpoints on [Dispatchers.IO].
 */
object KlipyGifClient {

    private const val BASE_URL = "https://api.klipy.com/api/v1"

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Fetches trending GIFs from Klipy.
     */
    suspend fun fetchTrendingGifs(
        customerId: String,
        page: Int = 1,
        perPage: Int = 24,
        apiKey: String = BuildConfig.KLIPY_API_KEY,
        client: OkHttpClient = defaultClient
    ): Result<List<KlipyGifItem>> = withContext(Dispatchers.IO) {
        executeGifRequest(
            endpoint = "gifs/trending",
            query = null,
            customerId = customerId,
            page = page,
            perPage = perPage,
            apiKey = apiKey,
            client = client
        )
    }

    /**
     * Searches Klipy GIFs matching [query].
     */
    suspend fun searchGifs(
        query: String,
        customerId: String,
        page: Int = 1,
        perPage: Int = 24,
        apiKey: String = BuildConfig.KLIPY_API_KEY,
        client: OkHttpClient = defaultClient
    ): Result<List<KlipyGifItem>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext executeGifRequest(
                endpoint = "gifs/trending",
                query = null,
                customerId = customerId,
                page = page,
                perPage = perPage,
                apiKey = apiKey,
                client = client
            )
        }
        executeGifRequest(
            endpoint = "gifs/search",
            query = trimmed,
            customerId = customerId,
            page = page,
            perPage = perPage,
            apiKey = apiKey,
            client = client
        )
    }

    private fun executeGifRequest(
        endpoint: String,
        query: String?,
        customerId: String,
        page: Int,
        perPage: Int,
        apiKey: String,
        client: OkHttpClient
    ): Result<List<KlipyGifItem>> {
        if (apiKey.isBlank()) {
            return Result.failure(IllegalStateException("KLIPY_API_KEY is not configured."))
        }

        return try {
            val urlBuilder = "$BASE_URL/$apiKey/$endpoint".toHttpUrl().newBuilder()
                .addQueryParameter("page", page.coerceAtLeast(1).toString())
                .addQueryParameter("per_page", perPage.coerceIn(1, 50).toString())
                .addQueryParameter("customer_id", customerId.ifBlank { "anonymous" })
                .addQueryParameter("content_filter", "medium")

            if (!query.isNullOrBlank()) {
                urlBuilder.addQueryParameter("q", query)
            }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("Klipy API error (${response.code}): ${bodyString.take(200)}")
                }
                Result.success(parseGifsResponse(bodyString))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseGifsResponse(json: String): List<KlipyGifItem> {
        if (json.isBlank()) return emptyList()
        val root = JSONObject(json)
        val itemsArray: JSONArray = root.optJSONObject("data")?.optJSONArray("data")
            ?: root.optJSONArray("data")
            ?: return emptyList()

        val results = ArrayList<KlipyGifItem>(itemsArray.length())
        for (i in 0 until itemsArray.length()) {
            val item = itemsArray.optJSONObject(i) ?: continue
            val itemType = item.optString("type", "")
            if (itemType.equals("ad", ignoreCase = true)) continue

            val fileObj = item.optJSONObject("file") ?: continue

            val previewVariant = extractGifVariant(fileObj.optJSONObject("sm"))
                ?: extractGifVariant(fileObj.optJSONObject("xs"))
                ?: extractGifVariant(fileObj.optJSONObject("md"))
                ?: extractGifVariant(fileObj.optJSONObject("hd"))
                ?: extractGifVariant(fileObj.optJSONObject("gif"))

            val fullVariant = extractGifVariant(fileObj.optJSONObject("hd"))
                ?: extractGifVariant(fileObj.optJSONObject("md"))
                ?: extractGifVariant(fileObj.optJSONObject("sm"))
                ?: extractGifVariant(fileObj.optJSONObject("xs"))
                ?: extractGifVariant(fileObj.optJSONObject("gif"))

            val fullUrl = fullVariant?.url.orEmpty().ifBlank { previewVariant?.url.orEmpty() }
            val previewUrl = previewVariant?.url.orEmpty().ifBlank { fullUrl }
            if (fullUrl.isBlank()) continue

            val width = (fullVariant?.width?.takeIf { it > 0 }
                ?: previewVariant?.width?.takeIf { it > 0 }
                ?: 200)
            val height = (fullVariant?.height?.takeIf { it > 0 }
                ?: previewVariant?.height?.takeIf { it > 0 }
                ?: 200)

            val id = item.opt("id")?.toString().orEmpty()
                .ifBlank { item.optString("slug", "gif-$i") }
            val title = item.optString("title", "").ifBlank {
                item.optString("slug", "")
            }

            results.add(
                KlipyGifItem(
                    id = id,
                    title = title,
                    previewUrl = previewUrl,
                    fullUrl = fullUrl,
                    width = width,
                    height = height
                )
            )
        }
        return results
    }

    private data class GifVariant(val url: String, val width: Int, val height: Int)

    private fun extractGifVariant(container: JSONObject?): GifVariant? {
        if (container == null) return null
        val target = container.optJSONObject("gif") ?: container
        val url = target.optString("url", "")
        if (url.isBlank()) return null
        return GifVariant(
            url = url,
            width = target.optInt("width", 0),
            height = target.optInt("height", 0)
        )
    }
}
