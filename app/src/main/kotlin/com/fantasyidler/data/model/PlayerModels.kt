package com.fantasyidler.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------
// Deserialised sub-models stored inside Player's JSON columns
// ---------------------------------------------------------------------------

/**
 * A saved combat loadout. [equipped] holds every combat slot (weapons and armor) at save
 * time, null meaning the slot was empty. Loading skips gear no longer owned or not yet
 * equippable and leaves that slot as it is.
 */
@Serializable
data class GearPreset(
    val name: String,
    val equipped: Map<String, String?> = emptyMap(),
    @SerialName("weapon_slot") val activeWeaponSlot: String? = null,
    @SerialName("arrow") val arrowKey: String? = null,
    @SerialName("spell") val spellName: String? = null,
) {
    companion object {
        const val MAX_PRESETS = 10
        const val MAX_NAME_LENGTH = 24
    }
}

/** Gear sell protection treats as in use: per-style remembered armor plus saved gear loadouts. */
fun PlayerFlags.sellProtectedLoadouts(): Map<String, Map<String, String?>> =
    if (gearPresets.isEmpty()) armorLoadouts
    else armorLoadouts + gearPresets.mapIndexed { i, preset -> "preset_$i" to preset.equipped }

@Serializable
data class PlayerFlags(
    @SerialName("current_hp") val currentHp: Int = 10,
    @SerialName("equipped_food") val equippedFood: Map<String, Int> = emptyMap(),
    @SerialName("equipped_arrows") val equippedArrows: String? = null,
    @SerialName("equipped_runes") val equippedRunes: String? = null,
    @SerialName("active_spell") val activeSpell: String? = null,
    @SerialName("active_weapon_slot") val activeWeaponSlot: String? = null,
    /**
     * Per-combat-style armor memory, auto-recorded every time gear is equipped/unequipped while
     * that style is active (mirrors how each style already remembers its own weapon slot).
     * Outer key = "attack"/"strength"/"ranged"/"magic". Inner key = an EquipSlot.ARMOR_SLOTS
     * constant. Inner value: key absent = never used this slot in this style yet (leave whatever
     * is currently equipped alone); key present with null = this style uses nothing in this slot;
     * key present with an item key = equip it on switch (if still owned + level met).
     */
    @SerialName("armor_loadouts") val armorLoadouts: Map<String, Map<String, String?>> = emptyMap(),
    /** Arrow remembered for the ranged style, auto-recorded/restored the same way as armorLoadouts. */
    @SerialName("ranged_loadout_arrow_key") val rangedLoadoutArrowKey: String? = null,
    /** Spell remembered for the magic style, auto-recorded/restored the same way as armorLoadouts. */
    @SerialName("magic_loadout_spell_name") val magicLoadoutSpellName: String? = null,
    /** Named combat gear loadouts the player saved on the Gear tab, in display order. */
    @SerialName("gear_presets") val gearPresets: List<GearPreset> = emptyList(),
    /** Global "start eating" threshold as % of max HP. Default 50 preserves the prior hardcoded behavior. */
    @SerialName("food_eat_threshold_pct") val foodEatThresholdPct: Int = 50,
    @SerialName("food_eat_order") val foodEatOrder: String = "descending",
    /** Heirloom item key -> accumulated item XP (capped at the level-99 threshold). Never reset by prestige. */
    @SerialName("heirloom_xp") val heirloomXp: Map<String, Long> = emptyMap(),
    /** Enchanting (2.3.0): item key -> its enchant lines. Every copy of an item type shares them. */
    @SerialName("enchantments") val enchantments: Map<String, List<EnchantLine>> = emptyMap(),
    /** A rolled enchant waiting for Keep new / Keep old (the scroll is already spent). */
    @SerialName("pending_enchant") val pendingEnchant: PendingEnchant? = null,
    /** Session id -> (skill -> heirloom item key) captured at session start, so heirloom XP goes
     * to the gear that actually ran the session rather than whatever is equipped at collection. */
    @SerialName("heirloom_mirror_targets") val heirloomMirrorTargets: Map<String, Map<String, String>> = emptyMap(),
    @SerialName("battery_prompt_shown") val batteryPromptShown: Boolean = false,
    /** Epoch ms when the 2× XP boost expires; 0 = not active. */
    @SerialName("xp_boost_expires_at") val xpBoostExpiresAt: Long = 0L,
    /** Epoch ms of the most recent 2× XP boost purchase; gates one purchase per weekly reset. */
    @SerialName("xp_boost_last_purchase_at") val xpBoostLastPurchaseAt: Long = 0L,
    @SerialName("character_name") val characterName: String = "",
    @SerialName("character_gender") val characterGender: String = "",
    @SerialName("character_race") val characterRace: String = "",
    /** False until the player completes or skips the character setup prompt. */
    @SerialName("character_setup_done") val characterSetupDone: Boolean = false,
    /** Skin tone index (1-9; valid range depends on race). */
    @SerialName("character_skin_tone") val characterSkinTone: Int = 1,
    /** Hair style index (1-10; 0 = bald/no hair). */
    @SerialName("character_hair_style") val characterHairStyle: Int = 1,
    /** Hair colour letter (a-k). */
    @SerialName("character_hair_color") val characterHairColor: String = "a",
    /** Eye style index (1-12). */
    @SerialName("character_eye_style") val characterEyeStyle: Int = 1,
    /** Beard style index (1-3; 0 = none). */
    @SerialName("character_beard_style") val characterBeardStyle: Int = 0,
    /** Beard colour letter (a-k). */
    @SerialName("character_beard_color") val characterBeardColor: String = "a",
    /** Up to 3 queued sessions to auto-start after the current one completes. */
    @SerialName("session_queue") val sessionQueue: List<QueuedAction> = emptyList(),
    /** 1-based index of the boss fight currently running within a multi-fight repeat request. 0 = not repeating. */
    @SerialName("active_boss_repeat_index") val activeBossRepeatIndex: Int = 0,
    /** Total fights requested for the current boss repeat run. */
    @SerialName("active_boss_repeat_total") val activeBossRepeatTotal: Int = 0,
    /** Frozen loadout/action re-queued after each fight in a boss repeat run. */
    @SerialName("active_boss_repeat_snapshot") val activeBossRepeatSnapshot: QueuedAction? = null,
    /** 1-based index of the dungeon run currently running within a multi-run repeat request. 0 = not repeating. */
    @SerialName("active_dungeon_repeat_index") val activeDungeonRepeatIndex: Int = 0,
    /** Total runs requested for the current dungeon repeat run. */
    @SerialName("active_dungeon_repeat_total") val activeDungeonRepeatTotal: Int = 0,
    /** Frozen loadout/action re-queued after each run in a dungeon repeat run. */
    @SerialName("active_dungeon_repeat_snapshot") val activeDungeonRepeatSnapshot: QueuedAction? = null,
    @SerialName("last_seen_version_code") val lastSeenVersionCode: Int = 0,
    /** "dark" | "light" | "system". Defaults to "dark" to preserve existing behaviour. */
    @SerialName("theme_preference") val themePreference: String = "dark",
    /** Number of completed runs per dungeon/boss key. */
    @SerialName("dungeon_runs") val dungeonRuns: Map<String, Int> = emptyMap(),
    /** App-wide font scale multiplier: 1.0 = Normal, 1.25 = Large, 1.5 = Huge. */
    @SerialName("font_scale") val fontScale: Float = 1.0f,
    /** IDs of the 3 active daily quest templates for today. */
    @SerialName("daily_quest_ids") val dailyQuestIds: List<String> = emptyList(),
    /** Progress map: templateId -> count accumulated today. */
    @SerialName("daily_quest_progress") val dailyQuestProgress: Map<String, Int> = emptyMap(),
    /** Template IDs whose reward has already been claimed today. */
    @SerialName("daily_quest_claimed") val dailyQuestClaimed: List<String> = emptyList(),
    /** Epoch ms when today's daily quests were generated (used to detect 6am rollover). */
    @SerialName("daily_quest_generated_at") val dailyQuestGeneratedAt: Long = 0L,
    /** Epoch ms of the next daily reset, frozen at generation time so a later device-timezone
     *  change can't shift it and trigger an early/instant reset. 0 = not yet set (always refresh). */
    @SerialName("daily_quest_next_reset_at") val dailyQuestNextResetAt: Long = 0L,

    /** IDs of the 5 active weekly challenge template IDs. */
    @SerialName("weekly_quest_ids") val weeklyQuestIds: List<String> = emptyList(),
    /** Progress map: templateId → count accumulated this week. */
    @SerialName("weekly_quest_progress") val weeklyQuestProgress: Map<String, Int> = emptyMap(),
    /** Template IDs whose individual reward has been claimed. */
    @SerialName("weekly_quest_claimed") val weeklyQuestClaimed: List<String> = emptyList(),
    /** Epoch ms when the current weekly set was generated (used to detect Monday 6am rollover). */
    @SerialName("weekly_quest_generated_at") val weeklyQuestGeneratedAt: Long = 0L,
    /** Epoch ms of the next weekly reset, frozen at generation time; see [dailyQuestNextResetAt]. */
    @SerialName("weekly_quest_next_reset_at") val weeklyQuestNextResetAt: Long = 0L,
    /** True if the full weekly bonus chest has been claimed this week. */
    @SerialName("weekly_bonus_claimed") val weeklyBonusClaimed: Boolean = false,
    /** Consecutive weekly bonus claims without a Divine gear drop; resets to 0 on a drop. */
    @SerialName("divine_pity_misses") val divinePityMisses: Int = 0,
    /** Claimed dailies since the last Dwarven gear drop; each narrows the drop odds by 2 (1/100, 1/98, ...). */
    @SerialName("dwarven_pity_claims") val dwarvenPityClaims: Int = 0,
    /** Local-time hour (0-23) at which dailies, guild dailies, and weeklies reset. */
    @SerialName("daily_reset_hour") val dailyResetHour: Int = 6,

    /** Currently hired worker, or null if none. */
    @SerialName("hired_worker") val hiredWorker: HiredWorker? = null,
    /** Second worker slot (Apprentice / Journeyman / Master), or null if none. */
    @SerialName("hired_worker_2") val hiredWorker2: HiredWorker? = null,
    /** Raid mercenaries under contract (up to 3); expired entries are pruned lazily. */
    @SerialName("hired_mercenaries") val hiredMercenaries: List<HiredMercenary> = emptyList(),
    /** Persists the "hide completed quests" toggle across sessions. */
    @SerialName("hide_completed_quests") val hideCompletedQuests: Boolean = false,
    /** Last-visited Carnival tab index (0=Idle, 1=Active, 2=Prize Shop). */
    @SerialName("carnival_tab") val carnivalTab: Int = 0,
    /** Guild dailies completed this tier: "guild:tier" -> count (guild level is derived from this + step quests). */
    @SerialName("guild_daily_tier_counts") val guildDailyTierCounts: Map<String, Int> = emptyMap(),
    /** Legacy guild reputation totals, no longer written. Kept only so [GuildRepository.migrateLegacyGuildReputation] can back-fill [guildDailyTierCounts] once for existing saves without losing earned guild rank. */
    @SerialName("guild_reputation") val guildReputation: Map<String, Long> = emptyMap(),
    /** Whether [GuildRepository.migrateLegacyGuildReputation] has already run for this save. */
    @SerialName("guild_daily_migration_done") val guildDailyMigrationDone: Boolean = false,
    /** IDs of today's active guild daily request templates. */
    @SerialName("guild_daily_ids") val guildDailyIds: List<String> = emptyList(),
    /** Progress map: templateId → count accumulated today. */
    @SerialName("guild_daily_progress") val guildDailyProgress: Map<String, Int> = emptyMap(),
    /** Template IDs whose reward has already been claimed today. */
    @SerialName("guild_daily_claimed") val guildDailyClaimed: List<String> = emptyList(),
    /** Epoch ms when today's guild dailies were generated (used to detect 6am rollover). */
    @SerialName("guild_daily_generated_at") val guildDailyGeneratedAt: Long = 0L,
    /** Epoch ms of the next guild daily reset, frozen at generation time; see [dailyQuestNextResetAt]. */
    @SerialName("guild_daily_next_reset_at") val guildDailyNextResetAt: Long = 0L,
    /** Tracks the highest guild level whose quest-progress has been reset on tier-up. guild key → level. */
    @SerialName("guild_quest_reset_levels") val guildQuestResetLevels: Map<String, Int> = emptyMap(),
    /** Notes found per skilling dungeon key (e.g. "copper_caverns" -> 3). */
    @SerialName("skilling_dungeon_notes") val skillingDungeonNotes: Map<String, Int> = emptyMap(),
    /** Combat dungeon keys that have been unlocked via lore completion. */
    @SerialName("unlocked_dungeons") val unlockedDungeons: List<String> = emptyList(),
    /** Key of the active church blessing, or empty if none. */
    @SerialName("active_blessing_key") val activeBlessingKey: String = "",
    /** Epoch ms when the active blessing expires; 0 = not active. */
    @SerialName("active_blessing_expires_at") val activeBlessingExpiresAt: Long = 0L,
    /** Consecutive expedition runs with no note drop per skilling dungeon key; resets to 0 on any note. */
    @SerialName("expedition_pity_runs") val expeditionPityRuns: Map<String, Int> = emptyMap(),
    /** Tree URI string for the automatic backup destination folder; empty = disabled. */
    @SerialName("backup_folder_uri") val backupFolderUri: String = "",
    /** Automatic backup frequency: ""|"hourly"|"daily"|"weekly". */
    @SerialName("backup_frequency") val backupFrequency: String = "",
    @SerialName("backup_count") val backupCount: Int = 1,
    @SerialName("last_backup_at") val lastBackupAt: Long = 0L,
    @SerialName("last_backup_ok") val lastBackupOk: Boolean = true,
    @SerialName("last_backup_error") val lastBackupError: String = "",
    /** Currently assigned Slayer task, or null if none. */
    @SerialName("active_slayer_task") val activeSlayerTask: SlayerTask? = null,
    /** Accumulated Slayer points, spent in the Slayer Master shop. */
    @SerialName("slayer_points") val slayerPoints: Int = 0,
    /** Up to 3 pre-assigned future Slayer tasks paid for with bones; first is assigned after the active task finishes. */
    @SerialName("foretelled_tasks") val foretelledTasks: List<SlayerTask> = emptyList(),
    /** Last 10 completed sessions, newest first. */
    @SerialName("recent_sessions") val recentSessions: List<RecentSession> = emptyList(),
    /** Whether to show the recent activity log FAB on the home screen. */
    @SerialName("show_recent_activity_log") val showRecentActivityLog: Boolean = true,
    /** Whether to show the Journal floating action button on the home screen. */
    @SerialName("show_journal_button") val showJournalButton: Boolean = true,
    /** Whether to show the active Seasonal Event banner/card on the home screen. */
    @SerialName("show_seasonal_events") val showSeasonalEvents: Boolean = true,
    /** Event id that already forced the banner back on, so each new event re-shows it once. */
    @SerialName("seasonal_banner_reshown_event_id") val seasonalBannerReshownEventId: String = "",
    /** Whether to show the character sprite viewer on the home screen. */
    @SerialName("show_character_viewer") val showCharacterViewer: Boolean = true,
    /** Whether to show the stats bar (Combat Level, Total Level, Coins) on the home screen. */
    @SerialName("show_stats_bar") val showStatsBar: Boolean = true,
    /** Whether the Town grid (Shop, Inn, Guild, etc.) on the home screen is shown as a collapsible card. */
    @SerialName("collapsible_town_grid") val collapsibleTownGrid: Boolean = true,
    /** Persisted expand/collapse state of the Town grid card, when collapsibleTownGrid is on. */
    @SerialName("town_grid_expanded") val townGridExpanded: Boolean = true,
    /** Profile screen layout: "rail" (sidebar) or "tabs" (horizontal tab bar). */
    @SerialName("profile_layout") val profileLayout: String = "rail",
    /** Whether session/queue countdowns append the predicted wall-clock completion time. */
    @SerialName("show_session_end_time") val showSessionEndTime: Boolean = true,
    /** Gold quest dots on the Skills tab icons; some players prefer them off (discussion #1386). */
    @SerialName("show_quest_dots") val showQuestDots: Boolean = true,
    /** Highlights the Grand Monument icon on Home when the daily touch is available (discussion #1931). */
    @SerialName("show_monument_touch_indicator") val showMonumentTouchIndicator: Boolean = true,
    /** Whether to abbreviate large item quantities/numbers (e.g. 2.46M vs 2,461,940). */
    @SerialName("compact_numbers") val compactNumbers: Boolean = false,
    /** Off = tabbed screens ignore swipes and only change tab when one is tapped (issue #2118). */
    @SerialName("swipe_between_tabs") val swipeBetweenTabs: Boolean = true,
    /** Skill screen accents: "skill" (each skill its own colour), "category" (one per section) or "theme" (theme primary) (issue #2219). */
    @SerialName("skill_color_mode") val skillColorMode: String = "skill",
    /** Nav bar badge dots for combat/skill prestige availability. */
    @SerialName("show_prestige_notifications") val showPrestigeNotifications: Boolean = true,
    /** Shop: bulk and manual sells always leave one of each item for collectors. */
    @SerialName("shop_keep_one_of_each") val shopKeepOneOfEach: Boolean = false,
    /** Newest-first record of recent bulk sells, so "item X vanished" reports can be checked against facts (issue #1630). */
    @SerialName("bulk_sell_receipts") val bulkSellReceipts: List<BulkSellReceipt> = emptyList(),
    /** Epoch ms when this character was created; 0 for pre-existing characters until backfilled
     *  from their oldest quest completion (sessions are deleted on collect, so quest timestamps
     *  are the oldest surviving record). */
    @SerialName("character_created_at") val characterCreatedAt: Long = 0L,
    /** Prestige count per skill (uncapped since v1.14.0; 0–3 under the legacy system). */
    @SerialName("skill_prestige") val skillPrestige: Map<String, Int> = emptyMap(),
    /** Lifetime prestige points earned per skill. Unspent = earned minus the cost of [prestigeNodes]. */
    @SerialName("prestige_points_earned") val prestigePointsEarned: Map<String, Int> = emptyMap(),
    /** Purchased prestige tree node ids per skill. */
    @SerialName("prestige_nodes") val prestigeNodes: Map<String, List<String>> = emptyMap(),
    /** Epoch ms of the last prestige-point respec per skill (24h cooldown). */
    @SerialName("prestige_last_respec_at") val prestigeLastRespecAt: Map<String, Long> = emptyMap(),
    /** Epoch ms of the last race change (record-keeping; changes cost a token or coins). */
    @SerialName("race_last_changed_at") val raceLastChangedAt: Long = 0L,
    /** Whether the one-time legacy prestige-to-points migration has run for this save. */
    @SerialName("prestige_points_migrated") val prestigePointsMigrated: Boolean = false,
    /** Per-skill 2x XP boost expiry (epoch ms), granted for 48h on each prestige of that skill.
     *  Earned rather than bought, so it applies to ironmen; shares the 2x slot with the
     *  purchased boost (they never stack to 4x). */
    @SerialName("prestige_xp_boosts") val prestigeXpBoosts: Map<String, Long> = emptyMap(),
    /** Last crop harvested per farming patch (patchNumber.toString() → crop id), for Crop Rotation nodes. */
    @SerialName("last_crop_by_patch") val lastCropByPatch: Map<String, String> = emptyMap(),
    /** Ironman race lock: set at creation for new ironmen; legacy ironmen get one free change, then this locks. */
    @SerialName("ironman_race_locked") val ironmanRaceLocked: Boolean = false,
    /** Ash fertilizer per farming patch: patchNumber.toString() → ash item key. */
    @SerialName("farming_fertilizer") val farmingFertilizer: Map<String, String> = emptyMap(),
    /** Plots added through Hoe a New Plot (0 to PlotHoeing.MAX_HOED_PLOTS), on top of level, town and Monument plots. */
    @SerialName("hoed_plots") val hoedPlots: Int = 0,
    /** Epoch ms when the plot being hoed is done; 0 = not hoeing. Planting is locked until then. */
    @SerialName("plot_hoeing_ends_at") val plotHoeingEndsAt: Long = 0L,
    /** Epoch ms the plot being hoed was started. 0 alongside an end time marks a 2.2.1 run, which was timed for 7 days. */
    @SerialName("plot_hoeing_started_at") val plotHoeingStartedAt: Long = 0L,
    /** Last-used potion key for combat sessions; persisted across app restarts. */
    @SerialName("active_potion_key") val activePotionKey: String? = null,
    /** Town building upgrade tiers: building key ("inn"|"guild_hall"|"church") → tier (1-3). Absent = tier 0 (not upgraded). */
    @SerialName("town_building_tiers") val townBuildingTiers: Map<String, Int> = emptyMap(),
    /** Ash item key last used as fertilizer when planting crops; pre-selected in the plant sheet. */
    @SerialName("last_fertilizer_key") val lastFertilizerKey: String? = null,
    /** Lifetime kill count per enemy/boss key; absent = never encountered. */
    @SerialName("enemy_kills") val enemyKills: Map<String, Int> = emptyMap(),
    /** True once the magic bean has been planted; permanently hides it from the seed picker and stops the farming drop from occurring again. */
    @SerialName("magic_bean_planted") val magicBeanPlanted: Boolean = false,
    /** Epoch ms when each carnival active game cooldown expires; 0 = not on cooldown. */
    @SerialName("carnival_ring_toss_cooldown_at") val carnivalRingTossCooldownAt: Long = 0L,
    @SerialName("carnival_hammer_strike_cooldown_at") val carnivalHammerStrikeCooldownAt: Long = 0L,
    @SerialName("carnival_potion_sequence_cooldown_at") val carnivalPotionSequenceCooldownAt: Long = 0L,
    @SerialName("carnival_item_appraisal_cooldown_at") val carnivalItemAppraisalCooldownAt: Long = 0L,
    @SerialName("carnival_shell_game_cooldown_at") val carnivalShellGameCooldownAt: Long = 0L,
    @SerialName("carnival_higher_lower_cooldown_at") val carnivalHigherLowerCooldownAt: Long = 0L,
    /** Per-game carnival difficulty: game key ("ring_toss" etc.) → "normal" or "hard". */
    @SerialName("carnival_difficulties") val carnivalDifficulties: Map<String, String> = emptyMap(),
    /** Dungeon to queue for the active Slayer task when a queue slot next opens; null = nothing pending. */
    @SerialName("pending_slayer_dungeon_key") val pendingSlayerDungeonKey: String? = null,
    @SerialName("pending_slayer_dungeon_name") val pendingSlayerDungeonName: String? = null,
    /** All equipment item keys ever obtained; used by the Armory to show items even after they are sold. */
    @SerialName("seen_item_keys") val seenItemKeys: Set<String> = emptySet(),
    /** Last run stats per dungeon key (food consumed, kills, survived). */
    @SerialName("dungeon_last_run_stats") val dungeonLastRunStats: Map<String, DungeonRunStats> = emptyMap(),
    /** Infinite Tower: current floor of the active run (0 = not started). */
    @SerialName("tower_current_floor") val towerCurrentFloor: Int = 0,
    /** Infinite Tower: highest floor ever reached. */
    @SerialName("tower_best_floor") val towerBestFloor: Int = 0,
    /** Infinite Tower: list of milestone floor numbers already claimed. */
    @SerialName("tower_milestones") val towerMilestonesClaimed: List<Int> = emptyList(),
    /** Infinite Tower: cumulative XP bonus % from milestones. */
    @SerialName("tower_xp_bonus_pct") val towerXpBonusPct: Int = 0,
    /** Infinite Tower: cumulative max HP bonus from milestones. */
    @SerialName("tower_hp_bonus") val towerHpBonus: Int = 0,
    /** Infinite Tower: cumulative coin drop bonus % from milestones. */
    @SerialName("tower_coin_bonus_pct") val towerCoinBonusPct: Int = 0,
    /** Infinite Tower: attack (and ranged/magic) levels from milestones, applied in the Tower only. */
    @SerialName("tower_attack_bonus") val towerAttackBonus: Int = 0,
    /** Infinite Tower: defense levels from milestones, applied in the Tower only. */
    @SerialName("tower_defense_bonus") val towerDefenseBonus: Int = 0,
    /** Character editor toggle for the Tower summit crown; only matters once it's earned. */
    @SerialName("show_crown") val showCrown: Boolean = true,
    /** Seasonal Events: tokens earned so far per event id, toward that event's token_goal. */
    @SerialName("seasonal_tokens_by_event") val seasonalTokensByEvent: Map<String, Int> = emptyMap(),
    /** Game-day stamp (rolls at the daily reset hour) [seasonalBossTokensToday] counts for. */
    @SerialName("seasonal_boss_token_day") val seasonalBossTokenDay: Int = 0,
    /** Event boss tokens earned on [seasonalBossTokenDay], capped per day. */
    @SerialName("seasonal_boss_tokens_today") val seasonalBossTokensToday: Int = 0,
    /** Seasonal Events: progress map taskId -> count accumulated since that slot last rotated. */
    @SerialName("seasonal_bounty_progress") val seasonalBountyProgress: Map<String, Int> = emptyMap(),
    /** Seasonal Events: id of the event the current Bounty Board slots were seeded for; reseeded when this changes. */
    @SerialName("seasonal_bounty_event_id") val seasonalBountyEventId: String? = null,
    /** Seasonal Events: the 3 currently active Bounty Board task IDs, index-stable. */
    @SerialName("seasonal_bounty_slots") val seasonalBountySlots: List<String> = emptyList(),
    /** Seasonal Events: slot index (as String) -> epoch ms when a claimed slot rotates in a new task. */
    @SerialName("seasonal_bounty_slot_cooldown") val seasonalBountySlotCooldownUntil: Map<String, Long> = emptyMap(),
    /** When the bounty board last did its 6am daily rotation of untouched slots. */
    @SerialName("seasonal_bounty_daily_stamp") val seasonalBountyDailyStamp: Long = 0L,
    /** Epoch ms of the next bounty board daily rotation, frozen at rotation time; see [dailyQuestNextResetAt]. */
    @SerialName("seasonal_bounty_next_reset_at") val seasonalBountyNextResetAt: Long = 0L,
    /** Seasonal Events: epoch ms when the minigame cooldown expires; 0 = not on cooldown. */
    @SerialName("seasonal_minigame_cooldown_at") val seasonalMinigameCooldownAt: Long = 0L,
    /** Seasonal Events: persistent player choice — longer reaction window, longer cooldown. */
    @SerialName("seasonal_minigame_easy_mode") val seasonalMinigameEasyMode: Boolean = false,
    /** Seasonal Events: permanent record of every event completed, kept even after the event's data is removed. */
    @SerialName("seasonal_banners_earned") val seasonalBannersEarned: List<SeasonalBannerEarned> = emptyList(),
    /** Grand Monument: completed stage (0-5). Stages 1-4 are lump purchases; 5 completes via [monumentFund]. */
    @SerialName("monument_tier") val monumentTier: Int = 0,
    /** Grand Monument: coins contributed toward the stage-5 Eternal Flame. */
    @SerialName("monument_fund") val monumentFund: Long = 0L,
    /** Grand Monument: yyyymmdd of the last daily touch boon. */
    @SerialName("monument_touch_day") val monumentTouchDay: Int = 0,
    /** Boss coin soft cap: yyyymmdd day stamp [bossCoinKillsByBoss] applies to. */
    @SerialName("boss_coin_day") val bossCoinDay: Int = 0,
    /** Boss coin soft cap: boss key -> victorious kills recorded for [bossCoinDay]. */
    @SerialName("boss_coin_kills_by_boss") val bossCoinKillsByBoss: Map<String, Int> = emptyMap(),
    /** Item keys the player locked against selling (long-press in the shop's sell list). */
    @SerialName("locked_items") val lockedItems: List<String> = emptyList(),
    /** Seasonal Events: event id -> token thresholds of reward tiers already claimed. */
    @SerialName("seasonal_reward_tiers_claimed") val seasonalRewardTiersClaimed: Map<String, List<Int>> = emptyMap(),
    /** Seasonal Events: "eventId:offerId" -> number of Night Market purchases made. */
    @SerialName("seasonal_market_purchases") val seasonalMarketPurchases: Map<String, Int> = emptyMap(),
    /** Free-text notes the player jots down for themselves (e.g. what to queue next). */
    @SerialName("player_notes") val playerNotes: String = "",
    /** Titles: ids of every title ever earned. A title, once unlocked, is never revoked. */
    @SerialName("unlocked_titles") val unlockedTitles: Set<String> = emptySet(),
    /** Titles: id of the currently equipped title, or null for none. */
    @SerialName("equipped_title") val equippedTitle: String? = null,
    /**
     * Ironman mode: chosen at character creation, permanent. All XP/yield/coin multipliers are
     * inert, shop buying is blocked, and workers cannot be hired. Never written after creation.
     */
    @SerialName("ironman") val ironman: Boolean = false,
    /** Player housing: rooms, placed furnishings, and stored (built but unplaced) furnishings. */
    @SerialName("house") val house: HouseData? = null,
    /** Unpurchased editor draft of the house, or null when the editor is clean. */
    @SerialName("house_draft") val houseDraft: HouseDraft? = null,
    /** Saved house layouts, at most one per slot (slots 0..2). */
    @SerialName("house_blueprints") val houseBlueprints: List<HouseBlueprint> = emptyList(),
    /** True once the Sea Serpent has been defeated at least once (voyage climax). */
    @SerialName("sea_serpent_defeated") val seaSerpentDefeated: Boolean = false,
    /** True once all Voyage requirements are met and the isle is reachable. */
    @SerialName("elder_isle_unlocked") val elderIsleUnlocked: Boolean = false,
    /** True when the player is currently on the Elder Isle; false = on mainland. All bottom-nav
     *  tabs render their isle variant while this is true. Toggled by the Set Sail / Return to
     *  Mainland buttons on the Home tab. Blocked while any session is running. */
    @SerialName("on_elder_isle") val onElderIsle: Boolean = false,
    /** Elder skill levels (mirrors mainland Skills.ALL minus prayer/agility/construction, so 16
     *  keys — see ElderSkills.ALL). Absent key = level 1. Persists through mainland prestige. */
    @SerialName("elder_skill_levels") val elderSkillLevels: Map<String, Int> = emptyMap(),
    /** Elder skill XP totals, parallel to elderSkillLevels. Absent key = 0 XP. */
    @SerialName("elder_skill_xp") val elderSkillXp: Map<String, Long> = emptyMap(),
    /** Elder Armor Master craft queue: piece keys in the order they'll auto-craft as
     *  materials become available. Capped at 3, matching the mainland action queue. */
    @SerialName("elder_craft_queue") val elderCraftQueue: List<String> = emptyList(),
    /** Sigil Embedder state: Elder armor piece key to the sigil stone item key embedded
     *  in its socket. Absent piece = empty socket. One stone per piece for now. */
    @SerialName("embedded_sigils") val embeddedSigils: Map<String, String> = emptyMap(),
    /** Isle main-quest completion set. A quest is added when its predicate is first
     *  met and stays here permanently — so consuming quest mats afterwards doesn't
     *  un-complete it. Lore fragments in the Lore Master unlock from this set. */
    @SerialName("elder_quests_completed") val elderQuestsCompleted: Set<String> = emptySet(),
    /** True once the first-arrival welcome splash has been shown on Elder Isle. Stops
     *  the splash from popping every time you sail back after that first landing. */
    @SerialName("elder_isle_welcomed") val elderIsleWelcomed: Boolean = false,
    /** Main story quest (v2.0.0, [MainStory]). Optional: nothing advances until the player begins it. */
    @SerialName("story_started") val storyStarted: Boolean = false,
    /** Set when a brand-new character finishes setup, so the one-time "Begin the story?" prompt shows.
     *  Existing saves never get it; they start from the Story tab instead. */
    @SerialName("story_prompt_pending") val storyPromptPending: Boolean = false,
    /** Off = new notes skip the pop-up and wait unread in the Story tab. */
    @SerialName("story_popups") val storyPopups: Boolean = true,
    /** Off = the Story tab (and its unread count) is hidden from Quests, for players who don't want the story. */
    @SerialName("story_tab_visible") val storyTabVisible: Boolean = true,
    /** Index into [MainStory.CHAPTERS] of the active chapter; CHAPTERS.size once the story is finished. */
    @SerialName("story_chapter") val storyChapter: Int = 0,
    /** "chapterId.objectiveId" to progress, counted only while that chapter is active. */
    @SerialName("story_counters") val storyCounters: Map<String, Int> = emptyMap(),
    /** Every note delivered so far, in delivery order (the Story tab's reread history). */
    @SerialName("story_delivered") val storyDelivered: List<String> = emptyList(),
    @SerialName("story_read") val storyRead: Set<String> = emptySet(),
    /** Delivered notes still waiting to pop up, oldest first. */
    @SerialName("story_popup_queue") val storyPopupQueue: List<String> = emptyList(),
    /** The island's name, if the player took Thaddius up on naming it. Blank = unnamed. */
    @SerialName("island_name") val islandName: String = "",
    /** The one-time "Name your island" dialog has been answered (named or skipped). */
    @SerialName("island_name_asked") val islandNameAsked: Boolean = false,
    /** One-time grant of guild capes to saves that hit guild level 10 before capes existed (#2157). */
    @SerialName("guild_cape_backfill_done") val guildCapeBackfillDone: Boolean = false,
    /** Hidden achievements earned: id → epoch ms. Never removed (see HiddenAchievements). */
    @SerialName("hidden_achievements") val hiddenAchievements: Map<String, Long> = emptyMap(),
    /** Hidden achievement ids whose unlock banner has been shown, so a slot switch or import never replays them. */
    @SerialName("hidden_announced") val hiddenAnnounced: Set<String> = emptySet(),
    /** Lifetime counters behind the hidden achievements (dry streaks, deaths, bones buried, ...). */
    @SerialName("lifetime_stats") val lifetimeStats: Map<String, Long> = emptyMap(),
    /** Pet Arena: the owned pet picked as the starter on the first visit (null = not chosen yet). */
    @SerialName("pet_arena_starter") val petArenaStarter: String? = null,
    /** Pet Arena team, up to 3 owned pet ids in fighting order. */
    @SerialName("pet_team") val petTeam: List<String> = emptyList(),
    /** Trainer ids beaten; each one is a badge. */
    @SerialName("pet_badges") val petBadges: Set<String> = emptySet(),
    @SerialName("pet_arena_wins") val petArenaWins: Long = 0L,
    /** The 8-pet team for the Ultimate Challenge (separate from [petTeam]). */
    @SerialName("pet_challenge_team") val petChallengeTeam: List<String> = emptyList(),
    @SerialName("pet_ultimate_wins") val petUltimateWins: Int = 0,
    /** Pet Arena: heal the team with treats right before each battle starts. */
    @SerialName("pet_auto_feed") val petAutoFeed: Boolean = false,
    /** Treats auto-feed leaves alone; stored as exclusions so treats added later are used by default. */
    @SerialName("pet_treats_excluded") val petTreatsExcluded: Set<String> = emptySet(),
    /** Auto-feed's eating order, the same keys as [foodEatOrder]: "descending", "ascending" or "least_quantity". */
    @SerialName("pet_treat_order") val petTreatOrder: String = "descending",
    /** Pet Arena fights waiting to start, as activity keys (zone:, trainer:, ultimate:); a trainer run of N carries "#N". */
    @SerialName("pet_arena_queue") val petArenaQueue: List<String> = emptyList(),
    /** Trainer run in progress: the trainer's activity key and how many of its fights are still to start. */
    @SerialName("pet_arena_run_key") val petArenaRunKey: String? = null,
    @SerialName("pet_arena_run_left") val petArenaRunLeft: Int = 0,
    /** Queued fights already collected in the background, shown on the player's next collect. */
    @SerialName("pet_arena_banked") val petArenaBanked: PetArenaBanked? = null,
    /** Town Sieges (2.2.0): the player turned sieges off; no new warbands until they turn them back on. */
    @SerialName("sieges_off") val siegesOff: Boolean = false,
    /** The next warband's threat level: up 1 for every siege held, down 1 for every breach (never below 1). */
    @SerialName("siege_threat") val siegeThreat: Int = 1,
    /** Highest threat level held (titles and achievements). */
    @SerialName("siege_best_threat") val siegeBestThreat: Int = 0,
    /** The warband marching on the town, from sighting until its siege is collected. */
    @SerialName("siege_warband") val siegeWarband: SiegeWarband? = null,
    /** Start (ms) of the daily-reset day the last warband was sighted in: at most one a day. */
    @SerialName("siege_last_sighted_day") val siegeLastSightedDay: Long = 0L,
    /** When the last siege was collected; a warband sighted later that day can't come sooner. */
    @SerialName("siege_last_collected_at") val siegeLastCollectedAt: Long = 0L,
    @SerialName("siege_loadout") val siegeLoadout: SiegeLoadout = SiegeLoadout(),
    /** Owned pet standing guard at the gate (its arena stats); null = none. */
    @SerialName("siege_guard_pet") val siegeGuardPet: String? = null,
    @SerialName("siege_wins") val siegeWins: Int = 0,
    @SerialName("siege_losses") val siegeLosses: Int = 0,
    @SerialName("siege_warlords_slain") val siegeWarlordsSlain: Int = 0,
    /** Sieges held with the wall still at half HP or more. */
    @SerialName("siege_steady_holds") val siegeSteadyHolds: Int = 0,
    /** The last few sieges, newest first. */
    @SerialName("siege_history") val siegeHistory: List<SiegeRecord> = emptyList(),
    /** The last collected siege's setup, so it can be rewatched (the fight is seeded, so this replays it exactly). */
    @SerialName("siege_last_replay") val siegeLastReplay: com.fantasyidler.simulator.SiegeSimulator.Setup? = null,
    /** The Void Herald has fallen at least once: the Guardian armor set is earned (see SiegeRepository.GUARDIAN_SET). */
    @SerialName("siege_guardian_earned") val siegeGuardianEarned: Boolean = false,
)

