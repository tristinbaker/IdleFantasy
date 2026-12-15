package com.fantasyidler.ui.screen.skills

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fantasyidler.R
import com.fantasyidler.ui.components.RowGroupPosition
import com.fantasyidler.ui.components.ChipUnselectedTint
import com.fantasyidler.data.model.Skills
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatXp
import com.fantasyidler.ui.theme.LocalSkillColorMode

/**
 * Shared look for the skill activity sheets, modelled on the Enchanting screen: a tinted level
 * header with an XP bar, then rounded activity cards in the skill's accent colour.
 */

/** What the open sheet's header shows. Provided by the sheet host; null outside a skill sheet. */
data class SkillSheetInfo(
    val skill: String,
    val level: Int,
    val xp: Long,
    /** Display name and level of the next activity this skill unlocks, or null when there's none. */
    val nextUnlockName: String? = null,
    val nextUnlockLevel: Int = 0,
)

val LocalSkillSheetInfo = compositionLocalOf<SkillSheetInfo?> { null }

/**
 * Each skill's accent: header glow, icon tiles, card borders and action pills. Follows
 * Settings > Skill colours ([LocalSkillColorMode]).
 */
@Composable
fun skillAccent(skill: String): Color = when (LocalSkillColorMode.current) {
    "theme"    -> MaterialTheme.colorScheme.primary
    "category" -> categoryAccent(skill)
    else       -> perSkillAccent(skill)
}

/** Text drawn on a filled accent (action pills, Scribe buttons). */
@Composable
fun onSkillAccent(): Color =
    if (LocalSkillColorMode.current == "theme") MaterialTheme.colorScheme.onPrimary else Color(0xFF1A1A1A)

/** One accent per Skills tab section: gathering green, crafting blue, support yellow, combat red. */
private fun categoryAccent(skill: String): Color = when (skill) {
    Skills.AGILITY, Skills.PRAYER, Skills.MERCANTILE -> Color(0xFFE8C04A)
    in Skills.GATHERING       -> Color(0xFF6FAE5B)
    in Skills.CRAFTING_SKILLS -> Color(0xFF4FA3D9)
    in Skills.COMBAT, Skills.SLAYER, "combat", "boss", "tower", "expedition" -> Color(0xFFD66A5E)
    else                      -> Color(0xFF8A9BB0)
}

private fun perSkillAccent(skill: String): Color = when (skill) {
    Skills.MINING       -> Color(0xFFB08A6A)
    Skills.WOODCUTTING  -> Color(0xFF6FAE5B)
    Skills.FISHING      -> Color(0xFF4FA3D9)
    Skills.FARMING      -> Color(0xFF8DBF4A)
    Skills.FIREMAKING   -> Color(0xFFF07A3E)
    Skills.AGILITY      -> Color(0xFF3FBFA8)
    Skills.THIEVING     -> Color(0xFF9B7FD1)
    Skills.SMITHING     -> Color(0xFF9AA7B4)
    Skills.COOKING      -> Color(0xFFE5A04A)
    Skills.FLETCHING    -> Color(0xFF7FB069)
    Skills.CRAFTING     -> Color(0xFFD08BB5)
    Skills.HERBLORE     -> Color(0xFF5CB85C)
    Skills.CONSTRUCTION -> Color(0xFFC49A6C)
    Skills.RUNECRAFTING -> Color(0xFF6C8CE8)
    Skills.PRAYER       -> Color(0xFFE8D27A)
    Skills.MERCANTILE   -> Color(0xFFF2C23A)
    Skills.ENCHANTING   -> Color(0xFFB065D8)
    Skills.ATTACK       -> Color(0xFFD66A5E)
    Skills.STRENGTH     -> Color(0xFFC98A3E)
    Skills.DEFENSE      -> Color(0xFF5B8DD6)
    Skills.RANGED       -> Color(0xFF8FBF3F)
    Skills.MAGIC        -> Color(0xFF8C6CE8)
    Skills.HITPOINTS    -> Color(0xFFE05A7A)
    Skills.SLAYER       -> Color(0xFFA35D5D)
    "combat"            -> Color(0xFFD66A5E)
    "boss"              -> Color(0xFFB04A4A)
    "tower"             -> Color(0xFF8C6CE8)
    "expedition"        -> Color(0xFF4FA3D9)
    else                -> Color(0xFF8A9BB0)
}

/** The open sheet's accent, or the theme primary outside a skill sheet. */
@Composable
internal fun currentSkillAccent(): Color =
    LocalSkillSheetInfo.current?.let { skillAccent(it.skill) } ?: MaterialTheme.colorScheme.primary

