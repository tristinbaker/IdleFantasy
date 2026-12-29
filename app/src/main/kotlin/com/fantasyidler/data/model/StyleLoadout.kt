package com.fantasyidler.data.model

import com.fantasyidler.data.json.EquipmentData

/** Pure rules for each combat style's remembered armor (PlayerFlags.armorLoadouts). */
object StyleLoadout {

    /**
     * [current] with [style]'s remembered armor applied. A two-handed weapon in the style's
     * own slot clears SHIELD; slots the loadout never recorded, and recorded items no longer
     * owned or not yet equippable, keep what [current] has.
     */
    fun equippedFor(
        style: String,
        current: Map<String, String?>,
        armorLoadouts: Map<String, Map<String, String?>>,
        inventory: Map<String, Int>,
        skillLevels: Map<String, Int>,
        equipment: Map<String, EquipmentData>,
    ): Map<String, String?> {
        val result = current.toMutableMap()
        val weaponSlotForStyle = EquipSlot.WEAPON_SLOTS.firstOrNull { EquipSlot.combatStyleForSlot(it) == style }
        val twoHanded = equipment[current[weaponSlotForStyle]]?.twoHanded == true
        // Cleared rather than skipped: the previous style's shield would otherwise stay on
        // alongside the 2H weapon (issue #1601).
        if (twoHanded) result[EquipSlot.SHIELD] = null
        val loadout = armorLoadouts[style]
        if (loadout.isNullOrEmpty()) return result
        for (slot in EquipSlot.ARMOR_SLOTS) {
            if (!loadout.containsKey(slot)) continue
            if (slot == EquipSlot.SHIELD && twoHanded) continue
            val configuredKey = loadout[slot]
            if (configuredKey == null) {
                result[slot] = null
            } else {
                val item = equipment[configuredKey]
                val owned = (inventory[configuredKey] ?: 0) > 0
                val levelOk = item != null && item.requirements.all { (skill, lvl) -> (skillLevels[skill] ?: 1) >= lvl }
                if (item != null && owned && levelOk) result[slot] = configuredKey
            }
        }
        return result
    }

    /**
     * Gear a queued combat entry fights with. Same style as the live one: live gear, so armor
     * changes made while queued still apply (issue #1430). A different style: that style's
     * remembered armor, since switching styles after queueing otherwise paired the queued
     * weapon with the other style's armor (issue #2296).
     */
    fun forQueuedEntry(
        queuedWeaponSlot: String?,
        activeWeaponSlot: String?,
        equipped: Map<String, String?>,
        armorLoadouts: Map<String, Map<String, String?>>,
        inventory: Map<String, Int>,
        skillLevels: Map<String, Int>,
        equipment: Map<String, EquipmentData>,
    ): Map<String, String?> {
        val queuedStyle = queuedWeaponSlot?.let { EquipSlot.combatStyleForSlot(it) } ?: return equipped
        val activeStyle = activeWeaponSlot?.let { EquipSlot.combatStyleForSlot(it) }
        if (queuedStyle == activeStyle) return equipped
        return equippedFor(queuedStyle, equipped, armorLoadouts, inventory, skillLevels, equipment)
    }
}
