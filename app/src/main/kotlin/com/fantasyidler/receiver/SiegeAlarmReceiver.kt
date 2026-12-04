package com.fantasyidler.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.fantasyidler.notification.SessionNotificationManager
import com.fantasyidler.repository.NotificationPrefsRepository
import com.fantasyidler.repository.SiegeRepository
import com.fantasyidler.util.GameStrings
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Wakes the siege schedule (SiegeAlarmScheduler): sights the day's warband or starts the siege when it reaches the walls. */
@AndroidEntryPoint
class SiegeAlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var siegeRepository: SiegeRepository
    @Inject lateinit var notificationManager: SessionNotificationManager
    @Inject lateinit var notificationPrefs: NotificationPrefsRepository

    override fun onReceive(context: Context, intent: Intent) {
        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fantasyidler:siege_alarm")
            .apply { acquire(30_000L) }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val tick = siegeRepository.tick()
                if (!notificationPrefs.get().sieges) return@launch
                val lc = notificationManager.localizedContext()
                when {
                    tick.started != null -> notificationManager.showSiegeStarted(GameStrings.siegeFactionName(lc, tick.started.factionId))
                    tick.sighted != null -> notificationManager.showSiegeSighted(
                        GameStrings.siegeFactionName(lc, tick.sighted.factionId),
                        tick.sighted.arrivesAt - System.currentTimeMillis(),
                    )
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
                if (wakeLock.isHeld) wakeLock.release()
            }
        }
    }
}
