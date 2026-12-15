package com.fantasyidler.repository

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.fantasyidler.receiver.SiegeAlarmReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one alarm behind town sieges: it wakes the schedule when the day's warband is due to be
 * sighted and when a sighted warband reaches the walls (SiegeRepository.tick re-arms it each
 * time). The siege's own end uses the ordinary session alarm.
 */
@Singleton
class SiegeAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private fun intent(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE,
        Intent(context, SiegeAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(at: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent())
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent())
        } catch (_: Exception) {}
    }

    fun cancel() {
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(intent())
        } catch (_: Exception) {}
    }

    companion object {
        const val REQUEST_CODE = 3101
    }
}
