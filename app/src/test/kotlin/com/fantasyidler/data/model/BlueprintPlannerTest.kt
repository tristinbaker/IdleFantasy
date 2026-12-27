package com.fantasyidler.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlueprintPlannerTest {

    private val oakLogs   = BlueprintStepSpec("oak_log", emptyMap(), 1, gathering = true, levelRequired = 15)
    private val oakPlanks = BlueprintStepSpec("oak_plank", mapOf("oak_log" to 1), 1, gathering = false, levelRequired = 15)
    private val ironOre   = BlueprintStepSpec("iron_ore", emptyMap(), 1, gathering = true, levelRequired = 15)
    private val ironBars  = BlueprintStepSpec("iron_bar", mapOf("iron_ore" to 1), 1, gathering = false, levelRequired = 15)
    private val ironNails = BlueprintStepSpec("iron_nail", mapOf("iron_bar" to 1), 15, gathering = false, levelRequired = 15)
    private val oakTable  = BlueprintStepSpec("oak_table", mapOf("oak_plank" to 4, "iron_nail" to 8), 1, gathering = false, levelRequired = 20)

    private val oakTableChain = listOf(oakLogs, oakPlanks, ironOre, ironBars, ironNails, oakTable)

    @Test
    fun `oak tables size every step backwards`() {
        val plan = BlueprintPlanner.plan(oakTableChain, target = 100, stock = null)
        // 400 planks from 400 logs; 800 nails round up to 54 crafts (810), from 54 bars and 54 ore.
        assertEquals(listOf(400, 400, 54, 54, 810, 100), plan)
    }

    @Test
    fun `stock covers intermediates but never the final product`() {
        val stock = mapOf("oak_plank" to 100, "iron_ore" to 4, "oak_table" to 50)
        val plan = BlueprintPlanner.plan(oakTableChain, target = 100, stock = stock)
        assertEquals(listOf(300, 300, 50, 54, 810, 100), plan)
    }

    @Test
    fun `missing step is reported`() {
        val issues = BlueprintPlanner.validate(listOf(oakLogs, oakPlanks, ironOre, ironNails, oakTable), emptySet())
        assertTrue(issues.contains(BlueprintIssue.MissingInput(3, "iron_bar")))
    }

    @Test
    fun `from stock inputs need no step`() {
        val issues = BlueprintPlanner.validate(listOf(ironNails, oakPlanks, oakTable), setOf("iron_bar", "oak_log"))
        assertTrue(issues.isEmpty())
    }

    @Test
    fun `duplicate outputs and empty blueprints are rejected`() {
        assertTrue(BlueprintPlanner.validate(listOf(oakLogs, oakLogs), emptySet()).contains(BlueprintIssue.DuplicateOutput(1, "oak_log")))
        assertEquals(listOf(BlueprintIssue.Empty), BlueprintPlanner.validate(emptyList(), emptySet()))
    }

    @Test
    fun `crafts remaining rounds up to whole batches`() {
        assertEquals(54, BlueprintPlanner.craftsRemaining(ironNails, 810, 0))
        assertEquals(1, BlueprintPlanner.craftsRemaining(ironNails, 810, 800))
        assertEquals(0, BlueprintPlanner.craftsRemaining(ironNails, 810, 810))
    }

    @Test
    fun `next step skips finished and empty steps`() {
        assertEquals(1, BlueprintPlanner.nextStep(listOf(400, 400, 0), listOf(402, 0, 0)))
        assertEquals(0, BlueprintPlanner.nextStep(listOf(410, 400, 0), listOf(402, 400, 0)))
        assertNull(BlueprintPlanner.nextStep(listOf(400, 0), listOf(400, 0)))
    }

    @Test
    fun `ash catalyst is sized and must come from a step or stock`() {
        val logs   = BlueprintStepSpec("oak_log", emptyMap(), 1, gathering = true, levelRequired = 15)
        val ashes  = BlueprintStepSpec("oak_ashes", mapOf("oak_log" to 1), 1, gathering = false, levelRequired = 15)
        val runes  = BlueprintStepSpec(
            "fire_rune", mapOf("rune_essence" to 1), outputPerCraft = 3, gathering = false, levelRequired = 1,
            catalyst = "oak_ashes", craftsPerCatalyst = 10,
        )
        // 300 runes at 3 per craft = 100 crafts = 100 essence and 10 ashes from 10 logs.
        assertEquals(listOf(10, 10, 300), BlueprintPlanner.plan(listOf(logs, ashes, runes), 300, stock = null))
        assertEquals(mapOf("rune_essence" to 101, "oak_ashes" to 11), runes.inputsFor(101))
        assertTrue(BlueprintPlanner.validate(listOf(runes), setOf("rune_essence"))
            .contains(BlueprintIssue.MissingInput(0, "oak_ashes")))
        assertTrue(BlueprintPlanner.validate(listOf(runes), setOf("rune_essence", "oak_ashes")).isEmpty())
    }

    @Test
    fun `gems a recipe needs are assigned to the earlier mining step`() {
        val gems = setOf("sapphire", "ruby")
        val silverOre = BlueprintStepSpec("silver_ore", emptyMap(), 1, gathering = true, levelRequired = 20, byproducts = gems)
        val silverBar = BlueprintStepSpec("silver_bar", mapOf("silver_ore" to 1), 1, gathering = false, levelRequired = 20)
        val ring      = BlueprintStepSpec("silver_sapphire_ring", mapOf("silver_bar" to 1, "sapphire" to 1), 1, gathering = false, levelRequired = 25)
        val chain = listOf(silverOre, silverBar, ring)

        assertTrue(BlueprintPlanner.validate(chain, emptySet()).isEmpty())
        val plan = BlueprintPlanner.planWithExtras(chain, target = 10, stock = null)
        assertEquals(listOf(10, 10, 10), plan.units)
        assertEquals(mapOf("sapphire" to 10), plan.extras[0])

        val withStock = BlueprintPlanner.planWithExtras(chain, target = 10, stock = mapOf("sapphire" to 4))
        assertEquals(mapOf("sapphire" to 6), withStock.extras[0])

        // Ore is done but the gems aren't: the mining step keeps going.
        assertEquals(0, BlueprintPlanner.nextStep(plan.units, listOf(60, 0, 0), 0, plan.extras, listOf(mapOf("sapphire" to 3), emptyMap(), emptyMap())))
        assertEquals(1, BlueprintPlanner.nextStep(plan.units, listOf(60, 0, 0), 0, plan.extras, listOf(mapOf("sapphire" to 12), emptyMap(), emptyMap())))
    }
}
