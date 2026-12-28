package com.fantasyidler.data.model

import com.fantasyidler.data.json.EquipmentData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The six enchantment scroll tiers, weakest first. [scrollKey] is both the item key and the
 * Enchanting recipe key in recipes/enchanting.json.
 */
enum class EnchantTier(val key: String, val scrollKey: String) {
    MINOR("minor", "minor_enchant_scroll"),
    LESSER("lesser", "lesser_enchant_scroll"),
    GREATER("greater", "greater_enchant_scroll"),
    GRAND("grand", "grand_enchant_scroll"),
    MYTHIC("mythic", "mythic_enchant_scroll"),
    LEGENDARY("legendary", "legendary_enchant_scroll");

    fun next(): EnchantTier? = entries.getOrNull(ordinal + 1)

    companion object {
        fun forScroll(scrollKey: String): EnchantTier? = entries.firstOrNull { it.scrollKey == scrollKey }
        fun forKey(key: String): EnchantTier? = entries.firstOrNull { it.key == key }
    }
}

/** What an enchant does. Percent effects scale the item's own bonuses, so they stay useful on any gear tier. */
enum class EnchantEffect(val key: String) {
    /** +% to the item's attack bonuses (melee, ranged and magic). */
    ACCURACY("accuracy"),
    /** +% to the item's strength bonuses (melee strength, ranged strength, magic damage). */
    POWER("power"),
    /** +% to the item's defense bonus. */
    DEFENSE("defense"),
    /** Flat max HP while worn, in HP (always a multiple of 10). */
    VITALITY("vitality"),
    /** Ranged and magic weapons: added chance to get arrows or runes back after a fight, in percentage points. */
    CONSERVATION("conservation"),
    /** Tools: +% to the tool's efficiency. */
    EFFICIENCY("efficiency"),
    /** Tools: +% XP in the tool's skill. Never rolls for ironmen. */
    WISDOM("wisdom"),
    /** Legendary only: +% to every bonus the item has. */
    EMPOWERED("empowered");

    companion object {
        fun forKey(key: String): EnchantEffect? = entries.firstOrNull { it.key == key }
    }
}

enum class EnchantCategory { WEAPON, ARMOR, TOOL }

/** One enchant on an item. [value] is final (already rolled); [quality] is where it landed in its range, 0 to 1. */
@Serializable
data class EnchantLine(
    val effect: String,
    val tier: String,
    val value: Int,
    val quality: Float,
)

/** A roll waiting for Keep new or Keep old. Saved so closing the app mid-choice loses nothing. */
@Serializable
data class PendingEnchant(
    @SerialName("item") val itemKey: String,
    val line: EnchantLine,
    /** Which enchant line the roll replaces: 0, or 1 for the Mastery second line. */
    val slot: Int = 0,
)

/** The descriptive word for a roll's [EnchantLine.quality]. */
enum class EnchantQuality { FAINT, STEADY, STRONG, PERFECT;
    companion object {
        fun of(quality: Float): EnchantQuality = when {
            quality >= 0.95f -> PERFECT
            quality >= 0.70f -> STRONG
            quality >= 0.35f -> STEADY
            else             -> FAINT
        }

        /**
         * Graded by where [line]'s shown value sits in its tier's range at [strengthMult], not by
         * the raw roll, since rounding (Vitality to tens) can lift a sub-Perfect roll to the top value.
         */
        fun of(line: EnchantLine, strengthMult: Double): EnchantQuality {
            val effect = EnchantEffect.forKey(line.effect) ?: return of(line.quality)
            val tier = EnchantTier.forKey(line.tier) ?: return of(line.quality)
            val (lo, hi) = Enchanting.scaledRange(effect, tier, strengthMult)
            if (line.value >= hi) return PERFECT
            return of(((line.value - lo).toFloat() / (hi - lo)).coerceAtMost(0.94f))
        }
    }
}

/** Equipment-dependent enchant totals: what the worn gear adds outside its own item stats. */
data class ActiveEnchantBonuses(
    /** Max HP from worn armor, in Hitpoints levels (HP / 10), since fights take HP as a level. */
    val hpLevels: Int = 0,
    /** Arrow save from the equipped ranged weapon, as a fraction. */
    val arrowSave: Double = 0.0,
    /** Rune save from the equipped magic weapon, as a fraction. */
    val runeSave: Double = 0.0,
    /** Skill XP percent from equipped tools, by skill. */
    val xpPctBySkill: Map<String, Int> = emptyMap(),
)

object Enchanting {

    /** Scrolls of one tier fused into one scroll of the next. */
    const val FUSE_COST = 4

