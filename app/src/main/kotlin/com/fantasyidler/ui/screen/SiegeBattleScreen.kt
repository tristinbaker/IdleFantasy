package com.fantasyidler.ui.screen

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.fantasyidler.ui.components.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.simulator.SiegeSimulator
import com.fantasyidler.ui.viewmodel.SiegeBattleViewModel
import com.fantasyidler.ui.viewmodel.SiegeFoeView
import com.fantasyidler.ui.viewmodel.SiegeFx
import com.fantasyidler.ui.viewmodel.SiegeFxKind
import com.fantasyidler.ui.viewmodel.SiegeLine
import com.fantasyidler.ui.viewmodel.SiegePhase
import com.fantasyidler.ui.viewmodel.SiegeReplay
import com.fantasyidler.ui.viewmodel.SiegeView
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatDurationMs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

/** Real time of one siege round. */
private const val SIEGE_TICK_MS = 60_000.0 / SiegeSimulator.TICKS_PER_FRAME
private const val SIEGE_LOG_LINES = 3
/** Rounds a tower shot or spell takes to reach its target. */
private const val FLIGHT = 0.35
/** Rounds a damage number floats before it fades out. */
private const val FLOAT = 0.9
private const val FOES_PER_ROW = 6

private val HP_GREEN = Color(0xFF4CAF50)
private val HP_YELLOW = Color(0xFFFFC107)
private val HP_RED = Color(0xFFF44336)
private val GOLD = Color(0xFFFFD54F)
private val STONE = Color(0xFF8A857B)
private val STONE_DARK = Color(0xFF5E5A52)
private val MORTAR = Color(0xFF4A463F)
private val NUMBER_SHADOW = Shadow(Color.Black, Offset(2f, 2f), 6f)

