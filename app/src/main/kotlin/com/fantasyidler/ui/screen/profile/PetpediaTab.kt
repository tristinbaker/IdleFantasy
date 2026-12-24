package com.fantasyidler.ui.screen.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import com.fantasyidler.ui.components.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fantasyidler.R
import com.fantasyidler.data.json.PetData
import com.fantasyidler.repository.HiddenAchievements
import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.ui.components.CompletionProgressBar
import com.fantasyidler.ui.screen.AppBannerCenter
import com.fantasyidler.ui.screen.PetIcon
import com.fantasyidler.ui.screen.SlotSectionHeader
import com.fantasyidler.ui.screen.ascensionStars
import com.fantasyidler.ui.screen.petBoostText
import com.fantasyidler.ui.screen.SESSION_MINUTES_EFFECT
import com.fantasyidler.ui.screen.sessionMinutesBoostText
import com.fantasyidler.ui.screen.rarityName
import com.fantasyidler.ui.screen.typeName
import com.fantasyidler.ui.theme.ScaledSheetContent
import com.fantasyidler.util.GameStrings

/** Elder Isle pets get their own numbered list, hidden until the isle is unlocked (same rule as the Pets tab). */
private val ELDER_ISLE_PET_IDS = HiddenAchievements.ELDER_ISLE_PET_IDS

/** Base stats sit around 50 to 80, so bars fill against a flat 100. */
private const val STAT_BAR_MAX = 100f

/** One Petpedia entry; [number] counts within its region in pets.json order, so new pets append. */
private data class PetpediaEntry(val number: Int, val pet: PetData)

