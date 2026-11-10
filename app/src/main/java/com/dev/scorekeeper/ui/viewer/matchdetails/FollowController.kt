package com.dev.scorekeeper.ui.viewer.matchdetails

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White

/**
 * Follow / unfollow a match, a team or a player from the match page.
 * Asks for notification permission once (Android 13+), gives a tick, and after following a team or a player
 * shows a pop-up that says which notifications they will get (with a way to undo).
 */
class FollowController internal constructor(
    private val context: Context,
    private val vm: MatchDetailViewModel,
    private val haptic: HapticFeedback
) {
    private class Popup(val kind: String, val target: String, val label: String)

    private var popup by mutableStateOf<Popup?>(null)
    private var pending: Triple<String, String, String>? = null
    internal var permission: ActivityResultLauncher<String>? = null

    /** [kind] is "match", "team" or "player"; [label] is what the person sees, e.g. "Sharks". */
    fun choose(kind: String, target: String, label: String) {
        val on = vm.following(kind, target, vm.follows.value)
        val needsAsk = Build.VERSION.SDK_INT >= 33 && !on &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsk) { pending = Triple(kind, target, label); permission?.launch(Manifest.permission.POST_NOTIFICATIONS) }
        else toggle(kind, target, label)
    }

    internal fun onPermissionResult(granted: Boolean) {
        pending?.let { toggle(it.first, it.second, it.third) }
        pending = null
        // the pop-up explains how to switch notifications on if this was refused
        if (!granted) Toast.makeText(context, "Turn on notifications for ScoreKeeper in Settings to get alerts", Toast.LENGTH_LONG).show()
    }

    private fun toggle(kind: String, target: String, label: String) {
        val wasOn = vm.following(kind, target, vm.follows.value)
        vm.toggleFollow(kind, target) { err ->
            if (err != null) { Toast.makeText(context, err, Toast.LENGTH_LONG).show(); return@toggleFollow }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            when {
                wasOn -> Toast.makeText(context, "Alerts off for $label", Toast.LENGTH_SHORT).show()
                kind == "match" -> Toast.makeText(context, "Following $label", Toast.LENGTH_SHORT).show()
                else -> popup = Popup(kind, target, label)
            }
        }
    }

    /** Draws the "you're following" pop-up when there is one. Call once on the screen. */
    @Composable
    fun Dialog() {
        val p = popup ?: return
        val ctx = LocalContext.current
        val enabled = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        AlertDialog(
            onDismissRequest = { popup = null },
            containerColor = SurfaceDark, titleContentColor = White, textContentColor = White,
            title = { Text("Following ${p.label}", fontWeight = FontWeight.Black) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (p.kind == "team")
                            "You'll get a notification when ${p.label} have a new match, then when it kicks off, for goals and cards, and at full time."
                        else
                            "You'll get a notification when ${p.label} is playing in a match, then when that match kicks off, for goals and cards, and at full time.",
                        color = GreyText, fontSize = 14.sp, lineHeight = 20.sp
                    )
                    if (!enabled) Text(
                        "Notifications are switched off for ScoreKeeper on this phone. Turn them on to receive these alerts.",
                        color = LiveRed, fontSize = 13.sp, fontWeight = FontWeight.Bold
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!enabled) ctx.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    popup = null
                }) { Text(if (enabled) "Got it" else "Open settings", color = White, fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = {
                TextButton(onClick = { vm.toggleFollow(p.kind, p.target) {}; popup = null }) { Text("Turn off", color = GreyText) }
            }
        )
    }
}

@Composable
fun rememberFollowController(vm: MatchDetailViewModel): FollowController {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val controller = remember { FollowController(context, vm, haptic) }
    controller.permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { controller.onPermissionResult(it) }
    return controller
}
