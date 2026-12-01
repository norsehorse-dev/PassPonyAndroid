package com.passpony.android.ui.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WebsitesTest {

    @Test
    fun cleanedTrimsAndDropsBlanksAndRepeatsInOrder() {
        val rows = Websites.rows(listOf(" b.example ", "", "a.example", "b.example", "   "))
        assertEquals(listOf("b.example", "a.example"), Websites.cleaned(rows))
    }

    @Test
    fun everyRowHasItsOwnId() {
        val rows = Websites.rows(listOf("a", "a")) + Websites.row()
        assertNotEquals(rows[0].id, rows[1].id)
        assertNotEquals(rows[1].id, rows[2].id)
    }
}