/** A warband on its way: sighted at [sightedAt], at the walls at [arrivesAt] (pushed back while the player is on Elder Isle). */
@Serializable
data class SiegeWarband(
    @SerialName("faction") val factionId: String,
    val threat: Int,
    val warlord: Boolean = false,
    @SerialName("sighted_at") val sightedAt: Long,
    @SerialName("arrives_at") val arrivesAt: Long,
    /** Set while the player is on Elder Isle: the clock stops here and resumes on return. */
    @SerialName("paused_at") val pausedAt: Long? = null,
    val seed: Long = 0L,
)

/**
 * Supplies the town may spend in a siege, one item per kind. [BEST] picks the strongest one
 * owned when the siege starts, null spends none of that kind.
 */
@Serializable
data class SiegeLoadout(
    val arrows: String? = BEST,
    val runes: String? = BEST,
    val logs: String? = BEST,
    val food: String? = BEST,
    val spikes: String? = BEST,
    val repair: String? = BEST,
) {
    companion object { const val BEST = "best" }
}

@Serializable
data class SiegeRecord(
    val at: Long,
    @SerialName("faction") val factionId: String,
    val threat: Int,
    val held: Boolean,
    val kills: Int,
    val warlord: Boolean = false,
)

/**
 * Pet Arena fights collected in the background so the next queued fight could start with real
 * HP. Their rewards are already applied; this only feeds the combined results dialog.
 */
