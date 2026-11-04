package com.dev.scorekeeper.data.offline

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/** Result of trying to send one queued action. */
sealed interface SendResult {
    /** Applied, or already applied earlier (a safe retry). */
    data object Done : SendResult
    /** No signal / server busy: keep it and try again later. */
    data class Transient(val message: String) : SendResult
    /** The server refused it (a football rule): it will never succeed, drop it and tell the referee. */
    data class Rejected(val message: String) : SendResult
}

/**
 * Sends queued actions to the server strictly in order, one at a time.
 *  - success -> removed
 *  - no signal -> wait (growing delay, or as soon as the network returns) and retry the SAME action
 *  - refused -> removed and reported, then the next action is sent
 * Plain Kotlin (no Android types) so the ordering and retry rules are unit-tested.
 */
class SyncEngine(
    private val queue: QueueStore,
    private val send: suspend (QueuedOp) -> SendResult,
    private val currentUserId: () -> String?,
    private val scope: CoroutineScope,
    private val backoffMs: List<Long> = listOf(2_000, 5_000, 15_000, 30_000, 60_000),
    private val onSynced: suspend () -> Unit = {},
    private val onLog: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    /** Only one sender at a time (the in-app loop and the background worker never send the same action twice at once). */
    private val sendLock = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val _rejections = MutableStateFlow<List<Rejection>>(emptyList())
    val rejections: StateFlow<List<Rejection>> = _rejections
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    fun dismissRejections(matchId: String? = null) =
        _rejections.update { list -> if (matchId == null) emptyList() else list.filter { it.op.matchId != matchId } }

    /** Start sending if not already; [now] also skips any waiting delay (e.g. the network just came back). */
    fun kick(now: Boolean = true) {
        if (!running.compareAndSet(false, true)) {
            if (now) wake.trySend(Unit)            // already running (maybe waiting): cut the wait short
            return
        }
        scope.launch {
            try { loop() } finally { running.set(false); _syncing.value = false }
            // an action may have been added right as the loop ended
            if (hasWork()) kick(now = false)
        }
    }

    /** Sends one action and applies the outcome to the queue. Serialised by [sendLock]. */
    private suspend fun sendOne(op: QueuedOp): SendResult = sendLock.withLock {
        // it may have been sent (or taken back) while we waited for the lock
        if (queue.ops.value.none { it.id == op.id }) return@withLock SendResult.Done
        when (val r = send(op)) {
            SendResult.Done -> { queue.remove(op.id); onSynced(); r }
            is SendResult.Rejected -> {
                queue.remove(op.id)
                _rejections.update { it + Rejection(op, r.message) }
                onSynced(); r
            }
            is SendResult.Transient -> r
        }
    }

    /**
     * Sends everything waiting, once, without delays. Returns true when the queue is empty (or nobody is signed in),
     * false when it stopped because there is no signal. Used by the background worker, which is retried by Android.
     */
    suspend fun drain(): Boolean {
        while (true) {
            val uid = currentUserId()
            if (uid == null) { onLog("drain: nobody signed in, nothing sent"); return true }
            val op = queue.ops.value.firstOrNull { it.userId == uid } ?: return true
            if (sendOne(op) is SendResult.Transient) return false
        }
    }

    fun hasPendingWork(): Boolean = hasWork()

    private fun hasWork(): Boolean { val uid = currentUserId() ?: return false; return queue.ops.value.any { it.userId == uid } }

    private suspend fun loop() {
        var attempt = 0
        while (wake.tryReceive().isSuccess) { /* drop a stale wake-up from an earlier run */ }
        while (true) {
            val uid = currentUserId() ?: return
            val op = queue.ops.value.firstOrNull { it.userId == uid } ?: return
            _syncing.value = true
            when (sendOne(op)) {
                is SendResult.Done, is SendResult.Rejected -> attempt = 0
                is SendResult.Transient -> {
                    _syncing.value = false
                    val wait = backoffMs[minOf(attempt, backoffMs.lastIndex)]
                    attempt++
                    withTimeoutOrNull(wait) { wake.receive() }       // returns early when the network comes back
                }
            }
        }
    }
}
