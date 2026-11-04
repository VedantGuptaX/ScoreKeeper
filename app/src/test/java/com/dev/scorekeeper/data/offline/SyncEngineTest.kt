package com.dev.scorekeeper.data.offline

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncEngineTest {

    private class MemoryQueue(initial: List<QueuedOp> = emptyList()) : QueueStore {
        private val _ops = MutableStateFlow(initial)
        override val ops: StateFlow<List<QueuedOp>> = _ops
        override suspend fun add(op: QueuedOp) { _ops.value = _ops.value + op }
        override suspend fun remove(id: String) { _ops.value = _ops.value.filter { it.id != id } }
    }

    /** Lets the engine (which runs in backgroundScope, ignored by advanceUntilIdle) do all its work in virtual time. */
    private fun kotlinx.coroutines.test.TestScope.settle() { runCurrent(); advanceTimeBy(120_000); runCurrent() }

    private fun op(id: String, user: String = "u1") = QueuedOp(id, user, "m1", OpKind.GOAL, JsonObject(emptyMap()), 0)

    // the engine runs in backgroundScope: it is cancelled when the test ends, so an engine that is (correctly) still
    // waiting for the network can never keep the test run alive
    private fun kotlinx.coroutines.test.TestScope.engine(
        queue: QueueStore, user: String? = "u1", backoff: List<Long> = listOf(1_000, 2_000), send: suspend (QueuedOp) -> SendResult
    ) = SyncEngine(queue, send, { user }, backgroundScope, backoffMs = backoff)

    @Test fun sendsEverythingInOrder() = runTest {
        val q = MemoryQueue(listOf(op("a"), op("b"), op("c")))
        val sent = mutableListOf<String>()
        engine(q) { sent += it.id; SendResult.Done }.kick(); settle()
        assertEquals(listOf("a", "b", "c"), sent)
        assertTrue(q.ops.value.isEmpty())
    }

    @Test fun noSignalKeepsTheActionAndRetriesTheSameOneFirst() = runTest {
        val q = MemoryQueue(listOf(op("a"), op("b")))
        var online = false
        val sent = mutableListOf<String>()
        val e = engine(q) { sent += it.id; if (online) SendResult.Done else SendResult.Transient("offline") }
        e.kick(); advanceTimeBy(500)
        assertEquals(listOf("a"), sent)                         // tried a, no signal, waiting
        assertEquals(2, q.ops.value.size)                       // nothing lost
        advanceTimeBy(1_000)
        assertEquals(listOf("a", "a"), sent)                    // retried a, b did NOT jump ahead
        online = true
        settle()
        assertEquals("b", sent.last())                          // then b
        assertEquals("a", sent[sent.size - 2])                  // a succeeded before b was sent
        assertTrue(q.ops.value.isEmpty())
    }

    @Test fun networkReturningSkipsTheWait() = runTest {
        val q = MemoryQueue(listOf(op("a")))
        var online = false
        val e = engine(q, backoff = listOf(60_000)) { if (online) SendResult.Done else SendResult.Transient("offline") }
        e.kick(); advanceTimeBy(100)
        assertEquals(1, q.ops.value.size)
        online = true
        e.kick(now = true)                                      // what the "network available" callback does
        advanceTimeBy(100)
        assertTrue("sent without waiting the full 60 s", q.ops.value.isEmpty())
    }

    @Test fun aRefusedActionIsDroppedReportedAndTheRestStillSent() = runTest {
        val q = MemoryQueue(listOf(op("a"), op("b"), op("c")))
        val sent = mutableListOf<String>()
        val e = engine(q) { sent += it.id; if (it.id == "b") SendResult.Rejected("Goals can only be scored while the match is live") else SendResult.Done }
        e.kick(); settle()
        assertEquals(listOf("a", "b", "c"), sent)
        assertTrue(q.ops.value.isEmpty())
        assertEquals("b", e.rejections.value.single().op.id)
        e.dismissRejections(); assertTrue(e.rejections.value.isEmpty())
    }

    @Test fun onlyTheSignedInUsersActionsAreSent() = runTest {
        val q = MemoryQueue(listOf(op("x", user = "other"), op("mine")))
        val sent = mutableListOf<String>()
        engine(q) { sent += it.id; SendResult.Done }.kick(); settle()
        assertEquals(listOf("mine"), sent)
        assertEquals(listOf("x"), q.ops.value.map { it.id })    // someone else's action is left alone
    }

    @Test fun nothingIsSentWhenNobodyIsSignedIn() = runTest {
        val q = MemoryQueue(listOf(op("a")))
        var calls = 0
        engine(q, user = null) { calls++; SendResult.Done }.kick(); settle()
        assertEquals(0, calls); assertEquals(1, q.ops.value.size)
    }

    @Test fun drainSendsEverythingOnceAndReportsSuccess() = runTest {
        val q = MemoryQueue(listOf(op("a"), op("b")))
        val sent = mutableListOf<String>()
        val e = engine(q) { sent += it.id; SendResult.Done }
        assertTrue(e.drain())
        assertEquals(listOf("a", "b"), sent); assertTrue(q.ops.value.isEmpty())
    }

    @Test fun drainStopsOnNoSignalAndKeepsTheRestInOrder() = runTest {
        val q = MemoryQueue(listOf(op("a"), op("b"), op("c")))
        val sent = mutableListOf<String>()
        val e = engine(q) { sent += it.id; if (it.id == "b") SendResult.Transient("offline") else SendResult.Done }
        assertEquals(false, e.drain())                          // Android will retry the worker later
        assertEquals(listOf("a", "b"), sent)                    // c was not attempted before b
        assertEquals(listOf("b", "c"), q.ops.value.map { it.id })
    }

    @Test fun drainReportsRefusedActionsAndKeepsGoing() = runTest {
        val q = MemoryQueue(listOf(op("a"), op("b")))
        val e = engine(q) { if (it.id == "a") SendResult.Rejected("no") else SendResult.Done }
        assertTrue(e.drain())
        assertEquals("a", e.rejections.value.single().op.id)
        assertTrue(q.ops.value.isEmpty())
    }

    @Test fun drainWithNobodySignedInDoesNothing() = runTest {
        val q = MemoryQueue(listOf(op("a")))
        assertTrue(engine(q, user = null) { SendResult.Done }.drain())
        assertEquals(1, q.ops.value.size)
    }

    @Test fun actionsAddedWhileSendingAreAlsoSent() = runTest {
        val q = MemoryQueue(listOf(op("a")))
        val sent = mutableListOf<String>()
        engine(q) { sent += it.id; if (it.id == "a") q.add(op("b")); SendResult.Done }.kick(); settle()
        assertEquals(listOf("a", "b"), sent)
    }
}
