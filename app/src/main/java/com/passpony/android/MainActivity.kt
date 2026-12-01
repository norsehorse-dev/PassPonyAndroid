package com.passpony.android

import com.passpony.android.share.IncomingShare
import android.content.Intent
import android.app.Activity
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.passpony.android.crypto.ProviderPrompt
import com.passpony.android.store.StorePaths
import com.passpony.android.store.UnlockGate
import com.passpony.android.store.UnlockGateLogic
import com.passpony.android.ui.AppViewModel
import com.passpony.android.ui.LockScreen
import com.passpony.android.ui.PassPonyNavGraph
import com.passpony.android.ui.onboarding.OnboardingScreen
import com.passpony.android.ui.theme.PassPonyTheme
import kotlinx.coroutines.launch

/**
 * Single activity, Compose navigation. AppCompatActivity (bumped from
 * FragmentActivity this packet, which it extends, so BiometricPrompt's
 * FragmentManager-host requirement still holds) -- required for
 * AppCompatDelegate.setApplicationLocales() to actually take effect in
 * a Compose app; a plain FragmentActivity silently no-ops per-app
 * language changes (see LanguageManager.kt). OnboardingScreen gates
 * everything else on the very first launch
 * (StorePaths.onboardingCompletedSnapshot); once past it, LockScreen
 * gates PassPonyNavGraph until UnlockGate.isFresh().
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only on a fresh start: a rotation must not bring the file back.
        if (savedInstanceState == null) takeSharedEntry(intent)
        enableEdgeToEdge()
        setContent {
            PassPonyTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = LocalContext.current
                    val scope = rememberCoroutineScope()
                    var showOnboarding by remember {
                        mutableStateOf(!StorePaths.onboardingCompletedSnapshot(context))
                    }
                    var locked by remember { mutableStateOf(!UnlockGate.isFresh(context)) }

                    // Re-checked on every ON_START -- covers a lapsed grace
                    // window after backgrounding as well as a fresh process
                    // start (ON_START always fires before the first frame,
                    // so this and the `remember` above agree at launch). A
                    // still-fresh window leaves `locked` alone rather than
                    // force-unlocking, so a panic-lock triggered moments
                    // before backgrounding survives a fast switch back.
                    // 3.0: a provider app's own screen (consent, passphrase,
                    // card tap), parked by the provider engine. Show it,
                    // then let the screen that was waiting run again.
                    val providerPrompt by ProviderPrompt.pending.collectAsState()
                    val providerPromptLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.StartIntentSenderForResult()
                    ) { result ->
                        ProviderPrompt.finished(result.resultCode == Activity.RESULT_OK, result.data)
                    }
                    LaunchedEffect(providerPrompt) {
                        val pending = providerPrompt ?: return@LaunchedEffect
                        ProviderPrompt.launched()
                        runCatching {
                            providerPromptLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                        }.onFailure { ProviderPrompt.finished(false, null) }
                    }

                    val lifecycleOwner = LocalLifecycleOwner.current
                    DisposableEffect(lifecycleOwner) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (UnlockGateLogic.shouldStampOnLeave(event, lockedNow = locked)) {
                                UnlockGate.markLeftForeground(context)
                            }
                            if (UnlockGateLogic.shouldRelock(event, UnlockGate.isFresh(context))) {
                                locked = true
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }

                    if (showOnboarding) {
                        // Same viewModel() call PassPonyNavGraph makes below,
                        // called here at the same (Activity-scoped) point in
                        // composition -- both resolve to one shared
                        // AppViewModel instance, so the store onboarding
                        // opens is still open once the nav graph takes over.
                        val appViewModel: AppViewModel = viewModel()
                        OnboardingScreen(
                            appViewModel = appViewModel,
                            onComplete = {
                                scope.launch { StorePaths.setOnboardingCompleted(context, true) }
                                showOnboarding = false
                            }
                        )
                    } else if (locked) {
                        LockScreen(onUnlock = { locked = false })
                    } else {
                        PassPonyNavGraph(
                            onLock = {
                                UnlockGate.lock(context)
                                locked = true
                            },
                            onRestartOnboarding = { showOnboarding = true }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeSharedEntry(intent)
    }

    /**
     * 3.0: a `.passpony-entry` file opened with PassPony. Its bytes are
     * held until the app is unlocked, where the import screen picks them
     * up; nothing is decrypted here. A file too large to be an entry is
     * ignored.
     */
    private fun takeSharedEntry(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val bytes = runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(IncomingShare.MAX_BYTES + 1)
                var total = 0
                while (total < buffer.size) {
                    val read = stream.read(buffer, total, buffer.size - total)
                    if (read < 0) break
                    total += read
                }
                if (total > IncomingShare.MAX_BYTES) null else buffer.copyOf(total)
            }
        }.getOrNull() ?: return
        IncomingShare.pending.value = bytes
    }
}
