package com.passpony.android.ui

import com.passpony.android.ui.share.ShareEntryScreen
import com.passpony.android.ui.share.ReceiveEntryScreen
import com.passpony.android.ui.share.ImportSharedEntryScreen
import com.passpony.android.share.IncomingShare
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.passpony.android.ui.detail.EntryDetailScreen
import com.passpony.android.ui.edit.AddEntryScreen
import com.passpony.android.ui.edit.EditEntryScreen
import com.passpony.android.ui.edit.MoveEntryScreen
import com.passpony.android.ui.otp.AuthenticatorImportScreen
import com.passpony.android.ui.settings.BackupScreen
import com.passpony.android.ui.settings.DiagnosticsScreen
import com.passpony.android.ui.settings.InitializeStoreScreen
import com.passpony.android.ui.settings.MovePostQuantumScreen
import com.passpony.android.ui.settings.ReencryptScreen
import com.passpony.android.ui.settings.SettingsScreen
import com.passpony.android.ui.settings.SshKeyScreen
import com.passpony.android.ui.sync.SyncScreen

object Routes {
    const val STORE_LIST = "store_list"
    const val FOLDER_PATTERN = "folder/{path}"
    const val ENTRY_PATTERN = "entry/{name}"
    const val ADD_ENTRY = "add_entry"
    // `otp=1` opens the one-time code setup sheet on arrival (the detail
    // screen's shortcut). A flag, never a secret: nothing sensitive rides
    // in a route argument.
    const val EDIT_ENTRY_PATTERN = "entry/{name}/edit?otp={otp}"
    const val MOVE_ENTRY_PATTERN = "entry/{name}/move"
    const val SYNC = "sync"
    const val SETTINGS = "settings"
    const val INITIALIZE_STORE = "settings/initialize_store"
    const val REENCRYPT = "settings/reencrypt"
    const val MOVE_POST_QUANTUM = "settings/post_quantum"
    const val DIAGNOSTICS = "settings/diagnostics"
    const val BACKUP = "settings/backup"
    const val SSH_KEY = "settings/ssh"
    const val IMPORT_AUTHENTICATOR = "import/authenticator"
    // 3.0: sharing one entry with another person.
    const val RECEIVE_ENTRY = "share/receive"
    const val SHARED_ENTRY = "share/incoming"
    const val SHARE_ENTRY_PATTERN = "entry/{name}/share"

    /** Path segments can contain slashes; encode so the route stays one segment. */
    fun folder(path: String): String = "folder/" + Uri.encode(path)
    fun entry(name: String): String = "entry/" + Uri.encode(name)
    fun editEntry(name: String, openOtp: Boolean = false): String =
        "entry/" + Uri.encode(name) + "/edit" + if (openOtp) "?otp=1" else ""
    fun moveEntry(name: String): String = "entry/" + Uri.encode(name) + "/move"
    fun shareEntry(name: String): String = "entry/" + Uri.encode(name) + "/share"
}

