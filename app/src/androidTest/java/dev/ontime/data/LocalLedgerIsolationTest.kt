package dev.ontime.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ontime.cloud.Cloud
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalLedgerIsolationTest {
    @Test fun preservesLegacyDataAndSeparatesTwoAccountsAfterReopening() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val a = UUID.randomUUID().toString()
        val b = UUID.randomUUID().toString()
        val prefix = "isolation-${UUID.randomUUID()}-"
        val registry = LocalLedgerRegistry(prefix)
        val legacy = registry.open(context, null)
        legacy.saveProfile(Profile(name = "Account A fixture"))
        val pending = legacy.pending().single().id
        legacy.bindAccount(a)

        val reopened = LocalLedgerRegistry(prefix)
        assertEquals("", reopened.open(context, null).profile.first().name)
        val accountB = reopened.open(context, b)
        assertEquals("", accountB.profile.first().name)
        assertTrue(accountB.pending().isEmpty())
        accountB.saveProfile(Profile(name = "Account B fixture"))

        val accountA = reopened.open(context, a)
        assertEquals("Account A fixture", accountA.profile.first().name)
        assertEquals(pending, accountA.pending().single().id)
        assertEquals("Account B fixture", reopened.open(context, b).profile.first().name)
        assertTrue(runCatching { reopened.open(context, null).restore(accountA.backup()) }.isFailure)
    }
    @Test fun unownedLegacyRecordsStayInTheLocalProfileAfterSignIn() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = LocalLedgerRegistry("isolation-${UUID.randomUUID()}-")
        registry.open(context, null).saveProfile(Profile(name = "Unowned legacy fixture"))
        val signedIn = registry.open(context, UUID.randomUUID().toString())
        assertEquals("", signedIn.profile.first().name)
        assertTrue(signedIn.pending().isEmpty())
        assertEquals("Unowned legacy fixture", registry.open(context, null).profile.first().name)
    }

    @Test fun detachedAccountLedgerRemainsReadableAfterSessionRemoval() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val account = "detached-${UUID.randomUUID()}"
        LocalLedgers.open(context, account).saveProfile(Profile(name = "Deleted account fixture"))
        context.getSharedPreferences("cloud_state", Context.MODE_PRIVATE).edit()
            .clear().putString("detached_account", account).commit()

        assertEquals(account, Cloud.localLedgerAccountId(context))
        assertEquals("Deleted account fixture", Store.get(context).profile.first().name)

        context.getSharedPreferences("cloud_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun seededUpgradePreservesAttendanceAndPendingEdits() = runBlocking(Dispatchers.IO) {
        val arguments = androidx.test.platform.app.InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(arguments.getString("seededUpgrade") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val owner = "b86a8e78-fc55-49d2-b309-27bd570c940f"
        assertTrue(LocalLedgers.open(context, null).days.first().isEmpty())
        val original = LocalLedgers.open(context, owner)
        assertEquals("upgrade-fixture", original.days.first().single().id)
        assertEquals(525, original.days.first().single().workedMinutes)
        assertEquals("upgrade-pending", original.pending().single().id)
        assertEquals("Asia/Kolkata", original.settings.first()["timezone"])
    }
}
