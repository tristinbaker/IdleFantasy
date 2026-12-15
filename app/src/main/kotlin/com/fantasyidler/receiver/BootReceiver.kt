package com.fantasyidler.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fantasyidler.repository.BackupScheduler
import com.fantasyidler.repository.BuffNotificationScheduler
import com.fantasyidler.repository.PetArenaRepository
import com.fantasyidler.repository.SiegeRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.QueuedSessionStarter
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.repository.WorkerQueuedSessionStarter
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var sessionRepository: SessionRepository
    @Inject lateinit var queuedSessionStarter: QueuedSessionStarter
    @Inject lateinit var workerStarter: WorkerQueuedSessionStarter
    @Inject lateinit var playerRepository: PlayerRepository
    @Inject lateinit var backupScheduler: BackupScheduler
    @Inject lateinit var buffNotifScheduler: BuffNotificationScheduler
    @Inject lateinit var petArenaRepository: PetArenaRepository
    @Inject lateinit var siegeRepository: SiegeRepository

    override fun onReceive(context: Context, intent: Intent) {
        // MY_PACKAGE_REPLACED included: an app update cancels every alarm this app set,
        // and only a cold MainActivity launch used to restore them, so scheduled backups
        // and session timers could stay dead for days after updating.
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                sessionRepository.recoverActiveSession(queuedSessionStarter)
                sessionRepository.recoverActiveWorkerSession(1, workerStarter)
                sessionRepository.recoverActiveWorkerSession(2, workerStarter)
                sessionRepository.recoverPetArenaSession()
                try { petArenaRepository.advanceQueue() } catch (_: Exception) {}
                sessionRepository.recoverQueuelessSlotSession(SiegeRepository.SIEGE_SLOT)
                try { siegeRepository.rescheduleAlarm() } catch (_: Exception) {}
                val flags = playerRepository.getFlags()
                if (flags.backupFrequency.isNotEmpty()) backupScheduler.schedule(flags.backupFrequency)
                buffNotifScheduler.scheduleXpBoostExpiry(flags.xpBoostExpiresAt)
                buffNotifScheduler.scheduleBlessingExpiry(flags.activeBlessingExpiresAt)
            } finally {
                pending.finish()
            }
        }
    }
}
