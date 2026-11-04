package com.dev.scorekeeper.ui.referee

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.offline.OpKind
import com.dev.scorekeeper.data.offline.QueuedOp
import com.dev.scorekeeper.data.offline.Rejection
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private fun JsonObject.s(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

/** One line describing a waiting action, e.g. "⚽ Goal · Nine (Reds)". */
fun describeOp(op: QueuedOp, m: Match): String {
    val a = op.args
    fun team(): String = if (a.s("side") == "B") m.teamBName else m.teamAName
    val who = a.s("player_name")?.takeIf { it.isNotBlank() }
    return when (op.kind) {
        OpKind.GOAL -> "⚽ Goal" + (who?.let { " · $it" } ?: "") + " (${team()})" + if (a["own_goal"]?.jsonPrimitive?.booleanOrNull == true) " own goal" else ""
        OpKind.CARD -> (if (a.s("card") == "RED") "🟥 Red card" else "🟨 Yellow card") + (who?.let { " · $it" } ?: "") + " (${team()})"
        OpKind.SUB -> "⇅ Substitution  ↑ ${a.s("in") ?: "—"}  ↓ ${a.s("out") ?: "—"} (${team()})"
        OpKind.SAVE -> "🧤 Save" + (who?.let { " · $it" } ?: "") + " (${team()})"
        OpKind.PENALTY -> (if (a["is_goal"]?.jsonPrimitive?.booleanOrNull == true) "✓ Penalty scored" else "✕ Penalty missed") + (who?.let { " · $it" } ?: "") + " (${team()})"
        OpKind.SET_STATUS -> when (a.s("status")) {
            "LIVE" -> "▶ Start of play"
            "HALFTIME" -> "⏸ Half time"
            "FULLTIME_REGULAR" -> "⏹ Full time"
            "FULLTIME_EXTRA" -> "⏹ End of extra time"
            "PENALTY_SHOOTOUT" -> "Penalties"
            "FINISHED" -> "✔ Finish match"
            else -> "Match phase"
        }
        OpKind.START_EXTRA_TIME -> "Extra time ${a.s("minutes")} + ${a.s("minutes")}"
        OpKind.REVERT_STATUS -> "↶ Undo last phase"
        OpKind.CANCEL_MATCH -> "Cancel match"
        OpKind.FINISH_AS_DRAW -> "End as draw"
        OpKind.SET_CLOCK -> "Fix time → ${(a.s("seconds")?.toLongOrNull() ?: 0) / 60} min"
        OpKind.ADDED_TIME -> "Added time +${(a.s("seconds")?.toLongOrNull() ?: 0) / 60} min"
        OpKind.DELETE_EVENT -> "↶ Revert an event"
        else -> op.kind
    }
}

/** Shown when there is anything waiting to be sent, or something was refused. */
@Composable
fun SyncBanner(
    pendingCount: Int, syncing: Boolean, rejections: List<Rejection>, match: Match,
    onSyncNow: () -> Unit, onDismissRejections: () -> Unit, modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pendingCount > 0) Column(
            Modifier.fillMaxWidth().clip(shape).border(1.dp, White.copy(alpha = 0.7f), shape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "⏳  $pendingCount action${if (pendingCount == 1) "" else "s"} waiting to sync", color = White,
                    fontSize = 15.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f)
                )
                Text(
                    if (syncing) "Sending…" else "Sync now", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, White.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .clickable(enabled = !syncing, onClick = onSyncNow).padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
            Text(
                "Saved on this phone with the time you tapped them. They are sent automatically, in order, as soon as there is signal. " +
                    "Viewers see them after that (plus the 30 second delay).",
                color = GreyText, fontSize = 12.sp, lineHeight = 16.sp
            )
        }
        rejections.forEach { r ->
            Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, LiveRed, shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("⚠  A saved action was refused", color = LiveRed, fontSize = 14.sp, fontWeight = FontWeight.Black)
                Text(describeOp(r.op, match), color = White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(r.message, color = LiveRed, fontSize = 12.sp)
            }
        }
        if (rejections.isNotEmpty()) Text(
            "Dismiss", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, White.copy(alpha = 0.5f), RoundedCornerShape(50))
                .clickable(onClick = onDismissRejections).padding(horizontal = 16.dp, vertical = 6.dp)
        )
    }
}

/** A waiting action in the history list; ✕ takes it back before it is ever sent. */
@Composable
fun PendingRow(label: String, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("⏳", fontSize = 14.sp, modifier = Modifier.width(40.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Waiting to sync", color = GreyText, fontSize = 12.sp)
        }
        Text("✕", color = GreyText, fontSize = 18.sp, modifier = Modifier.clickable(onClick = onCancel).padding(8.dp))
    }
    Spacer(Modifier.height(0.dp))
}