@Composable
fun PassPonyNavGraph(onLock: () -> Unit, onRestartOnboarding: () -> Unit) {
    val navController = rememberNavController()
    // Created here rather than inside each destination: androidx.navigation
    // scopes a default viewModel() call to that destination's own
    // back-stack entry, so StoreListScreen and FolderScreen would each get
    // a separate, never-opened AppViewModel if they called viewModel()
    // themselves. Sharing one instance across the graph is what makes
    // opening the store in StoreListScreen visible from FolderScreen.
    val appViewModel: AppViewModel = viewModel()
    // 3.0.2: a folder store changes underneath the app when its folder
    // syncs, so it is looked at again when the app comes back to the
    // front. Watched here, on the activity, and not in the list: a
    // screen's own lifecycle also starts each time it is returned to.
    // The reload waits for this graph, so it never runs behind the lock
    // screen; a return that ends on the lock screen is picked up when
    // the graph is back.
    val lifecycleOwner = LocalLifecycleOwner.current
    var starts by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> appViewModel.appWentToBackground()
                Lifecycle.Event.ON_START -> starts++
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(starts) { appViewModel.reloadIfAppReturned() }
    // 3.0: a share file handed to the app. This graph only exists while
    // unlocked, so the file waits behind the lock screen until then.
    val incomingShare by IncomingShare.pending.collectAsState()
    LaunchedEffect(incomingShare) {
        if (incomingShare != null) {
            navController.navigate(Routes.SHARED_ENTRY) { launchSingleTop = true }
        }
    }
    NavHost(navController = navController, startDestination = Routes.STORE_LIST) {
        composable(Routes.STORE_LIST) {
            StoreListScreen(navController, appViewModel, onLock)
        }
        composable(Routes.FOLDER_PATTERN) { backStackEntry ->
            val path = Uri.decode(backStackEntry.arguments?.getString("path").orEmpty())
            FolderScreen(path, navController, appViewModel)
        }
        composable(Routes.ENTRY_PATTERN) { backStackEntry ->
            val name = Uri.decode(backStackEntry.arguments?.getString("name").orEmpty())
            EntryDetailScreen(name, appViewModel, navController)
        }
        composable(Routes.ADD_ENTRY) {
            AddEntryScreen(appViewModel, onDone = { navController.popBackStack() })
        }
        composable(
            Routes.EDIT_ENTRY_PATTERN,
            arguments = listOf(navArgument("otp") { defaultValue = "0" })
        ) { backStackEntry ->
            val name = Uri.decode(backStackEntry.arguments?.getString("name").orEmpty())
            val openOtp = backStackEntry.arguments?.getString("otp") == "1"
            EditEntryScreen(
                name = name,
                viewModel = appViewModel,
                onDone = { navController.popBackStack() },
                openOtpSetup = openOtp,
                onDeleted = {
                    // Pop the edit screen and the now-deleted entry's detail
                    // screen underneath it, the same double pop
                    // MoveEntryScreen does after a rename.
                    navController.popBackStack()
                    navController.popBackStack()
                },
            )
        }
        composable(Routes.MOVE_ENTRY_PATTERN) { backStackEntry ->
            val name = Uri.decode(backStackEntry.arguments?.getString("name").orEmpty())
            MoveEntryScreen(
                currentName = name,
                viewModel = appViewModel,
                onMoved = {
                    // Pop the move screen and the now-stale detail screen
                    // underneath it, landing back on whichever list/folder
                    // screen was open before -- matches iOS's
                    // MoveEntryView dismiss() + onMoved { dismiss() }.
                    navController.popBackStack()
                    navController.popBackStack()
                },
                onCancel = { navController.popBackStack() }
            )
        }
        composable(Routes.SYNC) {
            SyncScreen(
                appViewModel,
                onDone = { navController.popBackStack() },
                onSshKey = { navController.navigate(Routes.SSH_KEY) }
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                appViewModel,
                onDone = { navController.popBackStack() },
                onInitializeStore = { navController.navigate(Routes.INITIALIZE_STORE) },
                onReencrypt = { navController.navigate(Routes.REENCRYPT) },
                onMovePostQuantum = { navController.navigate(Routes.MOVE_POST_QUANTUM) },
                onDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                onBackup = { navController.navigate(Routes.BACKUP) },
                onSshKey = { navController.navigate(Routes.SSH_KEY) },
                onLock = onLock,
                onRestartOnboarding = onRestartOnboarding,
            )
        }
        composable(Routes.INITIALIZE_STORE) {
            InitializeStoreScreen(
                appViewModel,
                onDone = { navController.popBackStack() },
                onCancel = { navController.popBackStack() },
            )
        }
        composable(Routes.REENCRYPT) {
            ReencryptScreen(appViewModel, onDone = { navController.popBackStack() })
        }
        composable(Routes.MOVE_POST_QUANTUM) {
            MovePostQuantumScreen(
                appViewModel,
                onDone = { navController.popBackStack() },
                onBackup = { navController.navigate(Routes.BACKUP) },
            )
        }
        composable(Routes.DIAGNOSTICS) {
            DiagnosticsScreen(appViewModel, onDone = { navController.popBackStack() })
        }
        composable(Routes.BACKUP) {
            BackupScreen(appViewModel, onDone = { navController.popBackStack() })
        }
        composable(Routes.SSH_KEY) {
            SshKeyScreen(onDone = { navController.popBackStack() })
        }
        composable(Routes.RECEIVE_ENTRY) {
            ReceiveEntryScreen(onDone = { navController.popBackStack() })
        }
        composable(Routes.SHARED_ENTRY) {
            ImportSharedEntryScreen(appViewModel, onDone = { navController.popBackStack() })
        }
        composable(Routes.SHARE_ENTRY_PATTERN) { backStackEntry ->
            val name = Uri.decode(backStackEntry.arguments?.getString("name").orEmpty())
            ShareEntryScreen(name, appViewModel, onDone = { navController.popBackStack() })
        }
        composable(Routes.IMPORT_AUTHENTICATOR) {
            AuthenticatorImportScreen(appViewModel, onDone = { navController.popBackStack() })
        }
    }
}
