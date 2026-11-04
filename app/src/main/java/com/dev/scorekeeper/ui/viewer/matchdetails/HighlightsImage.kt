package com.dev.scorekeeper.ui.viewer.matchdetails

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toBitmap
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.PlayerPosition
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.data.model.periodIn
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.CardYellow
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Instant
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Draws a complete, shareable summary of a match as ONE tall image: scoreboard, match info, team stats,
 * the full timeline, the pitch lineups and a line per player with everything they did.
 * It is drawn with the Android Canvas (not copied from the screen), so it always contains the whole match.
 */
object HighlightsImage {

    /** Builds the image on a background thread. [clockNow] is the (delayed) time used for a live minute label. */
    suspend fun create(context: Context, detail: MatchDetail, clockNow: Instant, generatedAt: Instant): Bitmap =
        withContext(Dispatchers.Default) {
            val photos = loadPhotos(context, detail.players)
            HighlightsRenderer(detail, photos, clockNow, generatedAt).render()
        }

    private suspend fun loadPhotos(context: Context, players: List<Player>): Map<String, Bitmap> = coroutineScope {
        val loader = Coil.imageLoader(context)
        withTimeoutOrNull(8_000) {
            players.filter { !it.photoUrl.isNullOrBlank() }.map { p ->
                async {
                    runCatching {
                        val r = loader.execute(ImageRequest.Builder(context).data(p.photoUrl).size(200).allowHardware(false).build())
                        (r as? SuccessResult)?.drawable?.toBitmap(200, 200)?.let { p.id to it }
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull().toMap()
        } ?: emptyMap()
    }

    /** Saves to Pictures/ScoreKeeper (visible in the gallery). Returns the content Uri, or null if it could not be saved. */
    suspend fun saveToGallery(context: Context, bitmap: Bitmap, fileName: String): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ScoreKeeper")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
                resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return@runCatching null
                values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                // Older phones: app folder (no storage permission needed)
                val dir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES) ?: context.cacheDir
                val f = File(dir, fileName)
                f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                Uri.fromFile(f)
            }
        }.getOrNull()
    }
}

// =====================================================================================================

private const val W = 1080
private const val M = 56
private const val CW = W - 2 * M

