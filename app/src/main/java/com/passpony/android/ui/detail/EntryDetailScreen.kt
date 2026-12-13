package com.passpony.android.ui.detail

import com.passpony.android.ui.edit.DeleteEntryDialog
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.passpony.android.crypto.ProviderPrompt
import com.passpony.android.R
import com.passpony.android.ui.theme.SectionHeader
import com.passpony.android.ui.AppViewModel
import com.passpony.android.ui.Routes
import com.passpony.android.store.ponyMessage
import com.passpony.android.ui.components.TotpRing
import com.passpony.android.ui.components.entryOtpSummaryLine
import com.passpony.android.ui.util.Clipboard
import com.passpony.android.ui.util.SecureScreenEffect
import kotlinx.coroutines.launch
import uniffi.pass_ffi.OtpKind
import uniffi.pass_ffi.PasskeyInfo
import uniffi.pass_ffi.entryPasskeys
import uniffi.pass_ffi.entryFields
import uniffi.pass_ffi.entryOtpKind
import uniffi.pass_ffi.entryIsOtpOnly
import uniffi.pass_ffi.entryNotes
import uniffi.pass_ffi.entryPassword

/**
 * Port of PassPony iOS's EntryDetailView: masked password with reveal
 * and copy, key/value fields, live TOTP ring. Decrypts once when the
 * screen is reached and holds plaintext only in local Compose state,
 * never in [AppViewModel], which outlives this screen, clearing the
 * reference when the screen leaves composition (structural parity with
 * iOS's `.onDisappear { content = nil }`; a config change also leaves
 * and re-enters composition, so it simply re-decrypts rather than
 * risking plaintext surviving in a Bundle).
 *
 * An OTP-only entry (the URI is line 1, what `pass otp insert` writes)
 * shows its code first and no password row: `pass show` would print the
 * URI as the "password", and that is nothing a person wants to copy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryDetailScreen(name: String, viewModel: AppViewModel, navController: NavHostController) {
    var content by remember(name) { mutableStateOf<ByteArray?>(null) }
    var loadAttempted by remember(name) { mutableStateOf(false) }
    var revealed by remember(name) { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val storeScope = rememberCoroutineScope()

    // 3.0: when a provider app's screen (passphrase, card tap) comes back
    // OK, read the entry again without the person doing anything.
    val providerGeneration by ProviderPrompt.generation.collectAsState()
    LaunchedEffect(name, providerGeneration) {
        content = viewModel.readEntryAsync(name)
        loadAttempted = true
    }
    DisposableEffect(name) {
        onDispose { content = null }
    }

    SecureScreenEffect()

    val lastError by viewModel.lastError.collectAsState()
    val current = content
    val conflict = remember(name) { viewModel.conflictCopyOf(name) }
    var confirmConflict by remember(name) { mutableStateOf<ConflictAction?>(null) }

    val pendingConflict = confirmConflict
    if (conflict != null && pendingConflict != null) {
        val keep = pendingConflict == ConflictAction.KEEP
        AlertDialog(
            onDismissRequest = { confirmConflict = null },
            title = {
                Text(stringResource(if (keep) R.string.conflict_keep else R.string.conflict_delete))
            },
            text = {
                Text(
                    stringResource(
                        if (keep) R.string.conflict_keep_confirm else R.string.conflict_delete_confirm,
                        conflict.original
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmConflict = null
                        if (keep) {
                            if (viewModel.keepConflictCopy(name)) navController.popBackStack()
                        } else {
                            storeScope.launch {
                                viewModel.deleteEntryAsync(name)
                                navController.popBackStack()
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(if (keep) R.string.conflict_keep else R.string.conflict_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmConflict = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
    // TOTP shows a live ring; HOTP (2.0) shows a code only when asked,
    // since every code uses up a counter value.
    val otpKind = remember(current) { current?.let { entryOtpKind(it) } }
    val hasTotp = otpKind != null
    val otpOnly = remember(current) { current != null && entryIsOtpOnly(current) }

    if (confirmDelete) {
        DeleteEntryDialog(
            name = name,
            onConfirm = {
                confirmDelete = false
                storeScope.launch {
                    viewModel.deleteEntryAsync(name)
                    navController.popBackStack()
                }
            },
            onDismiss = { confirmDelete = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name.substringAfterLast('/')) },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            enabled = current != null
                        ) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.entry_detail_more))
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.entry_detail_edit_fields)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    navController.navigate(Routes.editEntry(name))
                                }
                            )
                            if (!hasTotp) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.entry_detail_set_up_otp)) },
                                    leadingIcon = { Icon(Icons.Filled.Timer, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        navController.navigate(Routes.editEntry(name, openOtp = true))
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.entry_detail_move_rename)) },
                                leadingIcon = { Icon(Icons.Filled.DriveFileMove, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    navController.navigate(Routes.moveEntry(name))
                                }
                            )
                            // 3.0: to one person, by a key their phone shows.
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.share_send_menu)) },
                                leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    navController.navigate(Routes.shareEntry(name))
                                }
                            )
                            // 3.0.3: the list's delete is on a long press
                            // now, so it is here too, where it can be seen.
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete_entry_confirm)) },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    confirmDelete = true
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            // 3.0: a conflict copy from a synced folder. Shown even when
            // the copy cannot be read, so it can still be deleted.
            conflict?.let { copy ->
                ConflictCopyBanner(
                    original = copy.original,
                    canKeep = current != null,
                    onKeep = { confirmConflict = ConflictAction.KEEP },
                    onDelete = { confirmConflict = ConflictAction.DELETE }
                )
            }
            when {
                current != null -> {
                    val caption = if (otpOnly) stringResource(R.string.otp_only_caption) else null
                    val otpSection: @Composable () -> Unit = {
                        when (otpKind) {
                            OtpKind.TOTP -> TotpSection(current, caption = caption)
                            OtpKind.HOTP -> HotpSection(
                                name = name,
                                content = current,
                                caption = caption,
                                viewModel = viewModel,
                                onAdvanced = { content = it }
                            )
                            null -> {}
                        }
                    }
                    if (otpOnly) {
                        otpSection()
                        FieldsSection(current)
                        NotesSection(current)
                    } else {
                        PasswordSection(current, revealed, onRevealToggle = { revealed = !revealed })
                        FieldsSection(current)
                        NotesSection(current)
                        otpSection()
                    }
                    PasskeysSection(
                        name = name,
                        content = current,
                        viewModel = viewModel,
                        onChanged = { content = it }
                    )
                }
                loadAttempted -> {
                    Text(
                        lastError ?: stringResource(R.string.error_unknown),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordSection(content: ByteArray, revealed: Boolean, onRevealToggle: () -> Unit) {
    val context = LocalContext.current
    val passwordBytes = remember(content) { entryPassword(content) }
    // 3.0: an entry can have no password (a secret note, or one that
    // holds only a passkey). Its first line is empty: nothing to show.
    if (passwordBytes.isEmpty()) return
    val decoded = remember(passwordBytes) { Utf8Text.decodeStrict(passwordBytes) }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeader(stringResource(R.string.entry_detail_password))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    !revealed -> PasswordMask.mask(passwordBytes.size)
                    decoded != null -> decoded
                    else -> stringResource(R.string.entry_detail_binary_password)
                },
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRevealToggle) {
                Icon(
                    imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = stringResource(
                        if (revealed) R.string.entry_detail_hide else R.string.entry_detail_reveal
                    )
                )
            }
            IconButton(onClick = {
                decoded?.let { Clipboard.copyEphemeral(context, it) }
            }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.entry_detail_copy))
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun FieldsSection(content: ByteArray) {
    // Passkey lines are shown by PasskeysSection, never as raw text.
    val fields = remember(content) { entryFields(content).filter { it.key != PASSKEY_FIELD } }
    if (fields.isEmpty()) return

    val context = LocalContext.current
    // By position, so two fields with the same name reveal separately.
    var shown by remember(content) { mutableStateOf(emptySet<Int>()) }
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeader(stringResource(R.string.entry_detail_fields))
        fields.forEachIndexed { index, field ->
            val hidden = !FieldVisibility.isPlain(field.key)
            val revealed = index in shown
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    field.key,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp)
                )
                if (hidden) {
                    Text(
                        if (revealed) field.value else FieldVisibility.mask(field.value),
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { shown = if (revealed) shown - index else shown + index }) {
                        Icon(
                            imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = stringResource(
                                if (revealed) R.string.field_hide_value else R.string.field_show_value
                            )
                        )
                    }
                } else {
                    Text(field.value, modifier = Modifier.weight(1f))
                }
                IconButton(onClick = { Clipboard.copyEphemeral(context, field.value) }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.entry_detail_copy))
                }
            }
        }
        HorizontalDivider()
    }
}

/** 3.0: the entry's free lines, the ones that are no field and no code. */
@Composable
private fun NotesSection(content: ByteArray) {
    val notes = remember(content) { entryNotes(content) }
    if (notes.isEmpty()) return

    val context = LocalContext.current
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeader(stringResource(R.string.entry_detail_notes))
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(notes, modifier = Modifier.weight(1f).padding(top = 12.dp))
            IconButton(onClick = { Clipboard.copyEphemeral(context, notes) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.entry_detail_copy))
            }
        }
        HorizontalDivider()
    }
}

