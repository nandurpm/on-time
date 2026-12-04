package dev.ontime.device

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class Release(val tag: String, val notes: String, val apk: String, val apkName: String, val checksum: String)

object Updater {
    private const val repo = "https://api.github.com/repos/nandurpm/on-time/releases/latest"
    private fun version(tag: String): List<Int> {
        val value = tag.removePrefix("v")
        require(value.matches(Regex("[0-9]+(\\.[0-9]+){0,3}"))) { "Unsupported release version: $tag" }
        return value.split('.').map(String::toInt)
    }
    private fun newer(a: String, b: String): Boolean {
        val left = version(a)
        val right = version(b)
        for (i in 0 until maxOf(left.size, right.size)) {
            val diff = (left.getOrNull(i) ?: 0).compareTo(right.getOrNull(i) ?: 0)
            if (diff != 0) return diff > 0
        }
        return false
    }
    private fun <T> read(address: String, block: (InputStream) -> T): T {
        var url = URL(address)
        repeat(6) {
            require(url.protocol == "https" && (url.host in setOf("api.github.com", "github.com") || url.host.endsWith(".githubusercontent.com"))) {
                "Untrusted release download address"
            }
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "ON-TIME-Android")
            try {
                when (connection.responseCode) {
                    in 200..299 -> return connection.inputStream.use(block)
                    in 300..399 -> url = URL(url, requireNotNull(connection.getHeaderField("Location")))
                    404 -> error("No published release available")
                    else -> error("GitHub returned HTTP ${connection.responseCode}")
                }
            } finally { connection.disconnect() }
        }
        error("Too many download redirects")
    }

    suspend fun check(context: Context): Release? = withContext(Dispatchers.IO) {
        val json = JSONObject(read(repo) { it.bufferedReader().readText() })
        val tag = json.getString("tag_name")
        val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        if (!newer(tag, current)) return@withContext null
        val assets = json.getJSONArray("assets")
        val names = (0 until assets.length()).associate {
            val asset = assets.getJSONObject(it)
            asset.getString("name") to asset.getString("browser_download_url")
        }
        val apk = names.keys.singleOrNull { it.endsWith(".apk") } ?: error("Release must include one universal APK")
        val sum = names["$apk.sha256"] ?: names["SHA256SUMS"] ?: error("Release checksum missing")
        Release(tag, json.optString("body"), names.getValue(apk), apk, sum)
    }

    @Suppress("DEPRECATION")
    suspend fun download(context: Context, release: Release): File = withContext(Dispatchers.IO) {
        val checksumText = read(release.checksum) { it.bufferedReader().readText() }
        val expected = checksumText.lineSequence().filter { it.isNotBlank() }.map { it.trim().split(Regex("\\s+"), limit = 2) }
            .singleOrNull { it.size == 2 && it[1].removePrefix("*") == release.apkName ||
                    it.size == 1 && checksumText.trim() == it[0] }?.first()
        require(expected != null && expected.matches(Regex("[a-fA-F0-9]{64}"))) { "Invalid published checksum" }
        val dir = File(context.filesDir, "updates").apply { mkdirs() }
        val temp = File.createTempFile("download-", ".apk", dir)
        val job = coroutineContext
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            read(release.apk) { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(32768)
                    var count = input.read(buffer)
                    while (count != -1) {
                        job.ensureActive()
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        count = input.read(buffer)
                    }
                }
            }
            require(expected.equals(digest.digest().joinToString("") { "%02x".format(it) }, true)) { "APK checksum mismatch" }
            val pm = context.packageManager
            val modern = Build.VERSION.SDK_INT >= 28
            val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val installed = pm.getPackageInfo(context.packageName, flags)
            val archive = requireNotNull(pm.getPackageArchiveInfo(temp.path, flags)) { "Invalid APK" }
            val currentSigners = if (modern) installed.signingInfo?.apkContentsSigners else installed.signatures
            val incomingSigners = if (modern) archive.signingInfo?.apkContentsSigners else archive.signatures
            require(archive.packageName == context.packageName &&
                !incomingSigners.isNullOrEmpty() && incomingSigners.toSet() == currentSigners?.toSet()) {
                "APK signing identity does not match this installation"
            }
            require(version(archive.versionName.orEmpty()) == version(release.tag)) { "APK version does not match release" }
            require(PackageInfoCompat.getLongVersionCode(archive) > PackageInfoCompat.getLongVersionCode(installed)) {
                "APK version code is not newer than this installation"
            }
            val target = File(dir, "$expected.apk")
            if (!temp.renameTo(target)) error("Could not save verified APK")
            dir.listFiles()?.filter { it != target && it.name.matches(Regex("[a-fA-F0-9]{64}\\.apk")) }
                ?.forEach { it.delete() }
            target
        } finally { temp.delete() }
    }

    fun install(context: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