@Serializable
data class PetArenaBanked(
    @SerialName("fights") val fights: Int = 0,
    @SerialName("wins") val wins: Int = 0,
    @SerialName("wiped") val wiped: Boolean = false,
    @SerialName("loot_halved") val lootHalved: Boolean = false,
    @SerialName("items") val items: Map<String, Int> = emptyMap(),
    @SerialName("coins") val coins: Long = 0L,
    @SerialName("badges") val badges: List<String> = emptyList(),
    @SerialName("ultimate_won") val ultimateWon: Boolean = false,
    @SerialName("pet_found") val petFound: String? = null,
    /** Each pet's XP before the first banked fight and after the latest. */
    @SerialName("xp_before") val xpBefore: Map<String, Long> = emptyMap(),
    @SerialName("xp_after") val xpAfter: Map<String, Long> = emptyMap(),
    @SerialName("hp_end") val hpEnd: Map<String, Double> = emptyMap(),
    /** The latest fight's activity key, for Battle again. */
    @SerialName("last_key") val lastKey: String = "",
)

/** One completed bulk sell: what was sold and what it paid. */
@Serializable
data class BulkSellReceipt(
    @SerialName("at_ms") val atMs: Long = 0L,
    /** Item key -> quantity actually sold. */
    @SerialName("items") val items: Map<String, Int> = emptyMap(),
    @SerialName("coins") val coins: Long = 0L,
)

