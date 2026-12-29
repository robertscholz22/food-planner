package io.github.robertscholz22.foodplanner.data

import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** The one source of truth for the screens: [state] (null while loading) and the edits. */
class Store(private val dao: DocDao, private val scope: CoroutineScope, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {

    private val decoded = HashMap<String, Pair<DocRow, Doc?>>()

    val state: StateFlow<PlannerState?> = dao.observe().map { rows ->
        DocCodec.state(
            rows.filter { !it.deleted }.mapNotNull { row ->
                val known = decoded[row.key]
                if (known != null && known.first.json == row.json) known.second
                else DocCodec.decode(row).also { decoded[row.key] = row to it }
            },
        )
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Signals local edits, so the sync can upload them. Holds one signal while a sync is running. */
    val edited = Channel<Unit>(Channel.CONFLATED)

    private val lock = Mutex()

    // Edits are applied one after the other, in the order the user made them.
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch { for (job in queue) job() }
    }

    fun save(vararg docs: Doc) = change(docs.map(DocCodec::put))

    fun saveAll(docs: List<Doc>) = change(docs.map(DocCodec::put))

    fun delete(vararg docs: Doc) = change(docs.map(DocCodec::delete))

    fun change(changes: List<DocChange>) {
        if (changes.isEmpty()) return
        queue.trySend { write(changes) }
    }

    suspend fun write(changes: List<DocChange>) {
        lock.withLock { dao.edit(changes, now()) }
        edited.trySend(Unit)
    }

    /** Changes the stored version of [doc], not the possibly older one on screen. */
    suspend fun <T : Doc> update(doc: T, change: (T) -> T) {
        lock.withLock {
            val row = dao.get(DocCodec.key(doc))?.takeIf { !it.deleted } ?: return
            @Suppress("UNCHECKED_CAST")
            val stored = DocCodec.decode(row) as? T ?: return
            dao.edit(listOf(DocCodec.put(change(stored))), now())
        }
        edited.trySend(Unit)
    }

    fun edit(block: suspend Store.() -> Unit) {
        queue.trySend { block() }
    }

    suspend fun merge(rows: List<DocRow>) = lock.withLock { dao.merge(rows) }

    companion object {
        @OptIn(ExperimentalUuidApi::class)
        fun newId(): String = Uuid.random().toString()
    }
}