private const val PASSKEY_FIELD = "passkey"

/**
 * 2.0 rc3: each passkey line as "Passkey for <site>, <user>", with delete.
 * The line itself is a base64 blob holding a private key; it is never
 * shown or copied.
 */
@Composable
private fun PasskeysSection(
    name: String,
    content: ByteArray,
    viewModel: AppViewModel,
    onChanged: (ByteArray) -> Unit,
) {
    val passkeys = remember(content) { entryPasskeys(content) }
    if (passkeys.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<PasskeyInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeader(stringResource(R.string.passkeys_header))
        for (passkey in passkeys) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Key, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    passkeyLabel(context, passkey),
                    modifier = Modifier.weight(1f).padding(start = 12.dp)
                )
                IconButton(onClick = { confirm = passkey }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.passkey_delete))
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        HorizontalDivider()
    }
    confirm?.let { passkey ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.passkey_delete_title)) },
            text = { Text(stringResource(R.string.passkey_delete_body, passkey.rpId)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = null
                        scope.launch {
                            try {
                                onChanged(viewModel.removePasskey(name, content, passkey.credentialId))
                            } catch (e: Exception) {
                                error = e.ponyMessage(context)
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.passkey_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

private fun passkeyLabel(context: android.content.Context, passkey: PasskeyInfo): String {
    val user = passkey.username.ifEmpty { passkey.userDisplayName }
    return if (user.isEmpty()) {
        context.getString(R.string.passkey_for, passkey.rpId)
    } else {
        context.getString(R.string.passkey_for_user, passkey.rpId, user)
    }
}

@Composable
private fun TotpSection(content: ByteArray, caption: String?) {
    // entryTotp is cheap (no re-decryption); TotpRing owns its own 1 s
    // clock for the live value.
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeader(stringResource(R.string.entry_detail_totp))
        TotpRing(content)
        if (caption != null) {
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * Counter-based code (pass-otp's `otpauth://hotp`). Nothing is shown until
 * the user asks: "Show next code" advances the counter, saves and commits
 * the entry, and only then shows the code, matching `pass otp code`.
 */
@Composable
private fun HotpSection(
    name: String,
    content: ByteArray,
    caption: String?,
    viewModel: AppViewModel,
    onAdvanced: (ByteArray) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember(name) { mutableStateOf<String?>(null) }
    var busy by remember(name) { mutableStateOf(false) }
    var error by remember(name) { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeader(stringResource(R.string.entry_detail_totp))
        entryOtpSummaryLine(content)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        code?.let { shown ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    TotpFormat.group(shown),
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { Clipboard.copyEphemeral(context, shown) }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.entry_detail_copy))
                }
            }
        }
        FilledTonalButton(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        val advance = viewModel.advanceHotp(name, content)
                        onAdvanced(advance.content)
                        code = advance.code
                    } catch (e: Exception) {
                        error = e.ponyMessage(context)
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.padding(top = 4.dp)
        ) {
            Text(stringResource(R.string.otp_hotp_next_code))
        }
        Text(
            stringResource(R.string.otp_hotp_next_code_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (caption != null) {
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

private enum class ConflictAction { KEEP, DELETE }

/**
 * 3.0: this entry is a sync tool's conflict copy of another one. Says so
 * and offers the two things a person does with one: make it the entry,
 * or throw it away.
 */
@Composable
private fun ConflictCopyBanner(original: String, canKeep: Boolean, onKeep: () -> Unit, onDelete: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            stringResource(R.string.conflict_label),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.error
        )
        Text(
            stringResource(R.string.conflict_banner, original),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp)
        )
        TextButton(onClick = onKeep, enabled = canKeep) { Text(stringResource(R.string.conflict_keep)) }
        TextButton(onClick = onDelete) { Text(stringResource(R.string.conflict_delete)) }
    }
    HorizontalDivider()
}