    /**
     * Session minutes one scroll takes to scribe. Slowing scribing (rather than cutting scroll
     * XP) stretches 1 to 99 (issue #2226) without multiplying the logs and runes it eats or the
     * scrolls a maxed scribe ends up holding. 15 made guild dailies take hours (issue #2234), so
     * it is 3 with every scroll quest amount cut to a third to match.
     */
    const val SCRIBE_MINUTES_PER_SCROLL = 3

    /** Session minutes per crafted item for [skillName]: only Enchanting scrolls take longer. */
    fun minutesPerCraft(skillName: String): Int =
        if (skillName == Skills.ENCHANTING) SCRIBE_MINUTES_PER_SCROLL else 1

    /**
     * Optional gem catalysts: the lowest point in a tier's range a roll can land on. Gems only
     * lift quality, never pick the effect, so rerolling for the effect you want stays the chase.
     */
    val GEM_FLOORS: Map<String, Float> = linkedMapOf(
        "sapphire" to 0.25f,
        "emerald"  to 0.45f,
        "ruby"     to 0.65f,
        "diamond"  to 0.85f,
    )

    /** Chance a Legendary roll is Empowered instead of a normal effect. */
    private const val EMPOWERED_CHANCE = 0.25

    /** Min and max per tier, weakest first, for the percent effects (accuracy, power, defense, efficiency). */
    private val PCT_RANGES = listOf(2 to 4, 4 to 7, 7 to 10, 10 to 14, 14 to 18, 18 to 22)
    private val VITALITY_RANGES = listOf(10 to 10, 10 to 20, 20 to 30, 30 to 50, 50 to 70, 70 to 100)
    private val CONSERVATION_RANGES = listOf(3 to 5, 5 to 8, 8 to 12, 12 to 16, 16 to 20, 20 to 25)
    private val WISDOM_RANGES = listOf(1 to 2, 2 to 3, 3 to 5, 5 to 7, 7 to 9, 9 to 12)
    private val EMPOWERED_RANGE = 25 to 40

    private val TOOL_SKILL = mapOf(
        EquipSlot.PICKAXE        to Skills.MINING,
        EquipSlot.AXE            to Skills.WOODCUTTING,
        EquipSlot.FISHING_ROD    to Skills.FISHING,
        EquipSlot.HOE            to Skills.FARMING,
        EquipSlot.HAMMER         to Skills.SMITHING,
        EquipSlot.TINDERBOX      to Skills.FIREMAKING,
        EquipSlot.GRAPPLING_HOOK to Skills.AGILITY,
        EquipSlot.FRYING_PAN     to Skills.COOKING,
        EquipSlot.LOCKPICK       to Skills.THIEVING,
    )

    /** The skill a tool in [slot] trains, or null if [slot] isn't a tool slot. */
    fun toolSkill(slot: String): String? = TOOL_SKILL[slot]

    /** Weapon, armor or tool for an item's equipment.json slot. */
    fun category(item: EquipmentData): EnchantCategory? = when (item.slot) {
        EquipSlot.WEAPON                 -> EnchantCategory.WEAPON
        in TOOL_SKILL.keys               -> EnchantCategory.TOOL
        EquipSlot.HEAD, EquipSlot.BODY, EquipSlot.LEGS, EquipSlot.BOOTS, EquipSlot.CAPE,
        EquipSlot.RING, EquipSlot.NECKLACE, EquipSlot.SHIELD -> EnchantCategory.ARMOR
        else                             -> null
    }

    /**
     * Heirlooms and the Elder set can never be enchanted (Tristin's call: maxed enchanting is
     * how other gear gets past them). The isle signet slot is excluded too.
     */
    fun canEnchant(item: EquipmentData): Boolean =
        item.heirloomSkill == null && !item.name.startsWith("elder_") && category(item) != null

    /**
     * Owned gear the Enchant tab's locked-gear note covers: heirloom and Elder pieces the tab
     * shows but can never enchant, plus the isle signet, which the tab never lists at all
     * because [canEnchant] excludes its slot.
     */
    fun enchantLocked(item: EquipmentData): Boolean =
        (category(item) != null && !canEnchant(item)) || item.slot == EquipSlot.SIGNET