/** The player's house: a set of room rectangles on one shared cell grid. */
@Serializable
data class HouseData(
    @SerialName("rooms") val rooms: List<HouseRoom> = emptyList(),
    @SerialName("placements") val placements: List<HousePlacement> = emptyList(),
    /** Furnishings built (paid for) but not currently placed: tile key -> count. */
    @SerialName("storage") val storage: Map<String, Int> = emptyMap(),
    /** Outdoor ground texture key (see house_tiles.json "grounds"). */
    @SerialName("ground") val ground: String = "ground_1",
    /**
     * Units per room cell used by placement coordinates. 1 = legacy full-cell saves,
     * 2 = half-cell placement. Migrated up on load; never written back down.
     */
    @SerialName("coord_scale") val coordScale: Int = 1,
)

/**
 * Speculative house layout being drafted in the editor. Nothing is paid until the player
 * purchases the build, at which point the layout replaces [PlayerFlags.house] wholesale.
 */
@Serializable
data class HouseDraft(
    @SerialName("layout") val layout: HouseData,
    /** Parallel to layout.rooms: index of the built room each draft room came from, null = new. */
    @SerialName("built_room_index") val builtRoomIndex: List<Int?> = emptyList(),
)

/** A saved house layout snapshot, loadable back into the editor draft. */
@Serializable
data class HouseBlueprint(
    @SerialName("slot") val slot: Int,
    @SerialName("name") val name: String,
    @SerialName("layout") val layout: HouseData,
)

