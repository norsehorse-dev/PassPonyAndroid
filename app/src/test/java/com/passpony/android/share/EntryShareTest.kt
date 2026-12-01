package com.passpony.android.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryShareTest {

    private val key = ReceiveKey(identity = "secret", recipient = "age1pq1example", createdMs = 1_000_000L)

    @Test
    fun aKeyLivesFifteenMinutes() {
        assertFalse(ShareKeys.isExpired(key, key.createdMs))
        assertFalse(ShareKeys.isExpired(key, key.createdMs + ShareKeys.LIFETIME_MS - 1))
        assertTrue(ShareKeys.isExpired(key, key.createdMs + ShareKeys.LIFETIME_MS))
        assertEquals(15 * 60 * 1000L, ShareKeys.LIFETIME_MS)
    }

    @Test
    fun aClockSetBackBeforeTheKeyWasMadeCountsAsExpired() {
        assertTrue(ShareKeys.isExpired(key, key.createdMs - 1))
    }

    @Test
    fun recipient_takesOneAgePublicKeyAndNothingElse() {
        val good = "age1pq1" + "q".repeat(40)
        assertEquals(good, EntryShare.recipient("  $good\n"))
        assertNull(EntryShare.recipient("AGE-SECRET-KEY-1" + "Q".repeat(40)))
        assertNull(EntryShare.recipient("age1 with spaces in the middle of it all"))
        assertNull(EntryShare.recipient("age1short"))
        assertNull(EntryShare.recipient("otpauth://totp/x?secret=ABC"))
        assertNull(EntryShare.recipient(""))
    }

    @Test
    fun recipient_readsTheCapitalsAQrCodeCarries() {
        val lower = "age1pq1" + "q".repeat(40)
        assertEquals(lower, EntryShare.recipient(lower.uppercase()))
        // Mixed case is not a key in capitals; it is left for the engine to refuse.
        assertNull(EntryShare.recipient("AGE1pq1" + "q".repeat(40)))
    }
}
