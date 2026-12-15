package com.fantasyidler.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.R
import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.model.EnchantCategory
import com.fantasyidler.data.model.EnchantLine
import com.fantasyidler.data.model.EnchantTier
import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.data.model.PendingEnchant
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.withAppLocale
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

/** One owned, enchantable item on the Enchant tab. [item] holds base (unenchanted) stats. */
data class EnchantGearRow(
    val key: String,
    val item: EquipmentData,
    val category: EnchantCategory,
    val equipped: Boolean,
    val lines: List<EnchantLine>,
)

data class EnchantingUiState(
    val isLoading: Boolean = true,
    val level: Int = 1,
    val ironman: Boolean = false,
    val gear: List<EnchantGearRow> = emptyList(),
    /** Owned heirloom or Elder pieces, which can't be enchanted. */
    val lockedGearCount: Int = 0,
    val scrolls: Map<EnchantTier, Int> = emptyMap(),
    /** Owned catalyst gems, in [Enchanting.GEM_FLOORS] order. */
    val gems: Map<String, Int> = emptyMap(),
    /** Scribing level needed for each tier (also the level that fuses into it). */
    val tierLevels: Map<EnchantTier, Int> = emptyMap(),
    val pending: PendingEnchant? = null,
    /** Mastery prestige multiplier on rolled values, so shown ranges match what rolls. */
    val strengthMult: Double = 1.0,
    /** Mastery capstone owned: Legendary-enchanted items can take a second line. */
    val extraLineOwned: Boolean = false,
    val snackbarMessage: String? = null,
)

@HiltViewModel
class EnchantingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val gameData: GameDataRepository,
    private val boostRepo: com.fantasyidler.repository.BoostRepository,
    private val json: Json,
) : ViewModel() {

    private val _extra = MutableStateFlow(EnchantingUiState())

    val uiState: StateFlow<EnchantingUiState> = combine(playerRepo.playerFlow, _extra) { player, extra ->
        if (player == null) return@combine extra
        val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
        val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
        val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
        val levels: Map<String, Int> = json.decodeFromString(player.skillLevels)
        val wornKeys = equipped.values.filterNotNull().toSet()
        val owned = inventory.filter { it.value > 0 }.keys.mapNotNull { key -> gameData.baseEquipment[key]?.let { key to it } }
        val gear = owned.mapNotNull { (key, item) ->
            if (!Enchanting.canEnchant(item)) return@mapNotNull null
            val category = Enchanting.category(item) ?: return@mapNotNull null
            EnchantGearRow(key, item, category, key in wornKeys, flags.enchantments[key].orEmpty())
        }.sortedWith(
            compareBy<EnchantGearRow> { it.category.ordinal }
                .thenByDescending { it.equipped }
                .thenByDescending { it.item.requirements.values.maxOrNull() ?: 0 }
                .thenBy { it.key }
        )
        extra.copy(
            isLoading       = false,
            level           = levels[Skills.ENCHANTING] ?: 1,
            ironman         = flags.ironman,
            gear            = gear,
            lockedGearCount = owned.count { (_, item) -> Enchanting.category(item) != null && !Enchanting.canEnchant(item) },
            scrolls         = EnchantTier.entries.associateWith { inventory[it.scrollKey] ?: 0 },
            gems            = Enchanting.GEM_FLOORS.keys.associateWith { inventory[it] ?: 0 },
            tierLevels      = EnchantTier.entries.associateWith { gameData.enchantingRecipes[it.scrollKey]?.levelRequired ?: 1 },
            pending         = flags.pendingEnchant,
            strengthMult    = boostRepo.enchantStrengthMult(flags),
            extraLineOwned  = boostRepo.enchantExtraLine(flags),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EnchantingUiState())

    fun enchant(itemKey: String, tier: EnchantTier, gemKey: String?, slot: Int = 0) {
        viewModelScope.launch {
            if (playerRepo.rollEnchant(itemKey, tier, gemKey, slot) == null) {
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.enchant_failed)) }
            }
        }
    }

    fun keep(keepNew: Boolean) {
        viewModelScope.launch {
            if (playerRepo.resolvePendingEnchant(keepNew)) {
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.enchant_steady_hand_refund)) }
            }
        }
    }

    fun fuse(tier: EnchantTier, times: Int) {
        viewModelScope.launch {
            val made = playerRepo.fuseScrolls(tier, times)
            val next = tier.next() ?: return@launch
            if (made > 0) {
                val ctx = context.withAppLocale()
                _extra.update { it.copy(snackbarMessage = ctx.getString(R.string.enchant_fused, made, GameStrings.itemName(ctx, next.scrollKey))) }
            }
        }
    }

    fun snackbarConsumed() = _extra.update { it.copy(snackbarMessage = null) }
}
