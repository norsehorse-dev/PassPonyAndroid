package com.passpony.android.store

import android.content.Context
import java.io.File
import java.net.URI
import uniffi.pass_ffi.StoreFormat
import uniffi.pass_ffi.entryFields

/**
 * Websites (3.0): which sites each entry is for, from its `url:` lines,
 * so autofill can offer an entry on every one of them. Before this, a
 * match came from the entry's name alone.
 *
 * One app-private file per store format, beside the passkey index, one
 * line per site: `host<TAB>entryName`. Hosts only: no path, no query, no
 * user name. It is never written to the store and never syncs. It is the
 * one place a site name from inside an entry sits outside the encrypted
 * file, which the passkey index already does for passkeys.
 *
 * PasskeyIndex keeps it current: every place that tells the passkey index
 * about an entry has the entry's content in hand, so the same call feeds
 * this one.
 */
object SiteIndex {
    private fun file(context: Context, format: StoreFormat): File {
        val suffix = if (format == StoreFormat.PASSAGE) "passage" else "pass"
        return File(context.filesDir, "sites-$suffix.idx")
    }

    /**
     * The host of a `url:` value. People write `example.com` as often as
     * a full address, so a value with no scheme is read as https.
     */
    fun hostOf(value: String): String? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val full = if (text.contains("://")) text else "https://$text"
        val host = runCatching { URI(full).host }.getOrNull()?.lowercase() ?: return null
        return host.takeIf { it.contains('.') }
    }

    /** The sites an entry's content names, in line order, no repeats. */
    fun hostsIn(content: ByteArray): List<String> =
        entryFields(content)
            .filter { it.key.equals("url", ignoreCase = true) }
            .mapNotNull { hostOf(it.value) }
            .distinct()

    /** Every entry's sites, by entry name. */
    @Synchronized
    fun all(context: Context, format: StoreFormat): Map<String, List<String>> =
        read(context, format).groupBy({ it.second }, { it.first })

    /** Replace the lines for [entryName] with what its content names now; null removes them. */
    @Synchronized
    fun updateEntry(context: Context, format: StoreFormat, entryName: String, content: ByteArray?) {
        val kept = read(context, format).filterNot { it.second == entryName }
        val fresh = content?.let { bytes -> hostsIn(bytes).map { it to entryName } } ?: emptyList()
        write(context, format, kept + fresh)
    }

    @Synchronized
    fun renameEntry(context: Context, format: StoreFormat, from: String, to: String) {
        write(context, format, read(context, format).map { if (it.second == from) it.first to to else it })
    }

    /** Replace the whole index, from a pass over the store. Pairs are host to entry name. */
    @Synchronized
    fun replace(context: Context, format: StoreFormat, sites: List<Pair<String, String>>) {
        write(context, format, sites)
    }

    private fun read(context: Context, format: StoreFormat): List<Pair<String, String>> {
        val f = file(context, format)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1)
        }
    }

    private fun write(context: Context, format: StoreFormat, sites: List<Pair<String, String>>) {
        val f = file(context, format)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(sites.distinct().joinToString("") { "${clean(it.first)}\t${clean(it.second)}\n" })
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
    }

    private fun clean(text: String) = text.replace('\t', ' ').replace('\n', ' ')
}
