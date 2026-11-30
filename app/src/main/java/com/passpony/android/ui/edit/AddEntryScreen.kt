package com.passpony.android.ui.edit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.passpony.android.R
import com.passpony.android.ui.detail.FieldVisibility
import com.passpony.android.ui.theme.SectionHeader
import com.passpony.android.ui.components.otpSummaryLine
import com.passpony.android.ui.AppViewModel
import uniffi.pass_ffi.entrySetNotes

/**
 * Port of PassPony iOS's AddEntryView: name, password with a Generate
 * button, optional username/url fields, and (1.1) an optional one-time
 * code from the setup sheet. "username"/"url" are the literal on-disk
 * field keys the entry codec writes (see NewEntryContent) -- like iOS,
 * deliberately not localized, since a translated label would still
 * need to write the English key for pass CLI / other clients to read it
 * back correctly. A code with no password saves as an OTP-only entry,
 * the shape `pass otp insert` creates.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEntryScreen(viewModel: AppViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var otpauth by remember { mutableStateOf<String?>(null) }
    var showOtpSheet by remember { mutableStateOf(false) }
    var showGeneratorSheet by remember { mutableStateOf(false) }
    // Why the last Save failed (no .gpg-id yet, no usable key, ...).
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }

    // 3.0: the name is taken. Nothing has been written; Cancel goes back
    // to the form as it was, Replace saves over the old entry as an edit.
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(stringResource(R.string.add_entry_exists_title)) },
            text = { Text(stringResource(R.string.add_entry_exists_body, name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReplace = false
                        val content = newEntryBytes(password, username, url, otpauth, notes)
                        if (viewModel.saveEntry(name, content, isNew = false)) {
                            onDone()
                        } else {
                            saveError = viewModel.lastError.value
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.add_entry_replace)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplace = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showGeneratorSheet) {
        GeneratorSheet(
            onDismiss = { showGeneratorSheet = false },
            onUse = { generated ->
                password = generated
                showGeneratorSheet = false
            }
        )
    }
    if (showOtpSheet) {
        TotpSetupSheet(
            onDismiss = { showOtpSheet = false },
            onUse = { uri ->
                otpauth = uri
                showOtpSheet = false
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.add_entry_title)) },
                navigationIcon = {
                    TextButton(onClick = onDone) { Text(stringResource(R.string.action_cancel)) }
                },
                actions = {
                    TextButton(
                        onClick = {
                            val content = newEntryBytes(password, username, url, otpauth, notes)
                            when (viewModel.addEntry(name, content)) {
                                AppViewModel.AddResult.SAVED -> onDone()
                                AppViewModel.AddResult.EXISTS -> {
                                    saveError = null
                                    confirmReplace = true
                                }
                                AppViewModel.AddResult.FAILED -> saveError = viewModel.lastError.value
                            }
                        },
                        enabled = name.isNotEmpty() && (password.isNotEmpty() || otpauth != null)
                    ) { Text(stringResource(R.string.action_save)) }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            saveError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.add_entry_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.entry_detail_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { password = PasswordGenerator.generate(context) }) {
                    Text(stringResource(R.string.add_entry_generate))
                }
                IconButton(onClick = { showGeneratorSheet = true }) {
                    Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.generator_tune))
                }
            }
            Spacer(Modifier.height(16.dp))
            SectionHeader(stringResource(R.string.add_entry_fields_optional))
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.xc_username)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.xc_url)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(stringResource(R.string.add_entry_notes)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            if (FieldVisibility.hasFieldLikeLine(notes)) {
                Text(
                    stringResource(R.string.notes_colon_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(Modifier.height(16.dp))
            SectionHeader(stringResource(R.string.add_entry_otp_optional))
            val pendingUri = otpauth
            if (pendingUri == null) {
                TextButton(onClick = { showOtpSheet = true }) { Text(stringResource(R.string.otp_add)) }
            } else {
                otpSummaryLine(pendingUri)?.let { Text(it) }
                Row {
                    TextButton(onClick = { showOtpSheet = true }) { Text(stringResource(R.string.otp_change)) }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { otpauth = null }) { Text(stringResource(R.string.otp_remove)) }
                }
            }
        }
    }
}

/**
 * 3.0: the new entry's bytes, with the notes added by the codec so they
 * land where entryNotes() reads them back. Blank notes add nothing.
 */
private fun newEntryBytes(
    password: String,
    username: String,
    url: String,
    otpauth: String?,
    notes: String,
): ByteArray {
    val content = NewEntryContent.assemble(password, username, url, otpauth)
    return if (notes.isBlank()) content else entrySetNotes(content, notes)
}
