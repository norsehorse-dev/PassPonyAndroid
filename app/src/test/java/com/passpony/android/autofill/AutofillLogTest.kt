package com.passpony.android.autofill

import org.junit.Assert.assertEquals
import org.junit.Test

class AutofillLogTest {
    @Test
    fun aRequestFromABrowserNamesTheBrowserAndNeverTheSite() {
        assertEquals(
            "2026-12-12 23:40, org.mozilla.firefox, user and password fields, answered with 2, 180 ms",
            AutofillLog.describe("2026-12-12 23:40", "org.mozilla.firefox", true, true, "answered with 2", 180),
        )
    }

    @Test
    fun aRequestFromAnAppDoesNotNameTheApp() {
        assertEquals(
            "2026-12-12 23:40, an app, no sign-in field, nothing offered, 12 ms",
            AutofillLog.describe("2026-12-12 23:40", null, false, false, "nothing offered", 12),
        )
    }
}
