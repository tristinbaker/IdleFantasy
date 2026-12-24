package com.fantasyidler.repository

import android.content.Context
import com.fantasyidler.data.json.BlessingData
import com.fantasyidler.data.model.MainStory
import com.fantasyidler.data.json.BoneData
import com.fantasyidler.data.json.PetArenaData
import com.fantasyidler.data.json.SiegeData
import com.fantasyidler.data.json.SlayerTaskData
import com.fantasyidler.data.json.CropData
import com.fantasyidler.data.json.BossData
import com.fantasyidler.data.json.MercenaryData
import com.fantasyidler.data.json.CookingRecipe
import com.fantasyidler.data.json.CraftingRecipe
import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.SkillingDungeonData
import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.json.FletchingRecipe
import com.fantasyidler.data.json.AgilityCourseData
import com.fantasyidler.data.json.FishData
import com.fantasyidler.data.json.GatheringSkillData
import com.fantasyidler.data.json.GemData
import com.fantasyidler.data.json.HerbloreRecipe
import com.fantasyidler.data.json.LogData
import com.fantasyidler.data.json.MarketplaceJson
import com.fantasyidler.data.json.OreData
import com.fantasyidler.data.json.PetData
import com.fantasyidler.data.json.PrestigeSkillTreeData
import com.fantasyidler.data.json.DailyQuestTemplate
import com.fantasyidler.data.json.WeeklyQuestTemplate
import com.fantasyidler.data.json.GuildDailyTemplate
import com.fantasyidler.data.json.GuildQuestData
import com.fantasyidler.data.json.QuestData
import com.fantasyidler.data.json.RuneData
import com.fantasyidler.data.json.SkillData
import com.fantasyidler.data.json.SmithingRecipe
import com.fantasyidler.data.json.ConstructionRecipe
import com.fantasyidler.data.json.EnchantingRecipe
import com.fantasyidler.data.model.ActiveEnchantBonuses
import com.fantasyidler.data.model.EnchantLine
import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.data.model.Tempering
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.json.HouseTilesData
import com.fantasyidler.data.json.SeasonalEventData
import com.fantasyidler.data.json.ThemeData
import com.fantasyidler.data.json.ThievingNpcData
import com.fantasyidler.data.json.SpellData
import com.fantasyidler.data.json.TownBuildingData
import com.fantasyidler.data.json.TradeRouteData
import com.fantasyidler.data.json.TreeData
import com.fantasyidler.util.GameStrings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads and caches static game data from the JSON files in assets/data/.
 *
 * All loaders are lazy — data is parsed on first access and retained for
 * the lifetime of the singleton.  The raw [loadAsset] helper is also
 * available for one-off reads.
 *
 * Data flow:
 *   assets/data/[name].json  ->  GameDataRepository (in-memory cache)  ->  ViewModels
 */
