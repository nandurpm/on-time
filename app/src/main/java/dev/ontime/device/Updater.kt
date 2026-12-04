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
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import kotlin.coroutines.coroutineContext

internal data class Release(
    val tag: String,
    val notes: String,
    val apk: String,
    val apkName: String,
    val checksum: String,
    val bytes: Long,
    val code: Long? = null,
    val sha256: String? = null,
    val mandatory: Boolean = false,
) {
    val page get() = "https://github.com/nandurpm/on-time/releases/tag/$tag"
}

internal object Updater {
    private const val repo = "https://api.github.com/repos/nandurpm/on-time/releases/latest"
    internal const val REQUIRED = "required"
    private val checks = kotlinx.coroutines.sync.Mutex()
    private val downloads = kotlinx.coroutines.sync.Mutex()

    internal fun preferences(context: Context) =
        context.getSharedPreferences("verified_update_policy", Context.MODE_PRIVATE)

    @Suppress("DEPRECATION")
    private fun installed(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0)

    fun required(context: Context): Release? {
        val encoded = preferences(context).getString(REQUIRED, null) ?: return null
        val data = JSONObject(encoded)
        val release = Release(data.getString("tag"), data.getString("notes"), data.getString("apk"),
            data.getString("name"), data.getString("checksum"), data.getLong("bytes"),
            data.getLong("code"), data.getString("sha256"), mandatory = true)
        val installed = installed(context)
        return release.takeIf {
            release.code!! > PackageInfoCompat.getLongVersionCode(installed) &&
                UpdateVersion.parse(release.tag) > UpdateVersion.parse(installed.versionName.orEmpty())
        }
    }

    private fun saveRequired(context: Context, release: Release) {
        val data = JSONObject().put("tag", release.tag).put("notes", release.notes)
            .put("apk", release.apk).put("name", release.apkName).put("checksum", release.checksum)
            .put("bytes", release.bytes).put("code", release.code).put("sha256", release.sha256)
        check(preferences(context).edit().putString(REQUIRED, data.toString()).commit()) {
            "Could not save the verified update policy"
        }
    }

