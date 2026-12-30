package com.fantasyidler.ui.screen

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.annotation.StringRes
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
import com.fantasyidler.util.GameStrings
import com.fantasyidler.ui.viewmodel.ElderIsleShopViewModel

private data class ShopEntry(
    @StringRes val name: Int,
    @StringRes val body: Int,
    val cost: Int,
    val reward: Map<String, Int>,
)

/** Isle Shop: spend Elder Essence on material bundles and sigil stones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ElderIsleShopScreen(
    onBack: () -> Unit,
    vm: ElderIsleShopViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsState()
    AppBannerEffect(state.snackbarMessage, vm::snackbarConsumed)

    val catalog = listOf(
        // Bulk material bundles for players who prefer buying over farming.
        ShopEntry(
            name   = R.string.elder_isle_shop_elder_bone_name,
            body   = R.string.elder_isle_shop_elder_bone_desc,
            cost   = 50,
            reward = mapOf("elder_bone" to 20),
        ),
        ShopEntry(
            name   = R.string.elder_isle_shop_sacred_wood_name,
            body   = R.string.elder_isle_shop_sacred_wood_desc,
            cost   = 100,
            reward = mapOf("sacred_wood" to 5),
        ),
        ShopEntry(
            name   = R.string.elder_isle_shop_ancient_sigil_name,
            body   = R.string.elder_isle_shop_ancient_sigil_desc,
            cost   = 500,
            reward = mapOf("ancient_sigil" to 1),
        ),
        // Sigil stones for the Embedder. These otherwise only come from rare enemy drops,
        // so the shop is where you go to fill a specific colour you want.
        ShopEntry(
            name   = R.string.elder_isle_shop_elder_ruby_name,
            body   = R.string.elder_isle_shop_elder_ruby_desc,
            cost   = 300,
            reward = mapOf("elder_ruby" to 1),
        ),
        ShopEntry(
            name   = R.string.elder_isle_shop_elder_sapphire_name,
            body   = R.string.elder_isle_shop_elder_sapphire_desc,
            cost   = 300,
            reward = mapOf("elder_sapphire" to 1),
        ),
        ShopEntry(
            name   = R.string.elder_isle_shop_elder_emerald_name,
            body   = R.string.elder_isle_shop_elder_emerald_desc,
            cost   = 300,
            reward = mapOf("elder_emerald" to 1),
        ),
        ShopEntry(
            name   = R.string.elder_isle_shop_elder_topaz_name,
            body   = R.string.elder_isle_shop_elder_topaz_desc,
            cost   = 300,
            reward = mapOf("elder_topaz" to 1),
        ),
        ShopEntry(
            name   = R.string.elder_isle_shop_elder_amethyst_name,
            body   = R.string.elder_isle_shop_elder_amethyst_desc,
            cost   = 300,
            reward = mapOf("elder_amethyst" to 1),
        ),
        ShopEntry(
            name   = R.string.elder_isle_shop_elder_diamond_name,
            body   = R.string.elder_isle_shop_elder_diamond_desc,
            cost   = 500,
            reward = mapOf("elder_diamond" to 1),
        ),
    )

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.elder_isle_shop_title)) },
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Spacer(Modifier.height(8.dp)) }
            item {
                Surface(
                    shape    = MaterialTheme.shapes.medium,
                    color    = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier              = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment     = Alignment.CenterVertically,
                    ) {
                        Text(
                            text  = GameStrings.itemName(LocalContext.current, "elder_essence"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text  = "${state.essence}",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            items(catalog) { entry ->
                val entryName = stringResource(entry.name)
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text       = entryName,
                                style      = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier   = Modifier.weight(1f),
                            )
                            Text(
                                text  = stringResource(R.string.elder_isle_shop_cost, entry.cost),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text  = stringResource(entry.body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.weight(1f))
                            Button(
                                onClick = { vm.buyBundle(entry.cost, entry.reward, entryName) },
                                enabled = state.essence >= entry.cost,
                            ) { Text(stringResource(R.string.elder_isle_shop_buy)) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
