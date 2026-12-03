package com.fantasyidler.repository

import com.fantasyidler.data.json.CarnivalPrize
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.simulator.PetBattle
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CarnivalRepository @Inject constructor(
    private val playerRepo: PlayerRepository,
    private val gameData: GameDataRepository,
    private val json: Json,
) {

    val prizes: Map<String, CarnivalPrize> by lazy {
        json.decodeFromString(gameData.loadAsset("data/carnival_prizes.json"))
    }

    /** A pet prize can be bought again until duplicates have no tier left to raise. */
    fun petMaxed(petId: String, owned: List<OwnedPet>): Boolean {
        val pet = owned.firstOrNull { it.id == petId } ?: return false
        return pet.ascension >= (gameData.pets[petId]?.let { PetBattle.maxAscension(it) } ?: 0)
    }

    suspend fun ticketBalance(): Int =
        playerRepo.getInventory()["carnival_ticket"] ?: 0

    /**
     * Deduct [ticketCost] tickets and add [itemKey] to inventory (or pet list if it's a pet prize; buying
     * an owned pet again raises its tier). Returns false if insufficient tickets, or the pet is fully ascended.
     */
    suspend fun redeemForItem(itemKey: String, ticketCost: Int): Boolean = playerRepo.withLock {
        val inventory = playerRepo.getInventoryUnlocked()
        if ((inventory["carnival_ticket"] ?: 0) < ticketCost) return@withLock false
        val prize = prizes[itemKey]
        if (prize?.type == "pet" && petMaxed(itemKey, playerRepo.getOwnedPets())) return@withLock false
        playerRepo.consumeItemsUnlocked(mapOf("carnival_ticket" to ticketCost))

        if (prize?.type == "pet") {
            playerRepo.awardPetUnlocked(itemKey, gameData.pets[itemKey]?.boostPercent ?: 0)
        } else {
            playerRepo.addItemUnlocked(itemKey, 1)
        }
        true
    }

    data class RedeemXpResult(val success: Boolean, val breakdown: PlayerRepository.FlatXpBreakdown? = null)

    /** Deduct [ticketCost] tickets and grant [xpAmount] XP in [skillKey]. Returns failure if insufficient tickets. */
    suspend fun redeemForXp(skillKey: String, xpAmount: Long, ticketCost: Int): RedeemXpResult = playerRepo.withLock {
        val inventory = playerRepo.getInventoryUnlocked()
        if ((inventory["carnival_ticket"] ?: 0) < ticketCost) return@withLock RedeemXpResult(false)
        playerRepo.consumeItemsUnlocked(mapOf("carnival_ticket" to ticketCost))
        val breakdown = playerRepo.previewFlatXpGrant(skillKey, xpAmount)
        playerRepo.applyMultiSkillResultsUnlocked(
            mapOf(skillKey to xpAmount),
            emptyMap(),
            0L,
        )
        RedeemXpResult(true, breakdown)
    }


    /** Award tickets directly (used by active minigames). */
    suspend fun awardTickets(count: Int) {
        if (count > 0) playerRepo.addItem("carnival_ticket", count)
    }
}
