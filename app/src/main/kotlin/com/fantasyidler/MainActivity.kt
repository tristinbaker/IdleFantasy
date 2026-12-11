package com.fantasyidler

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fantasyidler.notification.SessionNotificationManager
import com.fantasyidler.repository.BackupScheduler
import com.fantasyidler.repository.CloudSyncRepository
import com.fantasyidler.repository.GlobalStateRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.QueuedSessionStarter
import com.fantasyidler.repository.SaveSlotRepository
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.repository.WorkerQueuedSessionStarter
import com.fantasyidler.ui.navigation.AppNavigation
import com.fantasyidler.ui.theme.FantasyIdlerTheme
import com.fantasyidler.ui.theme.LocalAppFontScale
import com.fantasyidler.ui.theme.LocalTabSwipeEnabled
import com.fantasyidler.ui.theme.LocalSkillColorMode
import com.fantasyidler.ui.viewmodel.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var playerRepository: PlayerRepository
    @Inject lateinit var backupScheduler: BackupScheduler
    @Inject lateinit var sessionNotificationManager: SessionNotificationManager
    @Inject lateinit var globalStateRepository: GlobalStateRepository
    @Inject lateinit var saveSlotRepository: SaveSlotRepository
    @Inject lateinit var sessionRepository: SessionRepository
    @Inject lateinit var queuedSessionStarter: QueuedSessionStarter
    @Inject lateinit var workerQueuedSessionStarter: WorkerQueuedSessionStarter
    @Inject lateinit var cloudSync: CloudSyncRepository

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* granted or denied — notifications just won't appear if denied */ }

    private val pendingNavigateTo = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        // Recovery runs on every onCreate, not just the cold start: a warm recreation after a
        // mid-switch crash would leave the marker for the next cold start, where the reset
        // branch wipes live progress. Idempotent (marker-driven) and serialized by switchMutex.
        val switchRecovery = CoroutineScope(Dispatchers.IO).launch {
            saveSlotRepository.recoverInterruptedSwitch()
        }
        lifecycleScope.launch {
            switchRecovery.join()
            // Alarm delivery can be deferred by Doze. Check immediately on return, then
            // only while visible. Let a queue handoff already in progress finish on stop.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    withContext(NonCancellable) {
                        try {
                            sessionRepository.completeOverdueSessions(queuedSessionStarter, workerQueuedSessionStarter)
                        } catch (_: Exception) {}
                    }
                    delay(1_000L)
                }
            }
        }
        lifecycleScope.launch {
            switchRecovery.join()
            // Cloud save sync (off unless turned on): catch up on every return, then every few minutes.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                cloudSync.onForeground()
                while (true) {
                    delay(CloudSyncRepository.PERIODIC_MS)
                    cloudSync.onPeriodic()
                }
            }
        }
        // One-time migration: re-register the backup alarm on first launch after update.
        // Previously setInexactRepeating was used with an unsupported weekly interval which
        // caused the alarm to fire once then silently stop. Players who had weekly backup
        // configured would never get another backup until a reboot or settings change.
        // Calling schedule() here is safe: it calls cancel() first and is a no-op if
        // backupFrequency is empty. This heals existing users without any manual action.
        if (savedInstanceState == null) {
            CoroutineScope(Dispatchers.IO).launch {
                // Recover first so the flags read surfaces the right character (issue #1839).
                switchRecovery.join()
                val flags = playerRepository.getFlags()
                if (flags.backupFrequency.isNotEmpty()) {
                    backupScheduler.schedule(flags.backupFrequency)
                }
            }
        }
        if (savedInstanceState == null) {
            resolveNavigateTo(intent)
        }
        enableEdgeToEdge()
        setContent {
            val settingsViewModel: SettingsViewModel = hiltViewModel()
            val systemDark = isSystemInDarkTheme()
            LaunchedEffect(systemDark) { settingsViewModel.setSystemDark(systemDark) }
            val colourScheme by settingsViewModel.colourScheme.collectAsStateWithLifecycle()
            val fontScale    by settingsViewModel.fontScale.collectAsStateWithLifecycle()
            val swipeTabs    by settingsViewModel.swipeBetweenTabs.collectAsStateWithLifecycle()
            val skillColors  by settingsViewModel.skillColorMode.collectAsStateWithLifecycle()
            val baseDensity = LocalDensity.current
            FantasyIdlerTheme(colorScheme = colourScheme) {
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale),
                    LocalAppFontScale provides fontScale,
                    LocalTabSwipeEnabled provides swipeTabs,
                    LocalSkillColorMode provides skillColors,
                ) {
                    AppNavigation(
                        pendingNavigateTo  = pendingNavigateTo.value,
                        onNavigateConsumed = { pendingNavigateTo.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        resolveNavigateTo(intent)
    }

    /**
     * A farming notification carries the save slot its crop belongs to. If that character is no
     * longer active, land on the save-slots screen instead of the wrong character's farm
     * (issue #1471). Slot 0 means a legacy notification with no slot info — treat as matching.
     */
    private fun resolveNavigateTo(intent: Intent?) {
        val target = intent?.getStringExtra(SessionNotificationManager.EXTRA_NAVIGATE_TO) ?: return
        val slot = intent.getIntExtra(SessionNotificationManager.EXTRA_SAVE_SLOT, 0)
        if (target == SessionNotificationManager.NAVIGATE_FARMING && slot != 0) {
            lifecycleScope.launch {
                pendingNavigateTo.value =
                    if (slot == globalStateRepository.getActiveSaveSlot()) SessionNotificationManager.NAVIGATE_FARMING
                    else SessionNotificationManager.NAVIGATE_SAVE_SLOTS
            }
        } else {
            pendingNavigateTo.value = target
        }
    }

    override fun onStart() {
        super.onStart()
        sessionNotificationManager.setAppInForeground(true)
    }

    override fun onStop() {
        super.onStop()
        sessionNotificationManager.setAppInForeground(false)
        cloudSync.onBackground()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
