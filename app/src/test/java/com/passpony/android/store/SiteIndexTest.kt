package com.passpony.android.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteIndexTest {

    @Test
    fun hostOf_readsABareNameAndAFullAddress() {
        assertEquals("example.com", SiteIndex.hostOf("example.com"))
        assertEquals("login.example.com", SiteIndex.hostOf(" https://Login.Example.com/path?q=1 "))
        assertEquals("example.com", SiteIndex.hostOf("http://user@example.com:8443/"))
    }

    @Test
    fun hostOf_refusesWhatIsNoSite() {
        assertNull(SiteIndex.hostOf(""))
        assertNull(SiteIndex.hostOf("localhost"))
        assertNull(SiteIndex.hostOf("not a url at all"))
    }

    @Test
    fun entryMatches_throughItsNameOrAnyOfItsSites() {
        val sites = listOf("portal.example.com", "other.example.org")
        assertTrue(ServiceHint.entryMatches("work/portal", sites, "portal.example.com"))
        assertTrue(ServiceHint.entryMatches("work/portal", sites, "sso.other.example.org"))
        assertTrue(ServiceHint.entryMatches("web/github.com", emptyList(), "github.com"))
        assertFalse(ServiceHint.entryMatches("work/portal", sites, "example.com"))
        assertFalse(ServiceHint.entryMatches("work/portal", emptyList(), "portal.example.com"))
    }
}