/** One rectangular room, in house-grid cells. Rooms never overlap and attach edge-to-edge. */
@Serializable
data class HouseRoom(
    @SerialName("x") val x: Int,
    @SerialName("y") val y: Int,
    @SerialName("w") val w: Int,
    @SerialName("h") val h: Int,
    /** Floor style key: "dark" (default) or "brick". */
    @SerialName("floor") val floor: String = "dark",
)

/** A placed furnishing; (x, y) is the top-left cell of its footprint. */
@Serializable
data class HousePlacement(
    @SerialName("item") val item: String,
    @SerialName("x") val x: Int,
    @SerialName("y") val y: Int,
)

/** A permanent snapshot of a completed Seasonal Event, shown in the Profile Banners tab. */
@Serializable
data class SeasonalBannerEarned(
    @SerialName("event_id")       val eventId: String,
    @SerialName("display_text")   val displayText: String,
    @SerialName("completed_at_ms") val completedAtMs: Long,
    /** Drawable resource name captured at completion time, so the banner still renders after the event's data is removed. */
    @SerialName("banner_icon")    val bannerIcon: String? = null,
    /** Short event name (e.g. "Sunspire Solstice") captured at completion time, used to build this event's Title even after the event's data is removed. */
    @SerialName("event_display_name") val eventDisplayName: String = "",
)