private fun hpColor(fraction: Float): Color = when {
    fraction > 0.5f -> HP_GREEN
    fraction > 0.2f -> HP_YELLOW
    else            -> HP_RED
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun lerp(a: Dp, b: Dp, t: Float) = a + (b - a) * t

/**
 * The siege as a battlefield: the warband marches down on the wall, the towers shoot, the
 * cauldron pours, the garrison holds the gate, and every blow floats a number. [rewatch] replays
 * the last collected siege from the start (with a speed control) instead of the one under way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiegeBattleScreen(
    onBack: () -> Unit = {},
    rewatch: Boolean = false,
    viewModel: SiegeBattleViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val rewatchReplay by viewModel.rewatch.collectAsState()
    val context = LocalContext.current
    if (!rewatch) state.result?.let { SiegeResultDialog(it) { viewModel.resultConsumed(); onBack() } }

    // Every frame, so arrows fly and numbers float smoothly.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (isActive) withFrameMillis { now = System.currentTimeMillis() } }
    LaunchedEffect(state.sessionId, state.completed, rewatch) {
        while (!rewatch && isActive) {
            if (state.sessionId != null && !state.completed && System.currentTimeMillis() >= state.endsAt) viewModel.refreshCompletion()
            delay(1_000)
        }
    }
    // Rewatch playback: a position anchored in time, so the speed can change mid-way.
    var speed by remember { mutableIntStateOf(1) }
    var anchorPos by remember { mutableDoubleStateOf(0.0) }
    var anchorAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showLog by remember { mutableStateOf(false) }

    val replay = if (rewatch) rewatchReplay else state.replay
    val pos = when {
        rewatch         -> anchorPos + (now - anchorAt) * speed / SIEGE_TICK_MS
        state.completed -> Double.MAX_VALUE
        else            -> (now - state.startedAt) / SIEGE_TICK_MS
    }
    val view = replay?.at(pos, maxLines = if (showLog) Int.MAX_VALUE else SIEGE_LOG_LINES)
    val factionId = if (rewatch) rewatchReplay?.setup?.factionId else state.factionId
    val title = factionId?.let { GameStrings.siegeFactionName(context, it) } ?: stringResource(R.string.siege_title)

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title)
                        Text(
                            text  = when {
                                rewatch -> stringResource(R.string.siege_replay)
                                !state.completed && state.sessionId != null ->
                                    context.getString(R.string.pet_battle_left, (state.endsAt - now).coerceAtLeast(0L).formatDurationMs(context))
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) } },
            )
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                !rewatch && state.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                !rewatch && state.sessionId == null -> Text(stringResource(R.string.siege_battle_idle), textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                replay == null || view == null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.pet_battle_no_replay), textAlign = TextAlign.Center)
                    if (!rewatch && state.completed) { Spacer(Modifier.height(16.dp)); Button(onClick = viewModel::collect) { Text(stringResource(R.string.siege_collect)) } }
                }
                else -> Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    val names = remember(viewModel) { SiegeNames(context, viewModel) }
                    StatsRow(view)
                    Spacer(Modifier.height(6.dp))
                    Battlefield(view, replay.setup, names, Modifier.weight(1f).fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    LogBox(view, names) { showLog = true }
                    if (showLog) BattleLogDialog(view.lines.map { siegeLineText(context, it, names, view) }) { showLog = false }
                    Spacer(Modifier.height(8.dp))
                    if (rewatch) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in listOf(1, 2, 4)) FilterChip(
                            selected = speed == s,
                            onClick  = { anchorPos = pos; anchorAt = System.currentTimeMillis(); speed = s },
                            label    = { Text(stringResource(R.string.siege_speed, s)) },
                        )
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = { anchorPos = 0.0; anchorAt = System.currentTimeMillis() }) { Text(stringResource(R.string.siege_watch_again)) }
                    } else if (state.completed) {
                        Button(onClick = viewModel::collect, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.siege_collect)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsRow(view: SiegeView) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.siege_wave_of, view.wave, view.waves), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text("💀 ${stringResource(R.string.siege_slain, view.kills)}", style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun LogBox(view: SiegeView, names: SiegeNames, onOpen: () -> Unit) {
    val context = LocalContext.current
    Surface(
        onClick  = onOpen,
        shape    = RoundedCornerShape(12.dp),
        border   = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
        color    = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            val shown = view.lines.takeLast(SIEGE_LOG_LINES)
            shown.forEachIndexed { i, line ->
                Text(
                    text       = siegeLineText(context, line, names, view),
                    style      = MaterialTheme.typography.bodySmall,
                    fontWeight = if (i == shown.lastIndex) FontWeight.Bold else FontWeight.Normal,
                    color      = if (i == shown.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines   = 1,
                )
            }
            Text(stringResource(R.string.pet_battle_log_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End))
        }
    }
}

/** Where things stand on the field, in dp from its top-left corner. */
private class FieldLayout(val width: Dp, val height: Dp, foeCount: Int, defenderCount: Int) {
    val top = 40.dp
    val wallTop = height * 0.68f
    val wallHeight = 46.dp
    val foeRest = wallTop - 34.dp
    val garrisonY = wallTop + wallHeight + 26.dp
    private val rows = ceil(foeCount / FOES_PER_ROW.toFloat()).toInt().coerceAtLeast(1)
    private val defenders = defenderCount
    private val foes = foeCount
    val archer = Pair(width * 0.09f, wallTop - 22.dp)
    val mage = Pair(width * 0.91f, wallTop - 22.dp)
    val cauldron = Pair(width * 0.5f, wallTop - 8.dp)

    /**
     * A marching column: row 0 leads. The whole wave reaches the wall together, so over the
     * last quarter of the approach the rows close up into a staggered crowd against it.
     */
    fun foe(i: Int, approach: Float): Pair<Dp, Dp> {
        val row = i / FOES_PER_ROW
        val inRow = min(FOES_PER_ROW, foes - row * FOES_PER_ROW)
        val settle = ((approach - 0.75f) / 0.25f).coerceIn(0f, 1f)
        val slot = width / (inRow + 1f)
        val stagger = if (row % 2 == 1) slot * 0.5f * settle else 0.dp
        val x = slot * ((i % FOES_PER_ROW) + 1f) + stagger
        val y = lerp(top + 70.dp, foeRest, approach) - lerp(40.dp, 14.dp, settle) * row
        return x to y.coerceAtLeast(top + 8.dp)
    }

    fun defender(d: Int): Pair<Dp, Dp> = width * (d + 1f) / (defenders + 1f) to garrisonY
    val rowsCount get() = rows
}

@Composable
private fun Battlefield(view: SiegeView, setup: SiegeSimulator.Setup, names: SiegeNames, modifier: Modifier) {
    val context = LocalContext.current
    BoxWithConstraints(modifier.clip(RoundedCornerShape(16.dp))) {
        val f = FieldLayout(maxWidth, maxHeight, view.foes.size, view.defenders.size)
        val warlordAlive = view.foes.any { it.foe.warlord && !it.down } && view.phase != SiegePhase.OVER
        // The wall shakes after a heavy blow, harder the more of it the blow took.
        val lastWallHit = view.fx.filter { it.kind == SiegeFxKind.WALL_HIT && it.age < 0.4 }.minByOrNull { it.age }
        val shake = lastWallHit?.let { h ->
            val amp = (2f + 400f * h.amount / view.wallMax.coerceAtLeast(1)).coerceAtMost(9f)
            (amp * sin(h.age * 45.0) * (1 - h.age / 0.4)).toFloat()
        } ?: 0f

        // Sky, road, ground, the wall and its defenses.
        Canvas(Modifier.fillMaxSize()) {
            drawField(this, f, view, setup, warlordAlive, shake)
        }
        // Defenses' emblems.
        if (setup.towerAttacks > 0) Emblem("🏹", f.archer)
        if (setup.mageAttacks > 0) Emblem("🔮", f.mage)
        if (setup.logs != null) Emblem("🛢️", f.cauldron, size = 22)
        // Wall HP, on the wall.
        WallLabel(view, f, shake)
        // The attackers.
        view.foes.forEachIndexed { i, fv -> FoeSprite(fv, i, view, f, names) }
        // The garrison.
        view.defenders.forEachIndexed { d, dv ->
            val (x, y) = f.defender(d)
            val lunge = if (dv.acting) (-10).dp else 0.dp
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.offset(x - 22.dp, y - 18.dp + lunge).width(44.dp).alpha(if (dv.down) 0.35f else if (dv.hurt) 0.6f else 1f),
            ) {
                Text(names.defender(dv.defender).first, fontSize = 24.sp)
                HpBar(dv.hp.toFloat() / dv.defender.maxHp.coerceAtLeast(1), 36.dp)
            }
        }
        // Projectiles, splashes and floating numbers.
        Canvas(Modifier.fillMaxSize()) { drawFx(this, view, f) }
        FxLabels(view, f)
        // A warlord gets a health bar across the top while it stands.
        if (warlordAlive) view.foes.firstOrNull { it.foe.warlord }?.let { w -> WarlordBar(w, names) }
        Banner(view, names, context)
    }
}

