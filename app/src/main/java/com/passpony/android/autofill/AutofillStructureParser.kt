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
        val fields = mutableListOf<AutofillField<Id>>()
        var webDomain: String? = null
        fun walk(node: ParsedNode<Id>) {
            classify(node)?.let { kind -> node.autofillId?.let { id -> fields += AutofillField(id, kind) } }
            if (webDomain == null) {
                val domain = node.webDomain
                if (!domain.isNullOrEmpty()) webDomain = domain
            }
            for (i in 0 until node.childCount) walk(node.childAt(i))
        }
        walk(root)
        return ParsedStructure(fields, webDomain)
    }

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
