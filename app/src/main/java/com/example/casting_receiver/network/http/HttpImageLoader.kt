package com.example.casting_receiver.network.http

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import com.example.casting_receiver.media.model.LoadedImage
import com.example.casting_receiver.media.model.PlaybackError
import com.example.casting_receiver.media.model.PlaybackErrorType
import com.example.casting_receiver.media.player.ExoMediaPlayerManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

class ImageLoadException(val error: PlaybackError) : Exception(error.message)

interface ImageLoader {
    suspend fun load(url: String, maxWidth: Int, maxHeight: Int): LoadedImage
}

class HttpImageLoader(
    private val ioDispatcher: CoroutineDispatcher,
) : ImageLoader {

    override suspend fun load(url: String, maxWidth: Int, maxHeight: Int): LoadedImage = withContext(ioDispatcher) {
        val bytes = download(url)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw ImageLoadException(PlaybackError(PlaybackErrorType.UNSUPPORTED_FORMAT, "This image format isn't supported.", false))
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth || bounds.outHeight / (sample * 2) >= maxHeight) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw ImageLoadException(PlaybackError(PlaybackErrorType.UNSUPPORTED_FORMAT, "The image could not be decoded.", false))
        LoadedImage(bitmap.width, bitmap.height, bitmap.asImageBitmap())
    }

    private fun download(url: String): ByteArray {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ExoMediaPlayerManager.USER_AGENT)
                setRequestProperty("Accept", "image/*")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw ImageLoadException(PlaybackError(PlaybackErrorType.INVALID_SOURCE, "The image could not be found (HTTP $code).", false))
            }
            val type = connection.contentType?.lowercase()
            if (type != null && (type.startsWith("text/") || type.contains("json") || type.contains("javascript"))) {
                throw ImageLoadException(PlaybackError(PlaybackErrorType.INVALID_SOURCE, "The server did not return an image.", false))
            }
            val declared = connection.contentLengthLong
            if (declared > MAX_IMAGE_BYTES) {
                throw ImageLoadException(PlaybackError(PlaybackErrorType.UNSUPPORTED_FORMAT, "The image is too large.", false))
            }
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream(if (declared in 1..MAX_IMAGE_BYTES) declared.toInt() else 64 * 1024)
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) {
                        throw ImageLoadException(PlaybackError(PlaybackErrorType.UNSUPPORTED_FORMAT, "The image is too large.", false))
                    }
                    out.write(buffer, 0, read)
                }
                return out.toByteArray()
            }
        } catch (e: ImageLoadException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ImageLoadException(PlaybackError(PlaybackErrorType.TIMEOUT, "The image took too long to download.", true))
        } catch (e: IOException) {
            throw ImageLoadException(PlaybackError(PlaybackErrorType.NETWORK, "Can't reach the phone to download the image.", true))
        } catch (e: IllegalArgumentException) {
            throw ImageLoadException(PlaybackError(PlaybackErrorType.INVALID_SOURCE, "Invalid image address.", false))
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_IMAGE_BYTES = 40L * 1024 * 1024
    }
}
