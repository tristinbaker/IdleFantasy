package com.fantasyidler.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.data.json.AgilityCourseData
import com.fantasyidler.data.json.BoneData
import com.fantasyidler.data.json.CookingRecipe
import com.fantasyidler.data.json.CraftingRecipe
import com.fantasyidler.data.json.CropData
import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.simulator.HeirloomStats
import com.fantasyidler.data.json.FishData
import com.fantasyidler.data.json.FletchingRecipe
import com.fantasyidler.data.json.HerbloreRecipe
import com.fantasyidler.data.json.LogData
import com.fantasyidler.data.json.OreData
import com.fantasyidler.data.json.PetData
import com.fantasyidler.data.json.RuneData
import com.fantasyidler.data.json.SkillingDungeonData
import com.fantasyidler.data.json.SlayerTaskData
import com.fantasyidler.data.json.SmithingRecipe
import com.fantasyidler.data.json.ConstructionRecipe
import com.fantasyidler.data.json.ThievingNpcData
import com.fantasyidler.data.json.TradeRouteData
import com.fantasyidler.data.json.TreeData
import android.content.Context
import com.fantasyidler.BuildConfig
import com.fantasyidler.data.json.BlessingData
import com.fantasyidler.data.json.BlessingType
import com.fantasyidler.data.model.Hats
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.PrestigeActionResult
import com.fantasyidler.simulator.PrestigeBoosts
import com.fantasyidler.repository.ChurchRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.blessingPrayerCapeMult
import com.fantasyidler.simulator.CombatSimulator
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.SeasonalCalendar
import com.fantasyidler.repository.TitleRepository
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatCoins
import com.fantasyidler.util.formatDurationMs
import com.fantasyidler.util.stringByName
import com.fantasyidler.util.withAppLocale
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject
import com.fantasyidler.R
import com.fantasyidler.data.model.OwnedPet
import dagger.hilt.android.qualifiers.ApplicationContext

/** One row on the Profile Banners tab — either an earned banner or a locked placeholder for a known event. */
data class SeasonalBannerDisplay(
    val eventId: String,
    val label: String,
    val bannerIcon: String?,
    val earned: Boolean,
    val earnedAtMs: Long?,
    /** Short event name (e.g. "Sunspire Solstice"), used to build this event's Title. */
    val titleName: String,
    /** Event series shared by every yearly run (e.g. "gloomharvest"); one Title per series. */
    val series: String,
)

