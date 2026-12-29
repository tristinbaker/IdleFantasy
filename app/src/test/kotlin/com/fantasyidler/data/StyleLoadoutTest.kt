package com.fantasyidler.data

import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.StyleLoadout
import org.junit.Assert.assertEquals
import org.junit.Test

class StyleLoadoutTest {

    private val equipment = mapOf(
        "bow"       to EquipmentData(name = "bow", displayName = "Bow", slot = EquipSlot.WEAPON_RANGED, twoHanded = true),
        "scimitar"  to EquipmentData(name = "scimitar", displayName = "Scimitar", slot = EquipSlot.WEAPON_STR),
        "plate"     to EquipmentData(name = "plate", displayName = "Plate", slot = EquipSlot.BODY),
        "hide_body" to EquipmentData(name = "hide_body", displayName = "Hide Body", slot = EquipSlot.BODY),
        "kite"      to EquipmentData(name = "kite", displayName = "Kite", slot = EquipSlot.SHIELD),
    )
    private val inventory = equipment.keys.associateWith { 1 }

    // Strength tab active: its plate and shield are worn, both weapons sit in their own slots.
    private val liveStrength = mapOf(
        EquipSlot.WEAPON_STR    to "scimitar",
        EquipSlot.WEAPON_RANGED to "bow",
        EquipSlot.BODY          to "plate",
        EquipSlot.SHIELD        to "kite",
    )
    private val loadouts = mapOf(
        "ranged"   to mapOf(EquipSlot.BODY to "hide_body", EquipSlot.SHIELD to null),
        "strength" to mapOf(EquipSlot.BODY to "plate", EquipSlot.SHIELD to "kite"),
    )

    @Test fun queuedStyleDifferentFromLiveUsesItsOwnArmor() {
        val gear = StyleLoadout.forQueuedEntry(
            EquipSlot.WEAPON_RANGED, EquipSlot.WEAPON_STR, liveStrength, loadouts, inventory, emptyMap(), equipment,
        )
        assertEquals("hide_body", gear[EquipSlot.BODY])
        assertEquals(null, gear[EquipSlot.SHIELD])
    }

    @Test fun queuedStyleSameAsLiveKeepsLiveGear() {
        val gear = StyleLoadout.forQueuedEntry(
            EquipSlot.WEAPON_STR, EquipSlot.WEAPON_STR, liveStrength, loadouts, inventory, emptyMap(), equipment,
        )
        assertEquals(liveStrength, gear)
    }

    @Test fun noQueuedSlotKeepsLiveGear() {
        val gear = StyleLoadout.forQueuedEntry(null, EquipSlot.WEAPON_STR, liveStrength, loadouts, inventory, emptyMap(), equipment)
        assertEquals(liveStrength, gear)
    }

    @Test fun unownedLoadoutPieceKeepsWhatIsWorn() {
        val gear = StyleLoadout.forQueuedEntry(
            EquipSlot.WEAPON_RANGED, EquipSlot.WEAPON_STR, liveStrength, loadouts, inventory - "hide_body", emptyMap(), equipment,
        )
        assertEquals("plate", gear[EquipSlot.BODY])
    }

    @Test fun twoHandedStyleDropsShieldEvenWithoutALoadout() {
        val gear = StyleLoadout.forQueuedEntry(
            EquipSlot.WEAPON_RANGED, EquipSlot.WEAPON_STR, liveStrength, emptyMap(), inventory, emptyMap(), equipment,
        )
        assertEquals(null, gear[EquipSlot.SHIELD])
    }
}