/** The skill's icon in a tinted rounded tile; falls back to its emoji. */
@Composable
internal fun SkillIconTile(skill: String, size: Dp = 42.dp, circle: Boolean = false, emoji: String? = null) {
    val accent = skillAccent(skill)
    val shape = if (circle) CircleShape else RoundedCornerShape(size / 4)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.6f), shape),
        contentAlignment = Alignment.Center,
    ) {
        val icon = if (emoji == null) GameStrings.skillIconRes(skill) else null
        if (icon != null) {
            Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(size * 0.58f))
        } else {
            Text(emoji ?: GameStrings.skillEmoji(skill), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * Top of every skill sheet: icon, name, level, XP bar, next unlock, the skill's description,
 * and [chips] for facts like session length. Reads the level from [LocalSkillSheetInfo].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SkillSheetHeader(
    description: String?,
    chips: List<String> = emptyList(),
    skill: String? = null,
) {
    val context = LocalContext.current
    val info = LocalSkillSheetInfo.current
    val skillKey = skill ?: info?.skill ?: return
    val accent = skillAccent(skillKey)
    val level = info?.level ?: 1
    val xp = info?.xp ?: 0L
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkillIconTile(skillKey, size = 48.dp, circle = true)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text       = GameStrings.skillName(context, skillKey),
                        style      = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text  = if (level >= 99) stringResource(R.string.skill_header_level_max, level)
                                else stringResource(
                                    R.string.skill_header_level_xp,
                                    level,
                                    (XpTable.xpForLevel(level + 1) - xp).coerceAtLeast(0L).formatXp(),
                                    level + 1,
                                ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress          = { if (level >= 99) 1f else XpTable.progressFraction(xp) },
                gapSize           = 0.dp,
                drawStopIndicator = {},
                color             = accent,
                trackColor        = MaterialTheme.colorScheme.surfaceVariant,
                modifier          = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            )
            if (info?.nextUnlockName != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text  = stringResource(R.string.skill_header_next_unlock, info.nextUnlockName, info.nextUnlockLevel),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text  = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (chips.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement   = Arrangement.spacedBy(6.dp),
                ) {
                    chips.forEach { SkillInfoChip(it) }
                }
            }
        }
    }
}

/** A small neutral fact chip (session length, essence owned, ...). */
@Composable
internal fun SkillInfoChip(text: String, highlight: Boolean = false, warn: Boolean = false) {
    val accent = currentSkillAccent()
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = when {
            warn      -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
            highlight -> accent.copy(alpha = 0.18f)
            else      -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
        },
    ) {
        Text(
            text     = text,
            style    = MaterialTheme.typography.labelSmall,
            color    = if (warn) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** A section label between card groups, matching the Enchant tab's headers. */
@Composable
internal fun SkillSectionLabel(text: String) {
    Text(
        text       = text.uppercase(),
        style      = MaterialTheme.typography.labelSmall,
        color      = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier   = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

/**
 * One activity or recipe card, matching the Enchanting scroll cards: its own rounded surface
 * with a faint accent border. [position] is kept for callers from when rows joined into one
 * block; cards now always stand apart. [locked] dims the card but leaves it tappable.
 */
@Composable
internal fun SkillCard(
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    position: RowGroupPosition = RowGroupPosition.SINGLE,
    locked: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val accent = currentSkillAccent()
    val shape = RoundedCornerShape(14.dp)
    val active = enabled && !locked
    Surface(
        shape    = shape,
        color    = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border   = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier),
    ) {
        Row(
            modifier          = Modifier.padding(horizontal = 10.dp, vertical = 8.dp).alpha(if (active) 1f else 0.55f),
            verticalAlignment = Alignment.CenterVertically,
            content           = content,
        )
    }
}

/** A card's leading tile: the level an activity needs in the skill's colour, or a lock while it's out of reach. */
@Composable
internal fun SkillLevelTile(levelRequired: Int, unlocked: Boolean) {
    val accent = currentSkillAccent()
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(shape)
            .background(if (unlocked) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface)
            .border(1.dp, if (unlocked) accent.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (unlocked) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text  = stringResource(R.string.skill_row_lv),
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                )
                Text(
                    text       = levelRequired.toString(),
                    style      = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color      = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The "Unlocks at level N" line a locked card shows in place of its action. */
@Composable
internal fun SkillUnlocksAt(level: Int) {
    Text(
        text  = stringResource(R.string.skill_row_unlocks_at, level),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A card's trailing action (Start, Queue, Make, Burn...), drawn like the Enchanting Scribe button. The card handles the tap. */
@Composable
internal fun SkillActionPill(text: String, enabled: Boolean = true) {
    val accent = currentSkillAccent()
    Surface(
        shape = RoundedCornerShape(50),
        color = if (enabled) accent else MaterialTheme.colorScheme.surface,
    ) {
        Text(
            text       = text,
            style      = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color      = if (enabled) onSkillAccent() else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            modifier   = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** "Owned N" as a chip, muted when the player has none. */
@Composable
internal fun SkillOwnedPill(qty: Int) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface) {
        Text(
            text     = stringResource(R.string.skill_row_owned, "%,d".format(qty)),
            style    = MaterialTheme.typography.labelSmall,
            color    = if (qty > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** Recipe materials as Enchanting-style chips ("Name ×need · have N"), the ones the player is short on in red. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MaterialsLine(
    materials: Map<String, Int>,
    inventory: Map<String, Int>,
    flagShort: Boolean = true,
    /** More chips to flow after the materials, e.g. the owned count. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement   = Arrangement.spacedBy(6.dp),
    ) {
        materials.forEach { (item, need) ->
            val have = inventory[item] ?: 0
            val short = flagShort && have < need
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (short) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surface,
            ) {
                Text(
                    text     = stringResource(R.string.skill_row_material, GameStrings.itemName(context, item), need, "%,d".format(have)),
                    style    = MaterialTheme.typography.labelSmall,
                    color    = if (short) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        trailing?.invoke()
    }
}

/** A compact filter chip that fills with the skill's colour when selected. */
@Composable
internal fun SkillFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = currentSkillAccent()
    Surface(
        shape    = RoundedCornerShape(50),
        color    = if (selected) accent.copy(alpha = 0.22f) else ChipUnselectedTint,
        border   = if (selected) BorderStroke(1.5.dp, accent) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
    ) {
        Text(
            text       = label,
            style      = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color      = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            modifier   = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
