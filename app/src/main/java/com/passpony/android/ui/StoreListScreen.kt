package com.passpony.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.passpony.android.ui.util.screenshotMode
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.passpony.android.R
import com.passpony.android.crypto.AgeIdentityStore
import com.passpony.android.store.BrowseModel
import com.passpony.android.store.KeyBackupState
import com.passpony.android.ui.edit.DeleteEntryDialog
import com.passpony.android.ui.theme.Callout
import com.passpony.android.ui.theme.ListDivider
import com.passpony.android.ui.theme.MetaText
import com.passpony.android.ui.theme.statusWarn
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import com.passpony.android.store.StoreLocation
import com.passpony.android.ui.settings.rememberFolderPicker
import com.passpony.android.ui.sync.DeviceKeyDialog
import kotlinx.coroutines.launch
import uniffi.pass_ffi.conflictOf
import uniffi.pass_ffi.EntryRef
import uniffi.pass_ffi.StoreFormat

/** Root store browser: unpushed banner, search, folder-level browsing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoreListScreen(navController: NavHostController, viewModel: AppViewModel = viewModel(), onLock: () -> Unit) {
    LaunchedEffect(Unit) { viewModel.openStoreForList() }

    val visibleEntries by viewModel.visibleEntries.collectAsState()
    val searchText by viewModel.searchText.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()
    val storeLoaded by viewModel.storeLoaded.collectAsState()
    val openError by viewModel.openError.collectAsState()
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    // 3.0: a folder store changes underneath the app when its folder
    // syncs. The nav graph looks again when the app comes back to the
    // front (3.0.2; it was done here, and ran on every return to the list).
    val storeLocation by viewModel.storeLocation.collectAsState()
    val folderLost by viewModel.folderLost.collectAsState()
    val pendingKeys by viewModel.pendingDeviceKeys.collectAsState()
    val scope = rememberCoroutineScope()
    val pickFolderAgain = rememberFolderPicker(viewModel) { }

    // A folder store has no Sync screen to ask this on, so it is asked
    // here: another device listed its key in .age-recipients.
    if (storeLocation is StoreLocation.Folder) {
        pendingKeys.firstOrNull()?.let { key ->
            DeviceKeyDialog(
                key = key,
                outdated = viewModel.isOutdatedDeviceKey(key),
                onApprove = { scope.launch { runCatching { viewModel.approveDeviceKey(key) } } },
                onRemove = { scope.launch { runCatching { viewModel.removeDeviceKey(key) } } },
                onLater = { viewModel.deferDeviceKeys() },
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.store_list_title)) },
                actions = {
                    IconButton(onClick = { navController.navigate(Routes.SYNC) }) {
                        Icon(Icons.Filled.Sync, contentDescription = stringResource(R.string.store_list_sync))
                    }
                    IconButton(onClick = { navController.navigate(Routes.SETTINGS) }) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.store_list_settings))
                    }
                    IconButton(onClick = { navController.navigate(Routes.ADD_ENTRY) }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.store_list_add))
                    }
                    var menuExpanded by remember { mutableStateOf(false) }
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.store_list_more))
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (storeLocation is StoreLocation.Folder) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.store_list_reload)) },
                                onClick = {
                                    menuExpanded = false
                                    scope.launch { viewModel.reloadFolderStore() }
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.store_list_import_authenticator)) },
                            onClick = {
                                menuExpanded = false
                                navController.navigate(Routes.IMPORT_AUTHENTICATOR)
                            }
                        )
                        // 3.0: someone is about to share an entry with this phone.
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_receive_title)) },
                            onClick = {
                                menuExpanded = false
                                navController.navigate(Routes.RECEIVE_ENTRY)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.store_list_back_up_keys)) },
                            onClick = {
                                menuExpanded = false
                                navController.navigate(Routes.BACKUP)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.store_list_lock_now)) },
                            onClick = {
                                menuExpanded = false
                                onLock()
                            }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            OutlinedTextField(
                value = searchText,
                onValueChange = viewModel::setSearchText,
                label = { Text(stringResource(R.string.store_list_search_hint)) },
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            )

            // 2.0: PassPony generates an age identity on first run, and git
            // sync never carries it, so say so until the user backs it up.
            val context = LocalContext.current
            val backedUp by remember { KeyBackupState.backedUp(context) }.collectAsState(initial = true)
            if (!backedUp && viewModel.format == StoreFormat.PASSAGE && AgeIdentityStore.hasIdentities(context) &&
                !screenshotMode(context)
            ) {
                BackupBanner(onClick = { navController.navigate(Routes.BACKUP) })
            }

            if ((syncStatus?.ahead ?: 0u) > 0u) {
                UnpushedBanner((syncStatus?.ahead ?: 0u).toInt())
            }

            val error = openError
            if (folderLost) {
                LostFolderState(
                    onPickAgain = pickFolderAgain,
                    onUseAppStorage = { scope.launch { viewModel.useAppStorage() } }
                )
            } else if (error != null) {
                ErrorState(error)
            } else if (!storeLoaded) {
                LoadingState()
            } else if (visibleEntries.isEmpty() && searchText.isNotEmpty()) {
                NoMatchState(searchText)
            } else if (visibleEntries.isEmpty()) {
                EmptyState()
            } else if (searchText.isEmpty()) {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    browseLevel(
                        visibleEntries,
                        prefix = "",
                        navController = navController,
                        onDeleteRequest = { pendingDelete = it }
                    )
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(visibleEntries, key = { it.name }) { entry ->
                        EntryRow(
                            name = entry.name,
                            showFolder = true,
                            onClick = { navController.navigate(Routes.entry(entry.name)) },
                            onMoveRequest = { navController.navigate(Routes.moveEntry(entry.name)) },
                            onDeleteRequest = { pendingDelete = entry.name }
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { name ->
        DeleteEntryDialog(
            name = name,
            onConfirm = {
                viewModel.deleteEntryInBackground(name)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

/** One drilled-in folder level, reached from a folder row. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(path: String, navController: NavHostController, viewModel: AppViewModel = viewModel()) {
    val visibleEntries by viewModel.visibleEntries.collectAsState()
    val title = path.substringAfterLast('/')
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            browseLevel(
                visibleEntries,
                prefix = "$path/",
                navController = navController,
                onDeleteRequest = { pendingDelete = it }
            )
        }
    }

    pendingDelete?.let { name ->
        DeleteEntryDialog(
            name = name,
            onConfirm = {
                viewModel.deleteEntryInBackground(name)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

/** Subfolders first, then entries, both sorted; shared by the root and folder screens. */
private fun LazyListScope.browseLevel(
    visibleEntries: List<EntryRef>,
    prefix: String,
    navController: NavHostController,
    onDeleteRequest: (String) -> Unit
) {
    val level = BrowseModel.level(visibleEntries, prefix)

    if (level.folders.isNotEmpty()) {
        items(level.folders, key = { "folder:$it" }) { folder ->
            FolderRow(
                name = folder,
                count = BrowseModel.countInFolder(visibleEntries, prefix, folder),
                onClick = { navController.navigate(Routes.folder(prefix + folder)) }
            )
        }
    }

    if (level.entries.isNotEmpty()) {
        items(level.entries, key = { "entry:$it" }) { leaf ->
            EntryRow(
                name = prefix + leaf,
                showFolder = false,
                onClick = { navController.navigate(Routes.entry(prefix + leaf)) },
                onMoveRequest = { navController.navigate(Routes.moveEntry(prefix + leaf)) },
                onDeleteRequest = { onDeleteRequest(prefix + leaf) }
            )
        }
    }
}

