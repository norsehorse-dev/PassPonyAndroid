package com.passpony.android.ui.share

import androidx.compose.foundation.layout.aspectRatio
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.passpony.android.R
import com.passpony.android.share.EntryShare
import com.passpony.android.share.IncomingShare
import com.passpony.android.share.ReceiveKey
import com.passpony.android.share.ShareFailure
import com.passpony.android.share.ShareKeys
import com.passpony.android.store.ponyMessage
import com.passpony.android.ui.AppViewModel
import com.passpony.android.ui.scan.QrScannerDialog
import com.passpony.android.ui.scan.ScanFeedback
import com.passpony.android.ui.theme.SectionHeader
import com.passpony.android.ui.util.Clipboard
import com.passpony.android.ui.util.SecureScreenEffect
import kotlinx.coroutines.delay
import uniffi.pass_ffi.SharedEntry
import uniffi.pass_ffi.entryFields
import uniffi.pass_ffi.entryIsOtpOnly
import uniffi.pass_ffi.entryNotes
import uniffi.pass_ffi.entryOtpKind
import uniffi.pass_ffi.entryPasskeys
import uniffi.pass_ffi.entryPassword

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

/**
 * 3.0: the receiving side. Shows a key made for this one share as a QR
 * code and as text, and how long it has left. The sender scans it; the
 * file they send back is opened with PassPony, from the other app or
 * with the button here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveEntryScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var key by remember { mutableStateOf<ReceiveKey?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var error by remember { mutableStateOf<String?>(null) }

    fun makeKey() {
        try {
            key = ShareKeys.make(context)
            error = null
        } catch (e: Exception) {
            key = null
            error = e.ponyMessage(context)
        }
    }

    LaunchedEffect(Unit) {
        key = ShareKeys.current(context)
        if (key == null) makeKey()
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
            // The key deletes itself when its time is up; show a fresh one
            // so the screen never offers a code that no longer works.
            val shown = key
            if (shown != null && ShareKeys.isExpired(shown, now)) makeKey()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (bytes != null && bytes.size <= IncomingShare.MAX_BYTES) {
            IncomingShare.pending.value = bytes
        } else {
            error = context.getString(R.string.share_error_not_a_share)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.share_receive_title)) },
                navigationIcon = { TextButton(onClick = onDone) { Text(stringResource(R.string.settings_done)) } }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            val shown = key
            if (shown != null) {
                val bitmap = remember(shown.recipient) { EntryShare.qrCode(shown.recipient) }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.share_receive_qr_label),
                        // As large as the screen allows: every bit of size
                        // makes a dense code easier for the other camera.
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                    )
                }
                val seconds = ((shown.expiresMs - now) / 1000).coerceAtLeast(0)
                Text(
                    stringResource(R.string.share_receive_expires, seconds / 60, seconds % 60),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)
                )
                Hint(stringResource(R.string.share_receive_how))

                Spacer(Modifier.height(16.dp))
                SectionHeader(stringResource(R.string.share_receive_key_header))
                Text(shown.recipient, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { Clipboard.copyEphemeral(context, shown.recipient) }) {
                    Text(stringResource(R.string.share_receive_copy_key))
                }
                Hint(stringResource(R.string.share_receive_key_public))

                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text(stringResource(R.string.share_receive_open_file))
                }
                Hint(stringResource(R.string.share_receive_open_file_hint))

                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { makeKey() }) { Text(stringResource(R.string.share_receive_new_key)) }
                Hint(stringResource(R.string.share_receive_new_key_hint))
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

/**
 * 3.0: the sending side. Takes the receiver's key, by scanning their code
 * or pasting it, and makes a file only that key can open. Passkeys stay
 * behind unless asked for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareEntryScreen(name: String, viewModel: AppViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    SecureScreenEffect()

    var content by remember(name) { mutableStateOf<ByteArray?>(null) }
    var keyText by remember { mutableStateOf("") }
    var includePasskeys by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var cameraDenied by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(name) { content = viewModel.readEntry(name) }
    DisposableEffect(name) { onDispose { content = null } }

    val recipient = EntryShare.recipient(keyText)
    val passkeyCount = remember(content) { content?.let { entryPasskeys(it).size } ?: 0 }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) showScanner = true else cameraDenied = true }

    if (showScanner) {
        QrScannerDialog(
            onDecoded = { text ->
                val scanned = EntryShare.recipient(text)
                if (scanned == null) {
                    ScanFeedback(message = context.getString(R.string.share_send_scan_wrong))
                } else {
                    keyText = scanned
                    showScanner = false
                    null
                }
            },
            onClose = { showScanner = false },
            helpText = stringResource(R.string.share_send_scan_help)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.share_send_title, name.substringAfterLast('/'))) },
                navigationIcon = { TextButton(onClick = onDone) { Text(stringResource(R.string.settings_done)) } }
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
            SectionHeader(stringResource(R.string.share_send_who))
            FilledTonalButton(onClick = {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted) showScanner = true else permissionLauncher.launch(Manifest.permission.CAMERA)
            }) { Text(stringResource(R.string.share_send_scan)) }
            if (cameraDenied) {
                Text(
                    stringResource(R.string.share_send_camera_denied),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            OutlinedTextField(
                value = keyText,
                onValueChange = { keyText = it },
                label = { Text(stringResource(R.string.share_send_paste)) },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            if (recipient != null) Hint(stringResource(R.string.share_send_key_ready))
            Hint(stringResource(R.string.share_send_where))

            if (passkeyCount > 0) {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.share_send_include_passkeys), modifier = Modifier.weight(1f))
                    Switch(checked = includePasskeys, onCheckedChange = { includePasskeys = it })
                }
                Hint(
                    stringResource(
                        if (includePasskeys) R.string.share_send_passkeys_go else R.string.share_send_passkeys_stay
                    )
                )
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    val bytes = content
                    val to = recipient
                    if (bytes != null && to != null) {
                        try {
                            val file = EntryShare.makeFile(context, name, bytes, to, includePasskeys)
                            error = null
                            context.startActivity(EntryShare.sendIntent(context, file))
                        } catch (e: ShareFailure) {
                            error = EntryShare.message(context, e)
                        } catch (e: Exception) {
                            error = e.ponyMessage(context)
                        }
                    }
                },
                enabled = content != null && recipient != null
            ) { Text(stringResource(R.string.share_send_make)) }
            Hint(stringResource(R.string.share_send_what))

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

/**
 * 3.0: a shared entry arrived. Says what is in it, by kind and by field
 * name and never by value, and saves it under a name the receiver picks.
 * Nothing is written until Save. The receive key is deleted once the
 * entry is saved, so the same file cannot be opened twice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSharedEntryScreen(viewModel: AppViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    SecureScreenEffect()

    var shared by remember { mutableStateOf<SharedEntry?>(null) }
    var name by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val sealed = IncomingShare.pending.value
        // Taken once: leaving this screen must not bring it back.
        IncomingShare.pending.value = null
        if (sealed == null) {
            failure = context.getString(R.string.share_error_not_a_share)
            return@LaunchedEffect
        }
        try {
            val entry = EntryShare.open(context, sealed)
            shared = entry
            name = entry.name
        } catch (e: ShareFailure) {
            failure = EntryShare.message(context, e)
        } catch (e: Exception) {
            failure = e.ponyMessage(context)
        }
    }

    val cleanName = name.trim().trim('/')

    fun finish(written: Boolean) {
        if (!written) {
            saveError = viewModel.lastError.value
            return
        }
        // One import per key: with the key gone the file is dead.
        ShareKeys.discard(context)
        shared = null
        saved = true
    }

    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(stringResource(R.string.add_entry_exists_title)) },
            text = { Text(stringResource(R.string.add_entry_exists_body, cleanName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReplace = false
                        shared?.let { finish(viewModel.saveEntry(cleanName, it.content, isNew = false)) }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.add_entry_replace)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplace = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.share_import_title)) },
                navigationIcon = {
                    TextButton(onClick = onDone) {
                        Text(stringResource(if (saved || failure != null) R.string.settings_done else R.string.action_cancel))
                    }
                },
                actions = {
                    val entry = shared
                    if (entry != null && !saved && failure == null) {
                        TextButton(
                            onClick = {
                                saveError = null
                                when (viewModel.addEntry(cleanName, entry.content)) {
                                    AppViewModel.AddResult.SAVED -> finish(true)
                                    AppViewModel.AddResult.EXISTS -> confirmReplace = true
                                    AppViewModel.AddResult.FAILED -> finish(false)
                                }
                            },
                            enabled = cleanName.isNotEmpty()
                        ) { Text(stringResource(R.string.action_save)) }
                    }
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
            val entry = shared
            when {
                failure != null -> Text(failure.orEmpty())
                saved -> {
                    Text(stringResource(R.string.share_import_saved, cleanName))
                    Hint(stringResource(R.string.share_import_key_deleted))
                }
                entry != null -> {
                    SectionHeader(stringResource(R.string.share_import_save_as))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.add_entry_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                    if (viewModel.hasEntry(cleanName)) Hint(stringResource(R.string.share_import_name_taken))

                    Spacer(Modifier.height(16.dp))
                    SectionHeader(stringResource(R.string.share_import_holds))
                    for (line in summary(entry.content)) Text(line, modifier = Modifier.padding(top = 4.dp))
                    Hint(stringResource(R.string.share_import_unknown_sender))

                    saveError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
        }
    }
}

/** The entry by kind and by field name. No value is shown. */
@Composable
private fun summary(content: ByteArray): List<String> {
    val lines = mutableListOf<String>()
    if (entryIsOtpOnly(content)) {
        lines += stringResource(R.string.share_import_otp_only)
    } else {
        lines += stringResource(
            if (entryPassword(content).isEmpty()) R.string.share_import_no_password else R.string.share_import_password
        )
        if (entryOtpKind(content) != null) lines += stringResource(R.string.share_import_otp)
    }
    val fields = entryFields(content).map { it.key }.filter { it != "passkey" }
    if (fields.isNotEmpty()) lines += stringResource(R.string.share_import_fields, fields.joinToString(", "))
    val passkeys = entryPasskeys(content)
    if (passkeys.isNotEmpty()) {
        lines += stringResource(R.string.share_import_passkeys, passkeys.joinToString(", ") { it.rpId })
    }
    if (entryNotes(content).isNotEmpty()) lines += stringResource(R.string.entry_detail_notes)
    return lines
}
