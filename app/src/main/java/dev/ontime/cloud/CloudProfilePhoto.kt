package dev.ontime.cloud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import dev.ontime.BuildConfig
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val MAX_PHOTO_BYTES = 2 * 1024 * 1024
private val accountIdPattern =
    Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

internal fun cloudPhotoObjectPath(accountId: String): String? =
    if (accountIdPattern.matches(accountId)) "profile-photos/$accountId/avatar.webp" else null

internal fun cloudPhotoBoundsAllowed(width: Int, height: Int): Boolean =
    width in 1..2048 && height in 1..2048

internal object CloudProfilePhoto {
    private val diskLock = Any()

    private fun directory(context: Context) = File(context.noBackupFilesDir, "cloud-profile-photo")
    private fun cacheFile(context: Context, accountId: String) =
        AtomicFile(File(directory(context), "$accountId.webp"))

    fun clear(context: Context) = synchronized(diskLock) {
        directory(context).deleteRecursively()
    }

    fun cached(context: Context, accountId: String, current: () -> Boolean): Bitmap? =
        synchronized(diskLock) {
            if (cloudPhotoObjectPath(accountId) == null || !current()) return@synchronized null
            runCatching {
                val file = cacheFile(context, accountId)
                file.openRead().use { stream ->
                    if (file.baseFile.length() !in 1L..MAX_PHOTO_BYTES.toLong()) null
                    else decode(stream.readBytes())
                }
            }.getOrNull()
        }

    /** Calls publish only for a successfully decoded photo or an explicit not-found response. */
    fun refresh(
        context: Context,
        accountId: String,
        token: String,
        current: () -> Boolean,
        publish: (Bitmap?) -> Unit,
    ) {
        val path = cloudPhotoObjectPath(accountId) ?: return
        if (!current()) return
        val origin = BuildConfig.SUPABASE_URL.trimEnd('/')
        if (!origin.startsWith("https://") || BuildConfig.SUPABASE_ANON_KEY.isBlank()) return
        val http = URL("$origin/storage/v1/object/authenticated/$path").openConnection() as HttpURLConnection
        try {
            http.connectTimeout = 4500
            http.readTimeout = 4500
            http.instanceFollowRedirects = false
            http.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
            http.setRequestProperty("Authorization", "Bearer $token")
            when (http.responseCode) {
                403, 404 -> synchronized(diskLock) {
                    if (current()) {
                        cacheFile(context, accountId).delete()
                        publish(null)
                    }
                }
                200 -> {
                    if (http.contentType?.substringBefore(';')?.trim()?.lowercase() != "image/webp") return
                    if (http.contentLength > MAX_PHOTO_BYTES) return
                    val bytes = http.inputStream.use { stream ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            if (!current()) return
                            val count = stream.read(buffer)
                            if (count < 0) break
                            if (out.size() + count > MAX_PHOTO_BYTES) return
                            out.write(buffer, 0, count)
                        }
                        out.toByteArray()
                    }
                    val bitmap = decode(bytes) ?: return
                    synchronized(diskLock) {
                        if (current()) {
                            runCatching {
                                val file = cacheFile(context, accountId)
                                val stream = file.startWrite()
                                try {
                                    stream.write(bytes)
                                    file.finishWrite(stream)
                                } catch (e: Exception) {
                                    file.failWrite(stream)
                                    throw e
                                }
                            }
                            publish(bitmap)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // This optional avatar must not affect attendance or sign-in.
        } finally {
            http.disconnect()
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty() || bytes.size > MAX_PHOTO_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outMimeType != "image/webp" || !cloudPhotoBoundsAllowed(bounds.outWidth, bounds.outHeight)) {
            return null
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = if (maxOf(bounds.outWidth, bounds.outHeight) > 1024) 4
                else if (maxOf(bounds.outWidth, bounds.outHeight) > 512) 2 else 1
        })
    }
}