/** Stats saved after each dungeon run; keyed by dungeon name in PlayerFlags. */
@Serializable
data class DungeonRunStats(
    @SerialName("food_consumed") val foodConsumed: Int = 0,
    @SerialName("kill_count") val killCount: Int = 0,
    @SerialName("survived") val survived: Boolean = true,
)

/** A single entry in the recent sessions log. */
@Serializable
data class RecentSession(
    @SerialName("skill_name") val skillName: String,
    @SerialName("activity_display_name") val activityDisplayName: String,
    @SerialName("activity_key") val activityKey: String = "",
    /** Bones or ashes offered in one altar visit; 0 = a collected session. Altar entries are
     *  shown in Recent Activity but never count toward Flow-state streaks (issue #2111). */
    @SerialName("altar_count") val altarCount: Int = 0,
    /** Dungeon and boss only: "attack", "strength", "ranged" or "magic"; null when unknown. */
    @SerialName("combat_style") val combatStyle: String? = null,
)

/** An active Slayer task assigned by the Slayer Master. */
@Serializable
data class SlayerTask(
    @SerialName("enemy_key")       val enemyKey: String,
    @SerialName("target_kills")    val targetKills: Int,
    @SerialName("kills_completed") val killsCompleted: Int = 0,
    @SerialName("xp_per_kill")     val xpPerKill: Int,
    @SerialName("task_points")     val taskPoints: Int,
) {
    val isComplete get() = killsCompleted >= targetKills
}