@Composable
private fun Emblem(emoji: String, at: Pair<Dp, Dp>, size: Int = 26) {
    Text(emoji, fontSize = size.sp, modifier = Modifier.offset(at.first - 16.dp, at.second - 18.dp))
}

@Composable
private fun HpBar(fraction: Float, width: Dp, height: Dp = 5.dp) {
    Box(Modifier.width(width).height(height).clip(RoundedCornerShape(3.dp)).alpha(0.95f)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color(0x99000000))
            drawRect(hpColor(fraction), size = Size(size.width * fraction.coerceIn(0f, 1f), size.height))
        }
    }
}

@Composable
private fun WallLabel(view: SiegeView, f: FieldLayout, shake: Float) {
    val fraction = view.wallHp.toFloat() / view.wallMax.coerceAtLeast(1)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.offset(f.width * 0.74f - 55.dp + shake.dp, f.wallTop + 12.dp).width(110.dp),
    ) {
        HpBar(fraction, 110.dp, 8.dp)
        Text("${view.wallHp} / ${view.wallMax}", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold,
            style = TextStyle(shadow = NUMBER_SHADOW))
    }
}

@Composable
private fun FoeSprite(fv: SiegeFoeView, i: Int, view: SiegeView, f: FieldLayout, names: SiegeNames) {
    val (x, y) = f.foe(i, view.approach)
    // A fallen attacker shrinks away over a moment, then leaves the field.
    val downAge = view.fx.firstOrNull { it.kind == SiegeFxKind.FOE_DOWN && it.foe == i }?.age
    if (fv.down && downAge == null) return
    val fade = downAge?.let { (1 - it / 0.6).toFloat().coerceIn(0f, 1f) } ?: 1f
    val size = if (fv.foe.warlord) 44 else 30
    // Knocked back a little by a fresh hit.
    val knock = if (fv.hurt) (-5).dp else 0.dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .offset(x - 24.dp, y - (size / 2 + 6).dp + knock)
            .width(48.dp)
            .alpha(fade * if (fv.hurt) 0.65f else 1f)
            .scale(0.5f + 0.5f * fade),
    ) {
        Text(names.foeEmoji(fv.foe), fontSize = size.sp)
        if (!fv.foe.warlord) HpBar(fv.hp.toFloat() / fv.foe.maxHp.coerceAtLeast(1), 32.dp, 4.dp)
    }
}