private class HighlightsRenderer(
    private val d: MatchDetail,
    private val photos: Map<String, Bitmap>,
    private val clockNow: Instant,
    private val generatedAt: Instant
) {
    private val m = d.match
    private val paper = Black.toArgb()
    private val ink = White.toArgb()
    private val grey = GreyText.toArgb()
    private val hair = Hairline.toArgb()
    private val surface = SurfaceDark.toArgb()
    private val red = LiveRed.toArgb()
    private val yellow = CardYellow.toArgb()
    private val blue = 0xFF0A84FF.toInt()
    private val grass = 0xFF2E7D32.toInt()
    private val grassAlt = 0xFF2A7430.toInt()

    fun render(): Bitmap {
        val height = Pen(null).layout()
        val bmp = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        Pen(Canvas(bmp)).layout()
        return bmp
    }

    private fun fmtDate(i: Instant?, pattern: String = "EEE d MMM yyyy, HH:mm"): String =
        i?.let { SimpleDateFormat(pattern, Locale.getDefault()).format(Date(it.toEpochMilliseconds())) } ?: "—"

    private fun minute(seconds: Long) = "${seconds / 60 + 1}'"
    private fun teamName(side: TeamSide) = if (side == TeamSide.A) m.teamAName else m.teamBName
    private fun nameOf(id: String?, name: String?, side: TeamSide): String {
        val p = d.players.firstOrNull { id != null && it.id == id } ?: d.players.firstOrNull { it.side == side && name != null && it.name == name }
        return when { p != null -> "#${p.jerseyNumber} ${p.name}"; !name.isNullOrBlank() -> name; else -> "Unknown player" }
    }

    private fun statusLabel(): String = when (m.status) {
        MatchStatus.UPCOMING -> "Not started"
        MatchStatus.LIVE -> "Live · " + (if (m.period >= 3) "extra time " else "") + (m.minuteLabel(clockNow) ?: "")
        MatchStatus.HALFTIME -> if (m.period >= 3) "Extra time · half time" else "Half time"
        MatchStatus.FULLTIME_REGULAR -> "Full time"
        MatchStatus.FULLTIME_EXTRA -> "After extra time"
        MatchStatus.PENALTY_SHOOTOUT -> "Penalty shoot-out"
        MatchStatus.FINISHED -> when {
            m.hasPenalties -> if (m.extraTimeMinutes > 0) "After extra time · decided on penalties" else "Full time · decided on penalties"
            m.extraTimeMinutes > 0 -> "After extra time"
            else -> "Full time"
        }
        MatchStatus.CANCELLED -> "Cancelled"
    }

    // ------------------------------------------------------------------------------------------------
    private inner class Pen(val c: Canvas?) {
        var y = 0f

        fun layout(): Int {
            c?.drawColor(paper)
            y = M.toFloat()
            header(); scoreboard(); infoTable(); statsTable(); timeline(); lineups(); playerDetails(); footer()
            return Math.ceil((y + M).toDouble()).toInt()
        }

        // ---------- primitives
        private fun tp(size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT, mono: Boolean = false) =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color; textAlign = align
                typeface = when { mono -> Typeface.MONOSPACE; bold -> Typeface.DEFAULT_BOLD; else -> Typeface.SANS_SERIF }
            }

        private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }
        private fun stroke(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = color; strokeWidth = w }

        /** One line of text with its top at [top]; returns its height. */
        fun text(s: String, x: Float, size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT, mono: Boolean = false, top: Float = y): Float {
            c?.drawText(s, x, top + size, tp(size, color, bold, align, mono))
            return size * 1.3f
        }

        /** Wrapped text; returns its height. */
        fun wrap(s: String, x: Float, width: Int, size: Float, color: Int, bold: Boolean = false, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, maxLines: Int = 4, top: Float = y): Float {
            val paint = tp(size, color, bold)
            val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, width)
                .setAlignment(align).setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.1f).build()
            if (c != null) { c.save(); c.translate(x, top); layout.draw(c); c.restore() }   // measuring pass has no canvas
            return layout.height.toFloat()
        }

        fun measure(s: String, size: Float, bold: Boolean = false) = tp(size, ink, bold).measureText(s)

        fun rrect(l: Float, t: Float, r: Float, b: Float, rad: Float, fillColor: Int?, strokeColor: Int? = null, sw: Float = 2f) {
            val rect = RectF(l, t, r, b)
            if (fillColor != null) c?.drawRoundRect(rect, rad, rad, fill(fillColor))
            if (strokeColor != null) c?.drawRoundRect(rect, rad, rad, stroke(strokeColor, sw))
        }

        fun hline(at: Float = y, color: Int = hair, inset: Float = M.toFloat(), rightInset: Float = inset) { c?.drawRect(inset, at, W - rightInset, at + 2f, fill(color)) }

        fun sectionTitle(title: String, subtitle: String? = null) {
            y += 54f
            text(title.uppercase(), M.toFloat(), 30f, grey, bold = true)
            if (subtitle != null) text(subtitle, (W - M).toFloat(), 26f, grey, align = Paint.Align.RIGHT, top = y + 4f)
            y += 46f
            hline(); y += 18f
        }

        fun initials(name: String): String {
            val w = name.trim().split(" ").filter { it.isNotEmpty() }
            return when { w.size >= 2 -> "${w[0].first()}${w[1].first()}"; w.size == 1 -> w[0].take(2); else -> "?" }.uppercase()
        }

        /** Photo, or a monogram circle. */
        fun avatar(cx: Float, cy: Float, r: Float, name: String, photo: Bitmap?, ring: Int = ink) {
            if (c == null) return
            if (photo != null) {
                c.save()
                val p = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
                c.clipPath(p)
                c.drawBitmap(photo, null, RectF(cx - r, cy - r, cx + r, cy + r), Paint(Paint.FILTER_BITMAP_FLAG))
                c.restore()
            } else {
                c.drawCircle(cx, cy, r, fill(surface))
            }
            c.drawCircle(cx, cy, r, stroke(ring, 3f))
            if (photo == null) c.drawText(initials(name), cx, cy + r * 0.36f, tp(r * 0.95f, ink, bold = true, align = Paint.Align.CENTER))
        }

        fun pill(cx: Float, cy: Float, label: String, bg: Int, fg: Int, size: Float = 22f) {
            if (c == null) return
            val w = measure(label, size, true) + 18f
            rrect(cx - w / 2, cy - 15f, cx + w / 2, cy + 15f, 15f, bg, 0xFF111111.toInt(), 2.5f)
            c.drawText(label, cx, cy + size * 0.36f, tp(size, fg, bold = true, align = Paint.Align.CENTER))
        }

        // ---------- 1. header
        fun header() {
            text("SCOREKEEPER", M.toFloat(), 24f, grey, bold = true)
            text("MATCH HIGHLIGHTS", (W - M).toFloat(), 24f, grey, bold = true, align = Paint.Align.RIGHT)
            y += 52f
            y += wrap(m.matchName.ifBlank { "${m.teamAName} vs ${m.teamBName}" }, M.toFloat(), CW, 58f, ink, bold = true, maxLines = 3)
            y += 8f
            val bits = listOfNotNull(m.location.takeIf { it.isNotBlank() }, m.createdAt?.let { fmtDate(it, "EEE d MMM yyyy") })
            if (bits.isNotEmpty()) y += wrap(bits.joinToString("  ·  "), M.toFloat(), CW, 30f, grey)
            y += 14f
            val id = "#${m.matchCode}"
            val w = measure(id, 28f, true) + 40f
            rrect(M.toFloat(), y, M + w, y + 52f, 26f, null, grey, 2f)
            c?.drawText(id, M + 20f, y + 36f, tp(28f, ink, bold = true, mono = true))
            y += 52f
        }

        // ---------- 2. scoreboard
        fun scoreboard() {
            y += 40f
            val top = y
            val h = 470f
            rrect(M.toFloat(), top, (W - M).toFloat(), top + h, 36f, surface, ink.withAlpha(0.6f), 3f)
            val leftX = M + 170f; val rightX = W - M - 170f; val cy = top + 150f
            avatar(leftX, cy, 78f, m.teamAName, null)
            avatar(rightX, cy, 78f, m.teamBName, null)
            wrap(m.teamAName, leftX - 150, 300, 36f, ink, bold = true, align = Layout.Alignment.ALIGN_CENTER, maxLines = 2, top = cy + 100f)
            wrap(m.teamBName, rightX - 150, 300, 36f, ink, bold = true, align = Layout.Alignment.ALIGN_CENTER, maxLines = 2, top = cy + 100f)
            text(m.teamAFormation, leftX, 28f, grey, align = Paint.Align.CENTER, top = top + h - 78f)
            text(m.teamBFormation, rightX, 28f, grey, align = Paint.Align.CENTER, top = top + h - 78f)
            val started = m.status != MatchStatus.UPCOMING && m.status != MatchStatus.CANCELLED
            text(if (started) "${m.teamAScore} - ${m.teamBScore}" else "vs", W / 2f, if (started) 132f else 90f,
                if (m.status == MatchStatus.LIVE) red else ink, bold = true, align = Paint.Align.CENTER, top = top + 70f)
            if (m.hasPenalties && started) text("(${m.teamAPenaltyScore}) - (${m.teamBPenaltyScore}) pens", W / 2f, 34f, grey, align = Paint.Align.CENTER, top = top + 235f)
            val status = statusLabel()
            text(status, W / 2f, 34f, if (m.status == MatchStatus.LIVE || m.status == MatchStatus.CANCELLED) red else grey, bold = true, align = Paint.Align.CENTER, top = top + 295f)
            y = top + h
        }

        // ---------- 3. match info
        fun row(k: String, v: String) {
            text(k, M.toFloat(), 30f, grey)
            val h = wrap(v, M + 330f, CW - 330, 30f, ink, bold = true, align = Layout.Alignment.ALIGN_OPPOSITE, maxLines = 2, top = y)
            y += maxOf(h, 40f) + 18f
            hline(); y += 14f
        }

        fun infoTable() {
            sectionTitle("Match info")
            row("Match ID", "#${m.matchCode}")
            row("Status", statusLabel())
            row("Venue", m.location.ifBlank { "—" })
            if (m.createdAt != null) row("Date", fmtDate(m.createdAt))
            row("Format", "2 × ${m.halfMinutes} min")
            if (m.extraTimeMinutes > 0) row("Extra time", "2 × ${m.extraTimeMinutes} min")
            if (m.halftimeExtraTimeSeconds > 0) row("1st half added time", "+${m.halftimeExtraTimeSeconds / 60} min")
            if (m.fulltimeExtraTimeSeconds > 0) row("2nd half added time", "+${m.fulltimeExtraTimeSeconds / 60} min")
            row("Formations", "${m.teamAName} ${m.teamAFormation}   ·   ${m.teamBName} ${m.teamBFormation}")
        }

        // ---------- 4. stats table (A | label | B)
        fun statRow(label: String, a: Int, b: Int) {
            text("$a", M + 30f, 40f, ink, bold = true)
            text(label, W / 2f, 28f, grey, align = Paint.Align.CENTER, top = y + 6f)
            text("$b", (W - M - 30).toFloat(), 40f, ink, bold = true, align = Paint.Align.RIGHT)
            y += 62f
            hline(); y += 12f
        }

        fun statsTable() {
            val goals = d.events.filterIsInstance<GoalEvent>(); val cards = d.events.filterIsInstance<CardEvent>()
            val subs = d.events.filterIsInstance<SubstitutionEvent>()
            sectionTitle("Team stats", "${m.teamAName}  vs  ${m.teamBName}")
            statRow("Goals", goals.count { it.side == TeamSide.A }, goals.count { it.side == TeamSide.B })
            statRow("Assists", goals.count { it.side == TeamSide.A && (it.assistPlayerId != null || !it.assistName.isNullOrBlank()) },
                goals.count { it.side == TeamSide.B && (it.assistPlayerId != null || !it.assistName.isNullOrBlank()) })
            statRow("Saves", d.saves.count { it.side == TeamSide.A }, d.saves.count { it.side == TeamSide.B })
            statRow("Yellow cards", cards.count { it.side == TeamSide.A && it.cardType == CardType.YELLOW }, cards.count { it.side == TeamSide.B && it.cardType == CardType.YELLOW })
            statRow("Red cards", cards.count { it.side == TeamSide.A && it.cardType == CardType.RED }, cards.count { it.side == TeamSide.B && it.cardType == CardType.RED })
            statRow("Substitutions", subs.count { it.side == TeamSide.A }, subs.count { it.side == TeamSide.B })
            if (d.penalties.isNotEmpty()) statRow("Penalty shoot-out goals", d.penalties.count { it.side == TeamSide.A && it.isGoal }, d.penalties.count { it.side == TeamSide.B && it.isGoal })
        }

        // ---------- 5. timeline
        fun eventRow(side: TeamSide, minuteLabel: String, icon: String?, cardColor: Int?, title: String, sub: String?) {
            val rowTop = y
            val textW = (CW / 2 - 100)
            val isLeft = side == TeamSide.A
            val iconX = if (isLeft) M + 22f else W - M - 22f
            val textX = if (isLeft) M + 60f else (M + CW / 2 + 40).toFloat()
            // icon
            when {
                cardColor != null -> rrect(iconX - 12f, rowTop + 6f, iconX + 12f, rowTop + 46f, 5f, cardColor, 0xFF111111.toInt(), 2f)
                icon == "⇄" -> { c?.drawCircle(iconX, rowTop + 26f, 22f, fill(blue)); c?.drawText("⇄", iconX, rowTop + 38f, tp(30f, 0xFFFFFFFF.toInt(), bold = true, align = Paint.Align.CENTER)) }
                icon != null -> c?.drawText(icon, iconX, rowTop + 38f, tp(36f, ink, align = Paint.Align.CENTER))
            }
            val align = if (isLeft) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
            val boxW = textW - 40
            val boxX = if (isLeft) textX else (W - M - 60).toFloat() - boxW      // away text ends right next to its icon
            val th = wrap(title, boxX, boxW, 32f, ink, bold = true, align = align, maxLines = 2, top = rowTop)
            var hgt = th
            if (!sub.isNullOrBlank()) hgt += wrap(sub, boxX, boxW, 26f, grey, align = align, maxLines = 2, top = rowTop + th + 2f)
            // minute in the middle
            text(minuteLabel, W / 2f, 28f, grey, bold = true, align = Paint.Align.CENTER, top = rowTop + 8f)
            y = rowTop + maxOf(hgt, 56f) + 18f
            hline(inset = M + 20f); y += 12f
        }

        fun timeline() {
            if (d.events.isEmpty() && d.penalties.isEmpty()) return
            sectionTitle("Timeline", "${m.teamAName}  ·  ${m.teamBName}")
            val half = m.halfMinutes * 60L
            val saveRows = d.saves.map { it }
            // regular time (saves are added to their half)
            fun inPeriods(vararg p: Int) = d.events.filter { it.periodIn(m) in p }
            val first = inPeriods(1); val second = inPeriods(2); val extra = inPeriods(3, 4)
            fun savePeriod(s: com.dev.scorekeeper.data.model.SaveEvent) = if (s.period in 1..4) s.period else if (s.matchTimeSeconds >= half) 2 else 1
            fun saves(vararg p: Int) = saveRows.filter { savePeriod(it) in p }
            // events + saves merged by time inside each half
            fun halfBlock(title: String, evs: List<com.dev.scorekeeper.data.model.MatchEvent>, sv: List<com.dev.scorekeeper.data.model.SaveEvent>) {
                if (evs.isEmpty() && sv.isEmpty()) return
                rrect(M.toFloat(), y, (W - M).toFloat(), y + 54f, 12f, surface)
                text(title.uppercase(), W / 2f, 24f, grey, bold = true, align = Paint.Align.CENTER, top = y + 12f)
                y += 54f + 14f
                data class Item(val t: Long, val draw: () -> Unit)
                val items = mutableListOf<Item>()
                evs.forEach { e ->
                    items += Item(e.matchTimeSeconds) {
                        when (e) {
                            is GoalEvent -> eventRow(e.side, minute(e.matchTimeSeconds), "⚽", null,
                                nameOf(e.scorerPlayerId, e.playerName, if (e.isOwnGoal) (if (e.side == TeamSide.A) TeamSide.B else TeamSide.A) else e.side),
                                buildString {
                                    append(if (e.isOwnGoal) "Own goal" else "Goal")
                                    if (e.assistPlayerId != null || !e.assistName.isNullOrBlank()) append("  ·  assist ${nameOf(e.assistPlayerId, e.assistName, e.side)}")
                                })
                            is CardEvent -> eventRow(e.side, minute(e.matchTimeSeconds), null, if (e.cardType == CardType.RED) red else yellow,
                                nameOf(e.playerId, e.playerName, e.side), if (e.isSecondYellow) "Second yellow → red card" else if (e.cardType == CardType.RED) "Red card" else "Yellow card")
                            is SubstitutionEvent -> eventRow(e.side, minute(e.matchTimeSeconds), "⇄", null,
                                "↑ ${nameOf(e.playerInId, e.playerInName, e.side)}", "↓ ${nameOf(e.playerOutId, e.playerOutName, e.side)}")
                        }
                    }
                }
                sv.forEach { s -> items += Item(s.matchTimeSeconds) { eventRow(s.side, minute(s.matchTimeSeconds), "🧤", null, nameOf(s.playerId, s.playerName, s.side), "Save") } }
                items.sortedBy { it.t }.forEach { it.draw() }
                y += 6f
            }
            halfBlock("First half", first, saves(1))
            halfBlock("Second half", second, saves(2))
            halfBlock("Extra time  ${m.extraTimeMinutes} + ${m.extraTimeMinutes}", extra, saves(3, 4))

            if (d.penalties.isNotEmpty()) {
                rrect(M.toFloat(), y, (W - M).toFloat(), y + 54f, 12f, surface)
                text("PENALTY SHOOT-OUT  ${m.teamAPenaltyScore} - ${m.teamBPenaltyScore}", W / 2f, 24f, grey, bold = true, align = Paint.Align.CENTER, top = y + 12f)
                y += 54f + 14f
                d.penalties.sortedWith(compareBy({ it.penaltyShotNumber }, { it.side })).forEach { pk ->
                    eventRow(pk.side, "P${pk.penaltyShotNumber}", if (pk.isGoal) "✓" else "✕", null, pk.playerName ?: if (pk.isGoal) "Scored" else "Missed", if (pk.isGoal) "Scored" else "Missed")
                }
            }
        }

        // ---------- 6. lineups on a pitch
        fun lineups() {
            if (d.players.isEmpty()) return
            sectionTitle("Lineups", "${m.teamAFormation}  ·  ${m.teamBFormation}")
            fun rowsFor(side: TeamSide): List<List<Player>> {
                val starters = d.players.filter { it.side == side && !it.isSubstitute }
                val byFormation = formationRows(starters, if (side == TeamSide.A) m.teamAFormation else m.teamBFormation)
                val rows = byFormation ?: PlayerPosition.Line.values().map { line ->
                    starters.filter { lineOf(it) == line }.sortedWith(compareBy({ lateral(it) }, { it.jerseyNumber }))
                }
                val ordered = if (side == TeamSide.A) rows else rows.reversed()
                return ordered.filter { it.isNotEmpty() }
            }
            val rowsA = rowsFor(TeamSide.A); val rowsB = rowsFor(TeamSide.B)
            val rowH = 178f
            val halfH = maxOf(rowsA.size, rowsB.size, 1) * rowH + 120f
            val top = y; val left = M.toFloat(); val right = (W - M).toFloat(); val bottom = top + halfH * 2
            if (c != null) {
                c.save(); val clip = Path().apply { addRoundRect(RectF(left, top, right, bottom), 28f, 28f, Path.Direction.CW) }; c.clipPath(clip)
                c.drawRect(left, top, right, bottom, fill(grass))
                val stripeH = (bottom - top) / 12f
                for (i in 0 until 12 step 2) c.drawRect(left, top + i * stripeH, right, top + (i + 1) * stripeH, fill(grassAlt))
                c.restore()
                val line = stroke(0xFFFFFFFF.toInt(), 5f)
                c.drawRoundRect(RectF(left, top, right, bottom), 28f, 28f, line)
                c.drawLine(left, (top + bottom) / 2, right, (top + bottom) / 2, line)
                c.drawCircle(W / 2f, (top + bottom) / 2, 110f, line)
                val bw = CW * 0.5f
                c.drawRect(W / 2f - bw / 2, top, W / 2f + bw / 2, top + 130f, line)
                c.drawRect(W / 2f - bw / 2, bottom - 130f, W / 2f + bw / 2, bottom, line)
            }
            fun drawHalf(rows: List<List<Player>>, halfTop: Float, teamLabel: String, formation: String) {
                c?.drawText(teamLabel, left + 26f, halfTop + 52f, tp(36f, 0xFFFFFFFF.toInt(), bold = true))
                c?.drawText("  $formation", left + 26f + measure(teamLabel, 36f, true), halfTop + 52f, tp(28f, 0xFFFFFFFF.toInt().withAlpha(0.75f), bold = true))
                rows.forEachIndexed { i, row ->
                    val cy = halfTop + 70f + rowH * (i + 0.5f) - 10f
                    row.forEachIndexed { j, p ->
                        val cx = left + (right - left) * (j + 0.5f) / row.size
                        val st = statsFor(p, d)
                        avatar(cx, cy, 40f, p.name, photos[p.id], ring = 0xFFFFFFFF.toInt())
                        val label = "${p.jerseyNumber} ${shortName(p.name)}" + if (p.isCaptain) " (c)" else ""
                        c?.drawText(label, cx, cy + 40f + 32f, tp(24f, 0xFFFFFFFF.toInt(), bold = true, align = Paint.Align.CENTER))
                        if (st.goals > 0) pill(cx + 38f, cy - 34f, "⚽" + if (st.goals > 1) "${st.goals}" else "", 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
                        else if (st.ownGoals > 0) pill(cx + 38f, cy - 34f, "OG", red, 0xFFFFFFFF.toInt())
                        if (st.assists > 0) pill(cx + 38f, cy + 34f, if (st.assists > 1) "A${st.assists}" else "A", 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
                        else if (st.saves > 0) pill(cx + 38f, cy + 34f, "🧤${st.saves}", 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
                        if (st.red) rrect(cx - 52f, cy - 50f, cx - 32f, cy - 18f, 4f, red, 0xFF111111.toInt(), 2f)
                        else if (st.yellow > 0) rrect(cx - 52f, cy - 50f, cx - 32f, cy - 18f, 4f, yellow, 0xFF111111.toInt(), 2f)
                        if (st.subbedOff || st.subbedOn) pill(cx - 38f, cy + 34f, "⇄", blue, 0xFFFFFFFF.toInt(), 24f)
                    }
                }
            }
            drawHalf(rowsA, top, m.teamAName, m.teamAFormation)
            drawHalf(rowsB, top + halfH, m.teamBName, m.teamBFormation)
            y = bottom + 10f
        }

        // ---------- 7. every player and everything they did
        fun playerLine(p: Player) {
            val st = statsFor(p, d)
            val subs = d.events.filterIsInstance<SubstitutionEvent>()
            val offEv = subs.firstOrNull { it.side == p.side && (it.playerOutId == p.id || (it.playerOutId == null && it.playerOutName == p.name)) }
            val onEv = subs.firstOrNull { it.side == p.side && (it.playerInId == p.id || (it.playerInId == null && it.playerInName == p.name)) }
            val bits = mutableListOf<String>()
            timedEvents(p, d).forEach { (label, secs) -> bits += "$label ${minute(secs)}" }
            if (onEv != null) bits += "On ${minute(onEv.matchTimeSeconds)} for ${nameOf(onEv.playerOutId, onEv.playerOutName, p.side)}"
            if (offEv != null) bits += "Off ${minute(offEv.matchTimeSeconds)} → ${nameOf(offEv.playerInId, offEv.playerInName, p.side)}"
            val detail = if (bits.isEmpty()) (if (p.isSubstitute) "Unused substitute" else "No events") else bits.joinToString("   ·   ")
            val top = y
            avatar(M + 38f, top + 44f, 34f, p.name, photos[p.id])
            text("${p.jerseyNumber}", M + 96f, 32f, grey, bold = true, top = top + 2f)
            val nameStr = p.name + if (p.isCaptain) "  (c)" else ""
            text(nameStr, M + 150f, 32f, ink, bold = true, top = top + 2f)
            text(p.pos?.label ?: p.position, (W - M).toFloat(), 26f, grey, align = Paint.Align.RIGHT, top = top + 8f)
            val h = wrap(detail, M + 96f, CW - 96, 26f, if (st.red) red else grey, top = top + 46f, maxLines = 4)
            y = top + 46f + h + 20f
            hline(inset = M + 96f, rightInset = M.toFloat()); y += 10f
        }

        fun playerDetails() {
            if (d.players.isEmpty()) return
            listOf(TeamSide.A, TeamSide.B).forEach { side ->
                val team = d.players.filter { it.side == side }
                if (team.isEmpty()) return@forEach
                sectionTitle("${teamName(side)} · Starting XI", if (side == TeamSide.A) m.teamAFormation else m.teamBFormation)
                team.filter { !it.isSubstitute }.sortedBy { it.jerseyNumber }.forEach { playerLine(it) }
                val bench = team.filter { it.isSubstitute }.sortedBy { it.jerseyNumber }
                if (bench.isNotEmpty()) {
                    y += 10f
                    text("SUBSTITUTES", M.toFloat(), 24f, grey, bold = true); y += 40f
                    bench.forEach { playerLine(it) }
                }
            }
        }

        // ---------- footer
        fun footer() {
            y += 40f
            hline(color = grey)
            y += 28f
            text("ScoreKeeper", (W / 2).toFloat(), 34f, ink, bold = true, align = Paint.Align.CENTER); y += 48f
            text("Live scores for local football", (W / 2).toFloat(), 26f, grey, align = Paint.Align.CENTER); y += 40f
            text("Match #${m.matchCode}  ·  Saved ${fmtDate(generatedAt)}", (W / 2).toFloat(), 24f, grey, align = Paint.Align.CENTER); y += 36f
            m.expiresAt?.let {
                y += 8f
                text("Deleted from ScoreKeeper on ${fmtDate(it)}", (W / 2).toFloat(), 24f, red, bold = true, align = Paint.Align.CENTER); y += 34f
            }
        }
    }

    private fun Int.withAlpha(a: Float): Int = (this and 0x00FFFFFF) or ((a * 255).toInt() shl 24)
}
