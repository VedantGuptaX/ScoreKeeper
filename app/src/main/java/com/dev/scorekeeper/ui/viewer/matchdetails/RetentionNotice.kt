package com.dev.scorekeeper.ui.viewer.matchdetails

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.ui.common.AppDialog
import com.dev.scorekeeper.ui.common.FootballLoader
import com.dev.scorekeeper.ui.common.PrimaryButton
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.LiveRed
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration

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
 * Bottom of a match page: red retention warning + "Save highlights as image".
 * Matches are deleted permanently 3 days after they finish.
 */
@Composable
fun RetentionFooter(detail: MatchDetail, clockNow: Instant = Clock.System.now(), modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var savedUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showSaved by remember { mutableStateOf(false) }
    val expires = detail.match.expiresAt
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().clip(shape).border(1.dp, LiveRed, shape).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("⚠  This match will be deleted permanently", color = LiveRed, fontSize = 15.sp, fontWeight = FontWeight.Black)
            val whenText = if (expires != null) {
                val date = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(expires.toEpochMilliseconds()))
                "on $date (${timeLeftText(expires - Clock.System.now())})."
            } else "3 days after it finishes."
            Text(
                "Matches are kept for 3 days. It will be removed $whenText The score, timeline, lineups and photos can't be recovered afterwards.",
                color = LiveRed, fontSize = 13.sp, lineHeight = 18.sp
            )
            Text("Save the highlights to keep a copy.", color = LiveRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        PrimaryButton(
            if (busy) "Creating image…" else "Save highlights as image",
            onClick = {
                if (busy) return@PrimaryButton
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
            },
            outlined = true, enabled = !busy
        )
        if (busy) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { FootballLoader(size = 36.dp) }
        Text(
            "One tall image with the scoreboard, every event, stats, lineups and each player's details.",
            color = GreyText, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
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