    private fun <T> read(address: String, block: (InputStream) -> T): T {
        var url = URL(address)
        repeat(6) {
            require(url.protocol == "https" && url.userInfo == null && url.port in setOf(-1, 443) &&
                url.host in setOf("api.github.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")) {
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
        checks.withLock {
            val cached = required(context)
            val json = JSONObject(read(repo) { it.bufferedReader().readText() })
            require(!json.getBoolean("draft") && !json.getBoolean("prerelease"))
            val tag = json.getString("tag_name")
            val version = UpdateVersion.parse(tag)
            val current = installed(context)
            val installedVersion = UpdateVersion.parse(current.versionName.orEmpty())
            val installedCode = PackageInfoCompat.getLongVersionCode(current)
            if (version <= installedVersion || cached?.tag == tag) return@withLock cached
            val assets = json.getJSONArray("assets")
            val names = (0 until assets.length()).map(assets::getJSONObject).associateBy { it.getString("name") }
            val apkName = names.keys.singleOrNull { it.endsWith(".apk") }
                ?: error("Release must include one universal APK")
            val checksumName = listOf("$apkName.sha256", "SHA256SUMS").firstOrNull { it in names }
                ?: error("Release checksum missing")
            fun asset(name: String): String {
                val address = names.getValue(name).getString("browser_download_url")
                require(name.matches(Regex("[A-Za-z0-9._-]+")) &&
                    address == "https://github.com/nandurpm/on-time/releases/download/$tag/$name") {
                    "Release asset is outside the ON TIME release"
                }
                return address
            }
            var release = Release(tag, json.optString("body"), asset(apkName), apkName,
                asset(checksumName), names.getValue(apkName).getLong("size"))
            require(release.bytes > 0) { "Release APK is empty" }
            if ("update.json" in names) {
                val payload = read(asset("update.json")) { boundedBytes(it, 128 * 1024) }
                val signature = read(asset("update.json.sig")) { boundedBytes(it, 8192) }
                require(verifyPolicySignature(context, payload, signature)) { "Update metadata signature is invalid" }
                val metadata = JSONObject(payload.toString(Charsets.UTF_8))
                require(metadata.getString("latestVersion") == tag.removePrefix("v") &&
                    metadata.getString("apkUrl") == release.apk &&
                    metadata.getString("publishedAt") <= json.getString("published_at")) {
                    "Update metadata does not match the GitHub release"
                }
                val sha = metadata.getString("sha256").lowercase()
                require(sha.matches(Regex("[a-f0-9]{64}")))
                val policy = UpdatePolicy(version, metadata.getLong("latestVersionCode"),
                    UpdateVersion.parse(metadata.getString("minimumSupportedVersion")),
                    metadata.getLong("minimumSupportedVersionCode"), metadata.getBoolean("forceUpdate"))
                if (policy.code <= installedCode) return@withLock cached
                val mandatory = policy.requiresUpdate(installedVersion, installedCode)
                release = release.copy(code = policy.code, sha256 = sha,
                    notes = metadata.optString("releaseNotes").ifBlank { release.notes }, mandatory = mandatory)
                if (mandatory && (cached == null || policy.code > requireNotNull(cached.code))) {
                    download(context, release)
                    saveRequired(context, release)
                    return@withLock release
                }
            } else if (version.major > installedVersion.major) {
                // Older releases still use the original GitHub checksum asset.
                val file = download(context, release)
                val archive = requireNotNull(context.packageManager.getPackageArchiveInfo(file.path, 0))
                release = release.copy(code = PackageInfoCompat.getLongVersionCode(archive),
                    sha256 = file.nameWithoutExtension, mandatory = true)
                if (cached == null || requireNotNull(release.code) > requireNotNull(cached.code)) {
                    saveRequired(context, release)
                    return@withLock release
                }
            }
            cached ?: release
        }
    }

    suspend fun download(context: Context, release: Release, onProgress: (Float) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            downloads.withLock {
                val dir = File(context.filesDir, "updates").apply { mkdirs() }
                val saved = release.sha256?.let { File(dir, "$it.apk") }
                if (saved?.isFile == true && sha256(saved) == release.sha256) {
                    verifyArchive(context, saved, release)
                    onProgress(1f)
                    return@withLock saved
                }

                val checksumText = read(release.checksum) { it.bufferedReader().readText() }
                val expected = checksumText.lineSequence().filter { it.isNotBlank() }
                    .map { it.trim().split(Regex("\\s+"), limit = 2) }
                    .singleOrNull { (it.size == 2 && it[1].removePrefix("*") == release.apkName) ||
                        (it.size == 1 && checksumText.trim() == it[0]) }?.first()?.lowercase()
                require(expected != null && expected.matches(Regex("[a-f0-9]{64}"))) { "Invalid published checksum" }
                require(release.sha256 == null || release.sha256 == expected) { "Release checksum and metadata disagree" }
                val temp = File.createTempFile("download-", ".apk", dir)
                val job = coroutineContext
                try {
                    var copied = 0L
                    read(release.apk) { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(32768)
                            while (true) {
                                job.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                copied += count
                                require(copied <= release.bytes) { "APK exceeds published size" }
                                output.write(buffer, 0, count)
                                if (release.bytes > 0) onProgress(copied.toFloat() / release.bytes)
                            }
                        }
                    }
                    require(copied == release.bytes && sha256(temp) == expected) { "APK checksum or size mismatch" }
                    verifyArchive(context, temp, release)
                    val target = File(dir, "$expected.apk")
                    check(temp.renameTo(target)) { "Could not save verified APK" }
                    val requiredApk = required(context)?.sha256?.let { "$it.apk" }
                    dir.listFiles()?.filter { it != target && it.name != requiredApk &&
                        it.name.matches(Regex("[a-f0-9]{64}\\.apk")) }?.forEach { it.delete() }
                    target
                } finally {
                    temp.delete()
                }
            }
        }

    private fun boundedBytes(input: InputStream, limit: Int): ByteArray {
        val bytes = ByteArray(limit + 1)
        var length = 0
        while (length <= limit) {
            val count = input.read(bytes, length, bytes.size - length)
            if (count < 0) return bytes.copyOf(length)
            length += count
        }
        error("Release metadata is too large")
    }

    private fun verifyPolicySignature(context: Context, payload: ByteArray, signature: ByteArray): Boolean =
        signingCertificates(context).any { certificate ->
            val key = CertificateFactory.getInstance("X.509")
                .generateCertificate(certificate.toByteArray().inputStream()).publicKey
            val algorithm = when (key.algorithm) {
                "RSA" -> "SHA256withRSA"
                "EC" -> "SHA256withECDSA"
                else -> return@any false
            }
            Signature.getInstance(algorithm).run {
                initVerify(key)
                update(payload)
                verify(signature)
            }
        }

    @Suppress("DEPRECATION")
    private fun signingCertificates(context: Context): List<android.content.pm.Signature> {
        val modern = Build.VERSION.SDK_INT >= 28
        val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        return (if (modern) installed.signingInfo?.apkContentsSigners else installed.signatures).orEmpty().toList()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun verifyArchive(context: Context, file: File, release: Release) {
        val pm = context.packageManager
        val modern = Build.VERSION.SDK_INT >= 28
        val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val archive = requireNotNull(pm.getPackageArchiveInfo(file.path, flags)) { "Invalid APK" }
        val currentSigners = if (modern) installed.signingInfo?.apkContentsSigners else installed.signatures
        val incomingSigners = if (modern) archive.signingInfo?.apkContentsSigners else archive.signatures
        require(archive.packageName == context.packageName &&
            !incomingSigners.isNullOrEmpty() && incomingSigners.toSet() == currentSigners?.toSet()) {
            "APK signing identity does not match this installation"
        }
        require(archive.applicationInfo?.minSdkVersion?.let { it <= Build.VERSION.SDK_INT } == true) {
            "APK requires a newer version of Android"
        }
        require(UpdateVersion.parse(archive.versionName.orEmpty()) == UpdateVersion.parse(release.tag)) {
            "APK version does not match release"
        }
        val code = PackageInfoCompat.getLongVersionCode(archive)
        require(code > PackageInfoCompat.getLongVersionCode(installed) && (release.code == null || code == release.code)) {
            "APK version code is invalid for this installation"
        }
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
