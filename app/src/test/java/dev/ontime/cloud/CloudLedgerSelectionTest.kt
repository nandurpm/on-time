package dev.ontime.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloudLedgerSelectionTest {
    @Test fun detachedAccountIsSelectedWhenTheSessionWasRemoved() {
        assertEquals("deleted-account", selectLocalLedgerAccount(null, "deleted-account"))
    }

    @Test fun activeSessionAlwaysWinsOverDetachedAccount() {
        assertEquals("active-account", selectLocalLedgerAccount("active-account", "deleted-account"))
    }

    @Test fun noSessionOrDetachedAccountKeepsTheGuestLedger() {
        assertNull(selectLocalLedgerAccount(null, null))
    }
}
