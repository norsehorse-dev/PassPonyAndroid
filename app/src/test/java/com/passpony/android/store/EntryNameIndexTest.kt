package com.passpony.android.store

import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.pass_ffi.EntryRef

class EntryNameIndexTest {
    @Test
    fun namesAndHiddenFlagsComeBackAsWritten() {
        val entries = listOf(
            EntryRef("Shopping/amazon.com", false),
            EntryRef("bank", true),
            EntryRef("name with spaces/and 1\ttab", false),
        )
        assertEquals(entries, EntryNameIndex.decode(EntryNameIndex.encode(entries)))
    }

    @Test
    fun anEmptyListIsEmptyAndBrokenLinesAreSkipped() {
        assertEquals(emptyList<EntryRef>(), EntryNameIndex.decode(EntryNameIndex.encode(emptyList())))
        assertEquals(listOf(EntryRef("kept", false)), EntryNameIndex.decode("garbage\n0\tkept\n\n1\n"))
    }
}
