package com.fantasyidler.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.data.json.DungeonAffix
import com.fantasyidler.R
import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.BossData
import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.model.AwakenedBoss
import com.fantasyidler.util.GameStrings
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.Tempering
import com.fantasyidler.util.withAppLocale
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.HardModeRepository
import com.fantasyidler.repository.PlayerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json
import javax.inject.Inject

/** One Hard Mode rung as the Trials ladder shows it. */
data class TrialsRung(
    val number: Int,
    val dungeon: DungeonData,
    val unlocked: Boolean,
    val clears: Int,
    val marked: Boolean,
    val bestKills: Int,
    /** The previous rung's dungeon key, whose Mark opens this one (null for rung 1). */
    val previousKey: String?,
    /** Hellforged only: the style family that deals no damage today. */
    val immuneToday: String?,
)

/** One owned, Temperable item on the Tempering tab. Stats shown are the item's own (no enchants). */
data class TemperRow(
    val key: String,
    val base: EquipmentData,
    val tier: Int,
    val isWeapon: Boolean,
    val worn: Boolean,
)

/** One Awakened boss on the Awakened tab. */
data class AwakenedRow(
    val info: AwakenedBoss,
    val boss: BossData,
    val effigies: Int,
    val cores: Int,
    val hasBaseItem: Boolean,
    val ownsAwakened: Boolean,
)

data class TrialsUiState(
    val isLoading: Boolean = true,
    val rungs: List<TrialsRung> = emptyList(),
    val marks: Int = 0,
    val temperRows: List<TemperRow> = emptyList(),
    /** Whetstone key -> count owned, in tier order. */
    val stones: Map<String, Int> = emptyMap(),
    val openTemperKey: String? = null,
    val awakenedRows: List<AwakenedRow> = emptyList(),
    /** Item key -> socketed gem key. */
    val sockets: Map<String, String> = emptyMap(),
    /** Boss gem key -> count owned (only gems the player has). */
    val gems: Map<String, Int> = emptyMap(),
    /** Set right after a successful Temper, for the reveal: item key to its new tier. */
    val revealed: Pair<String, Int>? = null,
    val message: String? = null,
)

@HiltViewModel
class TrialsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val hardModeRepo: HardModeRepository,
    private val gameData: GameDataRepository,
    private val json: Json,
) : ViewModel() {

    private data class Extra(val openTemperKey: String? = null, val revealed: Pair<String, Int>? = null, val message: String? = null)
    private val _extra = MutableStateFlow(Extra())

    val uiState: StateFlow<TrialsUiState> = combine(playerRepo.playerFlow.filterNotNull(), _extra) { player, extra ->
            val state = hardModeRepo.state(player)
            val flags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
            val today = playerRepo.gameDay(flags.dailyResetHour)
            val rungs = HardMode.LADDER.mapIndexedNotNull { i, key ->
                val dungeon = gameData.hardDungeons[key] ?: return@mapIndexedNotNull null
                TrialsRung(
                    number      = i + 1,
                    dungeon     = dungeon,
                    unlocked    = HardMode.isUnlocked(state, key),
                    clears      = state.clears[key] ?: 0,
                    marked      = key in state.marks,
                    bestKills   = state.bestKills[key] ?: 0,
                    previousKey = HardMode.LADDER.getOrNull(i - 1),
                    immuneToday = if (dungeon.affix?.type == DungeonAffix.HELLFORGED) DungeonAffix.hellforgedStyleFor(today) else null,
                )
            }
            val inventory: Map<String, Int> = try { json.decodeFromString(player.inventory) } catch (_: Exception) { emptyMap() }
            val equipped: Map<String, String?> = try { json.decodeFromString(player.equipped) } catch (_: Exception) { emptyMap() }
            val worn = equipped.values.filterNotNull().toSet()
            val temperRows = inventory.keys.mapNotNull { key ->
                val base = gameData.baseEquipment[key]?.takeIf { (inventory[key] ?: 0) > 0 && Tempering.canTemper(it) } ?: return@mapNotNull null
                TemperRow(key, base, state.tempers[key] ?: 0, base.slot == EquipSlot.WEAPON, key in worn)
            }.sortedWith(compareByDescending<TemperRow> { it.worn }.thenByDescending { it.tier }.thenBy { it.key })
            val awakenedRows = HardMode.AWAKENED.mapNotNull { aw ->
                val boss = gameData.awakenedBosses[aw.awakenedKey] ?: return@mapNotNull null
                AwakenedRow(aw, boss, inventory[aw.effigy] ?: 0, inventory[aw.core] ?: 0,
                    (inventory[aw.baseItem] ?: 0) > 0, (inventory[aw.awakenedItem] ?: 0) > 0)
            }
            TrialsUiState(
                isLoading     = false,
                awakenedRows  = awakenedRows,
                sockets       = state.sockets,
                gems          = HardMode.GEMS.mapNotNull { g -> (inventory[g.key] ?: 0).takeIf { it > 0 }?.let { g.key to it } }.toMap(),
                rungs         = rungs,
                marks         = state.marks.size,
                temperRows    = temperRows,
                stones        = Tempering.STONES.associateWith { inventory[it] ?: 0 },
                openTemperKey = extra.openTemperKey,
                revealed      = extra.revealed,
                message       = extra.message,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TrialsUiState())

    fun openTemper(key: String?) = _extra.update { it.copy(openTemperKey = key) }
    fun dismissReveal() = _extra.update { it.copy(revealed = null) }
    fun messageConsumed() = _extra.update { it.copy(message = null) }

    fun awaken(info: AwakenedBoss) {
        viewModelScope.launch {
            val ok = playerRepo.awakenItem(info)
            val res = context.withAppLocale()
            _extra.update { it.copy(message = if (ok) res.getString(R.string.awakened_awaken_done, GameStrings.itemName(context, info.baseItem))
                                              else res.getString(R.string.awakened_awaken_failed)) }
        }
    }

    fun socket(itemKey: String, gemKey: String?) {
        viewModelScope.launch {
            val result = playerRepo.socketGem(itemKey, gemKey)
            val res = context.withAppLocale()
            _extra.update { it.copy(message = res.getString(if (result == PlayerRepository.SocketResult.DONE) R.string.socket_done else R.string.socket_failed)) }
        }
    }

    fun temper(key: String) {
        viewModelScope.launch {
            val result = playerRepo.temperItem(key)
            val tier = playerRepo.getHardModeState().tempers[key] ?: 0
            _extra.update {
                when (result) {
                    PlayerRepository.TemperResult.TEMPERED -> it.copy(openTemperKey = null, revealed = key to tier)
                    PlayerRepository.TemperResult.NO_STONE -> it.copy(message = context.withAppLocale().getString(R.string.temper_no_stone))
                    else -> it.copy(message = context.withAppLocale().getString(R.string.temper_failed))
                }
            }
        }
    }
}