private enum class PetpediaFilter { ALL, MISSING, NOT_ASCENDED }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PetpediaTab(
    allPets: Map<String, PetData>,
    ownedPetIds: Set<String>,
    petXp: Map<String, Long>,
    petAscension: Map<String, Int>,
    elderIsleUnlocked: Boolean,
) {
    var filter by rememberSaveable { mutableStateOf(PetpediaFilter.ALL) }
    var selected by remember { mutableStateOf<PetpediaEntry?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val mainland = remember(allPets) {
        allPets.values.filter { it.id !in ELDER_ISLE_PET_IDS }.mapIndexed { i, pet -> PetpediaEntry(i + 1, pet) }
    }
    val elder = remember(allPets, elderIsleUnlocked) {
        if (!elderIsleUnlocked) emptyList()
        else allPets.values.filter { it.id in ELDER_ISLE_PET_IDS }.mapIndexed { i, pet -> PetpediaEntry(i + 1, pet) }
    }
    val total = mainland.size + elder.size
    val found = mainland.count { it.pet.id in ownedPetIds } + elder.count { it.pet.id in ownedPetIds }
    val regions = listOfNotNull(
        stringResource(R.string.petpedia_region_mainland) to mainland,
        if (elder.isNotEmpty()) stringResource(R.string.elder_isle_title) to elder else null,
    ).map { (name, entries) ->
        name to when (filter) {
            PetpediaFilter.ALL          -> entries
            PetpediaFilter.MISSING      -> entries.filter { it.pet.id !in ownedPetIds }
            PetpediaFilter.NOT_ASCENDED -> entries.filter {
                it.pet.id in ownedPetIds && (petAscension[it.pet.id] ?: 0) < PetBattle.maxAscension(it.pet)
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "petpedia_header") {
            Column {
                CompletionProgressBar(
                    completed = found,
                    total     = total,
                    label     = stringResource(R.string.achievements_progress_bar),
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = filter == PetpediaFilter.ALL,
                        onClick  = { filter = PetpediaFilter.ALL },
                        label    = { Text(stringResource(R.string.bestiary_filter_all)) },
                    )
                    FilterChip(
                        selected = filter == PetpediaFilter.MISSING,
                        onClick  = { filter = PetpediaFilter.MISSING },
                        label    = { Text(stringResource(R.string.bestiary_filter_missing)) },
                    )
                    FilterChip(
                        selected = filter == PetpediaFilter.NOT_ASCENDED,
                        onClick  = { filter = PetpediaFilter.NOT_ASCENDED },
                        label    = { Text(stringResource(R.string.petpedia_filter_not_ascended)) },
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (regions.all { it.second.isEmpty() }) {
            item(key = "petpedia_all_found") {
                Text(
                    text      = stringResource(
                        if (filter == PetpediaFilter.NOT_ASCENDED) R.string.petpedia_all_ascended else R.string.petpedia_all_found
                    ),
                    style     = MaterialTheme.typography.bodyLarge,
                    color     = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier  = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
        regions.forEach { (regionName, entries) ->
            if (entries.isEmpty()) return@forEach
            // Before the isle unlocks there is only one list, and a lone "Mainland" header would hint at another.
            if (regions.size > 1) item(key = "region_$regionName") { SlotSectionHeader(regionName) }
            items(entries, key = { it.pet.id }) { entry ->
                PetpediaRow(
                    entry   = entry,
                    owned   = entry.pet.id in ownedPetIds,
                    xp      = petXp[entry.pet.id] ?: 0L,
                    ascension = petAscension[entry.pet.id] ?: 0,
                    onClick = { selected = entry },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        item(key = "petpedia_footer") { Spacer(Modifier.height(16.dp)) }
    }

    selected?.let { entry ->
        ModalBottomSheet(
            onDismissRequest = { selected = null },
            sheetState       = sheetState,
        ) {
            ScaledSheetContent {
                PetpediaDetail(
                    entry = entry,
                    owned = entry.pet.id in ownedPetIds,
                    xp    = petXp[entry.pet.id] ?: 0L,
                    ascension = petAscension[entry.pet.id] ?: 0,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// List
// ---------------------------------------------------------------------------

@Composable
private fun PetpediaRow(entry: PetpediaEntry, owned: Boolean, xp: Long, ascension: Int, onClick: () -> Unit) {
    val pet = entry.pet
    val alpha = if (owned) 1f else 0.38f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text       = stringResource(R.string.petpedia_number, entry.number),
            style      = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color      = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier   = Modifier.width(36.dp),
        )
        PetIcon(
            petId         = pet.id,
            fallbackEmoji = pet.emoji,
            modifier      = Modifier.size(40.dp),
            silhouette    = !owned,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text       = GameStrings.petName(LocalContext.current, pet.id),
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color      = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            )
            val stars = if (owned) ascensionStars(ascension, PetBattle.maxAscension(pet)) else ""
            Text(
                text  = stringResource(R.string.petpedia_subtitle, rarityName(pet.rarity), typeName(pet.battleType)) +
                    if (stars.isEmpty()) "" else "  $stars",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
            )
        }
        Spacer(Modifier.width(8.dp))
        // The boost the old Pets tab showed: what it gives right now if owned, its base if not.
        Column(horizontalAlignment = Alignment.End) {
            val shownPercent = if (owned) PetBattle.boostPercent(pet.boostPercent, xp) else pet.boostPercent
            Text(
                text  = if (pet.effectType == SESSION_MINUTES_EFFECT) sessionMinutesBoostText(LocalContext.current, shownPercent)
                        else stringResource(
                    if (pet.effectType == "coin_boost") R.string.format_coin_boost_percent
                    else R.string.format_xp_boost_percent,
                    shownPercent,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = if (owned) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
            )
            if (owned) {
                Text(
                    text  = stringResource(R.string.pet_battle_level, PetBattle.level(xp)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Detail sheet
// ---------------------------------------------------------------------------

/**
 * Where to find, bonus, stats and moves show for every pet so players know what to hunt.
 * The entry text and evolved names stay hidden until the pet is found. Tapping an owned
 * pet's portrait shows a happy message.
 */
@Composable
private fun PetpediaDetail(entry: PetpediaEntry, owned: Boolean, xp: Long, ascension: Int) {
    val pet = entry.pet
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val level = PetBattle.level(xp)
    val stage = PetBattle.stage(level)
    val unlockLevels = listOf(1, PetBattle.STAGE_2_LEVEL, PetBattle.STAGE_3_LEVEL)

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (owned) Modifier.clickable {
                        val messages = context.resources.getStringArray(R.array.profile_pet_happy_messages)
                        AppBannerCenter.enqueue(String.format(messages.random(), GameStrings.petStageName(context, pet.id, stage)))
                    } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                PetIcon(
                    petId         = pet.id,
                    fallbackEmoji = pet.emoji,
                    modifier      = Modifier.size(64.dp),
                    silhouette    = !owned,
                    emojiStyle    = MaterialTheme.typography.displaySmall,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text       = stringResource(R.string.petpedia_number, entry.number),
                    style      = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color      = muted,
                )
                Text(
                    text       = GameStrings.petName(context, pet.id),
                    style      = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text  = stringResource(R.string.petpedia_subtitle, rarityName(pet.rarity), typeName(pet.battleType)),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
                if (owned) {
                    Text(
                        text  = stringResource(R.string.pet_arena_name_level, GameStrings.petStageName(context, pet.id, stage), level),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        PetpediaSectionHeader(stringResource(R.string.petpedia_entry))
        val lore = GameStrings.petLore(context, pet.id)
        if (owned && lore.isNotEmpty()) {
            Text(lore, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                text      = stringResource(R.string.petpedia_entry_locked),
                style     = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color     = muted,
            )
        }
        Spacer(Modifier.height(8.dp))

        PetpediaSectionHeader(stringResource(R.string.petpedia_where_to_find))
        Text(GameStrings.petSource(context, pet.id) ?: pet.source, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))

        PetpediaSectionHeader(stringResource(R.string.petpedia_bonus))
        Text(
            text  = petBoostText(context, pet, if (owned) PetBattle.boostPercent(pet.boostPercent, xp) else pet.boostPercent),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(stringResource(R.string.pet_arena_boost_note), style = MaterialTheme.typography.bodySmall, color = muted)
        if (owned) {
            val maxAscension = PetBattle.maxAscension(pet)
            Text(
                text  = when {
                    pet.singleSource           -> stringResource(R.string.pet_details_single_source)
                    maxAscension <= 0          -> stringResource(R.string.pet_details_top_tier)
                    ascension >= maxAscension  -> stringResource(R.string.pet_details_ascended_max, ascensionStars(ascension, maxAscension))
                    else -> stringResource(R.string.pet_details_ascension, ascensionStars(ascension, maxAscension), ascension, maxAscension)
                },
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        }
        Spacer(Modifier.height(8.dp))

        PetpediaSectionHeader(stringResource(R.string.petpedia_base_stats))
        PetpediaStatBar(stringResource(R.string.bestiary_stat_attack), pet.baseAttack)
        PetpediaStatBar(stringResource(R.string.bestiary_stat_defense), pet.baseDefense)
        PetpediaStatBar(stringResource(R.string.bestiary_stat_hp), pet.baseHp)
        Text(
            text  = stringResource(
                R.string.pet_details_matchups,
                typeName(pet.battleType),
                typeName(PetBattle.strongAgainst(pet.battleType)),
                typeName(PetBattle.weakAgainst(pet.battleType)),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        if (pet.singleSource) {
            Text(stringResource(R.string.pet_arena_unique_strength), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Spacer(Modifier.height(8.dp))

        PetpediaSectionHeader(stringResource(R.string.petpedia_evolutions))
        unlockLevels.forEachIndexed { i, unlockLevel ->
            val name = if (owned || i == 0) GameStrings.petStageName(context, pet.id, i + 1)
                       else stringResource(R.string.petpedia_unknown)
            Text(
                text       = stringResource(R.string.pet_details_move_line, unlockLevel, name),
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = if (owned && stage == i + 1) FontWeight.Bold else FontWeight.Normal,
            )
        }
        Spacer(Modifier.height(8.dp))

        PetpediaSectionHeader(stringResource(R.string.pet_details_moves))
        PetBattle.movesOf(pet.battleType).forEachIndexed { i, move ->
            Text(
                text  = stringResource(R.string.pet_details_move_line, unlockLevels.getOrElse(i) { 1 }, GameStrings.petMoveName(context, move)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            text  = stringResource(R.string.pet_details_special, PetBattle.STAGE_2_LEVEL, GameStrings.petMoveName(context, PetBattle.specialOf(pet.battleType))),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun PetpediaStatBar(label: String, value: Int) {
    Row(
        modifier          = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text     = label,
            style    = MaterialTheme.typography.bodySmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(88.dp),
        )
        LinearProgressIndicator(
            progress          = { (value / STAT_BAR_MAX).coerceIn(0f, 1f) },
            gapSize           = 0.dp,
            drawStopIndicator = {},
            modifier          = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)),
            color             = MaterialTheme.colorScheme.primary,
            trackColor        = MaterialTheme.colorScheme.surfaceVariant,
        )
        Text(
            text       = value.toString(),
            style      = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            textAlign  = TextAlign.End,
            modifier   = Modifier.width(32.dp),
        )
    }
}

@Composable
private fun PetpediaSectionHeader(text: String) {
    Text(
        text       = text,
        style      = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color      = MaterialTheme.colorScheme.primary,
    )
}
