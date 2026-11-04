package com.dev.scorekeeper.data.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dev.scorekeeper.MainActivity
import com.dev.scorekeeper.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Receives goal / card / kick-off alerts and shows them; tapping one opens that match. */
@AndroidEntryPoint
class PushService : FirebaseMessagingService() {
    @Inject lateinit var follows: FollowRepository

    override fun onNewToken(token: String) {
        CoroutineScope(Dispatchers.IO).launch { follows.tokenChanged(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        val title = d["title"] ?: return
        val body = d["body"].orEmpty()
        val matchId = d["matchId"].orEmpty()

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Match alerts", NotificationManager.IMPORTANCE_HIGH))

        val open = Intent(Intent.ACTION_VIEW, Uri.parse("scorekeeper://match/$matchId"), this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(this, matchId.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        if (Build_SDK_33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(this).notify(
            System.currentTimeMillis().toInt(),
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_ball)
                .setContentTitle(title).setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true).setContentIntent(pi).build()
        )
    }

    private val Build_SDK_33 get() = android.os.Build.VERSION.SDK_INT >= 33
    private companion object { const val CHANNEL = "match_alerts" }
}
