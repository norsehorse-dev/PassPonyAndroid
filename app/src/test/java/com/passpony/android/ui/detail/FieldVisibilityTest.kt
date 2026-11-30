package com.passpony.android.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldVisibilityTest {

    @Test
    fun theShortListIsPlain() {
        for (key in listOf("username", "login", "user", "email", "url")) {
            assertTrue(key, FieldVisibility.isPlain(key))
        }
    }

    @Test
    fun caseAndSpacesDoNotMatter() {
        assertTrue(FieldVisibility.isPlain("URL"))
        assertTrue(FieldVisibility.isPlain(" Email "))
    }

    @Test
    fun everythingElseIsHidden() {
        for (key in listOf("pin", "recovery", "username2", "security answer", "")) {
            assertFalse(key, FieldVisibility.isPlain(key))
        }
    }

    @Test
    fun maskIsBetweenEightAndTwentyFourBullets() {
        assertEquals(8, FieldVisibility.mask("abc").length)
        assertEquals(12, FieldVisibility.mask("a".repeat(12)).length)
        assertEquals(24, FieldVisibility.mask("a".repeat(90)).length)
    }

    @Test
    fun aColonMakesALineAField() {
        assertTrue(FieldVisibility.hasFieldLikeLine("first line\ncode: 12"))
        assertFalse(FieldVisibility.hasFieldLikeLine("first line\nsecond line"))
        assertFalse(FieldVisibility.hasFieldLikeLine(""))
    }
}
