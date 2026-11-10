package com.dev.scorekeeper.ui.viewer.matchdetails

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.ui.common.AppDialog
import com.dev.scorekeeper.ui.common.FootballLoader
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White
import com.dev.scorekeeper.ui.theme.LiveRed
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/** "in 2 days 14 hours", "in 5 hours 12 minutes", "in 9 minutes". */
fun timeLeftText(left: Duration): String {
    if (left.isNegative() || left == Duration.ZERO) return "any moment now"
    val days = left.inWholeDays; val hours = left.inWholeHours % 24; val minutes = left.inWholeMinutes % 60
    fun p(n: Long, w: String) = "$n $w" + if (n == 1L) "" else "s"
    return "in " + when {
        days > 0 -> p(days, "day") + if (hours > 0) " " + p(hours, "hour") else ""
        hours > 0 -> p(hours, "hour") + if (minutes > 0) " " + p(minutes, "minute") else ""
        else -> p(maxOf(minutes, 1), "minute")
    }
}

/**
 * Slim bar that says when a finished match will be deleted, with a Save highlights button.
 * Matches are deleted permanently 3 days after they finish, so nothing is shown before then: a match that is live
 * or has not started has no countdown yet, and saving highlights only makes sense once it is over.
 * It turns red in the last 24 hours; the long explanation is behind the info icon.
 * [pinned] = full-width bar for the bottom of the match screen; otherwise a rounded card for use inside a scrolling list.
 */
@Composable
fun RetentionFooter(
    detail: MatchDetail, clockNow: Instant = Clock.System.now(), modifier: Modifier = Modifier, pinned: Boolean = false
) {
    if (detail.match.status != MatchStatus.FINISHED) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var savedUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showSaved by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    val expires = detail.match.expiresAt
    val left = expires?.let { it - Clock.System.now() }
    val urgent = left != null && left < 24.hours
    val accent = if (urgent) LiveRed else White

    fun save() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val now = Clock.System.now()
                val bmp = HighlightsImage.create(context, detail, clockNow, now)
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                val uri = HighlightsImage.saveToGallery(context, bmp, "ScoreKeeper_${detail.match.matchCode.ifBlank { "match" }}_$stamp.png")
                bmp.recycle()
                if (uri != null) { savedUri = uri; showSaved = true }
                else Toast.makeText(context, "Couldn't save the image", Toast.LENGTH_LONG).show()
            } catch (e: Throwable) {
                Toast.makeText(context, "Couldn't create the image: ${e.message}", Toast.LENGTH_LONG).show()
            } finally { busy = false }
        }
    }

    val shape = RoundedCornerShape(16.dp)
    val barModifier = if (pinned) {
        modifier.fillMaxWidth().background(SurfaceDark).navigationBarsPadding()
    } else {
        modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding().clip(shape).background(SurfaceDark)
            .border(1.dp, if (urgent) LiveRed else Hairline, shape)
    }
    Column(barModifier) {
        if (pinned) Box(Modifier.fillMaxWidth().height(1.dp).background(if (urgent) LiveRed else Hairline))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { showInfo = true },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null, tint = if (urgent) LiveRed else GreyText, modifier = Modifier.size(22.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            when {
                                left == null -> "Kept for 3 days after full time"
                                left.isNegative() -> "Deleting this match now"
                                else -> "Will be deleted ${timeLeftText(left)}"   // e.g. "Will be deleted in 2 days 19 hours"
                            },
                            color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(Icons.Outlined.Info, contentDescription = "More about deletion", tint = GreyText, modifier = Modifier.size(15.dp))
                    }
                    Text(if (urgent) "This can't be recovered" else "Save highlights to keep a copy", color = GreyText, fontSize = 12.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (busy) "Creating…" else "Save highlights",
                color = if (urgent) White else Black, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(accent.copy(alpha = if (busy) 0.5f else 1f))
                    .clickable(enabled = !busy, onClick = ::save).padding(horizontal = 16.dp, vertical = 11.dp)
            )
        }
        if (busy) Box(Modifier.fillMaxWidth().padding(bottom = 10.dp), contentAlignment = Alignment.Center) { FootballLoader(size = 30.dp) }
    }

    if (showInfo) AppDialog(
        "This match will be deleted", "Save highlights", { showInfo = false }, { showInfo = false; save() }
    ) {
        val whenText = if (expires != null) {
            val date = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(expires.toEpochMilliseconds()))
            "on $date (${timeLeftText(expires - Clock.System.now())})"
        } else "3 days after it finishes"
        Text(
            "Matches are kept for 3 days after they finish. This one will be removed $whenText. The score, timeline, lineups and photos can't be recovered afterwards.",
            color = GreyText, fontSize = 14.sp, lineHeight = 20.sp
        )
        Spacer(Modifier.height(8.dp))
        Text("Save highlights makes one tall image with the scoreboard, every event, stats, lineups and each player's details.", color = GreyText, fontSize = 13.sp)
    }

    if (showSaved) AppDialog(
        "Highlights saved", "Share", { showSaved = false }, {
            showSaved = false
            savedUri?.let { u ->
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"; putExtra(Intent.EXTRA_STREAM, u); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "Share highlights"))
            }
        }
    ) { Text("Saved to your gallery in Pictures › ScoreKeeper.", color = GreyText) }
}