    /** Effects [item] can roll at [tier]. Ironmen never roll Wisdom; Conservation needs a ranged or magic weapon. */
    fun pool(item: EquipmentData, ironman: Boolean): List<EnchantEffect> = when (category(item)) {
        EnchantCategory.WEAPON -> buildList {
            add(EnchantEffect.ACCURACY); add(EnchantEffect.POWER)
            if (item.combatStyle == "ranged" || item.combatStyle == "magic") add(EnchantEffect.CONSERVATION)
        }
        EnchantCategory.ARMOR -> listOf(EnchantEffect.DEFENSE, EnchantEffect.POWER, EnchantEffect.ACCURACY, EnchantEffect.VITALITY)
        EnchantCategory.TOOL  -> if (ironman) listOf(EnchantEffect.EFFICIENCY) else listOf(EnchantEffect.EFFICIENCY, EnchantEffect.WISDOM)
        null                  -> emptyList()
    }

    /** The min and max [effect] can roll at [tier]. */
    fun range(effect: EnchantEffect, tier: EnchantTier): Pair<Int, Int> = when (effect) {
        EnchantEffect.VITALITY     -> VITALITY_RANGES[tier.ordinal]
        EnchantEffect.CONSERVATION -> CONSERVATION_RANGES[tier.ordinal]
        EnchantEffect.WISDOM       -> WISDOM_RANGES[tier.ordinal]
        EnchantEffect.EMPOWERED    -> EMPOWERED_RANGE
        else                       -> PCT_RANGES[tier.ordinal]
    }

    /** [range] with the Mastery multiplier applied, rounded the same way rolls are. */
    fun scaledRange(effect: EnchantEffect, tier: EnchantTier, mult: Double): Pair<Int, Int> {
        val (min, max) = range(effect, tier)
        if (mult == 1.0) return min to max
        fun s(v: Int): Int {
            val x = (v * mult).roundToInt()
            return if (effect == EnchantEffect.VITALITY) ((x + 5) / 10 * 10).coerceAtLeast(10) else x
        }
        return s(min) to s(max)
    }

    /** True when [lines] can take a second line: the Mastery capstone is owned and the first line is Legendary. */
    fun secondLineOpen(lines: List<EnchantLine>, extraLineOwned: Boolean): Boolean =
        extraLineOwned && lines.firstOrNull()?.tier == EnchantTier.LEGENDARY.key

    /** Rolls one enchant for [item] with a [tier] scroll and optional [gemKey] catalyst. Null if the item can't be enchanted. */
    fun roll(
        item: EquipmentData,
        tier: EnchantTier,
        ironman: Boolean,
        random: Random = Random,
        gemKey: String? = null,
        strengthMult: Double = 1.0,
    ): EnchantLine? {
        if (!canEnchant(item)) return null
        val pool = pool(item, ironman).ifEmpty { return null }
        val effect = if (tier == EnchantTier.LEGENDARY && random.nextDouble() < EMPOWERED_CHANCE) EnchantEffect.EMPOWERED
                     else pool.random(random)
        val (lo, hi) = scaledRange(effect, tier, strengthMult)
        // A whole step is picked directly: rounding a random fraction gave the two end values
        // half the odds of the rest (issue #2239).
        val step = if (effect == EnchantEffect.VITALITY) 10 else 1
        val steps = (hi - lo) / step
        val floor = gemKey?.let { GEM_FLOORS[it] } ?: 0f
        val k = random.nextInt((floor * steps).roundToInt(), steps + 1)
        val quality = if (steps == 0) 1f else k.toFloat() / steps
        return EnchantLine(effect = effect.key, tier = tier.key, value = lo + k * step, quality = quality)
    }

    /** [item] with its own bonuses raised by [lines]. Equipment-dependent effects (Vitality, Conservation, Wisdom) don't touch item stats. */
    /**
     * How much harder the endgame %-upgrades (the Legendary-only Empowered line, and Tempering)
     * push ranged strength and magic damage than melee strength. Melee max hit grows with the
     * square of its gear strength, ranged strength is a small share next to the arrow's, and
     * magic damage adds flat to the spell's base hit, so the same % made maxed melee about twice
     * as strong as maxed ranged or magic. Only Empowered and Tempering are scaled, so unenchanted
     * gear and every other enchant line behave exactly as before (2.4.1 balance).
     */
    const val EMPOWERED_RANGED_DAMAGE_SCALE = 4.4
    const val EMPOWERED_MAGIC_DAMAGE_SCALE = 9.0
    /** The same, for Tempering's +10% per tier (tuned separately: it stacks with enchants). */
    const val TEMPER_RANGED_DAMAGE_SCALE = 0.46
    const val TEMPER_MAGIC_DAMAGE_SCALE = 2.63

    /** [f] (e.g. 1.25 for +25%) as it applies to ranged strength or magic damage. */
    fun scaledDamageMult(f: Double, scale: Double): Double = 1.0 + (f - 1.0) * scale

