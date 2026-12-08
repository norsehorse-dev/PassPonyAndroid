package com.passpony.android.ui.edit

import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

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
    var websiteRows by remember { mutableStateOf(listOf(Websites.row())) }
    // 3.0: a login, or a secret note with no password.
    var secretNote by remember { mutableStateOf(false) }
    var secretRows by remember { mutableStateOf(listOf(SecretRow(0L))) }
    var shownSecrets by remember { mutableStateOf(emptySet<Long>()) }
    var notes by remember { mutableStateOf("") }
    var otpauth by remember { mutableStateOf<String?>(null) }
    var showOtpSheet by remember { mutableStateOf(false) }
    var showGeneratorSheet by remember { mutableStateOf(false) }
    // Why the last Save failed (no .gpg-id yet, no usable key, ...).
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }
    // 3.0.1: the store is written off the main thread.
    var saving by remember { mutableStateOf(false) }
    val storeScope = rememberCoroutineScope()

    val secretPairs = secretRows.map { it.label to it.value }
    val buildContent: () -> ByteArray = {
        if (secretNote) {
            withNotes(NewEntryContent.assembleSecret(secretPairs), notes)
        } else {
            withNotes(
                NewEntryContent.assemble(password, username, Websites.cleaned(websiteRows), otpauth),
                notes
            )
        }
    }
    val canSave = name.isNotEmpty() && if (secretNote) {
        NewEntryContent.secretLines(secretPairs).isNotEmpty() || notes.isNotBlank()
    } else {
        password.isNotEmpty() || otpauth != null
    }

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
                        val content = buildContent()
                        saving = true
                        storeScope.launch {
                            val saved = try {
                                viewModel.saveEntryAsync(name, content, isNew = false)
                            } finally {
                                saving = false
                            }
                            if (saved) onDone() else saveError = viewModel.lastError.value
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
                            val content = buildContent()
                            saving = true
                            storeScope.launch {
                                val result = try {
                                    viewModel.addEntryAsync(name, content)
                                } finally {
                                    saving = false
                                }
                                when (result) {
                                    AppViewModel.AddResult.SAVED -> onDone()
                                    AppViewModel.AddResult.EXISTS -> {
                                        saveError = null
                                        confirmReplace = true
                                    }
                                    AppViewModel.AddResult.FAILED -> saveError = viewModel.lastError.value
                                }
                            }
                        },
                        enabled = canSave && !saving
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
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !secretNote,
                    onClick = { secretNote = false },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) { Text(stringResource(R.string.add_entry_kind_login)) }
                SegmentedButton(
                    selected = secretNote,
                    onClick = { secretNote = true },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) { Text(stringResource(R.string.add_entry_kind_secret)) }
            }
            if (secretNote) {
                Text(
                    stringResource(R.string.add_entry_secret_explainer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Spacer(Modifier.height(16.dp))
                SectionHeader(stringResource(R.string.add_entry_secrets))
                for (row in secretRows) {
                    val revealed = row.id in shownSecrets
                    OutlinedTextField(
                        value = row.label,
                        onValueChange = { text ->
                            secretRows = secretRows.map { if (it.id == row.id) it.copy(label = text) else it }
                        },
                        label = { Text(stringResource(R.string.add_entry_secret_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                    OutlinedTextField(
                        value = row.value,
                        onValueChange = { text ->
                            secretRows = secretRows.map { if (it.id == row.id) it.copy(value = text) else it }
                        },
                        label = { Text(stringResource(R.string.add_entry_secret_value)) },
                        singleLine = true,
                        visualTransformation = if (revealed) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = {
                                shownSecrets = if (revealed) shownSecrets - row.id else shownSecrets + row.id
                            }) {
                                Icon(
                                    imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = stringResource(
                                        if (revealed) R.string.field_hide_value else R.string.field_show_value
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
                TextButton(onClick = {
                    secretRows = secretRows + SecretRow((secretRows.maxOfOrNull { it.id } ?: 0L) + 1)
                }) { Text(stringResource(R.string.add_entry_secret_add)) }
            }
            if (!secretNote) {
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
            Spacer(Modifier.height(16.dp))
            SectionHeader(stringResource(R.string.websites_optional))
            WebsiteRowsEditor(rows = websiteRows, onChange = { websiteRows = it })
            }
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

            if (!secretNote) {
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
}

/** 3.0: one secret of a secret note while it is being typed. */
private data class SecretRow(val id: Long, val label: String = "", val value: String = "")

/**
 * 3.0: content with the notes added by the codec, so they land where
 * entryNotes() reads them back. Blank notes add nothing.
 */
private fun withNotes(content: ByteArray, notes: String): ByteArray =
    if (notes.isBlank()) content else entrySetNotes(content, notes)