@HiltViewModel
class InventoryViewModel @Inject constructor(
    private val boostRepo: BoostRepository,
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val gameData: GameDataRepository,
    private val titleRepo: TitleRepository,
    private val json: Json,
) : ViewModel() {

    data class UiState(
        val coins: Long = 0L,
        val compactNumbers: Boolean = false,
        /** item key → quantity, sorted by qty descending */
        val inventory: Map<String, Int> = emptyMap(),
        val skillLevels: Map<String, Int> = emptyMap(),
        val skillXp: Map<String, Long> = emptyMap(),
        /** slot key → item key (null = empty) */
        val equipped: Map<String, String?> = emptyMap(),
        /** Owned pets (active, providing XP boosts). */
        val ownedPetIds: Set<String> = emptySet(),
        /** Pet Arena XP per owned pet; boosts and evolution names follow its level. */
        val petXp: Map<String, Long> = emptyMap(),
        /** Duplicate-drop ascension tiers per owned pet. */
        val petAscension: Map<String, Int> = emptyMap(),
        /** Non-null while the equip-picker sheet is open. */
        val pickingSlot: String? = null,
        val isLoading: Boolean = true,
        /** Food items marked for dungeon use (key = item key, value = ignored). */
        val equippedFood: Map<String, Int> = emptyMap(),
        val characterName: String = "",
        val characterGender: String = "",
        val characterRace: String = "",
        val characterSkinTone: Int = 1,
        val characterHairStyle: Int = 1,
        val characterHairColor: String = "a",
        val characterEyeStyle: Int = 1,
        val characterBeardStyle: Int = 0,
        val characterBeardColor: String = "a",
        val characterHat: String? = null,
        /** Every hat for the editor's picker, with whether it's owned. */
        val hatOptions: List<Pair<Hats.Def, Boolean>> = emptyList(),
        val snackbarMessage: String? = null,
        val skillingDungeonNotes: Map<String, Int> = emptyMap(),
        val unlockedDungeons: List<String> = emptyList(),
        val xpBoostExpiresAt: Long = 0L,
        val prestigeXpBoosts: Map<String, Long> = emptyMap(),
        val ironman: Boolean = false,
        val activeBlessingKey: String = "",
        val allBlessings: List<BlessingData> = emptyList(),
        val activeBlessingExpiresAt: Long = 0L,
        val activeBlessingXpPct: Int = 0,
        val prayerCapeMult: Float = 1f,
        /** Elder armor piece key to embedded Sigil Stone key. */
        val embeddedSigils: Map<String, String> = emptyMap(),
        val towerXpBonusPct: Int = 0,
        val towerCoinBonusPct: Int = 0,
        val towerHpBonus: Int = 0,
        val towerAttackBonus: Int = 0,
        val towerDefenseBonus: Int = 0,
        val skillPrestige: Map<String, Int> = emptyMap(),
        val capeScalingBySkill: Map<String, Int> = emptyMap(),
        val elderIsleUnlocked: Boolean = false,
        val elderSkillLevels: Map<String, Int> = emptyMap(),
        val elderSkillXp: Map<String, Long> = emptyMap(),
        val prestigeUnspentBySkill: Map<String, Int> = emptyMap(),
        val ironmanRaceLocked: Boolean = false,
        val raceChangeTokens: Int = 0,
        /** Epoch ms of the last race change; the 24h cooldown is derived from it. */
        val raceLastChangedAt: Long = 0L,
        /** Active prestige-node effects: skill -> effect key -> total value. */
        val prestigeEffects: Map<String, Map<String, Double>> = emptyMap(),
        val townBuildingTiers: Map<String, Int> = emptyMap(),
        val seasonalBanners: List<SeasonalBannerDisplay> = emptyList(),
        val unlockedTitles: Set<String> = emptySet(),
        val equippedTitle: String? = null,
        val displayName: String = "",
        /** The weapon slot driving the currently active combat style. */
        val activeWeaponSlot: String? = null,
        /** Global "start eating" threshold as % of max HP. */
        val foodEatThresholdPct: Int = 50,
        val foodEatOrder: String = "descending",
        /** Heirloom item key -> accumulated item XP. */
        val heirloomXp: Map<String, Long> = emptyMap(),
        /** Item key -> enchant lines, shown on gear rows. */
        val enchantments: Map<String, List<com.fantasyidler.data.model.EnchantLine>> = emptyMap(),
        /** Item key -> Hard Mode Tempering tier, for the gear-row badges. */
        val tempers: Map<String, Int> = emptyMap(),
        /** True once an ancient_signet has ever entered inventory. Gates the Signet
         *  armor slot in the gear picker, so it stays hidden for every pre-drop player. */
        val ancientSignetSeen: Boolean = false,
    ) {
        val totalLevel: Int get() = totalLevelFrom(skillLevels)

        /** [allEquipment] with heirloom entries replaced by their effective stats for this player. */
        fun resolvedEquipment(allEquipment: Map<String, EquipmentData>): Map<String, EquipmentData> =
            HeirloomStats.resolveAll(allEquipment, skillLevels, heirloomXp)

        /** Items in inventory that can go into [pickingSlot]. */
        fun candidatesFor(slot: String, allEquipment: Map<String, EquipmentData>): List<EquipmentData> {
            val style = EquipSlot.combatStyleForSlot(slot)
            // Sort by total stat bonuses ascending so equally-eligible gear is ordered by
            // power regardless of pickup order. Prior implementation returned inventory
            // iteration order, so a late-acquired lower-power item (e.g. Gilded Kiteshield
            // picked up after Tower Shield) would appear out of place in the picker (#1853).
            val statPower: (EquipmentData) -> Int = { it.attackBonus + it.strengthBonus + it.defenseBonus + (it.rangedStrengthBonus ?: 0) + (it.magicDamageBonus ?: 0) }
            return if (style != null) {
                inventory.keys.mapNotNull { allEquipment[it] }
                    .filter { it.slot == EquipSlot.WEAPON && it.combatStyle == style }
                    .sortedBy(statPower)
            } else {
                inventory.keys.mapNotNull { allEquipment[it] }
                    .filter { it.slot == slot }
                    .sortedBy(statPower)
            }
        }
    }

    init {
        viewModelScope.launch { migrateWeaponSlots() }
        viewModelScope.launch { titleRepo.syncUnlockedTitles() }
    }

    private suspend fun migrateWeaponSlots() {
        val equipped = playerRepo.getEquipped().toMutableMap()
        val oldWeapon = equipped[EquipSlot.WEAPON] ?: return
        if (EquipSlot.WEAPON_SLOTS.any { equipped[it] != null }) return
        val style = gameData.equipment[oldWeapon]?.combatStyle
        val targetSlot = when (style) {
            "strength" -> EquipSlot.WEAPON_STR
            "ranged"   -> EquipSlot.WEAPON_RANGED
            "magic"    -> EquipSlot.WEAPON_MAGIC
            else       -> EquipSlot.WEAPON_ATK
        }
        equipped[targetSlot] = oldWeapon
        equipped.remove(EquipSlot.WEAPON)
        playerRepo.updateEquipped(equipped)
    }

    private val _extra = MutableStateFlow(UiState())

    val uiState: StateFlow<UiState> = combine(
        playerRepo.playerFlow,
        _extra,
    ) { player, extra ->
        if (player == null) {
            extra
        } else {
            val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
            val pets: List<OwnedPet> = json.decodeFromString(player.pets)
            val flags: PlayerFlags = json.decodeFromString(player.flags)
            extra.copy(
                coins       = player.coins,
                compactNumbers = flags.compactNumbers,
                inventory   = inventory.entries
                    .sortedByDescending { it.value }
                    .associate { it.key to it.value },
                skillLevels = json.decodeFromString(player.skillLevels),
                skillXp     = json.decodeFromString(player.skillXp),
                elderIsleUnlocked = flags.elderIsleUnlocked,
                elderSkillLevels  = flags.elderSkillLevels,
                elderSkillXp      = flags.elderSkillXp,
                equipped    = json.decodeFromString(player.equipped),
                ownedPetIds = pets.map { it.id }.toSet(),
                petXp       = pets.associate { it.id to it.xp },
                petAscension = pets.associate { it.id to it.ascension },
                equippedFood          = flags.equippedFood,
                characterName         = flags.characterName,
                characterGender       = flags.characterGender,
                characterRace         = flags.characterRace,
                characterSkinTone     = flags.characterSkinTone,
                characterHairStyle    = flags.characterHairStyle,
                characterHairColor    = flags.characterHairColor,
                characterEyeStyle     = flags.characterEyeStyle,
                characterBeardStyle   = flags.characterBeardStyle,
                characterBeardColor   = flags.characterBeardColor,
                characterHat          = playerRepo.wornHat(player, flags),
                hatOptions            = Hats.pickerOptions(playerRepo.readHats(player), flags.towerBestFloor),
                skillingDungeonNotes  = flags.skillingDungeonNotes,
                unlockedDungeons      = flags.unlockedDungeons,
                xpBoostExpiresAt        = flags.xpBoostExpiresAt,
                prestigeXpBoosts        = flags.prestigeXpBoosts,
                ironman                 = flags.ironman,
                activeBlessingKey       = flags.activeBlessingKey,
                allBlessings            = gameData.blessings,
                activeBlessingExpiresAt = flags.activeBlessingExpiresAt,
                activeBlessingXpPct     = run {
                    val b = ChurchRepository.activeBlessing(flags, gameData.blessings) ?: return@run 0
                    if (b.type != BlessingType.XP) return@run 0
                    val mult = blessingPrayerCapeMult(player, flags, gameData)
                    ((ChurchRepository.effectiveMagnitude(b, mult) - 1f) * 100 + 0.5f).toInt()
                },
                prayerCapeMult          = blessingPrayerCapeMult(player, flags, gameData),
                embeddedSigils          = flags.embeddedSigils,
                towerXpBonusPct         = flags.towerXpBonusPct,
                towerCoinBonusPct       = flags.towerCoinBonusPct,
                towerHpBonus            = flags.towerHpBonus,
                towerAttackBonus        = flags.towerAttackBonus,
                towerDefenseBonus       = flags.towerDefenseBonus,
                skillPrestige           = flags.skillPrestige,
                capeScalingBySkill      = boostRepo.capeScalingBySkill(flags),
                prestigeUnspentBySkill  = boostRepo.unspentPointsBySkill(flags),
                ironmanRaceLocked       = flags.ironmanRaceLocked,
                raceChangeTokens        = inventory[PlayerRepository.RACE_CHANGE_TOKEN_ITEM] ?: 0,
                raceLastChangedAt       = flags.raceLastChangedAt,
                prestigeEffects         = boostRepo.activeEffectsBySkill(flags),
                townBuildingTiers       = flags.townBuildingTiers,
                seasonalBanners         = buildSeasonalBannerDisplays(flags),
                unlockedTitles          = flags.unlockedTitles,
                equippedTitle           = flags.equippedTitle,
                activeWeaponSlot        = flags.activeWeaponSlot,
                foodEatThresholdPct     = flags.foodEatThresholdPct,
                foodEatOrder            = flags.foodEatOrder,
                heirloomXp              = flags.heirloomXp,
                enchantments            = flags.enchantments,
                tempers                 = playerRepo.readFeature(player, com.fantasyidler.data.model.FeatureKeys.HARD_MODE,
                    com.fantasyidler.data.model.HardModeState.serializer(), com.fantasyidler.data.model.HardModeState()).tempers,
                ancientSignetSeen       = "ancient_signet" in flags.seenItemKeys,
                displayName             = run {
                    val baseName = flags.characterName.ifBlank { context.withAppLocale().getString(R.string.profile_unnamed) }
                    val titleName = titleRepo.displayName(context, flags.equippedTitle, flags)
                    if (titleName != null) context.withAppLocale().getString(R.string.character_name_with_title, baseName, titleName) else baseName
                },
                isLoading   = false,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    /**
     * One row per yearly event run that has started so far, plus any already-earned banner whose
     * event data has since been removed. Earned banners use their frozen snapshot (so they still
     * render after the event is gone); runs not earned show as locked.
     */
    private fun buildSeasonalBannerDisplays(flags: PlayerFlags): List<SeasonalBannerDisplay> {
        val earnedById = flags.seasonalBannersEarned.associateBy { it.eventId }
        val runs = SeasonalCalendar.startedRuns(gameData.seasonalEvents, System.currentTimeMillis()).associateBy { it.id }
        val allIds = runs.keys + earnedById.keys
        return allIds.distinct().mapNotNull { id ->
            val earned = earnedById[id]
            val event = runs[id] ?: gameData.seasonalEventRun(id)
            val eventName = event?.let { GameStrings.seasonalEventName(context, id, it.displayName) }
            val label = when {
                eventName != null -> "$eventName ${event.year}"
                earned    != null -> earned.displayText
                else              -> return@mapNotNull null
            }
            SeasonalBannerDisplay(
                eventId    = id,
                label      = label,
                bannerIcon = earned?.bannerIcon ?: event?.bannerIcon,
                earned     = earned != null,
                earnedAtMs = earned?.completedAtMs,
                titleName  = eventName ?: earned?.eventDisplayName?.ifBlank { null } ?: label,
                series     = SeasonalCalendar.seriesOf(id),
            )
        }.sortedByDescending { gameData.seasonalEventRun(it.eventId)?.startMs ?: it.earnedAtMs ?: 0L }
    }

    // ------------------------------------------------------------------

    fun openAncientTreasures(all: Boolean) {
        viewModelScope.launch {
            val (opened, coins, gems) = playerRepo.openAncientTreasures(if (all) Int.MAX_VALUE else 1) ?: return@launch
            val ctx = context.withAppLocale()
            val message = if (gems.isEmpty())
                ctx.getString(R.string.treasure_open_result, opened, coins.formatCoins())
            else
                ctx.getString(R.string.treasure_open_result_gems, opened, coins.formatCoins(), gems.values.sum())
            _extra.update { it.copy(snackbarMessage = message) }
        }
    }

    fun openSlotPicker(slot: String) = _extra.update { it.copy(pickingSlot = slot) }
    fun dismissSlotPicker()          = _extra.update { it.copy(pickingSlot = null) }

    fun equip(itemKey: String, slot: String) {
        viewModelScope.launch {
            val itemData     = gameData.equipment[itemKey]
            val requirements = itemData?.requirements ?: emptyMap()
            val skillLevels  = uiState.value.skillLevels
            val unmetReqs = requirements.entries.filter { (skill, lvl) -> (skillLevels[skill] ?: 1) < lvl }
            if (unmetReqs.isNotEmpty()) {
                val msg = unmetReqs.joinToString(", ") { (skill, lvl) ->
                    "${skill.replaceFirstChar { c -> c.uppercase() }} $lvl"
                }
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.inventory_requires_to_equip, msg)) }
                return@launch
            }
            val before = playerRepo.getEquipped()
            val current = before.toMutableMap()
            current[slot] = itemKey
            // Two-handed weapons and shields replace each other; say so, or the other
            // slot silently reading "None" looks like a reset bug (issue #2151).
            var handsNotice: String? = null
            if (slot in EquipSlot.WEAPON_SLOTS && itemData?.twoHanded == true) {
                if (current[EquipSlot.SHIELD] != null) {
                    handsNotice = context.withAppLocale().getString(R.string.equip_two_handed_removed_shield, GameStrings.itemName(context.withAppLocale(), itemKey))
                }
                current[EquipSlot.SHIELD] = null
            } else if (slot == EquipSlot.SHIELD) {
                // Only the active style's weapon conflicts with the shield right now; other
                // styles keep their 2H weapons and drop the shield when switched to via
                // applyLoadout, instead of losing their weapons here (issue #1601).
                val activeSlot = playerRepo.getFlags().activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { current[it] != null }
                    ?: EquipSlot.WEAPON_ATK
                val activeWeapon = current[activeSlot]
                if (gameData.equipment[activeWeapon]?.twoHanded == true) {
                    handsNotice = context.withAppLocale().getString(R.string.equip_shield_removed_two_handed, GameStrings.itemName(context.withAppLocale(), activeWeapon!!))
                    current[activeSlot] = null
                }
            }
            playerRepo.updateEquipped(current)
            recordArmorLoadoutChanges(before, current)
            _extra.update { it.copy(pickingSlot = null, snackbarMessage = handsNotice ?: it.snackbarMessage) }
        }
    }

    fun unequip(slot: String) {
        viewModelScope.launch {
            val before = playerRepo.getEquipped()
            val current = before.toMutableMap()
            current[slot] = null
            playerRepo.updateEquipped(current)
            recordArmorLoadoutChanges(before, current)
        }
    }

    /** The combat style whichever weapon slot is currently active belongs to; falls back to "attack". */
    private fun resolveActiveStyle(flags: PlayerFlags, equipped: Map<String, String?>): String {
        val slot = flags.activeWeaponSlot
            ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
            ?: EquipSlot.WEAPON_ATK
        return EquipSlot.combatStyleForSlot(slot) ?: "attack"
    }

    /**
     * Auto-records any ARMOR_SLOTS that changed between [before] and [after] into the currently
     * active style's remembered loadout — mirrors how each style already remembers its own weapon
     * slot, so casually equipping gear while playing a style is all it takes to "save" it (no
     * separate save step needed). Also catches the two-handed/shield auto-unequip side effect.
     */
    private suspend fun recordArmorLoadoutChanges(before: Map<String, String?>, after: Map<String, String?>) {
        val changedArmorSlots = EquipSlot.ARMOR_SLOTS.filter { before[it] != after[it] }
        if (changedArmorSlots.isEmpty()) return
        val flags = playerRepo.getFlags()
        val style = resolveActiveStyle(flags, after)
        // Full snapshot, not just the changed slots: sparse loadouts left unrecorded slots
        // inheriting whatever the previous style displayed, so the shown composition
        // depended on the tab path taken (issue #1224).
        val updatedStyle = EquipSlot.ARMOR_SLOTS.associateWith { after[it] }
        playerRepo.updateFlags(flags.copy(armorLoadouts = flags.armorLoadouts + (style to updatedStyle)))
    }

    private fun bestItemForSlot(
        slot: String,
        skillLevels: Map<String, Int>,
        inventory: Map<String, Int>,
        equipment: Map<String, EquipmentData>,
        activeStyle: String,
    ): EquipmentData? {
        val style = EquipSlot.combatStyleForSlot(slot)
        return inventory.entries
            .filter { (_, qty) -> qty > 0 }
            .mapNotNull { (key, _) -> equipment[key] }
            .filter { item ->
                if (style != null) item.slot == EquipSlot.WEAPON && item.combatStyle == style
                else item.slot == slot
            }
            .filter { item -> item.requirements.all { (skill, lvl) -> (skillLevels[skill] ?: 1) >= lvl } }
            .maxByOrNull { slotScore(it, slot, activeStyle) }
    }

    private fun slotScore(item: EquipmentData, slot: String, activeStyle: String): Float {
        val style = EquipSlot.combatStyleForSlot(slot)
        return when (slot) {
            EquipSlot.PICKAXE        -> item.miningEfficiency ?: 0f
            EquipSlot.AXE            -> item.woodcuttingEfficiency ?: 0f
            EquipSlot.FISHING_ROD    -> item.fishingEfficiency ?: 0f
            EquipSlot.HOE            -> item.farmingEfficiency ?: 0f
            EquipSlot.HAMMER         -> item.smithingEfficiency ?: 0f
            EquipSlot.TINDERBOX      -> item.firemakingEfficiency ?: 0f
            EquipSlot.GRAPPLING_HOOK -> item.agilityEfficiency ?: 0f
            EquipSlot.FRYING_PAN     -> item.cookingEfficiency ?: 0f
            EquipSlot.LOCKPICK       -> item.thievingEfficiency ?: 0f
            else -> if (slot in EquipSlot.WEAPON_SLOTS) {
                // Score by the slot's style with the same stat fallbacks the
                // simulator uses, then scale by attacks-per-second: a faster
                // weapon lands proportionally more hits (issue #1222).
                val base = when (style) {
                    "ranged"   -> (item.rangedStrengthBonus ?: 0) * 1.5f + (item.rangedAttackBonus ?: item.attackBonus) * 1.0f + item.defenseBonus * 0.5f
                    "magic"    -> (item.magicDamageBonus ?: 0) * 1.5f + (item.magicAttackBonus ?: 0) * 1.0f + item.defenseBonus * 0.5f
                    "strength" -> item.strengthBonus * 1.5f + item.attackBonus * 1.0f + item.defenseBonus * 0.5f
                    else       -> item.attackBonus * 1.5f + item.strengthBonus * 1.0f + item.defenseBonus * 0.5f
                }
                val speed = (item.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC)
                    .coerceIn(1.2, CombatSimulator.BASE_ATTACK_SPEED_SEC)
                base * (CombatSimulator.BASE_ATTACK_SPEED_SEC / speed).toFloat()
            }
            else when (activeStyle) {
                // Accuracy has diminishing returns once effective attack exceeds enemy
                // defense (see CombatSimulator's hit-chance curve), while damage bonus
                // adds to max hit linearly with no diminishing returns -- so the damage
                // stat outweighs the accuracy stat here (issue #1198). For the strength
                // style the accuracy stat is weighted below the damage gap too, so e.g.
                // +8 atk cannot outscore +3 str and +2 def (issues #1180, #1230). The
                // attack style keeps accuracy primary: that split reflects the player's
                // weapon-style choice, not this accuracy-vs-damage tradeoff.
                "ranged"   -> (item.rangedStrengthBonus ?: 0) * 1.5f + (item.rangedAttackBonus ?: 0) * 1.0f + item.defenseBonus * 0.5f
                "magic"    -> (item.magicDamageBonus ?: 0) * 1.5f + (item.magicAttackBonus ?: 0) * 1.0f + item.defenseBonus * 0.5f
                "strength" -> item.strengthBonus * 1.5f + item.attackBonus * 0.5f + item.defenseBonus * 0.5f
                else       -> item.attackBonus * 1.5f + item.strengthBonus * 1.0f + item.defenseBonus * 0.5f
            }
        }
    }

    private fun equipBestForSlots(slots: List<String>) {
        viewModelScope.launch {
            val state = uiState.value
            // Score heirlooms at their current effective stats, not their level-99
            // potential, so a fresh heirloom can't outrank stronger gear (issue #1595).
            val equipment = state.resolvedEquipment(allEquipment)
            val before = playerRepo.getEquipped()
            val newEquipped = before.toMutableMap()
            val skillLevels = state.skillLevels
            val activeStyle = resolveActiveStyle(playerRepo.getFlags(), before)

            for (slot in slots) {
                // Weapon slots precede SHIELD in EquipSlot.ALL, so the chosen weapons are
                // already in newEquipped: keep equip()'s two-handed/shield exclusivity,
                // letting the best weapons win over the shield (issue #1564). Scoped to the
                // active style's weapon: another style's 2H weapon (e.g. a bow) must not
                // strip the shield from this style's gear (issue #1601).
                val activeWeaponSlot = EquipSlot.WEAPON_SLOTS.firstOrNull { EquipSlot.combatStyleForSlot(it) == activeStyle }
                if (slot == EquipSlot.SHIELD &&
                    activeWeaponSlot != null && equipment[newEquipped[activeWeaponSlot]]?.twoHanded == true
                ) {
                    newEquipped[slot] = null
                    continue
                }
                val best = bestItemForSlot(slot, skillLevels, state.inventory, equipment, activeStyle)
                val currentItemKey = newEquipped[slot]
                val currentItemValid = currentItemKey == null || run {
                    val it = equipment[currentItemKey]
                    it != null && it.requirements.all { (skill, lvl) -> (skillLevels[skill] ?: 1) >= lvl }
                }
                when {
                    best != null -> {
                        // On a stat tie, keep what's equipped: swapping to the identically
                        // scored alternative would override a cosmetic choice (greaves vs skirt).
                        val current = currentItemKey?.let { equipment[it] }
                        val keepCurrent = current != null && currentItemValid &&
                            slotScore(current, slot, activeStyle) >= slotScore(best, slot, activeStyle)
                        if (!keepCurrent) newEquipped[slot] = best.name
                    }
                    !currentItemValid -> newEquipped[slot] = null
                }
            }

            playerRepo.updateEquipped(newEquipped)
            recordArmorLoadoutChanges(before, newEquipped)
            if (EquipSlot.ARMOR_SLOTS.any { it in slots }) {
                updateBestArmorLoadouts(newEquipped, skillLevels, state.inventory, equipment, activeStyle)
            }
        }
    }

    /**
     * Writes each non-active style's remembered armor loadout with the best armor scored
     * for that style, so "Equip Best Gear" upgrades every loadout the way it already
     * upgrades every weapon slot (issue #1565). Scored per style, not with the active
     * style, because the armor weights differ (ranged/magic bonuses vs melee).
     */
    private suspend fun updateBestArmorLoadouts(
        newEquipped: Map<String, String?>,
        skillLevels: Map<String, Int>,
        inventory: Map<String, Int>,
        equipment: Map<String, EquipmentData>,
        activeStyle: String,
    ) {
        val flags = playerRepo.getFlags()
        val updated = flags.armorLoadouts.toMutableMap()
        for (weaponSlot in EquipSlot.WEAPON_SLOTS) {
            val style = EquipSlot.combatStyleForSlot(weaponSlot) ?: continue
            if (style == activeStyle) continue
            val twoHanded = equipment[newEquipped[weaponSlot]]?.twoHanded == true
            val current = flags.armorLoadouts[style] ?: emptyMap()
            updated[style] = EquipSlot.ARMOR_SLOTS.associateWith { slot ->
                if (slot == EquipSlot.SHIELD && twoHanded) return@associateWith null
                val best = bestItemForSlot(slot, skillLevels, inventory, equipment, style)
                val currentKey  = current[slot]
                val currentItem = currentKey?.let { equipment[it] }
                // Same tie-keep rule as equipBestForSlots: an equal score keeps the
                // remembered (possibly cosmetic) choice.
                val keepCurrent = currentItem != null && (inventory[currentKey] ?: 0) > 0 &&
                    currentItem.requirements.all { (skill, lvl) -> (skillLevels[skill] ?: 1) >= lvl } &&
                    (best == null || slotScore(currentItem, slot, style) >= slotScore(best, slot, style))
                if (keepCurrent) currentKey else best?.name
            }
        }
        playerRepo.updateFlags(flags.copy(armorLoadouts = updated))
    }

    fun equipBestGear() = equipBestForSlots(EquipSlot.COMBAT_SLOTS)

    fun equipBestTools() = equipBestForSlots(EquipSlot.TOOL_SLOTS)

    fun equipFood(itemKey: String) {
        viewModelScope.launch {
            val flags = playerRepo.getFlags()
            playerRepo.updateFlags(flags.copy(equippedFood = flags.equippedFood + (itemKey to 1)))
        }
    }

    fun unequipFood(itemKey: String) {
        viewModelScope.launch {
            val flags = playerRepo.getFlags()
            playerRepo.updateFlags(flags.copy(equippedFood = flags.equippedFood - itemKey))
        }
    }

    fun setFoodEatThresholdPct(pct: Int) {
        viewModelScope.launch {
            val flags = playerRepo.getFlags()
            playerRepo.updateFlags(flags.copy(foodEatThresholdPct = pct.coerceIn(10, 90)))
        }
    }

    fun setFoodEatOrder(order: String) {
        viewModelScope.launch {
            val flags = playerRepo.getFlags()
            playerRepo.updateFlags(flags.copy(foodEatOrder = order))
        }
    }

    fun saveCharacterProfile(name: String, gender: String, race: String) {
        viewModelScope.launch { playerRepo.updateCharacterProfile(name, gender, race) }
    }

    fun saveAppearance(
        skinTone: Int,
        hairStyle: Int,
        hairColor: String,
        eyeStyle: Int,
        beardStyle: Int,
        beardColor: String,
        race: String,
        useToken: Boolean = false,
        hat: String? = null,
    ) {
        viewModelScope.launch {
            val flags = playerRepo.getFlags()
            playerRepo.equipHat(hat)
            playerRepo.updateFlags(flags.copy(
                characterSkinTone   = skinTone,
                characterHairStyle  = hairStyle,
                characterHairColor  = hairColor,
                characterEyeStyle   = eyeStyle,
                characterBeardStyle = beardStyle,
                characterBeardColor = beardColor,
            ))
            // Free race change during debugging
            if (BuildConfig.DEBUG) {
                playerRepo.debugChangeRaceFree(race)
                return@launch
            }
            // Race changes cost a Race Change Token or 10M coins (ironman: one legacy change, then locked).
            when (playerRepo.changeCharacterRace(race, useToken)) {
                PrestigeActionResult.LOCKED ->
                    _extra.update { it.copy(snackbarMessage = context.getString(R.string.race_change_ironman_locked)) }
                PrestigeActionResult.CANT_AFFORD ->
                    _extra.update { it.copy(snackbarMessage = context.getString(R.string.race_change_cannot_afford)) }
                PrestigeActionResult.COOLDOWN -> {
                    val remaining = (uiState.value.raceLastChangedAt +
                        PlayerRepository.RACE_CHANGE_COOLDOWN_MS - System.currentTimeMillis()).coerceAtLeast(0L)
                    _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(
                        R.string.race_change_cooldown_wait, remaining.formatDurationMs(context))) }
                }
                else -> {}
            }
        }
    }

    /** Race -> skills with race-locked prestige branches, for the appearance sheet. */
    val raceProficiencies: Map<String, List<String>> by lazy {
        PrestigeBoosts.raceProficiencies(gameData.prestigeTrees)
    }

    fun equipTitle(id: String?) {
        viewModelScope.launch { titleRepo.equipTitle(id) }
    }

    fun snackbarConsumed() = _extra.update { it.copy(snackbarMessage = null) }

    val allEquipment: Map<String, EquipmentData> get() = gameData.equipment
    val allPets: Map<String, PetData> get() = gameData.pets
    val cookingRecipes: Map<String, CookingRecipe> get() = gameData.cookingRecipes
    val foodHealValues: Map<String, Int> get() = gameData.foodHealValues
    val allSkillingDungeons: Map<String, SkillingDungeonData> get() = gameData.skillingDungeons
    val smithingRecipes: Map<String, SmithingRecipe> get() = gameData.smithingRecipes
    val fletchingRecipes: Map<String, FletchingRecipe> get() = gameData.fletchingRecipes
    val craftingRecipes: Map<String, CraftingRecipe> get() = gameData.craftingRecipes
    val herbloreRecipes: Map<String, HerbloreRecipe> get() = gameData.herbloreRecipes
    val ores: Map<String, OreData> get() = gameData.ores
    val trees: Map<String, TreeData> get() = gameData.trees
    val fish: Map<String, FishData> get() = gameData.fish
    val logs: Map<String, LogData> get() = gameData.logs
    val runes: Map<String, RuneData> get() = gameData.runes
    val crops: Map<String, CropData> get() = gameData.crops
    val tradeRoutes: List<TradeRouteData> get() = gameData.tradeRoutes
    val slayerTaskData: Map<String, SlayerTaskData> get() = gameData.slayerTasks
    val bones: Map<String, BoneData> get() = gameData.bones
    val agilityCourses: Map<String, AgilityCourseData> get() = gameData.agilityCourses
    val thievingNpcs: Map<String, ThievingNpcData> get() = gameData.thievingNpcs
    val constructionRecipes: Map<String, ConstructionRecipe> get() = gameData.constructionRecipes
    val enchantingRecipes: Map<String, com.fantasyidler.data.json.EnchantingRecipe> get() = gameData.enchantingRecipes

    fun categoryFor(key: String): InventoryCategory {
        val equip = gameData.equipment[key]
        if (equip != null) return when (equip.slot) {
            EquipSlot.WEAPON -> InventoryCategory.WEAPONS
            EquipSlot.PICKAXE, EquipSlot.AXE, EquipSlot.FISHING_ROD, EquipSlot.HOE,
            EquipSlot.HAMMER, EquipSlot.TINDERBOX, EquipSlot.GRAPPLING_HOOK, EquipSlot.FRYING_PAN,
            EquipSlot.LOCKPICK -> InventoryCategory.TOOLS
            else -> InventoryCategory.ARMOUR
        }
        if (key in gameData.foodHealValues)  return InventoryCategory.FOOD
        if (key in gameData.potionEffects)   return InventoryCategory.POTIONS
        if (key.endsWith("_arrow"))          return InventoryCategory.AMMUNITION
        if (key in gameData.ores || key in gameData.gems || key.endsWith("_bar"))
                                             return InventoryCategory.ORES
        if (key in constructionItemKeys)     return InventoryCategory.CONSTRUCTION
        if (key.startsWith("raw_"))          return InventoryCategory.RAW_FOOD
        if (key.endsWith("_seed") || key in cropProduceKeys)
                                             return InventoryCategory.SEEDS
        if (key in gameData.logs || key in gameData.bones || key in gameData.runes ||
            key == "rune_essence" || key.endsWith("_ashes") || key == "ashes" ||
            key.endsWith("_herb") || key in craftingMaterialKeys
        ) return InventoryCategory.MATERIALS
        return InventoryCategory.OTHER
    }

    /** Hides, wool, silk and cloth: Crafting inputs and the tanned or spun materials made from them. */
    private val craftingMaterialKeys: Set<String> by lazy {
        gameData.craftingRecipes.values.flatMap { it.materials.keys }.toSet() +
            gameData.craftingRecipes.filterValues { it.type == "material" }.keys
    }

    private val constructionItemKeys: Set<String> by lazy {
        val keys = mutableSetOf<String>()
        gameData.constructionRecipes.forEach { (outputKey, recipe) ->
            keys.add(outputKey)
            keys.addAll(recipe.materials.keys)
        }
        keys
    }

    private val cropProduceKeys: Set<String> by lazy {
        gameData.crops.keys.toSet()
    }

    fun debugAddXp(skill: String, xp: Long) {
        viewModelScope.launch {
            val key = skill.trim()
            if (key.isEmpty() || xp <= 0) return@launch

            if (key !in Skills.ALL) {
                _extra.update { it.copy(snackbarMessage = "$key not found") }
                return@launch
            }

            playerRepo.applySessionResults(key, xp, emptyMap())
            val name = GameStrings.skillName(context.withAppLocale(), key)
            _extra.update { it.copy(snackbarMessage = "$xp XP added to $name") }
        }
    }

    fun debugSetXp(skill: String, xp: Long) {
        viewModelScope.launch {
            val key = skill.trim()
            if (key.isEmpty() || xp <= 0) return@launch

            if (key !in Skills.ALL) {
                _extra.update { it.copy(snackbarMessage = "$key not found") }
                return@launch
            }

            val currXp = playerRepo.getSkillXp()[key] ?: 0L
            if (currXp > xp) {
                playerRepo.deductSkillXp(key, currXp - xp)
            } else {
                playerRepo.debugAddSkillXp(key, xp - currXp)
            }
            val name = GameStrings.skillName(context.withAppLocale(), key)
            _extra.update { it.copy(snackbarMessage = "Set $name XP to $xp") }
        }
    }

    fun debugRemoveXp(skill: String, xp: Long) {
        viewModelScope.launch {
            val key = skill.trim()
            if (key.isEmpty() || xp <= 0) return@launch

            if (key !in Skills.ALL) {
                _extra.update { it.copy(snackbarMessage = "$key not found") }
                return@launch
            }

            playerRepo.deductSkillXp(key, xp)
            val name = GameStrings.skillName(context.withAppLocale(), key)
            _extra.update { it.copy(snackbarMessage = "Removed up to $xp XP from $name") }
        }
    }

    fun debugAddItem(itemId: String, amount: Int) {
        viewModelScope.launch {
            val key = itemId.trim()
            if (key.isEmpty() || amount <= 0) return@launch

            if (!isKnownItemId(key)) {
                _extra.update { it.copy(snackbarMessage = "$key not found") }
                return@launch
            }

            playerRepo.addItem(key, amount)
            val name = GameStrings.itemName(context.withAppLocale(), key)
            _extra.update { it.copy(snackbarMessage = "$amount $name added") }
        }
    }

    fun debugSetItem(itemId: String, amount: Int) {
        viewModelScope.launch {
            val key = itemId.trim()
            if (key.isEmpty() || amount <= 0) return@launch

            if (!isKnownItemId(key)) {
                _extra.update { it.copy(snackbarMessage = "$key not found") }
                return@launch
            }

            val currAmount = playerRepo.getInventory()[itemId] ?: 0
            if (currAmount > amount) {
                playerRepo.sellItem(key, currAmount - amount, 0)
            } else {
                playerRepo.addItem(key, amount - currAmount)
            }
            val name = GameStrings.itemName(context.withAppLocale(), key)
            _extra.update { it.copy(snackbarMessage = "Set $name to $amount") }
        }
    }

    fun debugRemoveItem(itemId: String, amount: Int) {
        viewModelScope.launch {
            val key = itemId.trim()
            if (key.isEmpty() || amount <= 0) return@launch

            if (!isKnownItemId(key)) {
                _extra.update { it.copy(snackbarMessage = "$key not found") }
                return@launch
            }

            if (playerRepo.sellItem(key, amount, 0)) {
                val name = GameStrings.itemName(context.withAppLocale(), key)
                _extra.update { it.copy(snackbarMessage = "$amount $name removed") }
            } else {
                val name = GameStrings.itemName(context.withAppLocale(), key)
                _extra.update { it.copy(snackbarMessage = "Not enough $name to remove $amount items") }
            }
        }
    }

    private fun isKnownItemId(itemId: String): Boolean {
        val localeCtx = context.withAppLocale()
        return localeCtx.stringByName("item_${itemId}_name") != null ||
            localeCtx.stringByName("crop_${itemId}_name") != null ||
            itemId in gameData.usefulItemKeys
    }
}

enum class InventoryCategory {
    WEAPONS, ARMOUR, TOOLS, FOOD, RAW_FOOD, POTIONS, AMMUNITION, ORES, CONSTRUCTION, SEEDS, MATERIALS, OTHER
}