    fun applyToItem(
        item: EquipmentData,
        lines: List<EnchantLine>,
        rangedScale: Double = EMPOWERED_RANGED_DAMAGE_SCALE,
        magicScale: Double = EMPOWERED_MAGIC_DAMAGE_SCALE,
    ): EquipmentData {
        var atk = 1.0; var str = 1.0; var def = 1.0; var eff = 1.0; var cape = 1.0
        var empowered = 0.0
        for (line in lines) {
            val m = line.value / 100.0
            when (EnchantEffect.forKey(line.effect)) {
                EnchantEffect.ACCURACY   -> atk += m
                EnchantEffect.POWER      -> str += m
                EnchantEffect.DEFENSE    -> def += m
                EnchantEffect.EFFICIENCY -> eff += m
                EnchantEffect.EMPOWERED  -> { atk += m; str += m; def += m; eff += m; cape += m; empowered += m }
                else                     -> Unit
            }
        }
        if (atk == 1.0 && str == 1.0 && def == 1.0 && eff == 1.0 && cape == 1.0) return item
        fun Int.x(f: Double) = (this * f).roundToInt()
        fun Int?.xn(f: Double) = this?.let { (it * f).roundToInt() }
        fun Float?.xf(f: Double) = this?.let { (it * f).toFloat() }
        return item.copy(
            attackBonus           = item.attackBonus.x(atk),
            rangedAttackBonus     = item.rangedAttackBonus.xn(atk),
            magicAttackBonus      = item.magicAttackBonus.xn(atk),
            strengthBonus         = item.strengthBonus.x(str),
            rangedStrengthBonus   = item.rangedStrengthBonus.xn(str + empowered * (rangedScale - 1.0)),
            magicDamageBonus      = item.magicDamageBonus.xn(str + empowered * (magicScale - 1.0)),
            defenseBonus          = item.defenseBonus.x(def),
            miningEfficiency      = item.miningEfficiency.xf(eff),
            woodcuttingEfficiency = item.woodcuttingEfficiency.xf(eff),
            fishingEfficiency     = item.fishingEfficiency.xf(eff),
            farmingEfficiency     = item.farmingEfficiency.xf(eff),
            smithingEfficiency    = item.smithingEfficiency.xf(eff),
            firemakingEfficiency  = item.firemakingEfficiency.xf(eff),
            agilityEfficiency     = item.agilityEfficiency.xf(eff),
            cookingEfficiency     = item.cookingEfficiency.xf(eff),
            thievingEfficiency    = item.thievingEfficiency.xf(eff),
            // Empowered capes raise their skill XP bonus too, worn or on the Cape Rack.
            capeBonus             = (item.capeBonus * cape).toFloat(),
        )
    }

    /** [base] with every enchanted item replaced by its enchanted copy. */
    fun applyAll(base: Map<String, EquipmentData>, enchantments: Map<String, List<EnchantLine>>): Map<String, EquipmentData> {
        if (enchantments.isEmpty()) return base
        val out = base.toMutableMap()
        for ((key, lines) in enchantments) {
            val item = base[key] ?: continue
            if (canEnchant(item)) out[key] = applyToItem(item, lines)
        }
        return out
    }

    /** Totals for the effects that depend on what's worn rather than on item stats. */
    fun activeBonuses(
        equipped: Map<String, String?>,
        enchantments: Map<String, List<EnchantLine>>,
        base: Map<String, EquipmentData>,
    ): ActiveEnchantBonuses {
        if (enchantments.isEmpty()) return ActiveEnchantBonuses()
        var hp = 0
        var arrow = 0
        var rune = 0
        val xp = mutableMapOf<String, Int>()
        for ((slot, key) in equipped) {
            if (key == null) continue
            val lines = enchantments[key] ?: continue
            val item = base[key]?.takeIf { canEnchant(it) } ?: continue
            for (line in lines) when (EnchantEffect.forKey(line.effect)) {
                EnchantEffect.VITALITY -> if (slot in EquipSlot.ARMOR_SLOTS) hp += line.value
                EnchantEffect.CONSERVATION -> when (slot) {
                    EquipSlot.WEAPON_RANGED -> arrow += line.value
                    EquipSlot.WEAPON_MAGIC  -> rune += line.value
                }
                EnchantEffect.WISDOM -> toolSkill(item.slot)?.takeIf { slot == item.slot }?.let { skill ->
                    xp[skill] = (xp[skill] ?: 0) + line.value
                }
                else -> Unit
            }
        }
        return ActiveEnchantBonuses(hpLevels = hp / 10, arrowSave = arrow / 100.0, runeSave = rune / 100.0, xpPctBySkill = xp)
    }
}