@Composable
private fun WarlordBar(w: SiegeFoeView, names: SiegeNames) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Text("${names.foeEmoji(w.foe)} ${names.foe(w.foe)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF8A80),
            style = TextStyle(shadow = NUMBER_SHADOW))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color(0x99000000))
                drawRect(Color(0xFFE53935), size = Size(size.width * (w.hp.toFloat() / w.foe.maxHp.coerceAtLeast(1)), size.height))
            }
        }
    }
}

/** Damage numbers, misses, kills, repairs and meals, floating up and fading. */
@Composable
private fun FxLabels(view: SiegeView, f: FieldLayout) {
    for (fx in view.fx) {
        val start = when (fx.kind) {
            SiegeFxKind.ARROW, SiegeFxKind.SPELL -> FLIGHT
            SiegeFxKind.OIL                      -> 0.25
            else                                 -> 0.0
        }
        val t = fx.age - start
        val life = if (fx.kind == SiegeFxKind.REPAIR || fx.kind == SiegeFxKind.MEAL) FLOAT * 2 else FLOAT
        if (t < 0 || t > life) continue
        val p = (t / life).toFloat()
        val rise = (-34 * p).dp
        val alpha = (1 - p * p).coerceIn(0f, 1f)
        val (x, y, text, color, size) = when (fx.kind) {
            SiegeFxKind.ARROW, SiegeFxKind.SPELL, SiegeFxKind.SPIKE, SiegeFxKind.MELEE, SiegeFxKind.OIL -> {
                val target = view.foes.getOrNull(fx.foe) ?: continue
                val (fx0, fy0) = f.foe(fx.foe, view.approach)
                val big = (fx.amount.toFloat() / target.foe.maxHp.coerceAtLeast(1) * 30).coerceAtMost(10f)
                if (fx.missed) Label(fx0, fy0 - 30.dp, stringResource(R.string.siege_miss), Color(0xFFB0BEC5), 12f)
                else if (fx.amount <= 0) continue
                else Label(fx0, fy0 - 30.dp, "${fx.amount}", when (fx.kind) {
                    SiegeFxKind.SPELL -> Color(0xFFE1BEE7)
                    SiegeFxKind.OIL   -> Color(0xFFFFB74D)
                    SiegeFxKind.SPIKE -> Color(0xFFCFD8DC)
                    else              -> Color.White
                }, 15f + big)
            }
            SiegeFxKind.WALL_HIT -> {
                val (fx0, _) = f.foe(fx.foe, 1f)
                Label(fx0, f.wallTop - 4.dp, "-${fx.amount}", Color(0xFFFF7043), 14f)
            }
            SiegeFxKind.DEFENDER_HIT -> {
                val (dx, dy) = f.defender(fx.defender)
                if (fx.missed) Label(dx, dy - 26.dp, stringResource(R.string.siege_miss), Color(0xFFB0BEC5), 11f)
                else if (fx.amount <= 0) continue
                else Label(dx, dy - 26.dp, "-${fx.amount}", Color(0xFFFF5252), 14f)
            }
            SiegeFxKind.FOE_DOWN -> {
                val (fx0, fy0) = f.foe(fx.foe, view.approach)
                Label(fx0, fy0 - 10.dp, "💀", Color.White, 22f)
            }
            SiegeFxKind.DEFENDER_DOWN -> {
                val (dx, dy) = f.defender(fx.defender)
                Label(dx, dy - 30.dp, "💫", Color.White, 20f)
            }
            SiegeFxKind.REPAIR -> Label(f.width * 0.5f, f.wallTop - 10.dp, "🔨 +${fx.amount}", Color(0xFF69F0AE), 18f)
            SiegeFxKind.MEAL -> Label(f.width * 0.5f, f.garrisonY - 34.dp, "🍖 ×${fx.amount}", Color(0xFFFFE082), 16f)
        }
        Text(
            text       = text,
            color      = color,
            fontSize   = size.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign  = TextAlign.Center,
            style      = TextStyle(shadow = NUMBER_SHADOW),
            modifier   = Modifier.offset(x - 40.dp, y + rise).width(80.dp).alpha(alpha),
        )
    }
}

