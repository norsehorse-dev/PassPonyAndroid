package com.passpony.android.ui.edit

/**
 * Assembles a brand-new entry's plaintext exactly as PassPony iOS's
 * AddEntryView.save() does: password line, then an optional
 * `username: ...` line, then an optional `url: ...` line, each only
 * when non-blank, then (1.1) the optional `otpauth://` line last, the
 * position `pass otp append` gives it. With no password and a code, the
 * URI is the first line instead, which is exactly the entry
 * `pass otp insert` creates. Pure string assembly -- the byte-faithful
 * codec (entrySetField/entrySetPassword/entrySetOtpauth) isn't involved
 * in building brand-new content, only in editing existing bytes (see
 * EntryEditState).
 */
object NewEntryContent {
    fun assemble(password: String, username: String, url: String, otpauth: String? = null): ByteArray =
        assemble(password, username, if (url.isEmpty()) emptyList() else listOf(url), otpauth)

    /** 3.0: a login can have several websites, one `url:` line each. */
    fun assemble(password: String, username: String, urls: List<String>, otpauth: String?): ByteArray {
        val builder = StringBuilder()
        val otpOnly = password.isEmpty() && otpauth != null
        builder.append(if (otpOnly) otpauth else password).append('\n')
        if (username.isNotEmpty()) builder.append("username: ").append(username).append('\n')
        for (url in urls) if (url.isNotEmpty()) builder.append("url: ").append(url).append('\n')
        if (!otpOnly && otpauth != null) builder.append(otpauth).append('\n')
        return builder.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * 3.0: a secret note. No password, so the first line is empty, which
     * is what every pass tool expects there; then each secret as a
     * `label: value` line. A label has no colon (that is where a field's
     * name ends) and neither part has a line break; a secret with no
     * label is called `secret`, and one with no value is left out.
     */
    fun assembleSecret(secrets: List<Pair<String, String>>): ByteArray {
        val builder = StringBuilder("\n")
        for ((label, value) in secretLines(secrets)) {
            builder.append(label).append(": ").append(value).append('\n')
        }
        return builder.toString().toByteArray(Charsets.UTF_8)
    }

    fun secretLines(secrets: List<Pair<String, String>>): List<Pair<String, String>> =
        secrets.mapNotNull { (label, value) ->
            val cleanValue = value.lines().joinToString(" ").trim()
            if (cleanValue.isEmpty()) return@mapNotNull null
            val cleanLabel = label.replace(':', ' ').lines().joinToString(" ").trim()
            (cleanLabel.ifEmpty { "secret" }) to cleanValue
        }
}
