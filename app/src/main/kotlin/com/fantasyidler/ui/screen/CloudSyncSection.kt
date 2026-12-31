package com.fantasyidler.ui.screen

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.repository.CloudSyncRepository
import com.fantasyidler.ui.viewmodel.CloudSyncViewModel
import com.fantasyidler.util.formatCoins
import com.fantasyidler.util.formatDurationMs
import java.text.DateFormat
import java.util.Date

/** Settings > Cloud save sync rows, drawn inside the [SettingsGroup] the settings screen supplies. */
@Composable
internal fun CloudSyncSettings(viewModel: CloudSyncViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val hasBackup by viewModel.hasBackup.collectAsState()
    val pairCode by viewModel.pairCode.collectAsState()
    var showLink by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    var showTurnOff by remember { mutableStateOf(false) }
    var showServer by remember { mutableStateOf(false) }
    fun banner(id: Int) = AppBannerCenter.enqueue(context.getString(id))
    val serverLabel = state.server.ifBlank { stringResource(R.string.cloud_sync_server_official) }

    Text(
        text     = stringResource(R.string.cloud_sync_desc),
        style    = MaterialTheme.typography.bodyMedium,
        color    = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
    SettingsItem(
        icon     = Icons.Outlined.Dns,
        title    = stringResource(R.string.cloud_sync_server),
        subtitle = if (state.enabled) "$serverLabel\n${stringResource(R.string.cloud_sync_server_locked)}" else serverLabel,
        onClick  = if (state.enabled) null else { { showServer = true } },
    )
    if (!state.enabled) {
        SettingsItem(
            icon     = Icons.Outlined.Cloud,
            title    = stringResource(R.string.cloud_sync_turn_on),
            subtitle = stringResource(R.string.cloud_sync_turn_on_desc),
            enabled  = !busy,
            onClick  = { viewModel.turnOn { ok -> banner(if (ok) R.string.cloud_sync_turned_on else R.string.cloud_sync_failed) } },
        )
        SettingsItem(
            icon     = Icons.Outlined.Link,
            title    = stringResource(R.string.cloud_sync_link),
            subtitle = stringResource(R.string.cloud_sync_link_desc),
            onClick  = { showLink = true },
        )
    } else {
        val status = when {
            state.lastError == CloudSyncRepository.ERROR_CORRUPT -> stringResource(R.string.cloud_sync_error_corrupt)
            state.lastError == CloudSyncRepository.ERROR_SERVER  -> stringResource(R.string.cloud_sync_error_server)
            state.lastError.isNotEmpty() -> stringResource(R.string.cloud_sync_offline)
            state.lastSyncAt == 0L       -> stringResource(R.string.cloud_sync_never)
            else                         -> stringResource(
                R.string.cloud_sync_last_at,
                DateFormat.getDateTimeInstance().format(Date(state.lastSyncAt)),
            )
        }
        SettingsItem(
            icon     = Icons.Outlined.Sync,
            title    = stringResource(R.string.cloud_sync_btn_now),
            subtitle = status,
            enabled  = !busy,
            onClick  = { viewModel.syncNow { ok -> banner(if (ok) R.string.cloud_sync_synced else R.string.cloud_sync_failed) } },
        )
        SettingsItem(
            icon     = Icons.Outlined.Devices,
            title    = stringResource(R.string.cloud_sync_add_device),
            subtitle = stringResource(R.string.cloud_sync_add_device_desc),
            onClick  = { viewModel.requestPairCode { banner(R.string.cloud_sync_pair_failed) } },
        )
        SettingsItem(
            icon     = Icons.Outlined.VpnKey,
            title    = stringResource(R.string.cloud_sync_key),
            subtitle = stringResource(R.string.cloud_sync_key_desc),
            onClick  = { showKey = true },
        )
        if (hasBackup) SettingsItem(
            icon     = Icons.AutoMirrored.Outlined.Undo,
            title    = stringResource(R.string.cloud_sync_undo),
            subtitle = stringResource(R.string.cloud_sync_undo_desc),
            enabled  = !busy,
            onClick  = { viewModel.undoLastDownload { ok -> if (ok) banner(R.string.cloud_sync_undo_done) } },
        )
        SettingsItem(
            icon        = Icons.Outlined.CloudOff,
            title       = stringResource(R.string.cloud_sync_turn_off),
            subtitle    = stringResource(R.string.cloud_sync_turn_off_desc),
            destructive = true,
            onClick     = { showTurnOff = true },
        )
    }

    if (showLink) {
        var code by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showLink = false },
            title = { Text(stringResource(R.string.cloud_sync_link_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.cloud_sync_link_hint), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.cloud_sync_server_line, serverLabel), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    // Kept as typed: rewriting text mid-keystroke breaks desktop input methods, and
                    // the server ignores case and dashes anyway.
                    val focus = remember { FocusRequester() }
                    OutlinedTextField(
                        value           = code,
                        onValueChange   = { code = it.take(29); error = null },
                        label           = { Text(stringResource(R.string.cloud_sync_code_label)) },
                        singleLine      = true,
                        isError         = error != null,
                        supportingText  = error?.let { message -> { Text(message) } },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier        = Modifier.focusRequester(focus),
                    )
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && code.count { it.isLetterOrDigit() } >= CloudSyncRepository.PAIR_CODE_LENGTH,
                    onClick = {
                        viewModel.link(code) { result ->
                            when (result) {
                                CloudSyncRepository.LinkResult.LINKED       -> { showLink = false; banner(R.string.cloud_sync_linked) }
                                CloudSyncRepository.LinkResult.INVALID_CODE -> error = context.getString(R.string.cloud_sync_link_invalid)
                                CloudSyncRepository.LinkResult.OFFLINE      -> error = context.getString(R.string.cloud_sync_failed)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.cloud_sync_btn_link)) }
            },
            dismissButton = { TextButton(onClick = { showLink = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    pairCode?.let { pc ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPairCode,
            title = { Text(stringResource(R.string.cloud_sync_pair_title)) },
            text = {
                Column {
                    SelectionContainer {
                        Text(pc.code, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.cloud_sync_pair_body), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = viewModel::dismissPairCode) { Text(stringResource(R.string.btn_close)) } },
        )
    }

    if (showKey) {
        AlertDialog(
            onDismissRequest = { showKey = false },
            title = { Text(stringResource(R.string.cloud_sync_key)) },
            text = {
                Column {
                    SelectionContainer {
                        Text(CloudSyncViewModel.groupedKey(state.key), style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                    }
                    if (state.server.isNotBlank()) {
                        Text(stringResource(R.string.cloud_sync_server_line, state.server), style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.cloud_sync_key_body), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showKey = false }) { Text(stringResource(R.string.btn_close)) } },
        )
    }

    if (showServer) {
        var custom by remember { mutableStateOf(state.server.isNotBlank()) }
        var url by remember { mutableStateOf(state.server.ifBlank { "https://" }) }
        var error by remember { mutableStateOf<String?>(null) }
        var checking by remember { mutableStateOf(false) }
        @Composable
        fun choice(selected: Boolean, label: String, onSelect: () -> Unit) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().selectable(selected = selected, onClick = { onSelect(); error = null }),
            ) {
                RadioButton(selected = selected, onClick = null)
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
        AlertDialog(
            onDismissRequest = { showServer = false },
            title = { Text(stringResource(R.string.cloud_sync_server)) },
            text = {
                Column {
                    Text(stringResource(R.string.cloud_sync_server_body), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    choice(!custom, stringResource(R.string.cloud_sync_server_official)) { custom = false }
                    choice(custom, stringResource(R.string.cloud_sync_server_custom)) { custom = true }
                    if (custom) OutlinedTextField(
                        value          = url,
                        onValueChange  = { url = it; error = null },
                        label          = { Text(stringResource(R.string.cloud_sync_server_url)) },
                        singleLine     = true,
                        isError        = error != null,
                        supportingText = error?.let { message -> { Text(message) } },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !checking,
                    onClick = {
                        checking = true
                        viewModel.setServer(if (custom) url else "") { result ->
                            checking = false
                            when (result) {
                                CloudSyncRepository.ServerResult.SAVED       -> { showServer = false; banner(R.string.cloud_sync_server_saved) }
                                CloudSyncRepository.ServerResult.NOT_HTTPS   -> error = context.getString(R.string.cloud_sync_server_not_https)
                                CloudSyncRepository.ServerResult.UNREACHABLE -> error = context.getString(R.string.cloud_sync_server_unreachable)
                                CloudSyncRepository.ServerResult.SYNC_ON     -> showServer = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = { TextButton(onClick = { showServer = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    if (showTurnOff) {
        fun turnOff(delete: Boolean) {
            showTurnOff = false
            viewModel.turnOff(delete) { ok -> banner(if (ok) R.string.cloud_sync_turned_off else R.string.cloud_sync_failed) }
        }
        AlertDialog(
            onDismissRequest = { showTurnOff = false },
            title = { Text(stringResource(R.string.cloud_sync_turn_off_title)) },
            text = { Text(stringResource(R.string.cloud_sync_turn_off_body)) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { turnOff(delete = true) }) {
                        Text(stringResource(R.string.cloud_sync_turn_off_delete), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { turnOff(delete = false) }) { Text(stringResource(R.string.cloud_sync_btn_turn_off)) }
                }
            },
            dismissButton = { TextButton(onClick = { showTurnOff = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

/** App-wide: the "which saves do you want to keep?" dialog and the banners for downloads. */
@Composable
fun CloudSyncHost(viewModel: CloudSyncViewModel = hiltViewModel()) {
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val text = when (event) {
                is CloudSyncRepository.Event.Downloaded ->
                    context.getString(R.string.cloud_sync_downloaded, event.device.ifBlank { "?" }, playedAgo(context, event.playedAt))
                CloudSyncRepository.Event.Unlinked -> context.getString(R.string.cloud_sync_unlinked)
            }
            AppBannerCenter.enqueue(text)
        }
    }
    val conflict by viewModel.conflict.collectAsState()
    conflict?.let { c ->
        AlertDialog(
            // A choice is required: there is no safe default between two sets of progress.
            onDismissRequest = {},
            title = { Text(stringResource(R.string.cloud_sync_conflict_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.cloud_sync_conflict_body), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    SyncSideSummary(stringResource(R.string.cloud_sync_conflict_cloud, c.cloud.device.ifBlank { "?" }, playedAgo(context, c.cloud.playedAt)), c.cloud)
                    SyncSideSummary(stringResource(R.string.cloud_sync_conflict_local), c.local)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.resolveConflict(keepCloud = true) }) { Text(stringResource(R.string.cloud_sync_keep_cloud)) } },
            dismissButton = { TextButton(onClick = { viewModel.resolveConflict(keepCloud = false) }) { Text(stringResource(R.string.cloud_sync_keep_local)) } },
        )
    }
}

@Composable
private fun SyncSideSummary(title: String, side: CloudSyncRepository.SyncSide) {
    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    if (side.slots.isEmpty()) {
        Text(stringResource(R.string.cloud_sync_conflict_empty), style = MaterialTheme.typography.bodySmall)
    }
    for (s in side.slots) {
        Text(
            text  = stringResource(
                R.string.cloud_sync_conflict_slot,
                s.slot,
                s.name.ifBlank { stringResource(R.string.cloud_sync_unnamed) },
                "%,d".format(s.totalLevel),
                s.coins.formatCoins(),
            ),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (s.active) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

private fun playedAgo(context: Context, at: Long): String =
    (System.currentTimeMillis() - at).coerceAtLeast(60_000L).formatDurationMs(context)