private data class Label(val x: Dp, val y: Dp, val text: String, val color: Color, val size: Float)

/** "Wave 2 of 3" sweeping in, a warlord's entrance, "Wave cleared!", and the finale. */
@Composable
private fun Banner(view: SiegeView, names: SiegeNames, context: Context) {
    val warlord = view.foes.firstOrNull { it.foe.warlord }
    val (text, sub, color, show) = when (view.phase) {
        SiegePhase.OVER -> Quad(
            context.getString(if (view.held != false) R.string.siege_banner_held else R.string.siege_banner_breached),
            null, if (view.held != false) GOLD else Color(0xFFFF5252), ((view.sinceEnd + 0.2) / 0.6).toFloat().coerceIn(0f, 1f),
        )
        SiegePhase.CLEARED -> Quad(context.getString(R.string.siege_banner_cleared), null, Color(0xFF69F0AE), 1f)
        else -> {
            val length = if (warlord != null) 3.2 else 2.0
            if (view.sinceWave > length) return
            val inP = (view.sinceWave / 0.3).toFloat().coerceIn(0f, 1f)
            val outP = ((length - view.sinceWave) / 0.4).toFloat().coerceIn(0f, 1f)
            Quad(
                context.getString(R.string.siege_wave_of, view.wave, view.waves).uppercase(),
                warlord?.let { context.getString(R.string.siege_banner_warlord, names.foe(it.foe)) },
                Color.White, min(inP, outP),
            )
        }
    }
    if (show <= 0f) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(top = if (view.phase == SiegePhase.OVER) 0.dp else 6.dp)
                .then(if (view.phase == SiegePhase.OVER) Modifier.fillMaxSize().wrapContentSize(Alignment.Center) else Modifier)
                .alpha(show)
                .scale(0.7f + 0.3f * show),
        ) {
            if (view.phase == SiegePhase.OVER) Text(if (view.held != false) "🏰" else "🔥", fontSize = 64.sp)
            Text(
                text       = text,
                color      = color,
                fontSize   = if (view.phase == SiegePhase.OVER) 30.sp else 24.sp,
                fontWeight = FontWeight.Black,
                textAlign  = TextAlign.Center,
                style      = TextStyle(shadow = Shadow(Color.Black, Offset(3f, 3f), 10f)),
            )
            sub?.let {
                Text(it, color = Color(0xFFFF8A80), fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    style = TextStyle(shadow = NUMBER_SHADOW))
            }
        }
    }
}

private data class Quad(val a: String, val b: String?, val c: Color, val d: Float)

// ------------------------------------------------------------------ drawing

private fun drawField(scope: DrawScope, f: FieldLayout, view: SiegeView, setup: SiegeSimulator.Setup, warlord: Boolean, shake: Float) = with(scope) {
    val w = size.width
    val h = size.height
    val wallTop = f.wallTop.toPx()
    val wallH = f.wallHeight.toPx()
    // Dusk sky fading into the field the warband crosses.
    drawRect(Brush.verticalGradient(listOf(Color(0xFF141A33), Color(0xFF2B2F4A), Color(0xFF3C3A35)), endY = wallTop))
    // A few fixed stars.
    for (k in 0 until 14) {
        val sx = ((k * 73) % 100) / 100f * w
        val sy = ((k * 37) % 23) / 100f * wallTop * 0.5f
        drawCircle(Color(0x66FFFFFF), radius = (1 + k % 2).dp.toPx(), center = Offset(sx, sy))
    }
    // The road to the gate.
    val road = Path().apply {
        moveTo(w * 0.44f, 0f); lineTo(w * 0.56f, 0f); lineTo(w * 0.72f, wallTop); lineTo(w * 0.28f, wallTop); close()
    }
    drawPath(road, Brush.verticalGradient(listOf(Color(0x105D4037), Color(0x447A5A45)), endY = wallTop))
    // Inside the walls.
    drawRect(Brush.verticalGradient(listOf(Color(0xFF2D2A24), Color(0xFF1E1C18)), startY = wallTop + wallH), topLeft = Offset(0f, wallTop + wallH),
        size = Size(w, h - wallTop - wallH))
    // A warlord on the field reddens the edges.
    if (warlord) drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0x55B71C1C)), center = Offset(w / 2, h / 2), radius = maxOf(w, h) * 0.7f))
    // Spike pit traps in front of the gate.
    if (setup.pitTraps > 0) {
        val spikeY = wallTop - 6.dp.toPx()
        var x = w * 0.2f
        while (x < w * 0.8f) {
            val p = Path().apply { moveTo(x, spikeY); lineTo(x + 4.dp.toPx(), spikeY - 9.dp.toPx()); lineTo(x + 8.dp.toPx(), spikeY); close() }
            drawPath(p, Color(0xFF9E9E9E))
            x += 16.dp.toPx()
        }
    }
    translate(left = shake.dp.toPx()) { drawWall(this, f, view, setup) }
    // The finale tints the whole field.
    if (view.phase == SiegePhase.OVER) {
        val t = ((view.sinceEnd + 0.2) / 0.6).toFloat().coerceIn(0f, 1f)
        drawRect(if (view.held != false) Color(0xFFFFD54F).copy(alpha = 0.12f * t) else Color(0xFFB71C1C).copy(alpha = 0.3f * t))
    }
}

