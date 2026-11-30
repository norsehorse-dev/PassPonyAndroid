package com.passpony.android.ui.detail

/**
 * 3.0: which entry fields are shown in the clear. Everything is hidden
 * like the password except the short list of names that hold nothing
 * secret. Matching ignores case and surrounding spaces. The same list
 * as PassPony iOS's FieldVisibility.
 */
object FieldVisibility {
    private val plainKeys = setOf("username", "login", "user", "email", "url")
    private const val MIN_MASK = 8
    private const val MAX_MASK = 24
    private const val BULLET = "\u2022"

    fun isPlain(key: String): Boolean = key.trim().lowercase() in plainKeys

    /** Bullets for a hidden value. Capped, so a long value still fits a row. */
    fun mask(value: String): String = BULLET.repeat(value.length.coerceIn(MIN_MASK, MAX_MASK))

    /** A note line with a colon in it reads back as a field, not a note. */
    fun hasFieldLikeLine(notes: String): Boolean = notes.lines().any { it.contains(':') }
}