/** A session to be started when the current one completes. */
@Serializable
data class QueuedAction(
    @SerialName("skill_name") val skillName: String,
    @SerialName("activity_key") val activityKey: String,
    @SerialName("skill_display_name") val skillDisplayName: String,
    /** Quantity — number of crafts/items to process. 0 = not applicable. */
    val qty: Int = 0,
    /** Total output items when a recipe yields more than 1 per craft (e.g. iron nails = 15 per craft). 0 = same as qty. */
    @SerialName("output_qty") val outputQty: Int = 0,
    /** Estimated XP this session will grant. 0 = unknown (combat, boss, expedition). */
    @SerialName("estimated_xp_gain") val estimatedXpGain: Long = 0L,
    /**
     * Relevant level when the action was queued (0 = legacy entry). Carried into the
     * session's levelAtStart floor so a prestige between queueing and collection still
     * voids the pre-prestige XP instead of paying it out at level 1.
     */
    @SerialName("level_at_queue") val levelAtQueue: Int = 0,
    /** Pre-computed session duration in ms, used to display accurate queue end time. */
    @SerialName("estimated_duration_ms") val estimatedDurationMs: Long = 0L,
    /** Coins to refund if this action is cancelled (mercantile trade route cost). */
    @SerialName("coin_refund") val coinRefund: Long = 0L,
    /** Ash item key used as a catalyst for herblore or runecrafting. Null = no catalyst. */
    @SerialName("catalyst_key") val catalystKey: String? = null,
    /** Quantity of [catalystKey] already consumed for this action, refunded if cancelled before it runs. */
    @SerialName("catalyst_qty") val catalystQty: Int = 0,
    /** Potion item key to consume and apply when this queued combat session starts. */
    @SerialName("potion_key") val potionKey: String? = null,
    /** JSON snapshot of Map<String,String?> (equipped gear) captured at queue time for combat/boss sessions. */
    @SerialName("equipped_snapshot") val equippedSnapshot: String? = null,
    /** Arrow item key captured at queue time. */
    @SerialName("arrows_key") val arrowsKey: String? = null,
    /** Rune item key captured at queue time (magic only). */
    @SerialName("runes_key") val runesKey: String? = null,
    /** Spell name captured at queue time. */
    @SerialName("spell_name") val spellName: String? = null,
    /** Weapon slot key captured at queue time for combat/boss sessions. */
    @SerialName("weapon_slot") val weaponSlot: String? = null,
    /** Total fights/runs requested in one queue entry (e.g. "fight this boss 100 times" or "run this dungeon 24 times"). 1 = no repeat. */
    @SerialName("repeat_count") val repeatCount: Int = 1,
    /**
     * XP boost multiplier (purchased 2x × blessing) baked into [estimatedXpGain] at queue
     * time, so displays can swap it for the live value when boosts change (issue #1748).
     * 0 = legacy entry with an unknown baked-in multiplier — shown as stored.
     */
    @SerialName("xp_boost_mult_at_queue") val xpBoostMultAtQueue: Double = 0.0,
    /**
     * Stamped from `flags.onElderIsle` at enqueue time so the isle context stays attached
     * to the action, even if the player sails back to the mainland before this queued
     * session actually starts. Without it, a queued isle session that fired after the
     * player returned to mainland would route XP into the wrong pool (issue: reporter
     * queued Coastal Run on isle, sailed back, then found the XP had landed on mainland
     * Agility instead of elder Agility).
     */
    @SerialName("is_elder_session") val isElderSession: Boolean = false,
    @SerialName("consumed_materials") val consumedMaterials: Map<String, Int> = emptyMap(),
    /** Blueprint runs only ([Blueprints.QUEUE_SKILL]): whether the run may draw on the bag. */
    @SerialName("blueprint_use_stock") val blueprintUseStock: Boolean = false,
)

// ---------------------------------------------------------------------------
// Worker system
// ---------------------------------------------------------------------------

@Serializable
enum class WorkerTier {
    LONG_LABORER, APPRENTICE, JOURNEYMAN, MASTER;

    val durationMs: Long get() = when (this) {
        LONG_LABORER -> 8L * 60 * 60_000L
        APPRENTICE   -> 8L * 60 * 60_000L
        JOURNEYMAN   -> 6L * 60 * 60_000L
        MASTER       -> 4L * 60 * 60_000L
    }

    val efficiencyMultiplier: Float get() = when (this) {
        LONG_LABORER -> 0.5f
        APPRENTICE   -> 1.0f
        JOURNEYMAN   -> 1.5f
        // 2.0x tied Master's hours*efficiency (4h*2.0=8) with Apprentice's (8h*1.0=8), leaving
        // Master no better than the cheapest tier for gathering yield and crafting caps.
        MASTER       -> 2.5f
    }

    val hireCost: Long get() = when (this) {
        LONG_LABORER -> 5_000L
        APPRENTICE   -> 10_000L
        JOURNEYMAN   -> 20_000L
        MASTER       -> 50_000L
    }

    /** Per-item time for crafting/prayer/runecrafting sessions, scaled by efficiencyMultiplier
     *  (1 min/item at 1.0x, faster above, slower below) so higher tiers craft faster, not just longer. */
    val craftingPerItemMs: Long get() = (60_000L / efficiencyMultiplier).toLong()

    /** Effective session duration for the crafting estimate display formula (perItemMs * 60). */
    val craftingSessionMs: Long get() = craftingPerItemMs * 60L

    /** Maximum qty for crafting/prayer/runecrafting sessions; LONG_LABORER is uncapped.
     *  = session hours × efficiencyMultiplier × 60, so a full-cap session takes about as long as [durationMs]. */
    val maxCraftQty: Int get() = if (this == LONG_LABORER) Int.MAX_VALUE else (combinedGatheringMultiplier * 60).toInt()

    /** Combined multiplier applied to gathering/combat loot and XP at collect time.
     *  = (session hours) × efficiencyMultiplier */
    val combinedGatheringMultiplier: Float get() =
        (durationMs / (60L * 60_000L)).toFloat() * efficiencyMultiplier
}

@Serializable
data class HiredWorker(
    @SerialName("tier") val tier: WorkerTier,
    @SerialName("daily_name") val dailyName: String,
    @SerialName("session_queue") val sessionQueue: List<QueuedAction> = emptyList(),
)

/** A raid mercenary under contract until [expiresAt] (the next daily reset at hire time). */
@Serializable
data class HiredMercenary(
    @SerialName("merc_id") val mercId: String,
    @SerialName("expires_at") val expiresAt: Long,
)

@Serializable
data class OwnedPet(
    val id: String,
    @SerialName("boost_percent") val boostPercent: Int = 0,
    /** Pet Arena XP; the pet's level comes from the skill XP table (see PetBattle). */
    @SerialName("xp") val xp: Long = 0L,
    /** Share of max HP left after its last battle, as of [hpAt]; pets rest back to full over time. */
    @SerialName("hp") val hpFraction: Double = 1.0,
    /** When [hpFraction] was recorded (0 = never fought: full). */
    @SerialName("hp_at") val hpAt: Long = 0L,
    /** Well Fed bonus (%) for the pet's next battle session; 0 = none. */
    @SerialName("well_fed") val wellFed: Int = 0,
    /** Duplicate drops so far; each raises the pet's battle stats one rarity tier (see PetBattle.battleRarity). */
    @SerialName("ascension") val ascension: Int = 0,
)

