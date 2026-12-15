package com.fantasyidler.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fantasyidler.data.model.FarmingPatch
import com.fantasyidler.notification.SessionNotificationManager
import com.fantasyidler.repository.FarmingRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.GlobalStateRepository
import com.fantasyidler.repository.NotificationPrefsRepository
import com.fantasyidler.repository.SaveSlotRepository
import com.fantasyidler.util.GameStrings
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class FarmPatchAlarmReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_PATCH_NUMBER = "patch_number"
        const val EXTRA_CROP_NAME   = "crop_display_name"
        const val EXTRA_SAVE_SLOT   = "save_slot"
        const val EXTRA_PLOT_HOED   = "plot_hoed"
    }

    @Inject lateinit var notificationManager: SessionNotificationManager
    @Inject lateinit var notificationPrefs: NotificationPrefsRepository
    @Inject lateinit var farmingRepo: FarmingRepository
    @Inject lateinit var saveSlotRepo: SaveSlotRepository
    @Inject lateinit var globalStateRepo: GlobalStateRepository
    @Inject lateinit var gameData: GameDataRepository

    override fun onReceive(context: Context, intent: Intent) {
        val slot = intent.getIntExtra(EXTRA_SAVE_SLOT, 0)
        val plotHoed = intent.getBooleanExtra(EXTRA_PLOT_HOED, false)
        val cropKey = intent.getStringExtra(EXTRA_CROP_NAME)
        if (!plotHoed && cropKey == null) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                notify(slot, plotHoed, cropKey.orEmpty())
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun notify(slot: Int, plotHoed: Boolean, cropKey: String) {
        val prefs = notificationPrefs.get()
        if (!prefs.farming) return
        if (plotHoed) {
            notificationManager.showPlotHoed(slot)
            return
        }
        val cropName = GameStrings.cropName(notificationManager.localizedContext(), cropKey)
        if (prefs.everySession || cropKey == "magic_bean") {
            notificationManager.showFarmingReady(cropName, slot)
            return
        }
        // Queue-empty mode: only the last crop still growing notifies. The patches come from
        // the slot the alarm belongs to, which may not be the character being played. A magic
        // bean's two-week grow never holds the rest back.
        val patches = if (slot == globalStateRepo.getActiveSaveSlot()) farmingRepo.allPatches()
                      else saveSlotRepo.inactiveSlotPatches(slot)
        if (patches == null) {
            notificationManager.showFarmingReady(cropName, slot)
            return
        }
        val now = System.currentTimeMillis()
        val crops = patches.filter { it.cropType != null && it.cropType != "magic_bean" }
        if (crops.any { growing(it, now) }) return
        if (crops.size <= 1) notificationManager.showFarmingReady(cropName, slot)
        else notificationManager.showFarmingAllReady(crops.size, slot)
    }

    private fun growing(patch: FarmingPatch, now: Long): Boolean {
        val plantedAt = patch.plantedAt ?: return false
        val crop = gameData.crops[patch.cropType] ?: return false
        return plantedAt + crop.growthTimeMs > now
    }
}
