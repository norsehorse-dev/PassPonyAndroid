package com.passpony.android.store

import android.content.Context
import java.io.File
import uniffi.pass_ffi.EntryRef
import uniffi.pass_ffi.StoreFormat

/**
 * The entry names of a folder store, as last listed (3.0.2), so autofill
 * can answer without listing the folder.
 *
 * A folder store is listed through another app, one folder at a time,
 * and with a few hundred entries that takes longer than Android waits
 * for an autofill service: the request was dropped and nothing was
 * offered. Autofill answers from this list and brings it up to date
 * afterwards. A name that has gone since fails when it is picked, the
 * same as an entry that cannot be decrypted.
 *
 * One app-private file per store format, beside the websites index, one
 * line per entry: `0` or `1` (hidden), a tab, the name. Names only, which
 * the store's own file names already show. Never written to the store.
 * A store in app storage is quick to list and does not use it.
 */
object EntryNameIndex {
    private fun file(context: Context, format: StoreFormat): File {
        val suffix = if (format == StoreFormat.PASSAGE) "passage" else "pass"
        return File(context.filesDir, "entries-$suffix.idx")
    }

    fun encode(entries: List<EntryRef>): String =
        entries.joinToString("") { "${if (it.hidden) 1 else 0}\t${it.name.replace('\n', ' ')}\n" }

    fun decode(text: String): List<EntryRef> =
        text.lineSequence().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab != 1 || line.length < 3) null else EntryRef(line.substring(2), line[0] == '1')
        }.toList()

    /** The names as last listed, or null when none have been kept yet. */
    @Synchronized
    fun read(context: Context, format: StoreFormat): List<EntryRef>? {
        val f = file(context, format)
        if (!f.exists()) return null
        return runCatching { decode(f.readText()) }.getOrNull()
    }

    @Synchronized
    fun replace(context: Context, format: StoreFormat, entries: List<EntryRef>) {
        val f = file(context, format)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(encode(entries))
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
    }

    /** Forget the names: the store moved, or its folder is gone. */
    @Synchronized
    fun clear(context: Context, format: StoreFormat) {
        // Emptied, not deleted, so a store that could not be read offers
        // nothing instead of sending autofill off to list it again.
        runCatching { replace(context, format, emptyList()) }
    }
}
