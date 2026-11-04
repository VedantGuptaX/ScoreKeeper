package com.dev.scorekeeper.data.push

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/**
 * Which matches / teams this phone follows. Viewers have no account, so follows belong to the phone's
 * push token. The list is kept on the phone too, so the bell shows the right state instantly.
 */
@Singleton
class FollowRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val supabase: SupabaseClient
) {
    private val prefs = context.getSharedPreferences("push", Context.MODE_PRIVATE)
    private val _follows = MutableStateFlow(prefs.getStringSet("follows", emptySet()).orEmpty().toSet())

    /** Entries look like "match|<id>" or "team|<lower-case name>". */
    val follows: StateFlow<Set<String>> = _follows

    fun isFollowingMatch(follows: Set<String>, matchId: String) = key("match", matchId) in follows
    fun isFollowingTeam(follows: Set<String>, team: String) = key("team", team) in follows

    private fun key(kind: String, target: String) = "$kind|${target.trim().lowercase()}"

    private fun save(set: Set<String>) {
        _follows.value = set
        prefs.edit().putStringSet("follows", set).apply()
    }

    private suspend fun token(): String = prefs.getString("token", null) ?: suspendCoroutine { c ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { t ->
            if (t.isSuccessful) { prefs.edit().putString("token", t.result).apply(); c.resume(t.result) }
            else c.resumeWithException(t.exception ?: Exception("No push token"))
        }
    }

    private suspend fun call(fn: String, token: String, kind: String, target: String) {
        supabase.postgrest.rpc(fn, buildJsonObject { put("p_token", token); put("p_kind", kind); put("p_target", target) })
    }

    /** Follows or unfollows. Returns true when now following. Demo matches (not real ids) are remembered on the phone only. */
    suspend fun toggle(kind: String, target: String): Boolean {
        val k = key(kind, target)
        val following = k in _follows.value
        val demo = kind == "match" && !target.matches(Regex("[0-9a-fA-F-]{36}"))
        if (!demo) call(if (following) "unfollow" else "follow", token(), kind, target.trim().lowercase())
        save(if (following) _follows.value - k else _follows.value + k)
        return !following
    }

    /** Firebase gave this phone a new token: move everything it follows over to it. */
    suspend fun tokenChanged(newToken: String) {
        prefs.edit().putString("token", newToken).apply()
        runCatching {
            _follows.value.filterNot { it.startsWith("match|demo") }.forEach {
                call("follow", newToken, it.substringBefore('|'), it.substringAfter('|'))
            }
        }
    }
}
