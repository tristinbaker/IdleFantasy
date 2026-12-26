package com.fantasyidler.ui.screen.skills

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.data.json.TradeRouteData
import com.fantasyidler.data.model.Skills
import com.fantasyidler.simulator.MercantilePerks
import com.fantasyidler.ui.screen.AppBannerCenter
import com.fantasyidler.ui.screen.AppBannerEffect
import com.fantasyidler.ui.viewmodel.MercantileUiState
import com.fantasyidler.ui.viewmodel.MercantileViewModel
import com.fantasyidler.ui.viewmodel.QuestIndicator
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatCoins
import com.fantasyidler.ui.viewmodel.workerTradeCost

// ---------------------------------------------------------------------------
// Sheet-mode entry point (used when shown inside a ModalBottomSheet)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MercantileSheetContent(
    onDismiss: () -> Unit = {},
    guildDailyButton: (@Composable () -> Unit)? = null,
    viewModel: MercantileViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    AppBannerEffect(state.snackbarMessage, state.snackbarNonce, viewModel::snackbarConsumed)

    if (state.isLoading) {
        Box(
            Modifier.fillMaxWidth().height(200.dp),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
        return
    }

    LazyColumn(Modifier.fillMaxWidth(), flingBehavior = rememberTapFriendlyFlingBehavior()) {
        item(key = "header") {
            Column {
                SkillSheetHeader(
                    description = GameStrings.skillDesc(context, Skills.MERCANTILE),
                    chips       = listOf(stringResource(R.string.mercantile_coins_label, state.coins.formatCoins())),
                    skill       = Skills.MERCANTILE,
                )
                MercantilePerksLine(state)
                guildDailyButton?.invoke()
            }
        }
        item(key = "routes_label") { SkillSectionLabel(stringResource(R.string.mercantile_routes_label)) }
        items(state.tradeRoutes, key = { it.id }) { route ->
            val questIndicators = state.activeQuests["${Skills.MERCANTILE}:${route.id}"] ?: emptyList()
            TradeRouteRow(
                route           = route,
                playerCoins     = state.coins,
                coinReturnMult  = state.coinReturnMult,
                isStarting      = state.startingSession,
                sessionActive   = state.anySessionActive,
                queueFull       = state.queueSize >= state.maxQueueSize,
                questIndicators = questIndicators,
                onStart         = { viewModel.startTradeRoute(route.id) },
            )
        }
    }
}

/** Trading perk and guild unlock, under the header. */
@Composable
private fun MercantilePerksLine(state: MercantileUiState) {
    val pct = MercantilePerks.tradePct(state.mercantileLevel)
    val next = MercantilePerks.nextTierLevel(state.mercantileLevel)
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        Text(
            text       = stringResource(R.string.mercantile_perks_title),
            style      = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text  = if (pct == 0)
                stringResource(R.string.mercantile_perk_trading_locked, MercantilePerks.TIER_LEVELS.first())
            else listOfNotNull(
                stringResource(R.string.mercantile_perk_trading, pct, pct),
                next?.let { stringResource(R.string.mercantile_perk_trading_next, it) },
            ).joinToString(" "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.guildUnlockLevel > 0) {
            Text(
                text  = stringResource(R.string.mercantile_perk_guild, state.guildUnlockLevel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Route picker for a hired worker: one shift is [trips] player trips, so cost and return scale by it. */
@Composable
fun WorkerMercantileSheet(
    routes: List<TradeRouteData>,
    coins: Long,
    trips: Float,
    isQueueFull: Boolean,
    onStart: (String) -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxWidth(), flingBehavior = rememberTapFriendlyFlingBehavior()) {
        item(key = "header") {
            SkillSheetHeader(
                description = GameStrings.skillDesc(context, Skills.MERCANTILE),
                chips       = listOf(stringResource(R.string.mercantile_coins_label, coins.formatCoins())),
                skill       = Skills.MERCANTILE,
            )
        }
        item(key = "routes_label") { SkillSectionLabel(stringResource(R.string.mercantile_routes_label)) }
        items(routes, key = { it.id }) { route ->
            TradeRouteRow(
                route          = route.copy(coinCost = workerTradeCost(route, trips).toInt()),
                playerCoins    = coins,
                coinReturnMult = trips,
                isStarting     = false,
                sessionActive  = true,
                queueFull      = isQueueFull,
                onStart        = { onStart(route.id) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TradeRouteRow(
    route: TradeRouteData,
    playerCoins: Long,
    coinReturnMult: Float,
    isStarting: Boolean,
    sessionActive: Boolean,
    queueFull: Boolean,
    questIndicators: List<QuestIndicator> = emptyList(),
    onStart: () -> Unit,
) {
    val context = LocalContext.current
    val canAfford = playerCoins >= route.coinCost
    val costStr   = route.coinCost.toLong().formatCoins()
    val minReturn = (route.coinRanges.values.minOf { it.min } * 60L * coinReturnMult.toDouble()).toLong()
    val maxReturn = (route.coinRanges.values.maxOf { it.max } * 60L * coinReturnMult.toDouble()).toLong()
    val queueFullMessage = stringResource(R.string.snackbar_queue_full)
    // A full queue only blocks when something is already running (issue #1485).
    val blockedByQueue = sessionActive && queueFull
    val canStart = !isStarting && canAfford && !blockedByQueue

    SkillCard(
        enabled = canAfford,
        onClick = {
            when {
                blockedByQueue -> AppBannerCenter.enqueue(queueFullMessage)
                canStart       -> onStart()
            }
        },
    ) {
        SkillLevelTile(route.levelRequired, unlocked = true)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text       = GameStrings.tradeRouteName(context, route.id, route.displayName),
                    style      = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.weight(1f, fill = false),
                )
                if (questIndicators.isNotEmpty()) {
                    QuestIndicatorIcons(questIndicators)
                }
                QueuedIndicator(Skills.MERCANTILE, route.id)
            }
            Text(
                text  = GameStrings.tradeRouteDesc(context, route.id, route.description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement   = Arrangement.spacedBy(6.dp),
            ) {
                SkillInfoChip(stringResource(R.string.mercantile_cost_label, costStr), warn = !canAfford)
                SkillInfoChip(stringResource(R.string.mercantile_return_range, minReturn.formatCoins(), maxReturn.formatCoins()))
            }
        }
        Spacer(Modifier.width(8.dp))
        SkillActionPill(
            // Keeps its label when the queue is full so the card doesn't resize (issue #2223).
            text    = when {
                sessionActive  -> stringResource(R.string.mercantile_queue_label)
                else           -> stringResource(R.string.mercantile_dispatch_label)
            },
            enabled = canStart,
        )
    }
}
