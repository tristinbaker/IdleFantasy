package com.fantasyidler.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.ui.viewmodel.SettingsViewModel
import com.fantasyidler.util.GameStrings

/** Theme selection, editing, and import/export, split out of the main Settings screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSettingsScreen(
    onBack: () -> Unit,
    onNavigateToThemeEditor: (source: String, blankName: Boolean) -> Unit = { _, _ -> },
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val customThemes    by viewModel.customThemes.collectAsState()
    val themePreference by viewModel.themePreference.collectAsState()
    val customSelected = themePreference in customThemes.map { it.name }
    var confirmDelete by remember { mutableStateOf(false) }

    val importThemeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val jsonString = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            ?: return@rememberLauncherForActivityResult
        viewModel.importTheme(jsonString) { success ->
            AppBannerCenter.enqueue(
                if (success) context.getString(R.string.settings_theme_imported_ok) else context.getString(R.string.settings_theme_imported_fail)
            )
        }
    }

    val exportThemeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        viewModel.exportTheme(themePreference) { jsonString ->
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(jsonString.toByteArray()) }
            AppBannerCenter.enqueue(context.getString(R.string.theme_editor_exported_ok))
        }
    }

    if (confirmDelete) {
        val themeName = customThemes.firstOrNull { it.name == themePreference }?.displayName ?: themePreference
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.settings_delete_theme_title)) },
            text  = { Text(stringResource(R.string.settings_delete_theme_body, themeName)) },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; viewModel.deleteTheme(themePreference) },
                    colors  = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.settings_delete_theme_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_theme)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                        )
                    }
                }
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            SettingsGroup(title = null) {
                viewModel.officialThemes.forEach { theme ->
                    SettingsRadioItem(
                        leading  = { ThemeSwatch(viewModel, theme) },
                        title    = GameStrings.themeName(context, theme),
                        selected = themePreference == theme,
                        onClick  = { viewModel.setTheme(theme) },
                    )
                }
                customThemes.forEach { theme ->
                    SettingsRadioItem(
                        leading  = { ThemeSwatch(viewModel, theme.name, version = theme) },
                        title    = theme.displayName,
                        selected = themePreference == theme.name,
                        onClick  = { viewModel.setTheme(theme.name) },
                    )
                }
            }

            SettingsGroup(stringResource(R.string.settings_theme_editor)) {
                SettingsItem(
                    icon    = Icons.Outlined.Add,
                    title   = stringResource(R.string.theme_editor_new_btn),
                    onClick = { onNavigateToThemeEditor(themePreference, true) },
                )
                SettingsItem(
                    icon    = Icons.Outlined.Edit,
                    title   = stringResource(R.string.theme_editor_edit_btn),
                    enabled = customSelected,
                    onClick = { onNavigateToThemeEditor(themePreference, false) },
                )
                SettingsItem(
                    icon    = Icons.Outlined.FileUpload,
                    title   = stringResource(R.string.settings_export_theme),
                    enabled = customSelected,
                    onClick = { exportThemeLauncher.launch("${themePreference}_theme.json") },
                )
                SettingsItem(
                    icon     = Icons.Outlined.FileDownload,
                    title    = stringResource(R.string.settings_import_theme),
                    subtitle = stringResource(R.string.settings_import_theme_desc),
                    onClick  = { importThemeLauncher.launch("*/*") },
                )
                if (customThemes.isNotEmpty()) {
                    SettingsItem(
                        icon        = Icons.Outlined.Delete,
                        title       = stringResource(R.string.settings_delete_theme_btn),
                        enabled     = customSelected,
                        destructive = true,
                        onClick     = { confirmDelete = true },
                    )
                }
            }
        }
    }
}

/** A theme's background with its primary colour in the middle. [version] reloads it after an edit. */
@Composable
private fun ThemeSwatch(viewModel: SettingsViewModel, theme: String, version: Any? = null) {
    var scheme by remember { mutableStateOf<ColorScheme?>(null) }
    LaunchedEffect(theme, version) { scheme = viewModel.previewScheme(theme) }
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(scheme?.background ?: MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        scheme?.let { Box(Modifier.size(10.dp).clip(CircleShape).background(it.primary)) }
    }
}
