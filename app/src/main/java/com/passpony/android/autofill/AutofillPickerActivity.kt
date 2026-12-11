package com.passpony.android.autofill

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.passpony.android.store.StorePaths
import com.passpony.android.store.SiteIndex
import com.passpony.android.crypto.ProviderRetry
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.passpony.android.R
import com.passpony.android.store.ponyMessage
import com.passpony.android.ui.theme.ListDivider
import com.passpony.android.ui.theme.PassPonyTheme
import com.passpony.android.ui.util.SecureScreenEffect
import uniffi.pass_ffi.EntryRef

/**
 * The autofill picker fallback: a standalone activity (not part of
 * PassPonyNavGraph -- the autofill framework launches this directly via
 * PendingIntent, same as AutofillAuthActivity) listing every visible
 * entry, ranked by AutofillPickerRanking. Port of iOS's
 * AutofillPickerView, with one deliberate difference: picking an entry
 * here re-runs the same fresh-or-authenticate gate AutofillAuthActivity
 * uses (plan item 3) rather than skipping straight to decrypt, since
 * Android has no equivalent to iOS's system-level pre-gating of the
 * credential sheet.
 */
class AutofillPickerActivity : FragmentActivity() {
    // 3.0: shows a provider app's screen and lets the fill run again.
    private val providerRetry = ProviderRetry(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val usernameId: AutofillId? = intent.getParcelableExtraCompat(AutofillAuthActivity.EXTRA_USERNAME_ID)
        val passwordId: AutofillId? = intent.getParcelableExtraCompat(AutofillAuthActivity.EXTRA_PASSWORD_ID)
        val serviceHint = intent.getStringExtra(EXTRA_SERVICE_HINT).orEmpty()

        // Not "passwordId == null": see AutofillAuthActivity -- a
        // username-only request (Chrome scoping the structure to just the
        // focused field) is legitimate, only bail if there's nothing to fill.
        if (passwordId == null && usernameId == null) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }

        setContent {
            PassPonyTheme {
                AutofillPickerScreen(
                    serviceHint = serviceHint,
                    onPick = { name, onFailure ->
                        AutofillCredential.resolveGated(
                            activity = this,
                            providerRetry = providerRetry,
                            name = name,
                            onSuccess = { credential ->
                                val dataset = Dataset.Builder().apply {
                                    usernameId?.let { setValue(it, AutofillValue.forText(credential.username)) }
                                    passwordId?.let { setValue(it, AutofillValue.forText(credential.password)) }
                                }.build()
                                val result = Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset)
                                setResult(Activity.RESULT_OK, result)
                                finish()
                            },
                            onFailure = onFailure
                        )
                    },
                    onCancel = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    }
                )
            }
        }
    }

    companion object {
        const val EXTRA_SERVICE_HINT = "com.passpony.android.autofill.EXTRA_SERVICE_HINT"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutofillPickerScreen(
    serviceHint: String,
    onPick: (name: String, onFailure: () -> Unit) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current

    SecureScreenEffect()

    var entries by remember { mutableStateOf(emptyList<EntryRef>()) }
    var sites by remember { mutableStateOf(emptyMap<String, List<String>>()) }
    var search by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            // 3.0.2: off the main thread, and for a folder store from the
            // names as last listed when there are any (see EntryNameIndex).
            val app = context.applicationContext
            entries = withContext(Dispatchers.IO) {
                AutofillCredential.remembered(app) ?: AutofillCredential.entries(app)
            }
            sites = withContext(Dispatchers.IO) { SiteIndex.all(app, StorePaths.currentFormatSnapshot(app)) }
        } catch (e: Exception) {
            error = e.ponyMessage(context)
        } finally {
            loaded = true
        }
    }

    val filtered = remember(entries, sites, serviceHint, search) {
        AutofillPickerRanking.filtered(entries, serviceHint, search, sites)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.autofill_picker_title)) },
                navigationIcon = {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text(stringResource(R.string.autofill_picker_search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            )

            error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            when {
                !loaded -> Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
                filtered.isEmpty() && search.isNotEmpty() -> PickerNotice(
                    stringResource(R.string.store_list_no_match, search)
                )
                entries.isEmpty() && error == null -> PickerNotice(
                    stringResource(R.string.autofill_picker_empty)
                )
                else -> LazyColumn {
                    items(filtered, key = { it.name }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.name) },
                            modifier = Modifier.fillMaxWidth().clickable {
                                onPick(entry.name) { error = context.getString(R.string.autofill_pick_failed) }
                            }
                        )
                        ListDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerNotice(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
