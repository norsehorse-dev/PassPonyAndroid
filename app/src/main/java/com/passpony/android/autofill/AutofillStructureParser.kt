package com.passpony.android.autofill

import android.text.InputType
import android.view.View

/** A field PassPony's autofill service recognizes as fillable. */
enum class FieldKind { USERNAME, PASSWORD }

/**
 * The handful of AssistStructure.ViewNode properties classification and
 * domain resolution need, behind an interface so the walk/classify
 * logic is unit-testable with a fake tree -- AssistStructure.ViewNode
 * itself has no public constructor and can't be built outside the
 * platform. [Id] is whatever type identifies a node to the caller
 * (AutofillId in production, a plain marker in tests).
 */
interface ParsedNode<Id> {
    val autofillId: Id?
    val autofillHints: Array<String>?
    val inputType: Int
    /** Set by the platform on nodes inside a WebView-rendered page; null
     * everywhere in a native app's structure. */
    val webDomain: String?
    /** The HTML tag of a web page's node, lower case ("input"); null in a
     * native app, and for a browser that does not report it. */
    val htmlTag: String? get() = null
    /** A web node's HTML attributes, names in lower case. */
    val htmlAttributes: Map<String, String> get() = emptyMap()
    val childCount: Int
    fun childAt(index: Int): ParsedNode<Id>
}

/** One fillable field found while walking a structure: what a Dataset
 * targets, and which kind of field it is. */
data class AutofillField<Id>(val id: Id, val kind: FieldKind)

/** Everything one fill request's structure yields: the fillable fields,
 * and the first webDomain found anywhere in the tree (null for a
 * native-app structure -- the caller falls back to the requesting
 * package name in that case). */
data class ParsedStructure<Id>(val fields: List<AutofillField<Id>>, val webDomain: String?)

/**
 * Walks a parsed view tree collecting username/password candidates and
 * the page's web domain, if any. Port of the plan's rule: nodes with an
 * explicit autofill hint win outright; otherwise the Android input
 * type's class/variation decides. Deliberately conservative on the
 * username side (email-variation only) -- a bare unhinted text field is
 * too ambiguous (search boxes, names, anything) to guess at without an
 * explicit signal, and under-detecting just means a smaller (never
 * wrong) set of chips, not a broken fill.
 *
 * The hint check has to recognize two different vocabularies, confirmed
 * against a real Chrome structure dump: a native Android EditText sets
 * View.AUTOFILL_HINT_* constants ("password", "emailAddress", ...), but
 * Chrome/WebView passes the page's raw HTML autocomplete token straight
 * through instead ("current-password", "new-password", "email", ...).
 * "username" happens to be spelled the same in both, which is what made
 * the gap here easy to miss -- the password/email hints are not. The
 * inputType fallback below is native-app-only for the same reason:
 * Chrome never populates inputType on its virtual autofill nodes (it's
 * always 0), so a WebView field with an unrecognized/missing hint is
 * simply not classified, same as before.
 */
object AutofillStructureParser {
    fun <Id> parse(root: ParsedNode<Id>): ParsedStructure<Id> {
        // In page order: a field's id with its kind, or with null for a
        // plain web text box that nothing has identified yet.
        val seen = mutableListOf<Pair<Id, FieldKind?>>()
        var webDomain: String? = null
        fun walk(node: ParsedNode<Id>) {
            val kind = classify(node) ?: classifyHtml(node)
            val id = node.autofillId
            if (id != null && (kind != null || isPlainWebTextBox(node))) seen += id to kind
            if (webDomain == null) {
                val domain = node.webDomain
                if (!domain.isNullOrEmpty()) webDomain = domain
            }
            for (i in 0 until node.childCount) walk(node.childAt(i))
        }
        walk(root)

        // 3.0.3: a sign-in form whose user field says nothing about itself
        // (no autocomplete, a name the page made up). The text box right
        // before the first password field is the user name, when nothing
        // ahead of that password field was recognised as one.
        val firstPassword = seen.indexOfFirst { it.second == FieldKind.PASSWORD }
        var adopted = -1
        if (firstPassword > 0 && seen.take(firstPassword).none { it.second == FieldKind.USERNAME }) {
            adopted = (firstPassword - 1 downTo 0).firstOrNull { seen[it].second == null } ?: -1
        }
        val fields = seen.mapIndexedNotNull { index, (id, kind) ->
            val resolved = kind ?: if (index == adopted) FieldKind.USERNAME else null
            resolved?.let { AutofillField(id, it) }
        }
        return ParsedStructure(fields, webDomain)
    }

