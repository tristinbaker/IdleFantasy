package com.fantasyidler.ui.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.ui.viewmodel.ElderQuestsViewModel

private data class LoreFragment(
    @StringRes val title: Int,
    @StringRes val body: Int,
    /** Quest id gating this fragment; null = always shown. */
    val unlockedByQuest: String?,
    @StringRes val unlockHint: Int,
)

private val LORE: List<LoreFragment> = listOf(
    LoreFragment(
        title           = R.string.lore_fragment_prologue_title,
        body            = R.string.lore_fragment_prologue_body,
        unlockedByQuest = null,
        unlockHint      = R.string.lore_fragment_prologue_hint,
    ),

    // Act I fragments
    LoreFragment(
        title           = R.string.lore_fragment_act1_first_steps_title,
        body            = R.string.lore_fragment_act1_first_steps_body,
        unlockedByQuest = "act1_first_steps",
        unlockHint      = R.string.lore_fragment_act1_first_steps_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act1_rowans_cache_title,
        body            = R.string.lore_fragment_act1_rowans_cache_body,
        unlockedByQuest = "act1_rowans_cache",
        unlockHint      = R.string.lore_fragment_act1_rowans_cache_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act1_first_cooking_title,
        body            = R.string.lore_fragment_act1_first_cooking_body,
        unlockedByQuest = "act1_first_cooking",
        unlockHint      = R.string.lore_fragment_act1_first_cooking_hint,
    ),

    // Act II fragments
    LoreFragment(
        title           = R.string.lore_fragment_act2_cutting_vines_title,
        body            = R.string.lore_fragment_act2_cutting_vines_body,
        unlockedByQuest = "act2_cutting_vines",
        unlockHint      = R.string.lore_fragment_act2_cutting_vines_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act2_library_salvage_title,
        body            = R.string.lore_fragment_act2_library_salvage_body,
        unlockedByQuest = "act2_library_salvage",
        unlockHint      = R.string.lore_fragment_act2_library_salvage_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act2_first_armor_title,
        body            = R.string.lore_fragment_act2_first_armor_body,
        unlockedByQuest = "act2_first_armor",
        unlockHint      = R.string.lore_fragment_act2_first_armor_hint,
    ),

    // Act III fragments
    LoreFragment(
        title           = R.string.lore_fragment_act3_ascent_title,
        body            = R.string.lore_fragment_act3_ascent_body,
        unlockedByQuest = "act3_ascent",
        unlockHint      = R.string.lore_fragment_act3_ascent_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act3_voidsteel_study_title,
        body            = R.string.lore_fragment_act3_voidsteel_study_body,
        unlockedByQuest = "act3_voidsteel_study",
        unlockHint      = R.string.lore_fragment_act3_voidsteel_study_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act3_grove_gear_title,
        body            = R.string.lore_fragment_act3_grove_gear_body,
        unlockedByQuest = "act3_grove_gear",
        unlockHint      = R.string.lore_fragment_act3_grove_gear_hint,
    ),

    // Act IV fragments
    LoreFragment(
        title           = R.string.lore_fragment_act4_descent_title,
        body            = R.string.lore_fragment_act4_descent_body,
        unlockedByQuest = "act4_descent",
        unlockHint      = R.string.lore_fragment_act4_descent_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act4_full_set_title,
        body            = R.string.lore_fragment_act4_full_set_body,
        unlockedByQuest = "act4_full_set",
        unlockHint      = R.string.lore_fragment_act4_full_set_hint,
    ),
    LoreFragment(
        title           = R.string.lore_fragment_act4_face_last_elder_title,
        body            = R.string.lore_fragment_act4_face_last_elder_body,
        unlockedByQuest = "act4_face_last_elder",
        unlockHint      = R.string.lore_fragment_act4_face_last_elder_hint,
    ),
)

/** Lore Master: the isle's world-building. Fragments drip out as the quest chain
 *  advances. Reads like a story, from Rowan's arrival on the isle to the truth of
 *  what the Last Elder was. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoreMasterScreen(
    onBack: () -> Unit,
    questsVm: ElderQuestsViewModel = hiltViewModel(),
) {
    val questsState by questsVm.state.collectAsState()
    val completed = questsState.completedIds

    val discovered = LORE.count { it.unlockedByQuest == null || it.unlockedByQuest in completed }
    val total = LORE.size

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.elder_isle_lore_master_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier            = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Spacer(Modifier.height(8.dp)) }

            item {
                Surface(
                    shape    = RoundedCornerShape(16.dp),
                    color    = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text       = stringResource(R.string.lore_master_fragments),
                                style      = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier   = Modifier.weight(1f),
                            )
                            Text(
                                text  = stringResource(R.string.lore_master_count, discovered, total),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text  = stringResource(R.string.lore_master_intro),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(LORE, key = { it.title }) { fragment ->
                val unlocked = fragment.unlockedByQuest == null || fragment.unlockedByQuest in completed
                LoreFragmentCard(fragment, unlocked)
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun LoreFragmentCard(fragment: LoreFragment, unlocked: Boolean) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape    = CircleShape,
                    color    = if (unlocked) MaterialTheme.colorScheme.primaryContainer
                               else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector        = if (unlocked) Icons.Filled.Check else Icons.Filled.Lock,
                            contentDescription = null,
                            tint               = if (unlocked) MaterialTheme.colorScheme.primary
                                                 else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier           = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text       = stringResource(fragment.title),
                    style      = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color      = if (unlocked) MaterialTheme.colorScheme.onSurface
                                 else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            if (unlocked) {
                Text(
                    text  = stringResource(fragment.body),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Text(
                    text  = stringResource(fragment.unlockHint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
