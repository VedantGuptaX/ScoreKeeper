package com.dev.scorekeeper.ui.referee

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchEvent
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.Official
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.PlayerPosition
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.data.model.inMatchOrder
import com.dev.scorekeeper.data.model.periodIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The referee's final match report: a printable A4 PDF (black on white) with the result, match details,
 * officials, goals, cards, substitutions, shoot-out, team sheets with a stats line per player, and signature lines.
 * Drawn with the Android PdfDocument, so it always contains the whole match and needs no extra library.
 */
object MatchReport {

    /** Builds the PDF in the app's cache and returns the file (share it with FileProvider). */
    suspend fun create(context: Context, detail: MatchDetail, officials: List<Official>, generatedAt: Instant): File =
        withContext(Dispatchers.Default) {
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }                       // keep only the latest report
            val file = File(dir, "ScoreKeeper-${detail.match.matchCode.ifBlank { "match" }}-report.pdf")
            val doc = PdfDocument()
            try {
                ReportWriter(doc, detail, officials, generatedAt).write()
                file.outputStream().use { doc.writeTo(it) }
            } finally { doc.close() }
            file
        }
}

// ---------------------------------------------------------------- drawing

private const val W = 595            // A4 in points
private const val H = 842
private const val MARGIN = 40f
private const val RIGHT = W - MARGIN
private const val BOTTOM = H - 50f