@Singleton
class GameDataRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
) {

    // ------------------------------------------------------------------ helpers

    /** Read a raw asset file and return its text content. */
    fun loadAsset(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private inline fun <reified T> asset(path: String): T =
        json.decodeFromString<T>(loadAsset(path))

    // ------------------------------------------------------------------ slayer

    val slayerTasks: Map<String, SlayerTaskData> by lazy {
        asset("data/slayer_tasks.json")
    }

    // ------------------------------------------------------------------ enemies

    val enemies: Map<String, EnemyData> by lazy {
        asset("data/enemies.json")
    }

    /** Hard Mode enemies (assets/data/enemies_hard.json). Kept out of [enemies] so the
     *  Bestiary, quests and every enemy listing stay as they are. */
    val hardEnemies: Map<String, EnemyData> by lazy {
        asset("data/enemies_hard.json")
    }

    /** Every enemy a combat session can fight, for simulations and replays by key. */
    val combatEnemies: Map<String, EnemyData> by lazy { enemies + hardEnemies }

    /** Maps each enemy key to the dungeon display names it appears in. */
    val enemyLocations: Map<String, List<String>> by lazy {
        val map = mutableMapOf<String, MutableList<String>>()
        dungeons.values.forEach { dungeon ->
            dungeon.enemySpawns.forEach { spawn ->
                map.getOrPut(spawn.enemy) { mutableListOf() }.add(GameStrings.dungeonName(context, dungeon.name))
            }
        }
        map.mapValues { (_, v) -> v.sorted() }
    }

    // ------------------------------------------------------------------ dungeons

    /** All dungeon files in assets/data/dungeons/, keyed by dungeon name. */
    val dungeons: Map<String, DungeonData> by lazy {
        context.assets.list("data/dungeons")
            .orEmpty()
            .filter { it.endsWith(".json") }
            .associate { filename ->
                val data = asset<DungeonData>("data/dungeons/$filename")
                data.name to data
            }
    }

    /** Hard Mode dungeons (assets/data/dungeons_hard/), keyed by name. Kept out of [dungeons]
     *  so normal dungeon lists, workers and achievements never see them. */
    val hardDungeons: Map<String, DungeonData> by lazy {
        context.assets.list("data/dungeons_hard")
            .orEmpty()
            .filter { it.endsWith(".json") }
            .associate { filename ->
                val data = asset<DungeonData>("data/dungeons_hard/$filename")
                data.name to data
            }
    }

    /** A normal or Hard dungeon by key, for starting, simulating and collecting sessions. */
    fun combatDungeon(key: String): DungeonData? = dungeons[key] ?: hardDungeons[key]

    /** All skilling dungeon files in assets/data/skilling_dungeons/, keyed by dungeon name. */
    val skillingDungeons: Map<String, SkillingDungeonData> by lazy {
        context.assets.list("data/skilling_dungeons")
            .orEmpty()
            .filter { it.endsWith(".json") }
            .associate { filename ->
                val data = asset<SkillingDungeonData>("data/skilling_dungeons/$filename")
                data.name to data
            }
    }

    /** Combat dungeon keys that are only accessible after completing an expedition (unlocked via skillingDungeons). */
    val expeditionLockedDungeons: Set<String> by lazy {
        skillingDungeons.values.mapNotNull { it.unlockDungeon }.toSet()
    }

    // ------------------------------------------------------------------ quests

    val quests: Map<String, QuestData> by lazy {
        asset("data/quests.json")
    }

    val dailyQuestPool: List<DailyQuestTemplate> by lazy {
        asset("data/daily_quests.json")
    }

    val weeklyQuestPool: List<WeeklyQuestTemplate> by lazy {
        asset("data/weekly_quests.json")
    }

    val guildQuests: Map<String, GuildQuestData> by lazy {
        asset("data/guild_quests.json")
    }

    val guildDailyPool: List<GuildDailyTemplate> by lazy {
        asset("data/guild_daily_quests.json")
    }

    // ------------------------------------------------------------------ seasonal events

    /** Yearly event templates keyed by series; [SeasonalCalendar] stamps out each year's dated run. */
    val seasonalEvents: Map<String, SeasonalEventData> by lazy {
        asset("data/seasonal_events.json")
    }

    /** The dated run for a "<series>_<year>" id, or null if its series is unknown. */
    fun seasonalEventRun(eventId: String): SeasonalEventData? =
        SeasonalCalendar.byId(seasonalEvents, eventId)

    // ------------------------------------------------------------------ skills

    /** All skill JSON files in assets/data/skills/, keyed by skill name. */
    val skills: Map<String, SkillData> by lazy {
        context.assets.list("data/skills")
            .orEmpty()
            .filter { it.endsWith(".json") }
            .associate { filename ->
                val data = asset<SkillData>("data/skills/$filename")
                data.name to data
            }
    }

    // ------------------------------------------------------------------ pets

    val pets: Map<String, PetData> by lazy {
        asset("data/pets.json")
    }

    val petArena: PetArenaData by lazy {
        asset("data/pet_arena.json")
    }

    // ------------------------------------------------------------------ town sieges

    val siege: SiegeData by lazy {
        asset("data/siege.json")
    }

    // ------------------------------------------------------------------ bosses

    val bosses: Map<String, BossData> by lazy {
        asset("data/raid_bosses.json")
    }

    /** Hard Mode Awakened bosses (raid_bosses_awakened.json). Kept out of [bosses] so boss
     *  lists, quests and Godslayer stay as they are. */
    val awakenedBosses: Map<String, BossData> by lazy {
        asset("data/raid_bosses_awakened.json")
    }

    /** A normal or Awakened boss by key, for starting, simulating and collecting fights. */
    fun combatBoss(key: String): BossData? = bosses[key] ?: awakenedBosses[key]

    val mercenaries: List<MercenaryData> by lazy {
        asset("data/mercenaries.json")
    }

    // ------------------------------------------------------------------ bones (prayer)

    val bones: Map<String, BoneData> by lazy {
        asset("data/bones.json")
    }

    val runes: Map<String, RuneData> by lazy {
        asset("data/runes.json")
    }

    val blessings: List<BlessingData> by lazy {
        asset("data/blessings.json")
    }

    // ------------------------------------------------------------------ equipment

    /** Gear exactly as equipment.json defines it, before the active save's enchants. */
    val baseEquipment: Map<String, EquipmentData> by lazy {
        asset("data/equipment.json")
    }

    @Volatile private var enchantedEquipment: Map<String, EquipmentData>? = null
    @Volatile private var enchantSyncKey: Int = 0

    /**
     * Gear stats for the active save, enchants included. Every stat, tool-efficiency and
     * display path reads this, so enchants reach fights, sessions and screens without
     * each call site knowing about them. [baseEquipment] holds the unenchanted values.
     */
    val equipment: Map<String, EquipmentData>
        get() = enchantedEquipment ?: baseEquipment

    /** Worn-gear enchant totals (HP, ammo saving, tool XP) for the active save. */
    @Volatile var activeEnchants: ActiveEnchantBonuses = ActiveEnchantBonuses()
        private set

    /** Minutes Nullwing takes off the active save's player sessions (0 when not owned). */
    @Volatile var petSessionMinutesOff: Double = 0.0

    /**
     * Rebuilds [equipment] and [activeEnchants] when the save's enchants, Tempers or worn gear
     * change. Tempers apply first, so enchant percentages multiply the Tempered stats.
     */
    fun syncEnchants(
        enchantments: Map<String, List<EnchantLine>>,
        equipped: Map<String, String?>,
        tempers: Map<String, Int> = emptyMap(),
        sockets: Map<String, String> = emptyMap(),
    ) {
        val key = 31 * (31 * (31 * enchantments.hashCode() + tempers.hashCode()) + sockets.hashCode()) + equipped.hashCode()
        val modified = enchantments.isNotEmpty() || tempers.isNotEmpty() || sockets.isNotEmpty()
        if (key == enchantSyncKey && (!modified || enchantedEquipment != null)) return
        // Base, then Tempering, then enchants (which multiply the Tempered stats), then flat gems.
        enchantedEquipment = if (!modified) null else {
            val enchanted = Enchanting.applyAll(Tempering.applyAll(baseEquipment, tempers), enchantments)
            if (sockets.isEmpty()) enchanted
            else enchanted + sockets.mapNotNull { (item, gem) -> enchanted[item]?.let { item to HardMode.withGem(it, gem) } }
        }
        // Opal's HP counts in worn armor, the same slots Vitality enchants count in.
        val opalHp = equipped.filterKeys { it in EquipSlot.ARMOR_SLOTS }.values.filterNotNull().distinct()
            .sumOf { item -> sockets[item]?.let(HardMode::gem)?.takeIf { it.stat == "hp" }?.amount ?: 0 }
        activeEnchants = Enchanting.activeBonuses(equipped, enchantments, baseEquipment)
            .let { if (opalHp > 0) it.copy(hpLevels = it.hpLevels + opalHp) else it }
        enchantSyncKey = key
    }
    
    // ------------------------------------------------------------------ items

    val itemsJson: Map<String, List<String>> by lazy {
        asset("data/items.json")
    }

    // ------------------------------------------------------------------ recipes

    val smithingRecipes: Map<String, SmithingRecipe> by lazy {
        asset("data/recipes/smithing.json")
    }

    val cookingRecipes: Map<String, CookingRecipe> by lazy {
        asset("data/recipes/cooking.json")
    }

    /**
     * Fishing level needed to catch the raw input of cooking recipe [target]; 1 when the
     * input isn't a fish (farm meats). Cooking quests must not ask for fish the player
     * can't catch yet (issue #1573).
     */
    fun fishingLevelForCooking(target: String): Int {
        val raw = cookingRecipes[target]?.rawItem ?: return 1
        return fish[raw]?.levelRequired ?: 1
    }

    val fletchingRecipes: Map<String, FletchingRecipe> by lazy {
        asset("data/recipes/fletching.json")
    }

    val craftingRecipes: Map<String, CraftingRecipe> by lazy {
        asset("data/recipes/crafting.json")
    }

    val herbloreRecipes: Map<String, HerbloreRecipe> by lazy {
        asset("data/recipes/herblore.json")
    }

    val constructionRecipes: Map<String, ConstructionRecipe> by lazy {
        asset("data/recipes/construction.json")
    }

    /** Enchantment scrolls in tier order, Minor first. */
    val enchantingRecipes: Map<String, EnchantingRecipe> by lazy {
        asset("data/recipes/enchanting.json")
    }

    val thievingNpcs: Map<String, ThievingNpcData> by lazy {
        asset<List<ThievingNpcData>>("data/thieving_npcs.json").associateBy { it.key }
    }

    /** Potion key → map of stat name → flat bonus value. Includes enhanced_* variants at 2× base. */
    val potionEffects: Map<String, Map<String, Int>> by lazy {
        val base = herbloreRecipes.mapValues { (_, recipe) -> recipe.effects }
        val enhanced = herbloreRecipes.mapValues { (_, recipe) ->
            recipe.effects.mapValues { (_, v) -> (v * 2.0).toInt().coerceAtLeast(v + 1) }
        }.mapKeys { (key, _) -> "enhanced_$key" }
        base + enhanced
    }

    // ------------------------------------------------------------------ marketplace

    val marketplace: MarketplaceJson by lazy {
        asset("data/marketplace.json")
    }

    // ------------------------------------------------------------------ building tiers

    val townBuildings: Map<String, TownBuildingData> by lazy {
        asset("data/buildings.json")
    }

    val houseTiles: HouseTilesData by lazy {
        asset("data/house_tiles.json")
    }

    // ------------------------------------------------------------------ gathering activities

    /** All mineable ores, keyed by ore key (e.g. "iron_ore"). */
    val ores: Map<String, OreData> by lazy {
        asset("data/ores.json")
    }

    /** All choppable trees, keyed by tree key (e.g. "oak_tree"). */
    val trees: Map<String, TreeData> by lazy {
        asset("data/trees.json")
    }

    /** Gem bonus drop table for mining. */
    val gems: Map<String, GemData> by lazy {
        asset("data/gems.json")
    }

    /** All catchable fish, keyed by item key (e.g. "raw_shrimp"). */
    val fish: Map<String, FishData> by lazy {
        asset("data/fish.json")
    }

    val fishingSkillData: GatheringSkillData by lazy {
        asset("data/skills/fishing.json")
    }

    val firemakingSkillData: GatheringSkillData by lazy {
        asset("data/skills/firemaking.json")
    }

    val runecraftingSkillData: GatheringSkillData by lazy {
        asset("data/skills/runecrafting.json")
    }

    // ------------------------------------------------------------------ agility

    val agilityCourses: Map<String, AgilityCourseData> by lazy {
        asset("data/agility_courses.json")
    }

    // ------------------------------------------------------------------ logs

    val logs: Map<String, LogData> by lazy {
        asset("data/logs.json")
    }

    // ------------------------------------------------------------------ spells

    val spells: Map<String, SpellData> by lazy {
        val raw: Map<String, SpellData> = asset("data/spells.json")
        raw.mapValues { (key, spell) -> spell.copy(name = key) }
    }

    // ------------------------------------------------------------------ farming

    val crops: Map<String, CropData> by lazy {
        asset("data/crops.json")
    }

    // ------------------------------------------------------------------ food

    /** Maps cooked-item key → HP healed per eat (from cooking recipes). */
    val foodHealValues: Map<String, Int> by lazy {
        // Pet treats are cooked but heal nothing, so they never count as food.
        cookingRecipes.values.filter { it.healingValue > 0 }.associate { it.cookedItem to it.healingValue }
    }

    // ------------------------------------------------------------------ trade routes (mercantile)

    val tradeRoutes: List<TradeRouteData> by lazy {
        context.assets.list("data/trade_routes")
            .orEmpty()
            .filter { it.endsWith(".json") }
            .map { filename -> asset<TradeRouteData>("data/trade_routes/$filename") }
            .sortedBy { it.levelRequired }
    }

    // ------------------------------------------------------------------ prestige trees

    /** Prestige skill trees keyed by skill name (assets/data/prestige_paths.json). */
    val prestigeTrees: Map<String, PrestigeSkillTreeData> by lazy {
        asset<List<PrestigeSkillTreeData>>("data/prestige_paths.json").associateBy { it.skill }
    }

    // ------------------------------------------------------------------ official themes

    val officialThemes: Map<String, ThemeData> by lazy {
        asset("data/official_themes.json")
    }

    // ------------------------------------------------------------------ sell helpers

    /**
     * Set of all item keys that have a gameplay use (equipment, food, raw materials,
     * recipe inputs/outputs, bones, currencies, quest-collect targets).
     * Items NOT in this set are considered junk and can be sold in bulk.
     */
    val usefulItemKeys: Set<String> by lazy {
        buildSet {
            addAll(equipment.keys)
            cookingRecipes.values.forEach { r -> add(r.rawItem); add(r.cookedItem) }
            smithingRecipes.forEach { (k, r) -> add(k); addAll(r.materials.keys) }
            fletchingRecipes.forEach { (k, r) -> add(k); addAll(r.materials.keys) }
            craftingRecipes.forEach { (k, r) -> add(k); addAll(r.materials.keys) }
            constructionRecipes.forEach { (k, r) -> add(k); addAll(r.materials.keys) }
            enchantingRecipes.forEach { (k, r) -> add(k); addAll(r.materials.keys) }
            addAll(ores.keys)
            addAll(gems.keys)
            addAll(logs.keys)
            addAll(bones.keys)
            add("coins")
            add("rune_essence")
            add("carnival_ticket")
            add("race_change_token")
            add("ancient_treasure")
            addAll(runes.keys)
            // Quest collect targets should not be auto-sold
            quests.values.filter { it.type == "collect" }.forEach { add(it.target) }
            // Herblore: protect both ingredients (including junk secondaries), potions, and enhanced variants
            herbloreRecipes.forEach { (key, r) -> add(key); add("enhanced_$key"); addAll(r.materials.keys) }
            // Farming: protect seeds and harvested produce (used in farming-guild daily requests)
            addAll(crops.values.map { it.seedName })
            addAll(crops.values.map { it.id })
            // Marketplace items not in equipment.json
            addAll(marketplace.values.flatMap { it.items.keys })
            // All elder materials
            addAll(itemsJson["elder_materials"].orEmpty())
            addAll(itemsJson["hard_mode_materials"].orEmpty())
            // Main story keepsakes are never junk
            addAll(MainStory.KEEPSAKES)
        }
    }
}
