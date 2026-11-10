package com.dev.scorekeeper.ui.viewer.matchdetails

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.ui.common.kickoffLabel
import com.dev.scorekeeper.ui.common.statusLabel
import com.dev.scorekeeper.ui.theme.White
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import java.io.File

/** The message people receive: the score, how to open the match in the app, and the match ID to search for. */
fun matchShareText(detail: MatchDetail, now: Instant): String {
    val m = detail.match
    val started = m.status != MatchStatus.UPCOMING && m.status != MatchStatus.CANCELLED
    val score = if (started) "${m.teamAName} ${m.teamAScore}–${m.teamBScore} ${m.teamBName}" else "${m.teamAName} vs ${m.teamBName}"
    val status = when (m.status) {
        MatchStatus.LIVE -> "live, ${m.statusLabel(now)}"
        MatchStatus.HALFTIME -> "half time"
        MatchStatus.FULLTIME_REGULAR, MatchStatus.FULLTIME_EXTRA, MatchStatus.FINISHED -> "full time"
        MatchStatus.PENALTY_SHOOTOUT -> "penalty shoot-out"
        MatchStatus.UPCOMING -> m.kickoffAt?.let { "kick-off ${kickoffLabel(it)}" } ?: "not started"
        MatchStatus.CANCELLED -> "cancelled"
    }
    return buildString {
        appendLine(m.matchName)
        appendLine("$score ($status)")
        appendLine()
        appendLine("Follow it live in ScoreKeeper: scorekeeper://match/${m.id}")
        if (m.matchCode.isNotBlank()) append("Or search for match ID ${m.matchCode}")
    }.trim()
}

private fun shareText(context: Context, detail: MatchDetail, now: Instant) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, detail.match.matchName)
        putExtra(Intent.EXTRA_TEXT, matchShareText(detail, now))
    }
    context.startActivity(Intent.createChooser(send, "Share match"))
}

/** Builds the highlights image in the app's cache (not the gallery) and offers it to other apps together with the text. */
private suspend fun shareImage(context: Context, detail: MatchDetail, now: Instant) {
    Toast.makeText(context, "Creating image…", Toast.LENGTH_SHORT).show()
    try {
        val bmp = HighlightsImage.create(context, detail, now, Clock.System.now())
        val file = withContext(Dispatchers.IO) {
            File(context.cacheDir, "share").apply { mkdirs() }.resolve("ScoreKeeper_${detail.match.matchCode.ifBlank { "match" }}.png").also { f ->
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        bmp.recycle()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, matchShareText(detail, now))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share highlights"))
    } catch (e: Throwable) {
        Toast.makeText(context, "Couldn't create the image: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

/** Share icon for the match page: the score as text, and once the match is over, the highlights image too. */
@Composable
fun ShareButton(detail: MatchDetail, now: Instant) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable { open = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Share, contentDescription = "Share match", tint = White, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Share score") }, onClick = { open = false; shareText(context, detail, now) })
            if (detail.match.status == MatchStatus.FINISHED) {
                DropdownMenuItem(text = { Text("Share highlights image") }, onClick = { open = false; scope.launch { shareImage(context, detail, now) } })
            }
        }
    }
}
