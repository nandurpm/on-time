package dev.ontime.data

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Keep existing data in place and choose the database from the authenticated identity. */
internal class LocalLedgerRegistry(private val prefix: String = "") {
    private val legacyName = "on-time.db"
    private val mutex = Mutex()
    private val stores = mutableMapOf<String, Store>()
    private fun store(context: Context, name: String): Store =
        stores.getOrPut(name) { Store.openDatabase(context, "$prefix$name") }

    suspend fun open(context: Context, account: String?, claimLegacy: Boolean = false): Store =
        mutex.withLock {
            val legacy = store(context, legacyName)
            val name = filename(legacy.boundAccount(), account, claimLegacy)
            val selected = store(context, name)
            if (account != null && selected.boundAccount() != account) selected.bindAccount(account)
            selected
        }

    internal fun filename(legacyOwner: String?, account: String?, claimLegacy: Boolean): String {
        if (account == null) return if (legacyOwner == null) legacyName else "on-time-guest.db"
        val id = UUID.fromString(account).toString()
        require(id == account) { "Invalid cloud account identifier." }
        if (legacyOwner == account || (legacyOwner == null && claimLegacy)) return legacyName
        return "on-time-account-$id.db"
    }
}

internal val LocalLedgers = LocalLedgerRegistry()
