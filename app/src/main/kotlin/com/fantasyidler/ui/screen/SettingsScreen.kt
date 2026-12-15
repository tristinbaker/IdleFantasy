package com.fantasyidler.ui.screen

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Castle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Grass
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Engineering
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.BuildConfig
import com.fantasyidler.R
import com.fantasyidler.ui.viewmodel.SettingsViewModel
import com.fantasyidler.util.dailyResetClockTime
import java.text.DateFormat
import java.util.Date

private enum class SettingsPicker { FONT_SIZE, LANGUAGE, PROFILE_LAYOUT, SKILL_COLORS, DAILY_RESET, NOTIFY_MODE, BACKUP_FREQUENCY, BACKUP_COUNT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onReopenTutorial: () -> Unit = {},
    onNavigateToHomeScreenSettings: () -> Unit = {},
    onNavigateToThemeSettings: () -> Unit = {},
    onNavigateToSaveSlots: () -> Unit = {},
    onNavigateToArtCredits: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current

    val fontScale                  by viewModel.fontScale.collectAsState()
    val profileLayout              by viewModel.profileLayout.collectAsState()
    val skillColorMode             by viewModel.skillColorMode.collectAsState()
    val compactNumbers             by viewModel.compactNumbers.collectAsState()
    val swipeBetweenTabs           by viewModel.swipeBetweenTabs.collectAsState()
    val showQuestDots              by viewModel.showQuestDots.collectAsState()
    val showStoryTab               by viewModel.showStoryTab.collectAsState()
    val showMonumentTouchIndicator by viewModel.showMonumentTouchIndicator.collectAsState()
    val siegesOn                   by viewModel.siegesOn.collectAsState()
    val showStoryPopups            by viewModel.showStoryPopups.collectAsState()
    val dailyResetHour             by viewModel.dailyResetHour.collectAsState()
    val showPrestigeNotifications  by viewModel.showPrestigeNotifications.collectAsState()
    val backupFolderUri            by viewModel.backupFolderUri.collectAsState()
    val backupFrequency            by viewModel.backupFrequency.collectAsState()
    val backupCount                by viewModel.backupCount.collectAsState()
    val backupStatus               by viewModel.backupStatus.collectAsState()
    val notificationPrefs          by viewModel.notificationPrefs.collectAsState()
    var notificationsEnabled by remember { mutableStateOf(false) }
    var showResetConfirm1    by remember { mutableStateOf(false) }
    var showResetConfirm2    by remember { mutableStateOf(false) }
    var showChangelogDialog  by remember { mutableStateOf(false) }
    var picker               by remember { mutableStateOf<SettingsPicker?>(null) }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val permFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, permFlags)
        viewModel.setBackupFolder(uri.toString())
        AppBannerCenter.enqueue(context.getString(R.string.settings_backup_folder_set))
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        viewModel.exportSave { jsonString ->
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(jsonString.toByteArray()) }
            AppBannerCenter.enqueue(context.getString(R.string.settings_exported_ok))
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val jsonString = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            ?: return@rememberLauncherForActivityResult
        viewModel.importSave(jsonString) { success, ironmanDemoted ->
            AppBannerCenter.enqueue(
                when {
                    !success       -> context.getString(R.string.settings_imported_fail)
                    ironmanDemoted -> context.getString(R.string.settings_imported_demoted)
                    else           -> context.getString(R.string.settings_imported_ok)
                }
            )
        }
    }

    // Re-read on every return, since the switch hands off to the system notification page.
    StartedEffect(Unit) {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    val fontOptions = listOf(
        0.7f  to stringResource(R.string.settings_font_tiny),
        0.85f to stringResource(R.string.settings_font_small),
        1.0f  to stringResource(R.string.settings_font_normal),
        1.25f to stringResource(R.string.settings_font_large),
        1.35f to stringResource(R.string.settings_font_very_large),
        1.5f  to stringResource(R.string.settings_font_huge),
    )
    val languageOptions = languageOptions()
    val languageTag = remember {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) "system" else locales[0]?.toLanguageTag() ?: "system"
    }
    val selectedLanguage =
        languageOptions.find { it.first == languageTag }?.first
            ?: languageOptions.find { languageTag.startsWith("${it.first}-") }?.first
            ?: "system"
    val profileLayoutOptions = listOf(
        "rail" to stringResource(R.string.settings_profile_layout_rail),
        "tabs" to stringResource(R.string.settings_profile_layout_tabs),
    )
    val skillColorOptions = listOf(
        "skill"    to stringResource(R.string.settings_skill_colors_skill),
        "category" to stringResource(R.string.settings_skill_colors_category),
        "theme"    to stringResource(R.string.settings_skill_colors_theme),
    )
    val resetHourOptions = (0..23).map { it to dailyResetClockTime(context, it) }
    val backupFrequencyOptions = listOf(
        ""       to stringResource(R.string.settings_backup_off),
        "hourly" to stringResource(R.string.settings_backup_hourly),
        "daily"  to stringResource(R.string.settings_backup_daily),
        "weekly" to stringResource(R.string.settings_backup_weekly),
    )
    val backupCountOptions = listOf(1, 3, 5, 10, 30).map { it to it.toString() }
    val notifyModeOptions = listOf(
        false to stringResource(R.string.settings_notify_queue_empty),
        true  to stringResource(R.string.settings_notify_every_session),
    )

    when (picker) {
        SettingsPicker.FONT_SIZE -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_font_size),
            options  = fontOptions,
            selected = fontScale,
            onSelect = viewModel::setFontScale,
            onDismiss = { picker = null },
        )
        SettingsPicker.LANGUAGE -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_language),
            options  = languageOptions,
            selected = selectedLanguage,
            onSelect = { key ->
                val localeList = if (key == "system") LocaleListCompat.getEmptyLocaleList()
                                 else LocaleListCompat.forLanguageTags(key)
                AppCompatDelegate.setApplicationLocales(localeList)
            },
            onDismiss = { picker = null },
        )
        SettingsPicker.PROFILE_LAYOUT -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_profile_layout),
            options  = profileLayoutOptions,
            selected = profileLayout,
            onSelect = viewModel::setProfileLayout,
            onDismiss = { picker = null },
        )
        SettingsPicker.SKILL_COLORS -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_skill_colors),
            options  = skillColorOptions,
            selected = skillColorMode,
            onSelect = viewModel::setSkillColorMode,
            onDismiss = { picker = null },
        )
        SettingsPicker.DAILY_RESET -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_daily_reset_time),
            options  = resetHourOptions,
            selected = dailyResetHour,
            onSelect = viewModel::setDailyResetHour,
            onDismiss = { picker = null },
        )
        SettingsPicker.NOTIFY_MODE -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_notify_mode),
            options  = notifyModeOptions,
            selected = notificationPrefs.everySession,
            onSelect = { every -> viewModel.updateNotificationPrefs { it.copy(everySession = every) } },
            onDismiss = { picker = null },
        )
        SettingsPicker.BACKUP_FREQUENCY -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_backup_frequency),
            options  = backupFrequencyOptions,
            selected = backupFrequency,
            onSelect = viewModel::setBackupFrequency,
            onDismiss = { picker = null },
        )
        SettingsPicker.BACKUP_COUNT -> SettingsChoiceDialog(
            title    = stringResource(R.string.settings_backup_count),
            options  = backupCountOptions,
            selected = backupCount,
            onSelect = viewModel::setBackupCount,
            onDismiss = { picker = null },
        )
        null -> {}
    }

    if (showChangelogDialog) {
        val changelogText = remember {
            runCatching { context.assets.open("changelog.txt").bufferedReader().readText().trim() }.getOrElse { "" }
        }
        if (changelogText.isNotEmpty()) {
            val sections = remember(changelogText) {
                val versionRegex = Regex("^v\\d+\\..*")
                val result = mutableListOf<Pair<String, String>>()
                var currentVersion = ""
                val bodyLines = mutableListOf<String>()
                for (line in changelogText.lines()) {
                    if (line.matches(versionRegex)) {
                        if (currentVersion.isNotEmpty()) result += currentVersion to bodyLines.joinToString("\n").trim()
                        currentVersion = line
                        bodyLines.clear()
                    } else {
                        bodyLines += line
                    }
                }
                if (currentVersion.isNotEmpty()) result += currentVersion to bodyLines.joinToString("\n").trim()
                result
            }
            AlertDialog(
                onDismissRequest = { showChangelogDialog = false },
                title = { Text(stringResource(R.string.home_whats_new)) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        sections.forEachIndexed { i, (version, body) ->
                            if (i > 0) Spacer(Modifier.height(12.dp))
                            val isCurrent = version == "v${BuildConfig.VERSION_NAME}"
                            Text(
                                text = if (isCurrent) "$version (current)" else version,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(body, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showChangelogDialog = false }) {
                        Text(stringResource(R.string.home_got_it))
                    }
                },
            )
        }
    }

    if (showResetConfirm1) {
        AlertDialog(
            onDismissRequest = { showResetConfirm1 = false },
            title   = { Text(stringResource(R.string.reset_confirm1_title)) },
            text    = { Text(stringResource(R.string.reset_confirm1_body)) },
            confirmButton = {
                Button(
                    onClick = { showResetConfirm1 = false; showResetConfirm2 = true },
                    colors  = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.settings_reset_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm1 = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (showResetConfirm2) {
        AlertDialog(
            onDismissRequest = { showResetConfirm2 = false },
            title   = { Text(stringResource(R.string.reset_confirm2_title)) },
            text    = { Text(stringResource(R.string.reset_confirm2_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm2 = false
                        viewModel.resetProgression()
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.reset_confirm2_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm2 = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    fun openUrl(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null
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
            SettingsGroup(stringResource(R.string.settings_appearance)) {
                SettingsItem(
                    icon     = Icons.Outlined.Palette,
                    title    = stringResource(R.string.settings_theme),
                    subtitle = stringResource(R.string.settings_theme_desc),
                    onClick  = onNavigateToThemeSettings,
                    trailing = { SettingsChevron() },
                )
                SettingsItem(
                    icon     = Icons.Outlined.FormatSize,
                    title    = stringResource(R.string.settings_font_size),
                    onClick  = { picker = SettingsPicker.FONT_SIZE },
                    trailing = {
                        SettingsValue(fontOptions.firstOrNull { it.first == fontScale }?.second
                            ?: stringResource(R.string.settings_font_normal))
                    },
                )
                SettingsItem(
                    icon     = Icons.Outlined.Language,
                    title    = stringResource(R.string.settings_language),
                    subtitle = stringResource(R.string.settings_language_desc),
                    onClick  = { picker = SettingsPicker.LANGUAGE },
                    trailing = { SettingsValue(languageOptions.first { it.first == selectedLanguage }.second) },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.Numbers,
                    title    = stringResource(R.string.settings_compact_numbers),
                    subtitle = stringResource(R.string.settings_compact_numbers_desc),
                    checked  = compactNumbers,
                    onCheckedChange = viewModel::setCompactNumbers,
                )
                SettingsItem(
                    icon     = Icons.Outlined.ViewSidebar,
                    title    = stringResource(R.string.settings_profile_layout),
                    subtitle = stringResource(R.string.settings_profile_layout_desc),
                    onClick  = { picker = SettingsPicker.PROFILE_LAYOUT },
                    trailing = { SettingsValue(profileLayoutOptions.firstOrNull { it.first == profileLayout }?.second.orEmpty()) },
                )
                SettingsItem(
                    icon     = Icons.Outlined.Palette,
                    title    = stringResource(R.string.settings_skill_colors),
                    subtitle = stringResource(R.string.settings_skill_colors_desc),
                    onClick  = { picker = SettingsPicker.SKILL_COLORS },
                    trailing = { SettingsValue(skillColorOptions.firstOrNull { it.first == skillColorMode }?.second.orEmpty()) },
                )
            }

            SettingsGroup(stringResource(R.string.settings_interface_header)) {
                SettingsItem(
                    icon     = Icons.Outlined.Home,
                    title    = stringResource(R.string.settings_home_screen),
                    subtitle = stringResource(R.string.settings_home_screen_desc),
                    onClick  = onNavigateToHomeScreenSettings,
                    trailing = { SettingsChevron() },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.Swipe,
                    title    = stringResource(R.string.settings_swipe_tabs),
                    subtitle = stringResource(R.string.settings_swipe_tabs_desc),
                    checked  = swipeBetweenTabs,
                    onCheckedChange = viewModel::setSwipeBetweenTabs,
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.TaskAlt,
                    title    = stringResource(R.string.settings_quest_dots),
                    subtitle = stringResource(R.string.settings_quest_dots_desc),
                    checked  = showQuestDots,
                    onCheckedChange = viewModel::setShowQuestDots,
                )
                SettingsSwitchItem(
                    icon     = Icons.AutoMirrored.Outlined.MenuBook,
                    title    = stringResource(R.string.settings_story_tab),
                    subtitle = stringResource(R.string.settings_story_tab_desc),
                    checked  = showStoryTab,
                    onCheckedChange = viewModel::setShowStoryTab,
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.TouchApp,
                    title    = stringResource(R.string.settings_monument_touch_indicator),
                    subtitle = stringResource(R.string.settings_monument_touch_indicator_desc),
                    checked  = showMonumentTouchIndicator,
                    onCheckedChange = viewModel::setShowMonumentTouchIndicator,
                )
            }

            SettingsGroup(stringResource(R.string.settings_gameplay_header)) {
                SettingsSwitchItem(
                    icon     = Icons.Outlined.Castle,
                    title    = stringResource(R.string.settings_sieges),
                    subtitle = stringResource(R.string.settings_sieges_desc),
                    checked  = siegesOn,
                    onCheckedChange = viewModel::setSiegesOn,
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.AutoStories,
                    title    = stringResource(R.string.settings_story_popups),
                    subtitle = stringResource(R.string.settings_story_popups_desc),
                    checked  = showStoryPopups,
                    onCheckedChange = viewModel::setShowStoryPopups,
                )
                SettingsItem(
                    icon     = Icons.Outlined.Schedule,
                    title    = stringResource(R.string.settings_daily_reset_time),
                    subtitle = stringResource(R.string.settings_daily_reset_time_desc) + " " + stringResource(R.string.settings_daily_reset_time_delay),
                    onClick  = { picker = SettingsPicker.DAILY_RESET },
                    trailing = { SettingsValue(dailyResetClockTime(context, dailyResetHour)) },
                )
            }

            SettingsGroup(stringResource(R.string.settings_notifications_header)) {
                SettingsItem(
                    icon     = Icons.Outlined.Notifications,
                    title    = stringResource(R.string.settings_notifications),
                    subtitle = stringResource(R.string.settings_notifications_desc),
                    onClick  = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                        )
                    },
                    trailing = { Switch(checked = notificationsEnabled, onCheckedChange = null) },
                )
                SettingsItem(
                    icon     = Icons.Outlined.NotificationsActive,
                    title    = stringResource(R.string.settings_notify_mode),
                    subtitle = notifyModeOptions.first { it.first == notificationPrefs.everySession }.second,
                    enabled  = notificationsEnabled,
                    onClick  = { picker = SettingsPicker.NOTIFY_MODE },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.FitnessCenter,
                    title    = stringResource(R.string.settings_notify_skills),
                    subtitle = null,
                    checked  = notificationPrefs.skills,
                    enabled  = notificationsEnabled,
                    onCheckedChange = { on -> viewModel.updateNotificationPrefs { it.copy(skills = on) } },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.Engineering,
                    title    = stringResource(R.string.settings_notify_workers),
                    subtitle = null,
                    checked  = notificationPrefs.workers,
                    enabled  = notificationsEnabled,
                    onCheckedChange = { on -> viewModel.updateNotificationPrefs { it.copy(workers = on) } },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.Pets,
                    title    = stringResource(R.string.pet_arena_title),
                    subtitle = null,
                    checked  = notificationPrefs.petArena,
                    enabled  = notificationsEnabled,
                    onCheckedChange = { on -> viewModel.updateNotificationPrefs { it.copy(petArena = on) } },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.Grass,
                    title    = stringResource(R.string.skill_farming_name),
                    subtitle = stringResource(R.string.settings_notify_farming_desc),
                    checked  = notificationPrefs.farming,
                    enabled  = notificationsEnabled,
                    onCheckedChange = { on -> viewModel.updateNotificationPrefs { it.copy(farming = on) } },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.Castle,
                    title    = stringResource(R.string.settings_sieges),
                    subtitle = null,
                    checked  = notificationPrefs.sieges,
                    enabled  = notificationsEnabled,
                    onCheckedChange = { on -> viewModel.updateNotificationPrefs { it.copy(sieges = on) } },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.HourglassBottom,
                    title    = stringResource(R.string.settings_notify_boosts),
                    subtitle = stringResource(R.string.settings_notify_boosts_desc),
                    checked  = notificationPrefs.boosts,
                    enabled  = notificationsEnabled,
                    onCheckedChange = { on -> viewModel.updateNotificationPrefs { it.copy(boosts = on) } },
                )
                SettingsSwitchItem(
                    icon     = Icons.Outlined.WorkspacePremium,
                    title    = stringResource(R.string.settings_prestige_notifications),
                    subtitle = stringResource(R.string.settings_prestige_notifications_desc),
                    checked  = showPrestigeNotifications,
                    onCheckedChange = viewModel::setShowPrestigeNotifications,
                )
            }

            SettingsGroup(stringResource(R.string.settings_save_data)) {
                SettingsItem(
                    icon     = Icons.Outlined.SwitchAccount,
                    title    = stringResource(R.string.settings_characters),
                    subtitle = stringResource(R.string.settings_characters_desc),
                    onClick  = onNavigateToSaveSlots,
                    trailing = { SettingsChevron() },
                )
                SettingsItem(
                    icon     = Icons.Outlined.FileUpload,
                    title    = stringResource(R.string.settings_export),
                    subtitle = stringResource(R.string.settings_export_desc),
                    onClick  = { viewModel.exportSuggestedName { exportLauncher.launch(it) } },
                )
                SettingsItem(
                    icon     = Icons.Outlined.FileDownload,
                    title    = stringResource(R.string.settings_import),
                    subtitle = stringResource(R.string.settings_import_desc),
                    onClick  = { importLauncher.launch("*/*") },
                )
            }

            SettingsGroup(stringResource(R.string.cloud_sync_title)) {
                CloudSyncSettings()
            }

            SettingsGroup(stringResource(R.string.settings_backup_title)) {
                val noFolderStr = stringResource(R.string.settings_backup_no_folder)
                val folderLabel = if (backupFolderUri.isEmpty()) {
                    noFolderStr
                } else {
                    try {
                        val docId = DocumentsContract.getTreeDocumentId(Uri.parse(backupFolderUri))
                        docId.substringAfterLast(':').ifEmpty { noFolderStr }
                    } catch (_: Exception) {
                        noFolderStr
                    }
                }
                SettingsItem(
                    icon     = Icons.Outlined.Folder,
                    title    = stringResource(R.string.settings_backup_folder),
                    subtitle = folderLabel,
                    onClick  = { folderLauncher.launch(null) },
                )
                SettingsItem(
                    icon     = Icons.Outlined.Update,
                    title    = stringResource(R.string.settings_backup_frequency),
                    subtitle = if (backupFrequency == "daily" || backupFrequency == "weekly")
                        stringResource(R.string.settings_backup_at_5am) else null,
                    onClick  = { picker = SettingsPicker.BACKUP_FREQUENCY },
                    trailing = {
                        SettingsValue(backupFrequencyOptions.firstOrNull { it.first == backupFrequency }?.second
                            ?: stringResource(R.string.settings_backup_off))
                    },
                )
                SettingsItem(
                    icon     = Icons.Outlined.Layers,
                    title    = stringResource(R.string.settings_backup_count),
                    onClick  = { picker = SettingsPicker.BACKUP_COUNT },
                    trailing = { SettingsValue(backupCount.toString()) },
                )
                val lastBackup = if (backupStatus.lastBackupAt == 0L) {
                    stringResource(R.string.settings_backup_never)
                } else {
                    stringResource(
                        R.string.settings_backup_last_at,
                        DateFormat.getDateTimeInstance().format(Date(backupStatus.lastBackupAt)),
                    )
                }
                SettingsItem(
                    icon     = Icons.Outlined.Backup,
                    title    = stringResource(R.string.settings_backup_now),
                    subtitle = if (!backupStatus.lastBackupOk && backupStatus.lastBackupError.isNotEmpty())
                        "$lastBackup\n${stringResource(R.string.settings_backup_failed_with, backupStatus.lastBackupError)}"
                    else lastBackup,
                    enabled  = backupFolderUri.isNotEmpty(),
                    onClick  = {
                        viewModel.backupNow { success ->
                            AppBannerCenter.enqueue(
                                if (success) context.getString(R.string.settings_backup_success)
                                else context.getString(R.string.settings_backup_failed)
                            )
                        }
                    },
                )
            }

            SettingsGroup(stringResource(R.string.settings_help_header)) {
                SettingsItem(
                    icon     = Icons.Outlined.School,
                    title    = stringResource(R.string.settings_tutorial_title),
                    subtitle = stringResource(R.string.settings_tutorial_desc),
                    onClick  = { onReopenTutorial(); onBack() },
                )
                SettingsItem(
                    icon     = Icons.Outlined.NewReleases,
                    title    = stringResource(R.string.settings_changelog_title),
                    subtitle = stringResource(R.string.settings_changelog_desc),
                    onClick  = { showChangelogDialog = true },
                )
                SettingsItem(
                    icon     = Icons.Outlined.LocalLibrary,
                    title    = stringResource(R.string.settings_wiki),
                    subtitle = stringResource(R.string.settings_wiki_url),
                    onClick  = { openUrl("https://idlefantasy.tristinbaker.xyz") },
                    trailing = { SettingsExternalIcon() },
                )
                SettingsItem(
                    icon     = Icons.Outlined.Forum,
                    title    = stringResource(R.string.settings_discord),
                    subtitle = stringResource(R.string.settings_discord_url),
                    onClick  = { openUrl("https://discord.gg/vRxtXsBwQU") },
                    trailing = { SettingsExternalIcon() },
                )
                SettingsItem(
                    icon     = Icons.Outlined.Code,
                    title    = stringResource(R.string.settings_source_code),
                    subtitle = stringResource(R.string.settings_source_url),
                    onClick  = { openUrl("https://github.com/tristinbaker/IdleFantasy") },
                    trailing = { SettingsExternalIcon() },
                )
                SettingsItem(
                    icon     = Icons.Outlined.Groups,
                    title    = stringResource(R.string.settings_art_credits),
                    subtitle = stringResource(R.string.settings_art_credits_desc),
                    onClick  = onNavigateToArtCredits,
                    trailing = { SettingsChevron() },
                )
            }

            SettingsGroup(
                title       = stringResource(R.string.settings_danger_header),
                titleColor  = MaterialTheme.colorScheme.error,
            ) {
                SettingsItem(
                    icon        = Icons.Outlined.DeleteForever,
                    title       = stringResource(R.string.settings_reset_title),
                    subtitle    = stringResource(R.string.settings_reset_desc),
                    destructive = true,
                    onClick     = { showResetConfirm1 = true },
                )
            }

            Column(
                modifier            = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text  = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text  = stringResource(R.string.format_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text      = stringResource(R.string.settings_foss_desc),
                    style     = MaterialTheme.typography.bodySmall,
                    color     = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun languageOptions(): List<Pair<String, String>> = listOf(
    "system" to stringResource(R.string.settings_lang_system),
    "en"     to stringResource(R.string.settings_lang_english),
    "de"     to stringResource(R.string.settings_lang_deutsch),
    "fr"     to stringResource(R.string.settings_lang_français),
    "es"     to stringResource(R.string.settings_lang_español),
    "es-ES"  to stringResource(R.string.settings_lang_español_españa),
    "nl"     to stringResource(R.string.settings_lang_dutch),
    "tr"     to stringResource(R.string.settings_lang_turkish),
    "it"     to stringResource(R.string.settings_lang_italiano),
    "ru"     to stringResource(R.string.settings_lang_russian),
    "id"     to stringResource(R.string.settings_lang_indonesian),
    "pt-BR"  to stringResource(R.string.settings_lang_portugues_brasil),
    "ja"     to stringResource(R.string.settings_lang_japanese),
    "ga"     to stringResource(R.string.settings_lang_irish),
    "cs"     to stringResource(R.string.settings_lang_czech),
    "pl"     to stringResource(R.string.settings_lang_polish),
    "lt"     to stringResource(R.string.settings_lang_lithuanian),
    "zh-CN"  to stringResource(R.string.settings_lang_chinese_simplified),
    "he"     to stringResource(R.string.settings_lang_hebrew),
    "ar"     to stringResource(R.string.settings_lang_arabic),
    "ca"     to stringResource(R.string.settings_lang_catalan),
    "uk"     to stringResource(R.string.settings_lang_ukrainian),
    "sk"     to stringResource(R.string.settings_lang_slovak),
    "vi"     to stringResource(R.string.settings_lang_vietnamese),
)

/** A card of settings rows, under an optional section title. */
@Composable
internal fun SettingsGroup(
    title: String?,
    titleColor: Color = MaterialTheme.colorScheme.primary,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                text     = title,
                style    = MaterialTheme.typography.titleSmall,
                color    = titleColor,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
        }
        Surface(
            shape    = MaterialTheme.shapes.large,
            color    = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 4.dp), content = content)
        }
    }
}

/** One row of a [SettingsGroup]: icon, title and description, then an optional trailing control. */
@Composable
internal fun SettingsItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    SettingsItemLayout(
        leading     = { SettingsIcon(icon, destructive) },
        title       = title,
        subtitle    = subtitle,
        enabled     = enabled,
        destructive = destructive,
        modifier    = if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier,
        trailing    = trailing,
    )
}

/** A switch row; tapping anywhere on it toggles the switch. */
@Composable
internal fun SettingsSwitchItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsItemLayout(
        leading     = { SettingsIcon(icon, destructive = false) },
        title       = title,
        subtitle    = subtitle,
        enabled     = enabled,
        destructive = false,
        modifier    = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        trailing    = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** One choice in a list of options shown in place; tapping anywhere on it selects it. */
@Composable
internal fun SettingsRadioItem(
    leading: @Composable () -> Unit,
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    SettingsItemLayout(
        leading     = leading,
        title       = title,
        subtitle    = null,
        enabled     = true,
        destructive = false,
        modifier    = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        trailing    = { RadioButton(selected = selected, onClick = null) },
    )
}

@Composable
private fun SettingsIcon(icon: ImageVector, destructive: Boolean) {
    Icon(
        imageVector        = icon,
        contentDescription = null,
        tint               = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier           = Modifier.size(24.dp),
    )
}

@Composable
private fun SettingsItemLayout(
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    destructive: Boolean,
    modifier: Modifier,
    trailing: (@Composable () -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .alpha(if (enabled) 1f else 0.38f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text  = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) colors.error else colors.onSurface,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text  = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing()
        }
    }
}

/** The current value of a pick-one setting, shown at the end of its row. */
@Composable
internal fun SettingsValue(text: String) {
    Text(
        text     = text,
        style    = MaterialTheme.typography.labelLarge,
        color    = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 160.dp),
    )
}

/** Marks a row that opens another settings page. */
@Composable
internal fun SettingsChevron() {
    Icon(
        imageVector        = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Marks a row that leaves the app for a web page. */
@Composable
internal fun SettingsExternalIcon() {
    Icon(
        imageVector        = Icons.AutoMirrored.Outlined.OpenInNew,
        contentDescription = null,
        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier           = Modifier.size(20.dp),
    )
}

/** A single-choice dialog of radio rows; picking one applies it and closes the dialog. */
@Composable
internal fun <T> SettingsChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .selectableGroup()
            ) {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = value == selected,
                                role     = Role.RadioButton,
                                onClick  = { onSelect(value); onDismiss() },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Spacer(Modifier.width(16.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        },
    )
}

@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = if (trailing != null) 16.dp else 0.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(
                imageVector        = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
