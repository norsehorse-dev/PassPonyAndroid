package com.passpony.android.autofill

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What became of the last autofill request (3.0.3), for the Diagnostics
 * screen. When autofill offers nothing there is no way to tell from the
 * outside whether the request never came, came and found no sign-in
 * field, or was answered too late, and a report could not say which.
 *
 * One record, replaced by each request: when, which browser asked, which
 * kinds of field were found, what was answered and how long it took.
 * Never the site, and never an entry name. For a request from an app
 * that is not showing a web page, the app is not named either.
 */
object AutofillLog {
    private const val PREFS = "autofill_log"
    private const val KEY = "last"

    fun record(
        context: Context,
        browserPackage: String?,
        user: Boolean,
        password: Boolean,
        outcome: String,
        tookMillis: Long,
    ) {
        val at = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val line = describe(at, browserPackage, user, password, outcome, tookMillis)
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, line).apply()
        }
    }

    /** The last request, as one English line; null when there has been none. */
    fun last(context: Context): String? =
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) }.getOrNull()

    fun describe(
        at: String,
        browserPackage: String?,
        user: Boolean,
        password: Boolean,
        outcome: String,
        tookMillis: Long,
    ): String {
        val fields = when {
            user && password -> "user and password fields"
            user -> "user field only"
            password -> "password field only"
            else -> "no sign-in field"
        }
        return "$at, ${browserPackage ?: "an app"}, $fields, $outcome, $tookMillis ms"
    }
}