private class ReportWriter(
    private val doc: PdfDocument,
    private val d: MatchDetail,
    private val officials: List<Official>,
    private val generatedAt: Instant
) {
    private val m: Match = d.match
    private var page: PdfDocument.Page? = null
    private var canvas: Canvas? = null
    private var pageNo = 0
    private var y = MARGIN

    private val ink = Color.BLACK
    private val grey = Color.rgb(110, 110, 110)
    private val line = Color.rgb(200, 200, 200)

    private fun paint(size: Float, bold: Boolean = false, color: Int = ink) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
        }
    private val body = paint(10f)
    private val bodyBold = paint(10f, true)
    private val small = paint(8.5f, color = grey)
    private val smallBold = paint(8.5f, true, grey)

    private fun newPage() {
        page?.let { finishPage(it) }
        pageNo++
        val p = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
        page = p; canvas = p.canvas; y = MARGIN
    }

    private fun finishPage(p: PdfDocument.Page) {
        val c = p.canvas
        c.drawLine(MARGIN, H - 38f, RIGHT, H - 38f, Paint().apply { color = line; strokeWidth = 0.6f })
        c.drawText("ScoreKeeper · ${m.matchName} · #${m.matchCode}", MARGIN, H - 24f, small)
        val label = "Page $pageNo"
        c.drawText(label, RIGHT - small.measureText(label), H - 24f, small)
        doc.finishPage(p)
    }

    /** Makes sure [needed] points are free on this page, else starts a new one. */
    private fun room(needed: Float) { if (page == null || y + needed > BOTTOM) newPage() }

    private fun text(s: String, x: Float, base: Float, p: TextPaint, maxWidth: Float = RIGHT - x, align: Paint.Align = Paint.Align.LEFT) {
        val t = TextUtils.ellipsize(s, p, maxWidth, TextUtils.TruncateAt.END).toString()
        val dx = when (align) { Paint.Align.RIGHT -> -p.measureText(t); Paint.Align.CENTER -> -p.measureText(t) / 2; else -> 0f }
        canvas!!.drawText(t, x + dx, base, p)
    }

    private fun rule(gap: Float = 6f) {
        canvas!!.drawLine(MARGIN, y, RIGHT, y, Paint().apply { color = line; strokeWidth = 0.6f }); y += gap
    }

    private fun heading(title: String) {
        room(50f); y += 12f
        text(title.uppercase(), MARGIN, y + 10f, paint(9.5f, true)); y += 16f
        canvas!!.drawLine(MARGIN, y - 2f, RIGHT, y - 2f, Paint().apply { color = ink; strokeWidth = 1.2f }); y += 6f
    }

    private fun row(cells: List<Pair<Float, String>>, p: TextPaint = body, height: Float = 15f, widths: List<Float>? = null) {
        room(height)
        cells.forEachIndexed { i, (x, s) ->
            val next = cells.getOrNull(i + 1)?.first ?: RIGHT
            text(s, x, y + 10f, p, maxWidth = widths?.get(i) ?: (next - x - 6f))
        }
        y += height
    }

    private fun none(s: String = "None") { room(16f); text(s, MARGIN, y + 10f, small); y += 16f }

    // ------------------------------------------------------------ helpers

    private fun fmtDate(i: Instant?, pattern: String = "EEE d MMM yyyy, HH:mm") =
        if (i == null) "—" else SimpleDateFormat(pattern, Locale.getDefault()).format(Date(i.toEpochMilliseconds()))

    private fun team(side: TeamSide) = if (side == TeamSide.A) m.teamAName else m.teamBName

    /** 34', 45+2', 90+4': the minute, shown as "end+n'" once a period's nominal time has run out. */
    private fun minute(e: MatchEvent): String {
        val min = (e.matchTimeSeconds / 60 + 1).toInt()
        val end = when (e.periodIn(m)) {
            1 -> m.halfMinutes
            2 -> m.totalDurationMinutes
            3 -> m.totalDurationMinutes + m.extraTimeMinutes
            4 -> m.totalDurationMinutes + 2 * m.extraTimeMinutes
            else -> Int.MAX_VALUE
        }
        return if (min > end) "$end+${min - end}'" else "$min'"
    }

    private fun positionOf(p: Player) = PlayerPosition.fromCode(p.position)?.code ?: p.position

    private fun resultLabel(): String = when (m.status) {
        MatchStatus.CANCELLED -> "Match cancelled"
        MatchStatus.UPCOMING -> "Not started"
        MatchStatus.LIVE -> "In progress"
        MatchStatus.HALFTIME -> "Half time"
        MatchStatus.PENALTY_SHOOTOUT -> "Penalty shoot-out in progress"
        else -> when {
            m.hasPenalties -> "Decided on penalties"
            m.extraTimeMinutes > 0 -> "Full time after extra time"
            else -> "Full time"
        }
    }

    // ------------------------------------------------------------ the report

    fun write() {
        val events = d.events.inMatchOrder(m)
        val goals = events.filterIsInstance<GoalEvent>()
        val cards = events.filterIsInstance<CardEvent>()
        val subs = events.filterIsInstance<SubstitutionEvent>()

        newPage()
        text("MATCH REPORT", MARGIN, y + 9f, paint(9f, true, grey)); y += 16f
        text(m.matchName, MARGIN, y + 20f, paint(21f, true)); y += 28f
        text("#${m.matchCode}   ·   ${m.location.ifBlank { "Venue not set" }}   ·   ${fmtDate(m.createdAt)}", MARGIN, y + 9f, small); y += 18f

        // ---- result
        room(96f)
        canvas!!.drawRect(MARGIN, y, RIGHT, y + 78f, Paint().apply { style = Paint.Style.STROKE; strokeWidth = 1.2f; color = ink })
        val mid = (MARGIN + RIGHT) / 2
        text(m.teamAName, mid - 70f, y + 30f, paint(14f, true), maxWidth = 200f, align = Paint.Align.RIGHT)
        text(m.teamBName, mid + 70f, y + 30f, paint(14f, true), maxWidth = 200f)
        text("${m.teamAScore} – ${m.teamBScore}", mid, y + 36f, paint(28f, true), align = Paint.Align.CENTER)
        val sub = buildString {
            append(resultLabel())
            if (m.hasPenalties) append("  ·  Penalties ${m.teamAPenaltyScore}–${m.teamBPenaltyScore}")
            val ht = goals.filter { it.periodIn(m) == 1 }
            if (m.status != MatchStatus.CANCELLED && m.status != MatchStatus.UPCOMING)
                append("  ·  Half time ${ht.count { it.side == TeamSide.A }}–${ht.count { it.side == TeamSide.B }}")
        }
        text(sub, mid, y + 62f, paint(10f, color = grey), maxWidth = RIGHT - MARGIN - 20f, align = Paint.Align.CENTER)
        y += 78f

        // ---- details & officials
        heading("Match details")
        fun kv(k: String, v: String) = row(listOf(MARGIN to k, (MARGIN + 130f) to v), body)
        kv("Duration", "${m.halfMinutes} + ${m.halfMinutes} minutes")
        if (m.extraTimeMinutes > 0) kv("Extra time", "${m.extraTimeMinutes} + ${m.extraTimeMinutes} minutes")
        if (m.halftimeExtraTimeSeconds > 0) kv("Added time, 1st half", "+${m.halftimeExtraTimeSeconds / 60} min")
        if (m.fulltimeExtraTimeSeconds > 0) kv("Added time, 2nd half", "+${m.fulltimeExtraTimeSeconds / 60} min")
        kv("Formations", "${m.teamAName} ${m.teamAFormation}   ·   ${m.teamBName} ${m.teamBFormation}")
        kv("Substitutions allowed", if (m.maxSubstitutions >= 99) "Unlimited" else "${m.maxSubstitutions} per team")
        officials.ifEmpty { listOf(Official("Referee", null)) }.forEach { kv(it.role, it.email ?: "—") }

        // ---- team stats
        heading("Team statistics")
        val colB = RIGHT - 60f; val colA = RIGHT - 160f
        row(listOf(MARGIN to "", colA to m.teamAName.take(12), colB to m.teamBName.take(12)), smallBold)
        fun stat(label: String, a: Int, b: Int) = row(listOf(MARGIN to label, colA to "$a", colB to "$b"))
        stat("Goals", m.teamAScore, m.teamBScore)
        stat("Yellow cards", cards.count { it.side == TeamSide.A && it.cardType == CardType.YELLOW }, cards.count { it.side == TeamSide.B && it.cardType == CardType.YELLOW })
        stat("Red cards", cards.count { it.side == TeamSide.A && it.cardType == CardType.RED }, cards.count { it.side == TeamSide.B && it.cardType == CardType.RED })
        stat("Substitutions", subs.count { it.side == TeamSide.A }, subs.count { it.side == TeamSide.B })
        stat("Goalkeeper saves", d.saves.count { it.side == TeamSide.A }, d.saves.count { it.side == TeamSide.B })

        // ---- goals
        heading("Goals")
        if (goals.isEmpty()) none("No goals") else goals.forEach { g ->
            val scorer = (g.playerName ?: "Unknown scorer") + if (g.isOwnGoal) " (own goal)" else ""
            val assist = g.assistName?.takeIf { it.isNotBlank() }?.let { "assist: $it" } ?: ""
            row(listOf(MARGIN to minute(g), (MARGIN + 40f) to team(g.side), (MARGIN + 170f) to scorer, (MARGIN + 380f) to assist))
        }

        // ---- cards
        heading("Cards")
        if (cards.isEmpty()) none("No cards") else cards.forEach { c ->
            val kind = when { c.cardType == CardType.RED && c.isSecondYellow -> "Red (2nd yellow)"; c.cardType == CardType.RED -> "Red"; else -> "Yellow" }
            row(listOf(MARGIN to minute(c), (MARGIN + 40f) to team(c.side), (MARGIN + 170f) to (c.playerName ?: "Unknown player"), (MARGIN + 380f) to kind))
        }

        // ---- substitutions
        heading("Substitutions")
        if (subs.isEmpty()) none("No substitutions") else subs.forEach { s ->
            row(listOf(MARGIN to minute(s), (MARGIN + 40f) to team(s.side),
                (MARGIN + 170f) to "On: ${s.playerInName ?: "?"}", (MARGIN + 380f) to "Off: ${s.playerOutName ?: "?"}"))
        }

        // ---- shoot-out
        if (d.penalties.isNotEmpty()) {
            heading("Penalty shoot-out")
            val rounds = d.penalties.maxOf { it.penaltyShotNumber }
            room((rounds + 2) * 15f + 8f)                        // keep the whole shoot-out on one page
            row(listOf(MARGIN to "Kick", (MARGIN + 40f) to m.teamAName, (MARGIN + 290f) to m.teamBName), smallBold)
            for (n in 1..rounds) {
                fun kick(side: TeamSide) = d.penalties.firstOrNull { it.side == side && it.penaltyShotNumber == n }
                    ?.let { (if (it.isGoal) "Scored  " else "Missed  ") + (it.playerName ?: "") } ?: "—"
                row(listOf(MARGIN to "$n", (MARGIN + 40f) to kick(TeamSide.A), (MARGIN + 290f) to kick(TeamSide.B)))
            }
            row(listOf(MARGIN to "Total", (MARGIN + 40f) to "${m.teamAPenaltyScore}", (MARGIN + 290f) to "${m.teamBPenaltyScore}"), bodyBold)
        }

        // ---- team sheets with a stats line per player
        for (side in TeamSide.values()) {
            val players = d.players.filter { it.side == side }
            heading("Team sheet · ${team(side)} (${if (side == TeamSide.A) m.teamAFormation else m.teamBFormation})")
            if (players.isEmpty()) { none("No players registered"); continue }
            val x = floatArrayOf(MARGIN, MARGIN + 28f, MARGIN + 215f, MARGIN + 255f, MARGIN + 300f, MARGIN + 345f, MARGIN + 395f, MARGIN + 445f)
            row(listOf(x[0] to "#", x[1] to "Player", x[2] to "Pos", x[3] to "Goals", x[4] to "Assists", x[5] to "Yellow", x[6] to "Red", x[7] to "Saves / sub"), smallBold)
            fun block(title: String, list: List<Player>) {
                if (list.isEmpty()) return
                room(20f); text(title, MARGIN, y + 9f, smallBold); y += 13f
                list.sortedBy { it.jerseyNumber }.forEach { p ->
                    fun mine(name: String?, id: String?) = (id != null && id == p.id) || (id == null && name != null && name == p.name)
                    val gl = goals.count { !it.isOwnGoal && mine(it.playerName, it.scorerPlayerId) }
                    val og = goals.count { it.isOwnGoal && mine(it.playerName, it.scorerPlayerId) }
                    val asst = goals.count { mine(it.assistName, it.assistPlayerId) }
                    val yc = cards.count { it.cardType == CardType.YELLOW && mine(it.playerName, it.playerId) }
                    val rc = cards.count { it.cardType == CardType.RED && mine(it.playerName, it.playerId) }
                    val sv = d.saves.count { mine(it.playerName, it.playerId) }
                    val on = subs.firstOrNull { mine(it.playerInName, it.playerInId) }
                    val off = subs.firstOrNull { mine(it.playerOutName, it.playerOutId) }
                    val tail = buildList {
                        if (sv > 0) add(if (sv == 1) "1 save" else "$sv saves")
                        if (on != null) add("on ${minute(on)}")
                        if (off != null) add("off ${minute(off)}")
                    }.joinToString(", ")
                    row(listOf(
                        x[0] to "${p.jerseyNumber}", x[1] to (p.name + if (p.isCaptain) " (C)" else ""), x[2] to positionOf(p),
                        x[3] to (if (gl + og == 0) "–" else "$gl" + if (og > 0) " (+$og og)" else ""), x[4] to (if (asst == 0) "–" else "$asst"),
                        x[5] to (if (yc == 0) "–" else "$yc"), x[6] to (if (rc == 0) "–" else "$rc"), x[7] to tail
                    ), widths = listOf(26f, 185f, 38f, 44f, 44f, 48f, 48f, RIGHT - x[7]))
                }
                y += 4f
            }
            block("Starting lineup", players.filter { !it.isSubstitute })
            block("Substitutes", players.filter { it.isSubstitute })
        }

        // ---- signatures
        room(110f); y += 30f
        val half = (RIGHT - MARGIN) / 2
        canvas!!.drawLine(MARGIN, y + 40f, MARGIN + half - 24f, y + 40f, Paint().apply { color = ink; strokeWidth = 0.8f })
        canvas!!.drawLine(MARGIN + half + 24f, y + 40f, RIGHT, y + 40f, Paint().apply { color = ink; strokeWidth = 0.8f })
        text("Referee signature", MARGIN, y + 54f, small); text("Date", MARGIN + half + 24f, y + 54f, small)
        y += 70f
        text("Generated by ScoreKeeper on ${fmtDate(generatedAt)}. Scores and events are as recorded by the match officials.", MARGIN, y + 10f, small, maxWidth = RIGHT - MARGIN)

        page?.let { finishPage(it) }
        page = null
    }
}