private fun drawWall(scope: DrawScope, f: FieldLayout, view: SiegeView, setup: SiegeSimulator.Setup) = with(scope) {
    val w = size.width
    val top = f.wallTop.toPx()
    val wallH = f.wallHeight.toPx()
    val merlon = 10.dp.toPx()
    val fraction = view.wallHp.toFloat() / view.wallMax.coerceAtLeast(1)
    // Body and battlements.
    drawRect(STONE, topLeft = Offset(0f, top), size = Size(w, wallH))
    var x = 0f
    val step = 22.dp.toPx()
    while (x < w) {
        drawRect(STONE, topLeft = Offset(x, top - merlon), size = Size(step * 0.55f, merlon))
        x += step
    }
    // Brick courses.
    val course = wallH / 4
    for (r in 1 until 4) drawLine(MORTAR, Offset(0f, top + r * course), Offset(w, top + r * course), strokeWidth = 1.5f)
    for (r in 0 until 4) {
        var bx = if (r % 2 == 0) 0f else step / 2
        while (bx < w) {
            drawLine(MORTAR, Offset(bx, top + r * course), Offset(bx, top + (r + 1) * course), strokeWidth = 1.5f)
            bx += step
        }
    }
    // Tower blocks under the emblems.
    if (setup.towerAttacks > 0) drawRect(STONE_DARK, topLeft = Offset(f.archer.first.toPx() - 18.dp.toPx(), top - 26.dp.toPx()), size = Size(36.dp.toPx(), 26.dp.toPx()))
    if (setup.mageAttacks > 0) drawRect(STONE_DARK, topLeft = Offset(f.mage.first.toPx() - 18.dp.toPx(), top - 26.dp.toPx()), size = Size(36.dp.toPx(), 26.dp.toPx()))
    // The gate: an arch with a portcullis.
    val gw = 30.dp.toPx()
    val archTop = top + 4.dp.toPx()
    val gateColor = Color(0xFF3E2723)
    drawCircle(gateColor, radius = gw / 2, center = Offset(w / 2, archTop + gw / 2))
    drawRect(gateColor, topLeft = Offset(w / 2 - gw / 2, archTop + gw / 2), size = Size(gw, top + wallH - archTop - gw / 2))
    for (k in 1..3) {
        val bx = w / 2 - gw / 2 + gw * k / 4
        drawLine(Color(0xFF8D6E63), Offset(bx, archTop + 3.dp.toPx()), Offset(bx, top + wallH), strokeWidth = 1.5.dp.toPx())
    }
    drawLine(Color(0xFF8D6E63), Offset(w / 2 - gw / 2, archTop + gw * 0.9f), Offset(w / 2 + gw / 2, archTop + gw * 0.9f), strokeWidth = 1.5.dp.toPx())
    // Cracks as it weakens.
    val cracks = when {
        fraction < 0.25f -> 6
        fraction < 0.5f  -> 3
        else             -> 0
    }
    for (c in 0 until cracks) {
        val cx = w * (0.12f + 0.15f * c)
        val path = Path().apply {
            moveTo(cx, top + 2f)
            lineTo(cx + 6.dp.toPx(), top + wallH * 0.35f)
            lineTo(cx - 3.dp.toPx(), top + wallH * 0.6f)
            lineTo(cx + 5.dp.toPx(), top + wallH * 0.95f)
        }
        drawPath(path, Color(0xFF2B2722), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
    // A red flash on a fresh blow.
    if (view.wallHurt) drawRect(Color(0x55FF1744), topLeft = Offset(0f, top - merlon), size = Size(w, wallH + merlon))
}

/** Arrows and spell bolts in flight, spikes, oil and sword swings. */
private fun drawFx(scope: DrawScope, view: SiegeView, f: FieldLayout) = with(scope) {
    for (fx in view.fx) {
        if (fx.foe !in view.foes.indices && fx.kind != SiegeFxKind.REPAIR && fx.kind != SiegeFxKind.MEAL) continue
        when (fx.kind) {
            SiegeFxKind.ARROW -> if (fx.age < FLIGHT) {
                val (tx, ty) = f.foe(fx.foe, view.approach)
                val p = (fx.age / FLIGHT).toFloat()
                val sx = f.archer.first.toPx(); val sy = f.archer.second.toPx()
                val ex = tx.toPx(); val ey = ty.toPx()
                val hx = lerp(sx, ex, p); val hy = lerp(sy, ey, p) - 30.dp.toPx() * sin(p * Math.PI).toFloat()
                val bx = lerp(sx, ex, (p - 0.12f).coerceAtLeast(0f)); val by = lerp(sy, ey, (p - 0.12f).coerceAtLeast(0f)) - 30.dp.toPx() * sin((p - 0.12f).coerceAtLeast(0f) * Math.PI).toFloat()
                drawLine(Color(0xFFD7B98E), Offset(bx, by), Offset(hx, hy), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(Color(0xFFECEFF1), radius = 2.dp.toPx(), center = Offset(hx, hy))
            }
            SiegeFxKind.SPELL -> {
                val (tx, ty) = f.foe(fx.foe, view.approach)
                val ex = tx.toPx(); val ey = ty.toPx()
                if (fx.age < FLIGHT) {
                    val p = (fx.age / FLIGHT).toFloat()
                    val c = Offset(lerp(f.mage.first.toPx(), ex, p), lerp(f.mage.second.toPx(), ey, p))
                    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFFFFF), Color(0xFFE040FB), Color.Transparent), center = c, radius = 14.dp.toPx()), radius = 14.dp.toPx(), center = c)
                } else if (fx.age < FLIGHT + 0.3 && !fx.missed) {
                    val p = ((fx.age - FLIGHT) / 0.3).toFloat()
                    drawCircle(Color(0xFFE040FB).copy(alpha = 0.6f * (1 - p)), radius = (8 + 22 * p).dp.toPx(), center = Offset(ex, ey), style = Stroke(3.dp.toPx()))
                }
            }
            SiegeFxKind.SPIKE -> if (fx.age < 0.5) {
                val (tx, ty) = f.foe(fx.foe, view.approach)
                val p = (fx.age / 0.25).toFloat().coerceAtMost(1f)
                val a = (1 - fx.age / 0.5).toFloat()
                for (k in -1..1) {
                    val x0 = tx.toPx() + k * 9.dp.toPx()
                    val y0 = ty.toPx() + 18.dp.toPx()
                    val path = Path().apply { moveTo(x0 - 4.dp.toPx(), y0); lineTo(x0, y0 - 16.dp.toPx() * p); lineTo(x0 + 4.dp.toPx(), y0); close() }
                    drawPath(path, Color(0xFFCFD8DC).copy(alpha = a))
                }
            }
            SiegeFxKind.MELEE -> if (fx.age < 0.25 && !fx.missed) {
                val (tx, ty) = f.foe(fx.foe, view.approach)
                val p = (fx.age / 0.25).toFloat()
                drawArc(Color.White.copy(alpha = 0.8f * (1 - p)), startAngle = 200f + 60f * p, sweepAngle = 80f, useCenter = false,
                    topLeft = Offset(tx.toPx() - 18.dp.toPx(), ty.toPx() - 18.dp.toPx()), size = Size(36.dp.toPx(), 36.dp.toPx()),
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
            SiegeFxKind.OIL -> if (fx.age < 0.6) {
                val (tx, ty) = f.foe(fx.foe, view.approach)
                val p = (fx.age / 0.25).toFloat().coerceAtMost(1f)
                val a = (1 - fx.age / 0.6).toFloat()
                val c = Offset(tx.toPx(), lerp(f.cauldron.second.toPx(), ty.toPx(), p))
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF59D), Color(0xFFFF9800), Color.Transparent), center = c, radius = 16.dp.toPx()),
                    radius = 16.dp.toPx(), center = c, alpha = a)
            }
            SiegeFxKind.WALL_HIT -> if (fx.age < 0.3) {
                val (tx, _) = f.foe(fx.foe, 1f)
                val p = (fx.age / 0.3).toFloat()
                drawCircle(Color(0xFFFFCCBC).copy(alpha = 0.7f * (1 - p)), radius = (6 + 14 * p).dp.toPx(),
                    center = Offset(tx.toPx(), f.wallTop.toPx() - 2.dp.toPx()), style = Stroke(2.dp.toPx()))
            }
            else -> Unit
        }
    }
}

