package com.dev.scorekeeper.ui.referee

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.PlayerPosition
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.ui.common.FootballLoading
import com.dev.scorekeeper.ui.common.PlayerAvatar
import com.dev.scorekeeper.ui.common.ScreenScaffold
import com.dev.scorekeeper.ui.theme.GreyDim
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White
import kotlin.math.roundToInt

private val Grass = Color(0xFF2E7D32)

/** Where a dragged player can land. Position is a sensible default for the spot (LB/CB/RB, LM/CM/RM, LW/ST/RW). */
private data class DropTarget(val side: TeamSide, val line: PlayerPosition.Line?, val position: String?, val bench: Boolean)

private fun positionFor(line: PlayerPosition.Line, lateral: Int): String = when (line) {
    PlayerPosition.Line.GK -> "GK"
    PlayerPosition.Line.DEF -> listOf("LB", "CB", "RB")[lateral]
    PlayerPosition.Line.MID -> listOf("LM", "CM", "RM")[lateral]
    PlayerPosition.Line.FWD -> listOf("LW", "ST", "RW")[lateral]
}

private fun lateralOf(p: Player): Int = when (p.pos) {
    PlayerPosition.LB, PlayerPosition.LWB, PlayerPosition.LM, PlayerPosition.LW -> 0
    PlayerPosition.RB, PlayerPosition.RWB, PlayerPosition.RM, PlayerPosition.RW -> 2
    else -> 1
}

private fun resolve(pos: Offset, pitch: Rect, bench: Rect): DropTarget? {
    if (bench.contains(pos)) return DropTarget(if (pos.x < bench.center.x) TeamSide.A else TeamSide.B, null, null, true)
    if (!pitch.contains(pos)) return null
    val fy = ((pos.y - pitch.top) / pitch.height).coerceIn(0f, 0.9999f)
    val fx = ((pos.x - pitch.left) / pitch.width).coerceIn(0f, 0.9999f)
    val lateral = (fx * 3).toInt()
    return if (fy < 0.5f) {       // Team A defends the top goal
        val h = fy / 0.5f
        val line = when { h < 0.25f -> PlayerPosition.Line.GK; h < 0.5f -> PlayerPosition.Line.DEF; h < 0.75f -> PlayerPosition.Line.MID; else -> PlayerPosition.Line.FWD }
        DropTarget(TeamSide.A, line, positionFor(line, if (line == PlayerPosition.Line.GK) 1 else lateral), false)
    } else {                       // Team B defends the bottom goal
        val h = (fy - 0.5f) / 0.5f
        val line = when { h < 0.25f -> PlayerPosition.Line.FWD; h < 0.5f -> PlayerPosition.Line.MID; h < 0.75f -> PlayerPosition.Line.DEF; else -> PlayerPosition.Line.GK }
        DropTarget(TeamSide.B, line, positionFor(line, if (line == PlayerPosition.Line.GK) 1 else lateral), false)
    }
}

/** Referee-only: hold a player, drag to a spot on the pitch (team + position) or to a bench (substitute). */
@Composable
fun LineupEditorScreen(navController: NavController, vm: ManageViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    val detail = state.detail
    val context = LocalContext.current
    LaunchedEffect(state.message) { state.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.clearMessage() } }

    ScreenScaffold("Edit lineup", { navController.popBackStack() }) {
        if (detail == null) { FootballLoading(); return@ScreenScaffold }
        Editor(detail, vm)
    }
}