    /**
     * 3.0.3: a web page's field, from its HTML when the browser reports
     * it. The hint and input type checks in [classify] depend on the page
     * setting autocomplete or on the browser translating the field's
     * type, and a field with neither was not recognised at all: no
     * suggestion and no search row on it. An input's own type settles
     * password and email; a text or phone box counts as the user name
     * when its name or id says so.
     */
    fun <Id> classifyHtml(node: ParsedNode<Id>): FieldKind? {
        if (node.htmlTag != "input") return null
        val attributes = node.htmlAttributes
        return when (attributes["type"]?.trim()?.lowercase() ?: "text") {
            "password" -> FieldKind.PASSWORD
            "email" -> FieldKind.USERNAME
            "text", "tel", "" -> if (namesAUser(attributes)) FieldKind.USERNAME else null
            else -> null
        }
    }

    /** A web text box that could be a user name field; see [parse]. */
    private fun <Id> isPlainWebTextBox(node: ParsedNode<Id>): Boolean {
        if (node.htmlTag != "input") return false
        val attributes = node.htmlAttributes
        val type = attributes["type"]?.trim()?.lowercase() ?: "text"
        return (type == "text" || type == "tel" || type == "") && !namesASearch(attributes)
    }

    private fun label(attributes: Map<String, String>): String =
        listOf("name", "id").joinToString(" ") { attributes[it].orEmpty() }.lowercase()

    private fun namesASearch(attributes: Map<String, String>): Boolean {
        val text = label(attributes)
        return text.contains("search") || text.contains("query") || attributes["name"]?.lowercase() == "q" ||
            (attributes["role"]?.lowercase() ?: "") in setOf("search", "searchbox", "combobox")
    }

    private fun namesAUser(attributes: Map<String, String>): Boolean {
        if (namesASearch(attributes)) return false
        val text = label(attributes)
        return USER_WORDS.any { text.contains(it) }
    }

    private val USER_WORDS = listOf("user", "login", "email", "e-mail", "account", "identifier", "signin", "sign-in")

    fun <Id> classify(node: ParsedNode<Id>): FieldKind? {
        node.autofillHints?.let { hints ->
            // 3.0: a page's autocomplete attribute can hold several
            // tokens, and Chrome passes the attribute through as it is.
            // github.com's user name field is "username webauthn", which
            // as one string matched nothing, so only its password field
            // was offered a fill. Each hint is read token by token, in
            // any letter case.
            for (hint in hints) {
                for (token in hint.trim().split(Regex("\\s+"))) {
                    when {
                        token.equals(View.AUTOFILL_HINT_PASSWORD, ignoreCase = true) ||
                            token.equals(WHATWG_CURRENT_PASSWORD, ignoreCase = true) ||
                            token.equals(WHATWG_NEW_PASSWORD, ignoreCase = true) ->
                            return FieldKind.PASSWORD
                        token.equals(View.AUTOFILL_HINT_USERNAME, ignoreCase = true) ||
                            token.equals(View.AUTOFILL_HINT_EMAIL_ADDRESS, ignoreCase = true) ||
                            token.equals(WHATWG_EMAIL, ignoreCase = true) ->
                            return FieldKind.USERNAME
                    }
                }
            }
        }

        val inputType = node.inputType
        if (inputType == 0) return null
        if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return null
        return when (inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> FieldKind.PASSWORD
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> FieldKind.USERNAME
            else -> null
        }
    }

    // Raw WHATWG HTML autocomplete tokens, confirmed via a live Chrome
    // structure dump on github.com/login -- see the class doc comment.
    private const val WHATWG_CURRENT_PASSWORD = "current-password"
    private const val WHATWG_NEW_PASSWORD = "new-password"
    private const val WHATWG_EMAIL = "email"
}