/** Display names and emoji for everyone in the siege, resolved once. */
private class SiegeNames(private val context: Context, private val viewModel: SiegeBattleViewModel) {
    fun foe(f: SiegeSimulator.Foe): String =
        if (f.warlord) GameStrings.siegeWarlordName(context, f.id) else GameStrings.enemyName(context, f.id)
    fun foeEmoji(f: SiegeSimulator.Foe): String =
        if (f.warlord) viewModel.gameData.siege.warlords[f.id]?.emoji ?: "👹"
        else viewModel.gameData.siege.factions.firstOrNull { f.id in it.enemies }?.emoji ?: "👺"
    fun defender(d: SiegeSimulator.Defender): Pair<String, String> = when (d.kind) {
        "merc" -> (viewModel.gameData.mercenaries.firstOrNull { it.id == d.id }?.emoji ?: "⚔️") to GameStrings.mercName(context, d.id)
        "pet"  -> (viewModel.gameData.pets[d.id]?.emoji ?: "🐾") to GameStrings.petStageName(context, d.id, viewModel.petStages.value[d.id] ?: 1)
        else   -> "💂" to context.getString(R.string.siege_guard_name)
    }
}

private fun siegeLineText(ctx: Context, line: SiegeLine, names: SiegeNames, view: SiegeView): String {
    fun defName(i: Int) = view.defenders.getOrNull(i)?.let { names.defender(it.defender).second } ?: ctx.getString(R.string.siege_guard_name)
    return when (line) {
        is SiegeLine.Approach     -> ctx.getString(R.string.siege_msg_approach, line.number, line.waves, line.foes.size)
        is SiegeLine.Arrows       -> ctx.getString(R.string.siege_msg_arrows, names.foe(line.foe), line.damage)
        is SiegeLine.Spell        -> ctx.getString(R.string.siege_msg_spell, names.foe(line.foe), line.damage)
        is SiegeLine.Spike        -> ctx.getString(R.string.siege_msg_spike, names.foe(line.foe), line.damage)
        is SiegeLine.Oil          -> ctx.getString(R.string.siege_msg_oil, line.hit)
        is SiegeLine.DefenderHit  -> ctx.getString(R.string.siege_msg_defender_hit, defName(line.defender), names.foe(line.foe), line.damage)
        is SiegeLine.WallHit      -> ctx.getString(R.string.siege_msg_wall_hit, names.foe(line.foe), line.damage)
        is SiegeLine.FoeHit       -> ctx.getString(R.string.siege_msg_foe_hit, names.foe(line.foe), defName(line.defender), line.damage)
        is SiegeLine.FoeDown      -> ctx.getString(R.string.siege_msg_foe_down, names.foe(line.foe))
        is SiegeLine.DefenderDown -> ctx.getString(R.string.siege_msg_defender_down, defName(line.defender))
        is SiegeLine.Break        -> ctx.getString(R.string.siege_msg_break, line.repaired, line.fed)
        SiegeLine.Held            -> ctx.getString(R.string.siege_msg_held)
        SiegeLine.Breached        -> ctx.getString(R.string.siege_msg_breached)
    }
}