@Composable
private fun Editor(detail: MatchDetail, vm: ManageViewModel) {
    val m = detail.match
    var dragging by remember { mutableStateOf<Player?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var pitchRect by remember { mutableStateOf(Rect.Zero) }
    var benchRect by remember { mutableStateOf(Rect.Zero) }
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    val target = if (dragging != null) resolve(dragPos, pitchRect, benchRect) else null
    val density = LocalDensity.current

    fun drop() {
        val p = dragging ?: return
        val t = resolve(dragPos, pitchRect, benchRect)
        dragging = null
        if (t == null) return
        val newPos = if (t.bench) p.position.ifBlank { "CM" } else t.position!!
        val changed = t.side != p.side || newPos != p.position || t.bench != p.isSubstitute
        if (!changed) return
        if (t.side != p.side && m.status != MatchStatus.UPCOMING) { vm.showMessage("A player can only change team before the match starts"); return }
        vm.run("${p.name} moved") { movePlayer(p.id, t.side, newPos, t.bench) }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { overlayOrigin = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Text(
                "Hold a player, then drag. Drop on the pitch to change position or team, or on a bench to make them a substitute." +
                    if (m.status != MatchStatus.UPCOMING) " (Team changes are locked after kick-off.)" else "",
                color = GreyText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            // ---------------- pitch
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).background(Grass)
                    .onGloballyPositioned { pitchRect = it.boundsInRoot() }
                    .drawBehind {
                        val w = size.width; val h = size.height; val s = Stroke(5f); val line = Color.White.copy(alpha = 0.95f)
                        drawRect(line, style = s)
                        drawLine(line, Offset(0f, h / 2), Offset(w, h / 2), 5f)
                        drawCircle(line, w * 0.13f, Offset(w / 2, h / 2), style = s)
                        drawRect(line, Offset(w * 0.25f, 0f), Size(w * 0.5f, h * 0.09f), style = s)
                        drawRect(line, Offset(w * 0.25f, h * 0.91f), Size(w * 0.5f, h * 0.09f), style = s)
                    }
            ) {
                val bands = listOf(
                    TeamSide.A to PlayerPosition.Line.GK, TeamSide.A to PlayerPosition.Line.DEF, TeamSide.A to PlayerPosition.Line.MID, TeamSide.A to PlayerPosition.Line.FWD,
                    TeamSide.B to PlayerPosition.Line.FWD, TeamSide.B to PlayerPosition.Line.MID, TeamSide.B to PlayerPosition.Line.DEF, TeamSide.B to PlayerPosition.Line.GK
                )
                Column(Modifier.fillMaxSize()) {
                    bands.forEach { (side, line) ->
                        val hit = target != null && !target.bench && target.side == side && target.line == line
                        val here = detail.players.filter { !it.isSubstitute && it.side == side && (it.pos?.line ?: PlayerPosition.Line.MID) == line }
                            .sortedWith(compareBy({ lateralOf(it) }, { it.jerseyNumber }))
                        Row(
                            Modifier.fillMaxWidth().weight(1f).background(if (hit) Color.White.copy(alpha = 0.18f) else Color.Transparent),
                            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
                        ) {
                            here.forEach { p ->
                                DragToken(p, dim = dragging?.id == p.id, onPitch = true,
                                    onStart = { dragging = p; dragPos = it }, onMove = { dragPos += it }, onEnd = ::drop)
                            }
                        }
                    }
                }
                Text("${m.teamAName}  ${m.teamAFormation}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
                Text("${m.teamBName}  ${m.teamBFormation}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.align(BiasAlignment(-1f, 0.04f)).padding(8.dp))
            }
            // ---------------- benches
            Row(
                Modifier.fillMaxWidth().height(112.dp).padding(8.dp).clip(RoundedCornerShape(12.dp)).background(SurfaceDark)
                    .border(1.dp, GreyDim, RoundedCornerShape(12.dp)).onGloballyPositioned { benchRect = it.boundsInRoot() }
            ) {
                listOf(TeamSide.A to m.teamAName, TeamSide.B to m.teamBName).forEach { (side, name) ->
                    val hit = target != null && target.bench && target.side == side
                    Column(Modifier.weight(1f).fillMaxHeight().background(if (hit) White.copy(alpha = 0.14f) else Color.Transparent).padding(6.dp)) {
                        Text("$name bench", color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        val subs = detail.players.filter { it.isSubstitute && it.side == side }.sortedBy { it.jerseyNumber }
                        if (subs.isEmpty()) Text("Drop here", color = GreyText.copy(alpha = 0.6f), fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(subs, key = { it.id }) { p ->
                                DragToken(p, dim = dragging?.id == p.id, onPitch = false, onStart = { dragging = p; dragPos = it }, onMove = { dragPos += it }, onEnd = ::drop)
                            }
                        }
                    }
                }
            }
        }
        // ---------------- the player being dragged follows the finger
        dragging?.let { p ->
            val half = with(density) { 28.dp.toPx() }
            Box(Modifier.offset { IntOffset((dragPos.x - overlayOrigin.x - half).roundToInt(), (dragPos.y - overlayOrigin.y - half).roundToInt()) }) {
                PlayerAvatar(p.photoUrl, p.name, 56.dp)
            }
        }
    }
}

@Composable
private fun DragToken(p: Player, dim: Boolean, onPitch: Boolean, onStart: (Offset) -> Unit, onMove: (Offset) -> Unit, onEnd: () -> Unit) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    Column(
        Modifier
            .width(70.dp)
            .alpha(if (dim) 0.25f else 1f)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(p.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { off -> onStart(origin + off) },
                    onDrag = { change, amount -> change.consume(); onMove(amount) },
                    onDragEnd = { onEnd() },
                    onDragCancel = { onEnd() }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PlayerAvatar(p.photoUrl, p.name, 40.dp)
        val ink = if (onPitch) Color.White else White
        Text("${p.jerseyNumber} ${p.name.substringAfterLast(' ')}", color = ink, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(p.position, color = ink.copy(alpha = 0.7f), fontSize = 9.sp)
    }
}