@Composable
private fun BackupBanner(onClick: () -> Unit) {
    Callout(
        title = stringResource(R.string.store_list_backup_banner_title),
        detail = stringResource(R.string.store_list_backup_banner_body),
        icon = Icons.Filled.Warning,
        iconTint = MaterialTheme.colorScheme.statusWarn,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
}

@Composable
private fun UnpushedBanner(ahead: Int) {
    Callout(
        title = pluralStringResource(R.plurals.xc_lld_unpushed_changes, ahead, ahead),
        icon = Icons.Filled.ArrowUpward,
        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
}

@Composable
private fun LoadingState() {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun NoMatchState(query: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            stringResource(R.string.store_list_no_match, query),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ErrorState(message: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.store_list_open_failed), style = MaterialTheme.typography.titleMedium)
            MetaText(message, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/**
 * 3.0: the folder store's folder is gone or out of reach. Said plainly,
 * with the two ways out. The app never falls back to an empty store on
 * its own: that would look like every entry had been deleted.
 */
@Composable
private fun LostFolderState(onPickAgain: () -> Unit, onUseAppStorage: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.folder_lost_title), style = MaterialTheme.typography.titleMedium)
            MetaText(stringResource(R.string.folder_lost_body), modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = onPickAgain, modifier = Modifier.padding(top = 12.dp)) {
                Text(stringResource(R.string.folder_lost_pick))
            }
            TextButton(onClick = onUseAppStorage) {
                Text(stringResource(R.string.folder_lost_switch))
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.store_list_no_entries), style = MaterialTheme.typography.titleMedium)
            MetaText(
                stringResource(R.string.store_list_no_entries_hint),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun FolderRow(name: String, count: Int, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.padding(end = 12.dp))
            Text(name, modifier = Modifier.weight(1f))
            Text(
                count.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ListDivider()
    }
}

/**
 * 3.0.3: the row is as tall as a folder row. It carried a delete button,
 * whose 48dp made every entry half as tall again as a folder. Move and
 * delete are on a long press now, and both are also on the entry's own
 * screen, so neither is reachable by long press alone.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    name: String,
    showFolder: Boolean,
    onClick: () -> Unit,
    onMoveRequest: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    val leaf = name.substringAfterLast('/')
    val folder = name.substringBeforeLast('/', missingDelimiterValue = "")
    // 3.0: a sync tool's conflict copy is an entry like any other; say what it is.
    val isConflictCopy = remember(name) { runCatching { conflictOf(name) != null }.getOrDefault(false) }

    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    Column {
        Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClickLabel = stringResource(R.string.entry_detail_more),
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    }
                )
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.VpnKey, contentDescription = null, modifier = Modifier.padding(end = 12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(leaf)
                if (isConflictCopy) {
                    Text(
                        stringResource(R.string.conflict_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (showFolder && folder.isNotEmpty()) {
                    Text(
                        folder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.entry_detail_move_rename)) },
                leadingIcon = { Icon(Icons.Filled.DriveFileMove, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onMoveRequest()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete_entry_confirm)) },
                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onDeleteRequest()
                }
            )
        }
        }
        ListDivider()
    }
}
