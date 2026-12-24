package com.fantasyidler.data.model

import com.fantasyidler.data.json.EquipmentData
import kotlin.math.roundToInt

/**
 * Hard Mode Tempering: a Whetstone raises one combat item's own bonuses by [PCT_PER_TIER]
 * percent per tier, up to [MAX_TIER]. Tempers are stored per item type in
 * [HardModeState.tempers] and apply underneath enchants, so enchant percentages multiply the
 * Tempered stats.
 */
object Tempering {
    const val MAX_TIER = 3
    const val PCT_PER_TIER = 10

    /** The Whetstone that takes an item from tier N to N + 1, indexed by N. */
    val STONES: List<String> = listOf("cinder_whetstone", "forgefire_whetstone", "starsteel_whetstone")

    fun stoneForNext(currentTier: Int): String? = STONES.getOrNull(currentTier)

    /**
     * Combat weapons and armor only. Heirlooms and Elder gear are never Tempered (same rule as
     * enchanting), and neither are tools or the isle signet.
     */
    fun canTemper(item: EquipmentData): Boolean =
        Enchanting.canEnchant(item) && Enchanting.category(item).let { it == EnchantCategory.WEAPON || it == EnchantCategory.ARMOR }

    fun multiplier(tier: Int): Double = 1.0 + PCT_PER_TIER * tier.coerceIn(0, MAX_TIER) / 100.0

    /** [item] with its combat bonuses raised for [tier]. */
    fun applyToItem(
        item: EquipmentData,
        tier: Int,
        rangedScale: Double = Enchanting.TEMPER_RANGED_DAMAGE_SCALE,
        magicScale: Double = Enchanting.TEMPER_MAGIC_DAMAGE_SCALE,
    ): EquipmentData {
        if (tier <= 0) return item
        val f = multiplier(tier)
        fun Int.x() = (this * f).roundToInt()
        fun Int?.xn(m: Double = f) = this?.let { (it * m).roundToInt() }
        return item.copy(
            attackBonus         = item.attackBonus.x(),
            rangedAttackBonus   = item.rangedAttackBonus.xn(),
            magicAttackBonus    = item.magicAttackBonus.xn(),
            strengthBonus       = item.strengthBonus.x(),
            rangedStrengthBonus = item.rangedStrengthBonus.xn(Enchanting.scaledDamageMult(f, rangedScale)),
            magicDamageBonus    = item.magicDamageBonus.xn(Enchanting.scaledDamageMult(f, magicScale)),
            defenseBonus        = item.defenseBonus.x(),
        )
    }

    /** [base] with every Tempered item replaced by its Tempered copy. */
    fun applyAll(base: Map<String, EquipmentData>, tempers: Map<String, Int>): Map<String, EquipmentData> {
        if (tempers.isEmpty()) return base
        val out = base.toMutableMap()
        for ((key, tier) in tempers) {
            val item = base[key] ?: continue
            if (canTemper(item)) out[key] = applyToItem(item, tier)
        }
        return out
    }
}
