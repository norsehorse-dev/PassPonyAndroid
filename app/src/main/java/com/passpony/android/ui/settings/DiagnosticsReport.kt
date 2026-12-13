package com.passpony.android.ui.settings

import java.net.URI

/**
 * What the Diagnostics screen shows and what Copy report puts on the
 * clipboard: the facts a support thread needs and nothing a support
 * thread should ever see. Pure, so the redaction is a plain JVM unit
 * test: no entry names, no key fingerprints, no path outside the
 * app-private store root, and of a git remote only its host, never the
 * userinfo the core warns may carry a token.
 *
 * The rendered text is English on purpose. It is written for the
 * developer reading a bug report, and the screen itself shows the same
 * values under localized labels.
 */
data class DiagnosticsReport(
    val appVersion: String,
    val versionCode: Int,
    val flavor: String,
    val coreVersion: String,
    val androidRelease: String,
    val sdkInt: Int,
    val device: String,
    val abi: String,
    val format: String,
    val storePath: String,
    val entryCount: Int,
    /** Null when the store has no git repository. */
    val git: GitInfo?,
    val autofillEnabled: Boolean,
    /** A BCP 47 tag, or empty for "follow the system". */
    val languageTag: String,
    val keys: KeyInfo,
    /** The SSH key's algorithm (`ssh-ed25519`), or null with none. Never the key. */
    val sshKey: String? = null,
    /**
     * 3.0.3: what became of the last autofill request, from AutofillLog,
     * or null with none yet. The browser that asked, never the site.
     */
    val lastAutofill: String? = null,
) {
    data class GitInfo(
        val ahead: Int,
        val behind: Int,
        val dirty: Boolean,
        /** Already reduced to a host by [remoteHost]; null when no remote. */
        val remoteHost: String?,
        /** `https`, `ssh`, ...; null when no remote. Never the URL's user. */
        val scheme: String? = null,
        /** SSH remotes: whether the host's key is pinned. Never the key. */
        val hostPinned: Boolean? = null,
    )

    sealed class KeyInfo {
        /** pass: how many OpenPGP key files are imported. Never which. */
        data class Pass(val keyFiles: Int) : KeyInfo()

        /**
         * pass, with the keys kept in another app (3.0): its package, its
         * version (null when it is not installed) and the provider API
         * version PassPony speaks. Never a key ID or a fingerprint.
         */
        data class PassProvider(val packageName: String, val version: String?, val apiVersion: Int) : KeyInfo()

        /**
         * passage: whether the age identities file exists, how many
         * identities of each kind it holds, and which kind the store uses
         * (null when no store is open). Never the file's content.
         */
        data class Passage(
            val identitiesPresent: Boolean,
            val classic: Int = 0,
            val postQuantum: Int = 0,
            val storePostQuantum: Boolean? = null,
        ) : KeyInfo()
    }

    fun render(): String {
        val lines = mutableListOf<String>()
        lines += "PassPony Android diagnostics"
        lines += "App: $appVersion ($versionCode, $flavor)"
        lines += "Core: $coreVersion"
        lines += "Android: $androidRelease (API $sdkInt)"
        lines += "Device: $device"
        lines += "ABI: $abi"
        lines += "Format: $format"
        lines += "Store path: $storePath"
        lines += "Entries: $entryCount"
        lines += "Git: " + when (git) {
            null -> "not configured"
            else -> buildString {
                append("ahead ${git.ahead}, behind ${git.behind}")
                if (git.dirty) append(", dirty")
                append(", remote ")
                git.scheme?.let { append(it).append(' ') }
                append(git.remoteHost ?: "none")
                git.hostPinned?.let { append(if (it) " (host pinned)" else " (host not pinned)") }
            }
        }
        lines += "Autofill: " + if (autofillEnabled) "on" else "off"
        lines += "Last autofill request: " + (lastAutofill ?: "none recorded")
        lines += "Language: " + languageTag.ifEmpty { "system" }
        lines += "Keys: " + when (keys) {
            is KeyInfo.Pass -> "${keys.keyFiles} OpenPGP key files"
            is KeyInfo.PassProvider ->
                "kept in ${keys.packageName} (${keys.version ?: "not installed"}), provider API ${keys.apiVersion}"
            is KeyInfo.Passage ->
                if (keys.identitiesPresent) {
                    "identities file present (${keys.classic} classic, ${keys.postQuantum} post-quantum)"
                } else {
                    "no identities file"
                }
        }
        (keys as? KeyInfo.Passage)?.storePostQuantum?.let {
            lines += "Store keys: " + if (it) "post-quantum" else "classic"
        }
        lines += "SSH key: " + (sshKey ?: "none")
        return lines.joinToString("\n")
    }

    companion object {
        /**
         * The host of a git remote and nothing else. Handles the URL forms
         * the app writes (`https://user:token@host/you/store.git`) and the
         * scp-like form a cloned config may carry (`git@host:you/store.git`).
         * Anything unparsable becomes null rather than leaking through.
         */
        fun remoteHost(url: String?): String? {
            if (url.isNullOrBlank()) return null
            if (url.contains("://")) {
                val host = runCatching { URI(url).host }.getOrNull()
                return host?.takeIf { it.isNotBlank() }
            }
            val at = url.indexOf('@')
            val rest = if (at >= 0) url.substring(at + 1) else url
            val host = rest.takeWhile { it != ':' && it != '/' }
            return host.takeIf { it.isNotBlank() && !it.contains(' ') }
        }
    }
}
