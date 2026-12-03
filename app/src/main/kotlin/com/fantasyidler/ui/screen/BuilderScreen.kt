package com.fantasyidler.ui.screen

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.repository.SiegeRepository
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalContext
import com.fantasyidler.ui.viewmodel.BuilderViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuilderScreen(
    onBack: () -> Unit = {},
    onNavigateToSeaSerpent: () -> Unit = {},
    viewModel: BuilderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    AppBannerEffect(state.snackbarMessage, viewModel::snackbarConsumed)

    if (state.showDockUnlockedDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDockUnlockedDialog,
            title = { Text(stringResource(R.string.elder_isle_dock_unlocked_title), fontWeight = FontWeight.Bold) },
            text  = {
                Text(
                    text     = stringResource(R.string.elder_isle_dock_unlocked_body),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.dismissDockUnlockedDialog()
                    onNavigateToSeaSerpent()
                }) { Text(stringResource(R.string.elder_isle_dock_unlocked_cta)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDockUnlockedDialog) {
                    Text(stringResource(R.string.elder_isle_dock_unlocked_later))
                }
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.builder_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = padding, modifier = Modifier.padding(horizontal = 16.dp)) {
            item {
                Spacer(Modifier.height(12.dp))
                BuildingUpgradeCard(
                    buildingKey       = "inn",
                    currentTier       = state.innTier,
                    buildingDef       = viewModel.gameData.townBuildings["inn"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("inn") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "guild_hall",
                    currentTier       = state.guildHallTier,
                    buildingDef       = viewModel.gameData.townBuildings["guild_hall"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("guild_hall") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "church",
                    currentTier       = state.churchTier,
                    buildingDef       = viewModel.gameData.townBuildings["church"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("church") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "fairgrounds",
                    currentTier       = state.fairgroundsTier,
                    buildingDef       = viewModel.gameData.townBuildings["fairgrounds"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("fairgrounds") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "garden",
                    currentTier       = state.gardenTier,
                    buildingDef       = viewModel.gameData.townBuildings["garden"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("garden") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "queue_master",
                    currentTier       = state.queueMasterTier,
                    buildingDef       = viewModel.gameData.townBuildings["queue_master"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("queue_master") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "cape_rack",
                    currentTier       = state.capeRackTier,
                    buildingDef       = viewModel.gameData.townBuildings["cape_rack"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("cape_rack") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "artisans_workshop",
                    currentTier       = state.artisansWorkshopTier,
                    buildingDef       = viewModel.gameData.townBuildings["artisans_workshop"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("artisans_workshop") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "chronos_spire",
                    currentTier       = state.chronosSpireTier,
                    buildingDef       = viewModel.gameData.townBuildings["chronos_spire"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("chronos_spire") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = "dock",
                    currentTier       = state.dockTier,
                    buildingDef       = viewModel.gameData.townBuildings["dock"],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade("dock") },
                )
                Spacer(Modifier.height(16.dp))
            }
            // Town siege defenses (2.2.0): optional, so they sit apart from the town's own buildings.
            item {
                Text(stringResource(R.string.siege_defenses_header), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.siege_defenses_builder_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for (key in SiegeRepository.DEFENSES) item(key = key) {
                val context = LocalContext.current
                Spacer(Modifier.height(16.dp))
                BuildingUpgradeCard(
                    buildingKey       = key,
                    currentTier       = state.defenseTiers[key] ?: 0,
                    buildingDef       = viewModel.gameData.townBuildings[key],
                    townRepository    = viewModel.townRepo,
                    constructionLevel = state.constructionLevel,
                    extraDiscountPerMille = state.extraDiscountPerMille,
                    coins             = state.coins,
                    inventory         = state.inventory,
                    onUpgrade         = { viewModel.upgrade(key) },
                    bonusText         = { tier -> siegeDefenseText(context, key, tier, viewModel.gameData.siege) },
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