/** Portable save file written by export and read by import. */
@Serializable
data class SkillSessionExport(
    @SerialName("session_id")           val sessionId: String,
    @SerialName("skill_name")           val skillName: String,
    @SerialName("activity_key")         val activityKey: String,
    @SerialName("started_at")           val startedAt: Long,
    @SerialName("ends_at")             val endsAt: Long,
    @SerialName("frames")               val frames: String,
    @SerialName("completed")            val completed: Boolean,
    @SerialName("is_worker_session")    val isWorkerSession: Boolean,
    @SerialName("efficiency_multiplier") val efficiencyMultiplier: Float = 1.0f,
    @SerialName("worker_slot")          val workerSlot: Int = if (isWorkerSession) 1 else 0,
)

fun SkillSession.toExport() = SkillSessionExport(
    sessionId            = sessionId,
    skillName            = skillName,
    activityKey          = activityKey,
    startedAt            = startedAt,
    endsAt               = endsAt,
    frames               = frames,
    completed            = completed,
    isWorkerSession      = isWorkerSession,
    efficiencyMultiplier = efficiencyMultiplier,
    workerSlot           = workerSlot,
)

fun SkillSessionExport.toSkillSession() = SkillSession(
    sessionId            = sessionId,
    skillName            = skillName,
    activityKey          = activityKey,
    startedAt            = startedAt,
    endsAt               = endsAt,
    frames               = frames,
    completed            = completed,
    isWorkerSession      = isWorkerSession,
    efficiencyMultiplier = efficiencyMultiplier,
    workerSlot           = workerSlot,
)

@Serializable
data class PlayerExport(
    val skillLevels: String,
    val skillXp: String,
    val inventory: String,
    val equipped: String,
    val flags: String,
    val pets: String,
    val coins: Long,
    /** Raw [Player.featureState] JSON. Absent in saves from before it existed, so defaults to empty. */
    @SerialName("feature_state") val featureState: String = FeatureState.EMPTY,
    val questProgress: List<QuestProgress> = emptyList(),
    val farmingPatches: List<FarmingPatch> = emptyList(),
    val sessions: List<SkillSessionExport> = emptyList(),
    @SerialName("exported_at") val exportedAt: Long = 0L,
    /**
     * HMAC over the seven core player fields (plus featureState when non-empty), written on every export. Only enforced when the
     * save claims ironman: an edited or unsigned ironman save imports fine but loses its
     * ironman status. Deterrence only — the key ships in this open-source app.
     */
    @SerialName("sig") val sig: String = "",
)

// ---------------------------------------------------------------------------
// Equipment slot keys — match the Python equipped dict keys exactly
// ---------------------------------------------------------------------------

object EquipSlot {
    // One weapon slot per combat style
    const val WEAPON_ATK    = "weapon_atk"
    const val WEAPON_STR    = "weapon_str"
    const val WEAPON_RANGED = "weapon_ranged"
    const val WEAPON_MAGIC  = "weapon_magic"

    // Legacy single weapon slot — kept for save-game migration only
    const val WEAPON   = "weapon"

    const val HEAD     = "head"
    const val BODY     = "body"
    const val LEGS     = "legs"
    const val BOOTS    = "boots"
    const val CAPE     = "cape"
    const val RING     = "ring"
    const val NECKLACE = "necklace"
    const val SHIELD   = "shield"

    /** Elder Isle: Ancient Signet slot. Hidden from the gear picker until the signet drops
     *  (checked via `flags.seenItemKeys.contains("ancient_signet")`). */
    const val SIGNET = "signet"

    // Gathering tools
    const val PICKAXE     = "pickaxe"
    const val AXE         = "axe"
    const val FISHING_ROD = "fishing_rod"
    const val HOE         = "hoe"

    // Crafting/skilling tools
    const val HAMMER         = "hammer"
    const val TINDERBOX      = "tinderbox"
    const val GRAPPLING_HOOK = "grappling_hook"
    const val FRYING_PAN     = "frying_pan"
    const val LOCKPICK       = "lockpick"

    val WEAPON_SLOTS = listOf(WEAPON_ATK, WEAPON_STR, WEAPON_RANGED, WEAPON_MAGIC)
    val ARMOR_SLOTS  = listOf(HEAD, BODY, LEGS, BOOTS, CAPE, RING, NECKLACE, SHIELD, SIGNET)
    val COMBAT_SLOTS = WEAPON_SLOTS + ARMOR_SLOTS
    val TOOL_SLOTS   = listOf(PICKAXE, AXE, FISHING_ROD, HOE, HAMMER, TINDERBOX, GRAPPLING_HOOK, FRYING_PAN, LOCKPICK)
    val ALL          = COMBAT_SLOTS + TOOL_SLOTS

    /** Returns the combat style string that belongs in a given weapon slot, or null for non-weapon slots. */
    fun combatStyleForSlot(slot: String): String? = when (slot) {
        WEAPON_ATK    -> "attack"
        WEAPON_STR    -> "strength"
        WEAPON_RANGED -> "ranged"
        WEAPON_MAGIC  -> "magic"
        else          -> null
    }
}

// ---------------------------------------------------------------------------
// Canonical skill keys — must match keys in skill_levels / skill_xp JSON
// ---------------------------------------------------------------------------

object Skills {
    // Gathering
    const val MINING      = "mining"
    const val FISHING     = "fishing"
    const val WOODCUTTING = "woodcutting"
    const val FARMING     = "farming"
    const val FIREMAKING  = "firemaking"
    const val AGILITY     = "agility"

    // Crafting
    const val SMITHING      = "smithing"
    const val COOKING       = "cooking"
    const val FLETCHING     = "fletching"
    const val CRAFTING      = "crafting"
    const val RUNECRAFTING  = "runecrafting"
    const val HERBLORE      = "herblore"
    const val CONSTRUCTION  = "construction"
    /** Scribes enchantment scrolls (2.3.0); the scrolls enchant gear on the Enchanting screen. */
    const val ENCHANTING    = "enchanting"

    // Gathering / Stealth
    const val THIEVING      = "thieving"

    // Combat
    const val ATTACK    = "attack"
    const val STRENGTH  = "strength"
    const val DEFENSE   = "defense"
    const val RANGED    = "ranged"
    const val MAGIC     = "magic"
    const val HITPOINTS = "hitpoints"
    const val PRAYER      = "prayer"
    const val MERCANTILE  = "mercantile"
    const val SLAYER      = "slayer"

    val GATHERING = listOf(MINING, FISHING, WOODCUTTING, FARMING, AGILITY, THIEVING)
    val CRAFTING_SKILLS = listOf(SMITHING, COOKING, FLETCHING, CRAFTING, FIREMAKING, RUNECRAFTING, HERBLORE, CONSTRUCTION, ENCHANTING)
    val COMBAT = listOf(ATTACK, STRENGTH, DEFENSE, RANGED, MAGIC, HITPOINTS, PRAYER)
    val SUPPORT = listOf(PRAYER, MERCANTILE)
    val ALL = GATHERING + CRAFTING_SKILLS + COMBAT + listOf(MERCANTILE, SLAYER)

    val DEFAULT_LEVELS: Map<String, Int> = ALL.associateWith { 1 }
    val DEFAULT_XP: Map<String, Long> = ALL.associateWith { 0L }
}

object CombatGuilds {
    const val WARRIORS = "warriors"
    const val ARCHERS   = "archers"
    const val MAGES     = "mages"

    val ALL = listOf(WARRIORS, ARCHERS, MAGES)

    fun guildFor(combatStyle: String): String = when (combatStyle) {
        "ranged" -> ARCHERS
        "magic"  -> MAGES
        else     -> WARRIORS
    }
}
