package com.fantasyidler.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fantasyidler.notification.SessionNotificationManager
import com.fantasyidler.repository.NotificationPrefsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class BuffAlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var notificationManager: SessionNotificationManager
    @Inject lateinit var notificationPrefs: NotificationPrefsRepository

    override fun onReceive(context: Context, intent: Intent) {
        val buff = intent.getStringExtra(EXTRA_BUFF_TYPE) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (notificationPrefs.get().boosts) when (buff) {
                    BUFF_XP_BOOST -> notificationManager.showXpBoostExpired()
                    BUFF_BLESSING -> notificationManager.showBlessingExpired()
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_BUFF_TYPE       = "buff_type"
        const val BUFF_XP_BOOST         = "xp_boost"
        const val BUFF_BLESSING         = "blessing"
        const val REQUEST_CODE_XP_BOOST = 3001
        const val REQUEST_CODE_BLESSING = 3002
    }
}
