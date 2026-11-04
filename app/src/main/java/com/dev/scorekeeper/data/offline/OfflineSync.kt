package com.dev.scorekeeper.data.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.datetime.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** True when a failure means "no signal / server busy" (worth retrying), false when the server refused the action. */
fun isTransientFailure(e: Throwable): Boolean {
    var t: Throwable? = e
    var depth = 0
    while (t != null && depth < 8) {
        if (t is IOException || t is TimeoutCancellationException || t is HttpRequestException) return true
        if (t is RestException) {
            val code = runCatching { t.statusCode }.getOrDefault(0)
            if (code == 408 || code == 425 || code == 429 || code in 500..599) return true
        }
        val m = t.message.orEmpty()
        if (m.contains("Unable to resolve host", true) || m.contains("timed out", true) || m.contains("Failed to connect", true) ||
            m.contains("Network is unreachable", true) || m.contains("connection reset", true)
        ) return true
        t = t.cause; depth++
    }
    return false
}

/** The one server call used for every referee action (immediate or replayed from the queue). */
@Singleton
class RefereeOpApi @Inject constructor(private val supabase: SupabaseClient) {
    fun currentUserId(): String? = supabase.auth.currentUserOrNull()?.id

    /** After a cold start the saved login loads asynchronously: wait for it. True when someone is signed in. */
    suspend fun awaitSignedIn(timeoutMs: Long): Boolean {
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { supabase.auth.awaitInitialization() }
        return currentUserId() != null
    }

    /** Returns "ok" or "duplicate" (already applied earlier). Throws when refused or unreachable. */
    suspend fun send(opId: String, matchId: String, kind: String, args: JsonObject, atMillis: Long?): String {
        val result = supabase.postgrest.rpc("referee_op", buildJsonObject {
            put("p_op", opId); put("p_match", matchId); put("p_kind", kind)
            put("p_args", args)
            if (atMillis != null) put("p_at", Instant.fromEpochMilliseconds(atMillis).toString())
        })
        return result.data.trim('"')
    }

    suspend fun serverTimeMillis(): Long =
        Instant.parse(supabase.postgrest.rpc("server_time").data.trim('"')).toEpochMilliseconds()
}

/**
 * Keeps the queue moving: starts on app launch, retries when the network returns, and keeps the phone's
 * clock honest (the "moment of the tap" is measured on the server's clock, not a possibly wrong phone clock).
 */
@Singleton
class OfflineSync @Inject constructor(
    @ApplicationContext private val context: Context,
    val queue: OfflineQueue,
    private val api: RefereeOpApi
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("offline_sync", Context.MODE_PRIVATE)

    val engine = SyncEngine(
        queue = queue,
        send = { op -> sendQueued(op) },
        currentUserId = { api.currentUserId() },
        scope = scope,
        onSynced = { runCatching { measureOffset() } },
        onLog = { android.util.Log.i("OfflineSync", it) }
    )

    private var started = false

    /** Server time minus phone time, in ms. */
    private var offsetMs: Long = prefs.getLong("offset", 0L)

    /** "Now" on the server's clock. */
    fun serverNowMillis(): Long = System.currentTimeMillis() + offsetMs

    private suspend fun measureOffset() {
        val before = System.currentTimeMillis()
        val server = api.serverTimeMillis()
        val after = System.currentTimeMillis()
        offsetMs = server - (before + after) / 2
        prefs.edit().putLong("offset", offsetMs).apply()
    }

    private suspend fun sendQueued(op: QueuedOp): SendResult = try {
        api.send(op.id, op.matchId, op.kind, op.args, op.atMillis)
        SendResult.Done
    } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException && e !is TimeoutCancellationException) throw e
        if (isTransientFailure(e)) SendResult.Transient(e.message.orEmpty())
        else SendResult.Rejected(e.message?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: "Refused by the server")
    }

    /** For the background worker: true when someone is signed in (or nothing is waiting anyway). */
    suspend fun ready(): Boolean = queue.ops.value.isEmpty() || api.awaitSignedIn(15_000)

    fun kick() {
        engine.kick(now = true)
        runCatching { SyncScheduler.schedule(context) }       // and make sure it also happens if the app gets paused/closed
    }

    /** Call once at app start. */
    fun start() {
        if (started) return
        started = true
        scope.launch { runCatching { measureOffset() } }
        scope.launch {                                   // the saved login arrives a moment after start-up
            if (api.awaitSignedIn(60_000) && engine.hasPendingWork()) {
                android.util.Log.i("OfflineSync", "signed in, sending waiting actions")
                engine.kick(now = false)
                runCatching { SyncScheduler.schedule(context) }
            }
        }
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch { runCatching { measureOffset() } }
                    engine.kick(now = true)           // the network is back: send what is waiting
                }
            })
        }
        engine.kick(now = false)                       // anything left over from last time
        if (engine.hasPendingWork()) runCatching { SyncScheduler.schedule(context) }
    }
}
