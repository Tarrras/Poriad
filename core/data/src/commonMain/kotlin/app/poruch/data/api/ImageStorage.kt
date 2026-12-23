package app.poruch.data.api

import app.poruch.domain.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ImageStorage(private val client: HttpClient, private val baseUrl: String, private val key: String) {
    suspend fun upload(path: String, bytes: ByteArray, mime: String, token: String, bucket: String = IMAGES): String {
        if (key.isBlank()) fail(AppError.NotConfigured)
        try {
            val response = client.post(base() + OBJECT + "$bucket/$path") {
                header("apikey", key); bearerAuth(token); contentType(ContentType.parse(mime)); setBody(bytes)
                // 30 с клієнта на 8 МБ відео — це ≥2,2 Мбіт/с вгору; завислий сокет і так ловить socketTimeout.
                timeout { requestTimeoutMillis = FILE_TIMEOUT_MS }
            }
            // У шляху файлу — id власника: у звіт іде лише дія.
            if (!response.status.isSuccess()) throw apiFailure(response.status.value, response.bodyAsText(), "storage upload")
            return base() + PUBLIC + "$bucket/$path"
        } catch (e: CancellationException) { throw e }
        catch (e: AppFailure) { throw e }
        catch (e: Exception) { fail(AppError.ImageUploadFailed) }
    }

    /** Копія в тому самому бакеті: нова подія тримає власні файли, тож перевірка теки в `assert_media` лишається суворою. */
    suspend fun copy(url: String, path: String, token: String): String {
        val (bucket, source) = located(url) ?: fail(AppError.ImageUploadFailed)
        try {
            val response = client.post(base() + OBJECT + "copy") {
                header("apikey", key); bearerAuth(token); contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("bucketId", bucket); put("sourceKey", source); put("destinationKey", path) }.toString())
            }
            if (!response.status.isSuccess()) throw apiFailure(response.status.value, response.bodyAsText(), "storage copy")
            return base() + PUBLIC + "$bucket/$path"
        } catch (e: CancellationException) { throw e }
        catch (e: AppFailure) { throw e }
        catch (e: Exception) { fail(AppError.ImageUploadFailed) }
    }

    fun publicUrl(bucket: String, path: String) = base() + PUBLIC + "$bucket/$path"

    suspend fun download(bucket: String, path: String, token: String): ByteArray =
        download(base() + OBJECT + "authenticated/$bucket/$path", token)

    /** Публічний файл за [url] ([publicUrl]) — без [token]. */
    suspend fun download(url: String, token: String? = null): ByteArray {
        if (key.isBlank()) fail(AppError.NotConfigured)
        try {
            val response = client.get(url) {
                header("apikey", key); if (token != null) bearerAuth(token)
                timeout { requestTimeoutMillis = FILE_TIMEOUT_MS }
            }
            if (!response.status.isSuccess()) throw apiFailure(response.status.value, response.bodyAsText(), "storage download")
            return response.readRawBytes()
        } catch (e: CancellationException) { throw e }
        catch (e: AppFailure) { throw e }
        catch (e: Exception) { fail(AppError.Network) }
    }

    suspend fun delete(url: String, token: String) {
        val (bucket, path) = located(url) ?: return
        try {
            val response = client.delete(base() + OBJECT + "$bucket/$path") {
                header("apikey", key); bearerAuth(token)
            }
            if (!response.status.isSuccess()) throw apiFailure(response.status.value, response.bodyAsText(), "storage delete")
        } catch (e: CancellationException) { throw e }
        catch (e: AppFailure) { throw e }
        catch (e: Exception) { fail(AppError.Network) }
    }

    private fun located(url: String): Pair<String, String>? {
        val rest = url.takeIf { it.startsWith(base() + PUBLIC) }?.removePrefix(base() + PUBLIC) ?: return null
        val bucket = rest.substringBefore('/')
        return if (bucket in BUCKETS && '/' in rest) bucket to rest.substringAfter('/') else null
    }

    private fun base() = baseUrl.trimEnd('/')

    companion object {
        const val IMAGES = "event-images"
        const val VIDEOS = "event-videos"
        /** Приватний; `<uid>/<подія>/<uuid>.jpg` — перша тека власника читає політика Storage. */
        const val PROOFS = "payment-proofs"
        const val WALLS = "wall-files"
        private val BUCKETS = setOf(IMAGES, VIDEOS, WALLS)
        private const val OBJECT = "/storage/v1/object/"
        private const val PUBLIC = "/storage/v1/object/public/"
        private const val FILE_TIMEOUT_MS = 120_000L
    }
}
