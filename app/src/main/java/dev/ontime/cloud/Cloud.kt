package dev.ontime.cloud

import android.app.Activity
import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.widget.Toast
import androidx.work.*
import dev.ontime.BuildConfig
import dev.ontime.data.Store
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import dev.ontime.data.LocalLedgers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val CALLBACK = "${BuildConfig.APPLICATION_ID}://auth/callback"
private const val KEY = "ontime.cloud.v1"
private fun prefs(c: Context) = c.getSharedPreferences("cloud_state", Context.MODE_PRIVATE)
private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_PADDING or Base64.NO_WRAP or Base64.URL_SAFE)
private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP or Base64.URL_SAFE)

internal object Vault {
    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun put(c: Context, name: String, data: String, storage: android.content.SharedPreferences = prefs(c)) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val value = encode(cipher.iv) + "." + encode(cipher.doFinal(data.toByteArray(Charsets.UTF_8)))
        check(storage.edit().putString(name, value).commit()) { "Unable to store encrypted data" }
    }
    fun get(c: Context, name: String, storage: android.content.SharedPreferences = prefs(c)): String? {
        val value = storage.getString(name, null) ?: return null
        val parts = value.split('.', limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, decode(parts[0])))
        return String(cipher.doFinal(decode(parts[1])), Charsets.UTF_8)
    }
}

internal fun selectLocalLedgerAccount(sessionAccount: String?, detachedAccount: String?): String? =
    sessionAccount ?: detachedAccount

internal class CloudError(val statusCode: Int, val reason: String? = null) :
    IOException("Cloud request failed (HTTP $statusCode)")
private fun request(path: String, token: String? = null, post: JSONObject? = null): String {
    val origin = BuildConfig.SUPABASE_URL.trimEnd('/')
    require(origin.startsWith("https://") && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()) {
        "Cloud sign-in needs the ON TIME Supabase configuration."
    }
    val http = URL(origin + path).openConnection() as HttpURLConnection
    return try {
        http.connectTimeout = 15000
        http.readTimeout = 20000
        http.instanceFollowRedirects = false
        http.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
        token?.let { http.setRequestProperty("Authorization", "Bearer $it") }
        if (post != null) {
            http.requestMethod = "POST"
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json")
            http.outputStream.use { it.write(post.toString().toByteArray(Charsets.UTF_8)) }
        }
        val status = http.responseCode
        if (status !in 200..299) {
            val reason = runCatching {
                http.errorStream?.bufferedReader()?.use { JSONObject(it.readText()).optString("error_code") }
            }.getOrNull()
            throw CloudError(status, reason)
        }
        http.inputStream.bufferedReader().use { it.readText() }
    } finally { http.disconnect() }
}

object Cloud {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val lock = Mutex()
    private val refreshLock = Mutex()
    private val message = MutableStateFlow<String?>(null)
    private val photoSession = MutableStateFlow(0L)
    private val ledgerSession = MutableStateFlow(0L)
    internal val localLedgerSession = ledgerSession.asStateFlow()

    internal fun localAccountId(context: Context): String? =
        Vault.get(context, "session")?.let { JSONObject(it).getString("user_id") }

    /** A deleted account can remain locally readable without restoring cloud access. */
    internal fun localLedgerAccountId(context: Context): String? =
        selectLocalLedgerAccount(localAccountId(context), prefs(context).getString("detached_account", null))

    private fun changeLedger(context: Context) {
        resetProfilePhoto(context)
        ledgerSession.update { it + 1 }
        dev.ontime.device.Reminders.schedule(context)
    }

    internal fun syncPrefs(context: Context, account: String) = context.getSharedPreferences(
        "cloud_progress_$account", Context.MODE_PRIVATE
    )
    internal val profilePhotoSession = photoSession.asStateFlow()

