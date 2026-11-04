package com.dev.scorekeeper.data.offline

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Where queued actions are kept. */
interface QueueStore {
    val ops: StateFlow<List<QueuedOp>>
    suspend fun add(op: QueuedOp)
    suspend fun remove(id: String)
}

/** The queue lives in a file, so it survives the app being closed or the phone restarting. */
@Singleton
class OfflineQueue @Inject constructor(@ApplicationContext context: Context) : QueueStore {
    private val file = File(context.filesDir, "offline_ops.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(QueuedOp.serializer())
    private val mutex = Mutex()
    private val _ops = MutableStateFlow(load())
    override val ops: StateFlow<List<QueuedOp>> = _ops

    override suspend fun add(op: QueuedOp) = mutate { it + op }
    override suspend fun remove(id: String) = mutate { list -> list.filter { it.id != id } }

    private suspend fun mutate(change: (List<QueuedOp>) -> List<QueuedOp>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = change(_ops.value)
            if (updated != _ops.value) { write(updated); _ops.value = updated }
        }
    }

    private fun load(): List<QueuedOp> =
        runCatching { if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyList() }.getOrDefault(emptyList())

    private fun write(list: List<QueuedOp>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, list))
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
    }
}
