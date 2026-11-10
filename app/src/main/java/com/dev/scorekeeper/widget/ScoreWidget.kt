package com.dev.scorekeeper.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dev.scorekeeper.MainActivity
import com.dev.scorekeeper.R
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.push.FollowRepository
import com.dev.scorekeeper.data.repository.MatchRepository
import com.dev.scorekeeper.data.repository.VIEWER_DELAY_SECONDS
import com.dev.scorekeeper.ui.common.kickoffLabel
import com.dev.scorekeeper.ui.common.statusLabel
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Clock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun matches(): MatchRepository
    fun follows(): FollowRepository
}

/**
 * Home-screen widget: the live score of a match you follow.
 * It shows the most important followed match (live first, then the next kick-off, then the latest result);
 * with nothing followed it shows a live match if there is one. It refreshes when an alert arrives, every
 * 15 minutes, and when you tap the refresh arrow. Tapping the widget opens the match.
 */
class ScoreWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ScoreWidgetUpdater.render(context)          // what was last known, right away
        ScoreWidgetUpdater.refreshInBackground(context)
    }

    override fun onEnabled(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "score_widget_refresh", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ScoreWidgetWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        )
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("score_widget_refresh")
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ScoreWidgetUpdater.ACTION_REFRESH) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch { try { ScoreWidgetUpdater.refresh(context) } finally { pending.finish() } }
        }
    }
}

class ScoreWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result { ScoreWidgetUpdater.refresh(applicationContext); return Result.success() }
}

object ScoreWidgetUpdater {
    const val ACTION_REFRESH = "com.dev.scorekeeper.widget.REFRESH"
    private const val PREFS = "score_widget"

    private fun ids(context: Context) =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, ScoreWidgetProvider::class.java))

    fun hasWidgets(context: Context) = ids(context).isNotEmpty()

    fun refreshInBackground(context: Context) {
        val app = context.applicationContext
        if (hasWidgets(app)) CoroutineScope(Dispatchers.IO).launch { refresh(app) }
    }

    /** Fetches the matches, picks the one to show, remembers it and redraws every widget. */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        if (!hasWidgets(app)) return
        val ep = EntryPointAccessors.fromApplication(app, WidgetEntryPoint::class.java)
        val matches = runCatching { withTimeout(15_000) { ep.matches().observeMatches().first() } }.getOrNull()
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (matches == null) {
            prefs.edit().putString("footer", "Couldn't refresh · showing the last score").apply()   // keep the old score, say so
        } else {
            val shown = pick(matches, ep.follows())
            val now = Clock.System.now() - VIEWER_DELAY_SECONDS.seconds     // viewers are 30 s behind, so is the widget
            prefs.edit().apply {
                if (shown == null) {
                    putBoolean("has_match", false)
                } else {
                    val started = shown.status != MatchStatus.UPCOMING && shown.status != MatchStatus.CANCELLED
                    putBoolean("has_match", true)
                    putString("match_id", shown.id)
                    putString("title", shown.matchName)
                    putString("team_a", shown.teamAName)
                    putString("team_b", shown.teamBName)
                    putString("score", if (started) "${shown.teamAScore} - ${shown.teamBScore}" else "vs")
                    putString("status", when (shown.status) {
                        MatchStatus.UPCOMING -> shown.kickoffAt?.let { kickoffLabel(it) } ?: "Not started"
                        else -> shown.statusLabel(now)
                    })
                    putBoolean("live", shown.status == MatchStatus.LIVE)
                }
                putString("footer", "Updated ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())}")
            }.apply()
        }
        render(app)
    }

    /** Followed matches first (in progress, then the next kick-off, then the latest result); otherwise any live match. */
    private fun pick(matches: List<Match>, follows: FollowRepository): Match? {
        val set = follows.follows.value
        val followed = matches.filter {
            follows.isFollowingMatch(set, it.id) || follows.isFollowingTeam(set, it.teamAName) || follows.isFollowingTeam(set, it.teamBName)
        }
        fun rank(m: Match) = when { m.isInProgress -> 0; m.status == MatchStatus.UPCOMING -> 1; m.status == MatchStatus.FINISHED -> 2; else -> 3 }
        val order = compareBy<Match>(
            { rank(it) },
            { if (it.status == MatchStatus.UPCOMING) it.kickoffAt?.toEpochMilliseconds() ?: Long.MAX_VALUE else 0L },
            { -(it.createdAt?.toEpochMilliseconds() ?: 0L) }
        )
        return followed.minWithOrNull(order) ?: matches.firstOrNull { it.isInProgress }
    }

    /** Draws every widget from what was last saved. */
    fun render(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val widgetIds = ids(context)
        if (widgetIds.isEmpty()) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val hasMatch = p.getBoolean("has_match", false)
        val views = RemoteViews(context.packageName, R.layout.widget_score)

        if (hasMatch) {
            views.setViewVisibility(R.id.widget_score, View.VISIBLE)
            views.setViewVisibility(R.id.widget_team_b, View.VISIBLE)
            views.setViewVisibility(R.id.widget_status, View.VISIBLE)
            views.setTextViewText(R.id.widget_title, p.getString("title", ""))
            views.setTextViewText(R.id.widget_team_a, p.getString("team_a", ""))
            views.setTextViewText(R.id.widget_team_b, p.getString("team_b", ""))
            views.setTextViewText(R.id.widget_score, p.getString("score", ""))
            views.setTextViewText(R.id.widget_status, p.getString("status", ""))
            views.setTextColor(R.id.widget_status, if (p.getBoolean("live", false)) Color.parseColor("#FFFF3B30") else Color.WHITE)
        } else {
            // nothing to show yet
            views.setTextViewText(R.id.widget_title, "ScoreKeeper")
            views.setTextViewText(R.id.widget_team_a, "Follow a match to see its score here")
            views.setViewVisibility(R.id.widget_score, View.GONE)
            views.setViewVisibility(R.id.widget_team_b, View.GONE)
            views.setViewVisibility(R.id.widget_status, View.GONE)
        }
        views.setTextViewText(R.id.widget_footer, p.getString("footer", "") ?: "")

        val open = Intent(Intent.ACTION_VIEW, Uri.parse("scorekeeper://match/${p.getString("match_id", "")}"), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openApp = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(context, 1, if (hasMatch) open else openApp, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        )
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            PendingIntent.getBroadcast(
                context, 2, Intent(context, ScoreWidgetProvider::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
        manager.updateAppWidget(widgetIds, views)
    }
}