    internal suspend fun profilePhoto(
        context: Context,
        generation: Long,
        publish: (android.graphics.Bitmap?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val c = context.applicationContext
        val account = try {
            Store.get(c).boundAccount()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return@withContext
        val job = currentCoroutineContext()[Job]
        val current = { job?.isActive != false && photoSession.value == generation && email(c) != null }
        if (!current()) return@withContext
        CloudProfilePhoto.cached(c, account, current)?.let { if (current()) publish(it) }
        val token = try {
            lock.withLock { if (current()) access(c) else null }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return@withContext
        CloudProfilePhoto.refresh(c, account, token, current, publish)
    }

    private fun resetProfilePhoto(c: Context) {
        photoSession.update { it + 1 }
        CloudProfilePhoto.clear(c)
    }
    internal fun describe(c: Context, text: String) {
        prefs(c).edit().putString("status",text).apply()
        message.value = text
    }
    fun status(context: Context, store: Store): Flow<String> = combine(
        message, store.pendingCount, store.blockedCount
    ) { live, pending, blocked ->
        val base = live ?: prefs(context).getString("status", "Local only") ?: "Local only"
        when {
            blocked > 0 -> "$blocked conflict(s) need attention · $base"
            pending > 0 -> "$pending pending · $base"
            else -> base
        }
    }
    fun email(context: Context): String? = prefs(context).getString("email", null)
    fun signIn(context: Context) {
        require(BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()) {
            "Configure the ON TIME Supabase project to enable GitHub sign-in."
        }
        val verifier = encode(ByteArray(48).also { SecureRandom().nextBytes(it) })
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        Vault.put(context, "pkce", verifier)
        prefs(context).edit().putLong("pkce_at",System.currentTimeMillis()).apply()
        val url = Uri.parse(BuildConfig.SUPABASE_URL.trimEnd('/') + "/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "github")
            .appendQueryParameter("scopes", "user:email")
            .appendQueryParameter("redirect_to",CALLBACK)
            .appendQueryParameter("code_challenge",challenge)
            .appendQueryParameter("code_challenge_method","s256").build()
        context.startActivity(Intent(Intent.ACTION_VIEW,url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    suspend fun signInWithEmail(context: Context, email: String, password: String) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val normalized = email.trim()
                require(android.util.Patterns.EMAIL_ADDRESS.matcher(normalized).matches() && password.isNotEmpty()) {
                    "Enter your email address and password."
                }
                val credentials = JSONObject().put("email", normalized).put("password", password)
                val response = try {
                    request("/auth/v1/token?grant_type=password", post = credentials)
                } catch (e: CloudError) {
                    error(when (e.statusCode) {
                        400, 401 -> "Sign-in failed. Check your email, password and email verification."
                        429 -> "Too many attempts. Try again shortly."
                        else -> "Email sign-in is temporarily unavailable."
                    })
                }
                connect(context, JSONObject(response))
            }
        }

    // An unconfirmed signup has no session; keep local attendance unbound.
    suspend fun createEmailAccount(context: Context, email: String, password: String): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val normalized = email.trim()
                require(android.util.Patterns.EMAIL_ADDRESS.matcher(normalized).matches()) {
                    "Enter a valid email address."
                }
                require(password.length >= 8 && password.toByteArray(Charsets.UTF_8).size <= 72) {
                    "Use a password of at least 8 characters and at most 72 bytes."
                }
                val credentials = JSONObject().put("email", normalized).put("password", password)
                val response = try {
                    JSONObject(request("/auth/v1/signup", post = credentials))
                } catch (e: CloudError) {
                    error(when (e.reason) {
                        "weak_password" -> "Choose a stronger password, then try again."
                        "email_address_invalid" -> "Enter a valid email address."
                        "email_address_not_authorized" -> "This address can’t receive confirmation emails yet. Contact the ON TIME administrator."
                        "user_already_exists", "email_exists" -> "If you already have an account, sign in instead."
                        "signup_disabled" -> "Email registration is not available right now."
                        else -> when (e.statusCode) {
                            403 -> "Email registration is not available right now."
                            429 -> "Too many attempts. Wait a few minutes before trying again."
                            else -> "Could not create an account. Check your email or try again later."
                        }
                    })
                }
                val signedIn = listOf("access_token", "refresh_token").all {
                    !response.isNull(it) && response.optString(it).isNotBlank()
                } && response.optJSONObject("user") != null
                if (signedIn) connect(context, response)
                signedIn
            }
        }

    internal suspend fun callback(c: Context, uri: Uri) = lock.withLock {
        require(uri.scheme==BuildConfig.APPLICATION_ID && uri.host=="auth" && uri.path=="/callback") { "Invalid sign-in redirect" }
        val code = requireNotNull(uri.getQueryParameter("code")) { "GitHub sign-in was cancelled or rejected." }
        val verifier = requireNotNull(Vault.get(c,"pkce")) { "Start GitHub sign-in again." }
        require(System.currentTimeMillis()-prefs(c).getLong("pkce_at",0) in 0..600000L) { "Sign-in expired. Try again." }
        val session = JSONObject(request("/auth/v1/token?grant_type=pkce",post=JSONObject()
            .put("auth_code",code).put("code_verifier",verifier)))
        connect(c, session)
    }

    private suspend fun connect(c: Context, session: JSONObject) {
        val user = session.getJSONObject("user")
        val email = user.optString("email", "").trim()
        require(email.isNotEmpty() && email != "null") { "This sign-in did not return a verified email address." }
        LocalLedgers.open(c, user.getString("id"))
        saveSession(c,session)
        prefs(c).edit().remove("pkce").remove("pkce_at").remove("detached_account")
            .putString("email",email).apply()
        changeLedger(c)
        describe(c,"Sync pending")
        sync(c)
    }
    private fun saveSession(c: Context, s: JSONObject) {
        val compact = JSONObject().put("access_token",s.getString("access_token"))
            .put("refresh_token",s.getString("refresh_token"))
            .put("user_id",s.getJSONObject("user").getString("id"))
            .put("expires_at",s.optLong("expires_at",System.currentTimeMillis()/1000+s.getLong("expires_in")))
        Vault.put(c,"session",compact.toString())
    }
    internal suspend fun access(c: Context): String? = refreshLock.withLock {
        val s = Vault.get(c,"session")?.let(::JSONObject) ?: return@withLock null
        require(s.getString("user_id")==Store.get(c).boundAccount()) { "Local profile belongs to a different account" }
        if (s.getLong("expires_at")>System.currentTimeMillis()/1000+90) return@withLock s.getString("access_token")
        val fresh = JSONObject(request("/auth/v1/token?grant_type=refresh_token",post=JSONObject().put("refresh_token",s.getString("refresh_token"))))
        require(fresh.getJSONObject("user").getString("id")==s.getString("user_id")) { "Unexpected account change" }
        saveSession(c,fresh)
        fresh.getString("access_token")
    }
    fun signOut(context: Context) {
        val c = context.applicationContext
        scope.launch { lock.withLock {
            val token = runCatching { Vault.get(c,"session")?.let(::JSONObject)?.getString("access_token") }.getOrNull()
            check(prefs(c).edit().remove("session").remove("pkce").remove("email")
                .remove("detached_account").commit())
            changeLedger(c)
            WorkManager.getInstance(c).cancelUniqueWork("ontime-periodic")
            val revoked = token == null || runCatching { request("/auth/v1/logout?scope=local",token,JSONObject()) }.isSuccess
            describe(c,if(revoked) "Signed out · local records retained" else "Signed out locally · remote logout unavailable")
        } }
    }
    suspend fun lastSynced(context: Context): Long = withContext(Dispatchers.IO) {
        localAccountId(context)?.let { syncPrefs(context, it).getLong("last_synced", 0) } ?: 0L
    }

    suspend fun deleteAccount(context: Context) = withContext(Dispatchers.IO) { lock.withLock {
        val token = requireNotNull(access(context)) { "Sign in to delete your cloud account." }
        val account = requireNotNull(localAccountId(context))
        request("/rest/v1/rpc/ontime_delete_account",token,JSONObject())
        withContext(NonCancellable) {
            Store.get(context).detachDeletedAccount()
            check(prefs(context).edit().clear().putString("detached_account", account).commit())
            changeLedger(context)
            WorkManager.getInstance(context).cancelUniqueWork("ontime-periodic")
            describe(context,"Cloud account deleted · local records available offline")
        }
    } }
    fun sync(context: Context) {
        if (email(context)==null) return
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val work = WorkManager.getInstance(context)
        work.enqueueUniquePeriodicWork("ontime-periodic",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15,TimeUnit.MINUTES).setConstraints(net).build())
        work.enqueueUniqueWork("ontime-now",ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(net)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build())
    }
}

class AuthCallbackActivity: Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = applicationContext
        val uri = intent.data
        if (uri == null) { finish(); return }
        CoroutineScope(Dispatchers.IO).launch {
            val message = try {
                Cloud.callback(c,uri)
                "GitHub account connected"
            } catch (e: Exception) {
                val reason = e.localizedMessage ?: "Try again"
                Cloud.describe(c,"Sign-in failed · $reason")
                "Sign-in failed · $reason"
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(c,message,Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }
}

class SyncWorker(private val c: Context, params: WorkerParameters): CoroutineWorker(c,params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Cloud.lock.withLock {
            try {
                if (Cloud.access(c)==null) return@withLock Result.success()
                val store = Store.get(c)
                val progress = Cloud.syncPrefs(c, requireNotNull(store.boundAccount()))
                Cloud.describe(c,"Syncing")
                var pending = store.pending()
                while (pending.isNotEmpty()) {
                    for (m in pending) {
                        val token = requireNotNull(Cloud.access(c))
                        val reply = try {
                            val body = JSONObject(m.payload)
                            val payload = JSONObject().put("p_id",m.id).put("p_kind",m.kind).put("p_key",m.key)
                                .put("p_base",m.baseRevision).put("p_body",body)
                            JSONObject(request("/rest/v1/rpc/ontime_write", token, payload))
                        } catch (e: CloudError) {
                            if (e.statusCode !in setOf(400, 409, 422)) throw e
                            store.quarantineOutgoing(m.id, "Cloud rejected this edit (HTTP ${e.statusCode})")
                            continue
                        } catch (e: org.json.JSONException) {
                            // A corrupt request can be isolated. An invalid server response may be transient.
                            try { JSONObject(m.payload) } catch (_: org.json.JSONException) {
                                store.quarantineOutgoing(m.id, "Invalid local edit")
                                continue
                            }
                            throw IOException("Invalid sync response", e)
                        }
                        if (reply.isNull("issue")) {
                            store.ack(m.id, reply.getLong("revision"))
                        } else {
                            val (kind, key) = m.stream.split('/', limit = 2)
                            val path = Uri.parse("/rest/v1/attendance_records").buildUpon()
                                .appendQueryParameter("select", "body,revision")
                                .appendQueryParameter("kind", "eq.$kind")
                                .appendQueryParameter("record_key", "eq.$key")
                                .build().toString()
                            val canonical = JSONArray(request(path, token)).optJSONObject(0)
                            if (kind == "setting" && key == dev.ontime.domain.HOLIDAY_SWAPS_KEY && canonical != null &&
                                store.mergeHolidaySwapConflict(canonical.getJSONObject("body").toString(), canonical.getLong("revision"))) {
                                dev.ontime.device.Reminders.schedule(c)
                                continue
                            }
                            if (canonical == null) {
                                store.stageConflict("missing", m.stream, "{}", 0)
                            } else {
                                store.stageConflict(kind, key, canonical.getJSONObject("body").toString(),
                                    canonical.getLong("revision"))
                            }
                            // Leave the mutation retryable until its resolution entry is durable.
                            store.block(m.id, reply.getString("issue"))
                        }
                    }
                    pending = store.pending()
                }
                var cursor = progress.getLong("cursor",0)
                val previousCursor = cursor
                var conflict = false
                suspend fun applyChange(change: JSONObject): Long {
                    val revision = change.getLong("revision")
                    val kind = change.getString("kind")
                    val key = change.getString("record_key")
                    val payload = change.get("body").toString()
                    try {
                        if (!store.applyRemote(kind, key, payload, revision)) conflict = true
                    } catch (e: RuntimeException) {
                        if (e is CancellationException || (e !is IllegalArgumentException &&
                            e !is IllegalStateException && e !is java.time.DateTimeException &&
                            e !is com.google.gson.JsonParseException && e !is NullPointerException)) throw e
                        store.quarantineRemote(kind, key, payload, revision)
                        conflict = true
                    }
                    return revision
                }
                do {
                    val page = JSONArray(request("/rest/v1/attendance_changes?select=revision,kind,record_key,body&issue=is.null&revision=gt.$cursor&order=revision.asc&limit=100",Cloud.access(c)))
                    for (i in 0 until page.length()) {
                        cursor = applyChange(page.getJSONObject(i))
                        progress.edit().putLong("cursor",cursor).commit()
                    }
                } while (page.length()==100)

                // Older clients advanced their normal cursor past unsupported admin voids.
                // Catch up those events once, after applying newer regular records.
                val caughtUpBefore = progress.getBoolean("day_void_history_checked", false)
                if (!caughtUpBefore) {
                    var voidCursor = 0L
                    if (previousCursor > 0) {
                        do {
                            val page = JSONArray(request(
                                "/rest/v1/attendance_changes?select=revision,kind,record_key,body&issue=is.null&kind=eq.day_void&and=(revision.gt.$voidCursor,revision.lte.$previousCursor)&order=revision.asc&limit=100",
                                Cloud.access(c),
                            ))
                            for (i in 0 until page.length()) voidCursor = applyChange(page.getJSONObject(i))
                        } while (page.length() == 100)
                    }
                    progress.edit().putBoolean("day_void_history_checked", true).commit()
                }
                if (cursor != previousCursor || !caughtUpBefore) dev.ontime.device.Reminders.schedule(c)
                val quarantined = store.archived.first().any { it.issue == "Invalid cloud record skipped" }
                if (conflict || quarantined || store.conflicts.first().isNotEmpty() || store.blockedCount.first() > 0) {
                    Cloud.describe(c, if (quarantined) "Sync needs attention · archived cloud records require review"
                        else "Sync completed · edits need attention")
                } else {
                    progress.edit().putLong("last_synced", System.currentTimeMillis()).apply()
                    Cloud.describe(c,"Synced · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date()))
                }
                Result.success()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Cloud.describe(c,"Sync failed · " + (e.localizedMessage ?: "Unknown error"))
                if(e is IOException && (e !is CloudError || e.statusCode>=500 || e.statusCode==429)) Result.retry()
                else Result.failure()
            }
        }
    }
}
