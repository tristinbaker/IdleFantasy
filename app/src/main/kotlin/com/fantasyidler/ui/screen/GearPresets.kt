package com.fantasyidler.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.fantasyidler.R
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.GearPreset
import com.fantasyidler.util.GameStrings

/** Saved combat loadouts: tap a row to equip it, the menu saves over, renames or deletes it. */
@Composable
internal fun GearPresetsBlock(
    presets: List<GearPreset>,
    onLoad: (Int) -> Unit,
    onSave: (name: String, index: Int?) -> Unit,
    onRename: (Int, String) -> Unit,
    onDelete: (Int) -> Unit,
) {
    val context = LocalContext.current
    // null = closed; -1 = naming a new loadout; otherwise renaming that index
    var naming by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxWidth()) {
        if (presets.isEmpty()) {
            Text(
                text     = stringResource(R.string.gear_preset_empty),
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        presets.forEachIndexed { index, preset ->
            var menuOpen by remember { mutableStateOf(false) }
            Row(
                modifier          = Modifier
                    .fillMaxWidth()
                    .clickable { onLoad(index) }
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(preset.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    val style = preset.activeWeaponSlot?.let { EquipSlot.combatStyleForSlot(it) }
                    val weapon = preset.activeWeaponSlot?.let { preset.equipped[it] }
                    val summary = listOfNotNull(
                        style?.let { GameStrings.skillName(context, it) },
                        weapon?.let { GameStrings.itemName(context, it) },
                        stringResource(R.string.gear_preset_items, preset.equipped.values.count { it != null }),
                    ).joinToString("  ·  ")
                    Text(summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onLoad(index) }) { Text(stringResource(R.string.gear_preset_load)) }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text    = { Text(stringResource(R.string.gear_preset_overwrite)) },
                            onClick = { menuOpen = false; onSave(preset.name, index) },
                        )
                        DropdownMenuItem(
                            text    = { Text(stringResource(R.string.gear_preset_rename)) },
                            onClick = { menuOpen = false; naming = index },
                        )
                        DropdownMenuItem(
                            text    = { Text(stringResource(R.string.gear_preset_delete)) },
                            onClick = { menuOpen = false; deleting = index },
                        )
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (presets.size < GearPreset.MAX_PRESETS) {
            OutlinedButton(
                onClick  = { naming = -1 },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.gear_preset_save_new)) }
        } else {
            Text(
                text     = stringResource(R.string.gear_preset_full, GearPreset.MAX_PRESETS),
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }

    naming?.let { target ->
        val isNew = target < 0
        var text by remember(target) { mutableStateOf(if (isNew) "" else presets.getOrNull(target)?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text(stringResource(if (isNew) R.string.gear_preset_name_title else R.string.gear_preset_rename_title)) },
            text = {
                OutlinedTextField(
                    value           = text,
                    onValueChange   = { text = it.take(GearPreset.MAX_NAME_LENGTH) },
                    placeholder     = { Text(stringResource(R.string.gear_preset_name_hint)) },
                    singleLine      = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        if (isNew) onSave(text, null) else onRename(target, text)
                        naming = null
                    },
                ) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    deleting?.let { target ->
        val preset = presets.getOrNull(target)
        if (preset == null) { deleting = null; return@let }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.gear_preset_delete_title, preset.name)) },
            text  = { Text(stringResource(R.string.gear_preset_delete_body)) },
            confirmButton = {
                TextButton(onClick = { onDelete(target); deleting = null }) { Text(stringResource(R.string.gear_preset_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
