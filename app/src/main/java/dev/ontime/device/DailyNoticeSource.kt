package dev.ontime.device

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val noticeZone = ZoneId.of("Asia/Kolkata")
internal fun noticeDate(now: Instant): LocalDate = now.atZone(noticeZone).toLocalDate()

internal fun supportedNotice(path: String): Boolean {
    if (!path.startsWith("notice/")) return false
    val name = path.removePrefix("notice/")
    return !name.startsWith(".") && name.none { it == '/' || it == '\\' || it.isISOControl() } &&
        name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("png", "jpg", "jpeg", "webp")
}

internal data class NoticeChange(val path: String, val status: String)

internal fun pickNotice(existing: Set<String>, changes: List<NoticeChange>): String? =
    changes.asSequence().filter { it.status in setOf("added", "modified", "renamed", "copied") }
        .map { it.path }.filter { it in existing && supportedNotice(it) }.sorted().firstOrNull()

internal object DailyNoticeSource {
    private const val api = "https://api.github.com/repos/nandurpm/on-time"
    private const val maxImage = 5 * 1024 * 1024
    private const val maxJson = 1024 * 1024
    private val revision = Regex("^(?:[0-9a-f]{40}|[0-9a-f]{64})$")

    suspend fun load(): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val listing = JSONArray(get("$api/contents/notice?ref=main", maxJson).decodeToString())
            val current = (0 until listing.length()).map { listing.getJSONObject(it) }
                .filter { it.optString("type") == "file" && it.optLong("size", -1) in 1..maxImage.toLong() }
                .map { it.optString("path") }.filter(::supportedNotice).toSet()
            if (current.isEmpty()) return@withContext null
            val history = JSONArray(get("$api/commits?sha=main&path=notice&per_page=8", maxJson).decodeToString())
            for (i in 0 until history.length()) {
                val sha = history.getJSONObject(i).optString("sha")
                if (!revision.matches(sha)) continue
                val files = JSONObject(get("$api/commits/$sha", maxJson).decodeToString()).getJSONArray("files")
                val path = pickNotice(current, (0 until files.length()).map {
                    val entry = files.getJSONObject(it)
                    NoticeChange(entry.optString("filename"), entry.optString("status"))
                }) ?: continue
                val encodedName = android.net.Uri.encode(path.removePrefix("notice/"))
                val bytes = get("https://raw.githubusercontent.com/nandurpm/on-time/$sha/notice/$encodedName", maxImage)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096 ||
                    bounds.outWidth.toLong() * bounds.outHeight > 8_000_000L
                ) return@withContext null
                return@withContext BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun get(address: String, limit: Int): ByteArray {
        val connection = URL(address).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 2500
            connection.readTimeout = 2500
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "ON-TIME-notices")
            if (connection.responseCode != 200) throw java.io.IOException("Notice unavailable")
            if (connection.contentLength > limit) throw java.io.IOException("Notice too large")
            return connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > limit) throw java.io.IOException("Notice too large")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
}
