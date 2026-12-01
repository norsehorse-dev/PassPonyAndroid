package com.passpony.android.share

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.EncodeHintType
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.passpony.android.R
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import uniffi.pass_ffi.AgeEngine
import uniffi.pass_ffi.ShareException
import uniffi.pass_ffi.SharedEntry
import uniffi.pass_ffi.ageGeneratePqIdentity
import uniffi.pass_ffi.shareFileName
import uniffi.pass_ffi.sharePack
import uniffi.pass_ffi.shareUnpack

// 3.0: sharing one entry with another person (PassPonyiOS #6).
//
// The receiver shows a public key made for this one share. The sender
// encrypts the entry to it and hands over a `.passpony-entry` file, which
// is an ordinary age file: `age -d` with the receive key reads it. Inside
// is a one-line header naming the entry, then the entry's own bytes (the
// core's `share_pack`).
//
// The receive key is a software post-quantum age key. It lives in this
// app's private no-backup storage, never in the store, and is deleted
// after one import or fifteen minutes, whichever comes first. With the
// key gone the file cannot be opened by anyone, which is the only expiry
// there is: nothing in the file says when it stops working.

/** The key a receiver shows, and the secret half that opens what is sent to it. */
data class ReceiveKey(val identity: String, val recipient: String, val createdMs: Long) {
    val expiresMs: Long get() = createdMs + ShareKeys.LIFETIME_MS
}

object ShareKeys {
    /** How long a receive key lives when nothing is imported with it. */
    const val LIFETIME_MS = 15 * 60 * 1000L

    fun isExpired(key: ReceiveKey, nowMs: Long): Boolean = nowMs >= key.expiresMs || nowMs < key.createdMs

    private fun file(context: Context) = File(context.noBackupFilesDir, "receive-key")

    /**
     * The key still in force, if any. An expired one is deleted here, so
     * nothing can use it a moment later. A clock set back before the key
     * was made counts as expired too.
     */
    @Synchronized
    fun current(context: Context, nowMs: Long = System.currentTimeMillis()): ReceiveKey? {
        val f = file(context)
        if (!f.exists()) return null
        val lines = runCatching { f.readLines() }.getOrNull().orEmpty()
        val created = lines.getOrNull(0)?.toLongOrNull()
        val recipient = lines.getOrNull(1)
        val identity = lines.getOrNull(2)
        if (created == null || recipient.isNullOrEmpty() || identity.isNullOrEmpty()) {
            f.delete()
            return null
        }
        val key = ReceiveKey(identity, recipient, created)
        if (isExpired(key, nowMs)) {
            f.delete()
            return null
        }
        return key
    }

    /** A fresh key, replacing any earlier one: a file made for the old key stops being openable. */
    @Synchronized
    fun make(context: Context): ReceiveKey {
        val generated = ageGeneratePqIdentity()
        val key = ReceiveKey(generated.identityString, generated.recipientString, System.currentTimeMillis())
        val f = file(context)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText("${key.createdMs}\n${key.recipient}\n${key.identity}\n")
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
        return key
    }

    @Synchronized
    fun discard(context: Context) {
        file(context).delete()
    }
}

/** Why a share could not be made or opened. */
sealed class ShareFailure : Exception() {
    /** The text is not a key an entry can be encrypted to. */
    class BadKey : ShareFailure()
    /** No receive key on this device: none was made, it was used, or its time ran out. */
    class NoKey : ShareFailure()
    /** The file is not for the key this device showed. */
    class NotForThisKey : ShareFailure()
    class NotAShare : ShareFailure()
    class NewerVersion : ShareFailure()
}

/**
 * A share file handed to the app, by another app opening it or by the
 * picker on the receive screen, waiting to be looked at once unlocked.
 */
object IncomingShare {
    /** Larger than any entry; a bigger file is not a shared entry. */
    const val MAX_BYTES = 1024 * 1024

    val pending = MutableStateFlow<ByteArray?>(null)
}

object EntryShare {
    const val FILE_EXTENSION = "passpony-entry"
    private const val AUTHORITY_SUFFIX = ".shares"

    /** A pasted or scanned receive key, tidied: one age public key, or null. */
    fun recipient(text: String): String? {
        // The QR code carries the key in capitals (see qrCode); a key is
        // the same key in either case, and lower case is how age writes it.
        val raw = text.trim()
        val trimmed = if (raw.startsWith("AGE1") && raw.none { it.isLowerCase() }) raw.lowercase() else raw
        if (!trimmed.startsWith("age1") || trimmed.length <= 20 || trimmed.any { it.isWhitespace() }) return null
        return trimmed
    }

    /**
     * The share file for an entry, in the app's cache under the name the
     * receiver's phone will offer to open with PassPony. Earlier share
     * files are cleared first; they are ciphertext, but there is no reason
     * to keep them.
     */
    fun makeFile(context: Context, name: String, content: ByteArray, recipient: String, includePasskeys: Boolean): File {
        val payload = sharePack(name, content, includePasskeys)
        val sealed = try {
            AgeEngine.fromIdentitiesText("").use { it.encrypt(payload, listOf(recipient)) }
        } catch (e: Exception) {
            throw ShareFailure.BadKey()
        } finally {
            payload.fill(0)
        }
        val root = File(context.cacheDir, "shares")
        root.deleteRecursively()
        val folder = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        return File(folder, shareFileName(name)).apply { writeBytes(sealed) }
    }

    /** The chooser that sends a share file on, with read access for whoever is picked. */
    fun sendIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, null)
    }

    /**
     * Open a share file with this device's receive key. The key is not
     * deleted here: that happens when the entry has been saved.
     */
    fun open(context: Context, sealed: ByteArray): SharedEntry {
        val key = ShareKeys.current(context) ?: throw ShareFailure.NoKey()
        val payload = try {
            AgeEngine.fromIdentitiesText(key.identity).use { it.decrypt(sealed) }
        } catch (e: Exception) {
            throw ShareFailure.NotForThisKey()
        }
        return try {
            shareUnpack(payload)
        } catch (e: ShareException.NewerVersion) {
            throw ShareFailure.NewerVersion()
        } catch (e: ShareException) {
            throw ShareFailure.NotAShare()
        }
    }

    fun message(context: Context, failure: ShareFailure): String = context.getString(
        when (failure) {
            is ShareFailure.BadKey -> R.string.share_error_bad_key
            is ShareFailure.NoKey -> R.string.share_error_no_key
            is ShareFailure.NotForThisKey -> R.string.share_error_not_for_this_key
            is ShareFailure.NewerVersion -> R.string.share_error_newer_version
            is ShareFailure.NotAShare -> R.string.share_error_not_a_share
        }
    )

    /**
     * A QR code of the key [text], dark on white whatever the theme, since
     * a scanner needs the contrast. A post-quantum key is nearly two
     * thousand characters, so the code is kept as coarse as it can be:
     * the key in capitals, which a QR code packs a third tighter than
     * mixed text, and the lowest error correction, since it is read off a
     * screen and not off a creased label.
     */
    fun qrCode(text: String, size: Int = 1080): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
            EncodeHintType.MARGIN to 2,
        )
        val matrix = QRCodeWriter().encode(text.uppercase(), BarcodeFormat.QR_CODE, size, size, hints)
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}
