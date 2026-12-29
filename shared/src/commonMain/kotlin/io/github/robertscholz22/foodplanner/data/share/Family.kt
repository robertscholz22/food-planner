package io.github.robertscholz22.foodplanner.data.share

import io.github.robertscholz22.foodplanner.data.*
import io.github.robertscholz22.foodplanner.domain.*
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** This phone's membership, stored locally only. */
@Serializable
data class Membership(val projectId: String, val apiKey: String, val joinCode: String, val name: String, val uid: String, val refreshToken: String)

data class SyncStatus(
    val membership: Membership? = null,
    val syncing: Boolean = false,
    val lastSyncMillis: Long? = null,
    val error: String? = null,
)

/**
 * The connection to the family library: keeps the planner in sync while the app is open, and
 * exchanges ingredients and recipes with MyHealth.
 *
 * A sync pulls first and pushes second. Whoever edited a document last wins; the rules refuse an
 * older edit, so a race between two phones cannot lose the newer one.
 */
class Family(
    private val dao: DocDao,
    private val store: Store,
    private val http: HttpClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val lock = Mutex()
    private var session: FirebaseSession? = null
    private var overlap = true

    private val loaded = scope.launch {
        dao.kv(MEMBERSHIP)?.let { text ->
            val stored = runCatching { DocCodec.json.decodeFromString(Membership.serializer(), text) }.getOrNull()
            _status.value = _status.value.copy(membership = stored)
        }
    }

    // --- membership ---

    suspend fun join(codeText: String, name: String): Outcome<Unit> {
        loaded.join()
        val c = ShareCode.decode(codeText) ?: return invalid("That is not a connection code. It starts with myhealth-share:1:")
        val title = name.trim().take(MAX_NAME).ifBlank { return invalid("Enter your name.") }
        lock.withLock {
            val client = FirestoreClient(c.projectId, c.apiKey, http, clock)
            val s = client.signUpAnonymous().orReturn { return it }
            client.putMember(s, title, c.joinCode).orReturn { return it }
            session = s
            dao.deleteKv(CURSOR)
            dao.markAllDirty()
            store(Membership(c.projectId, c.apiKey, c.joinCode, title, s.uid, s.refreshToken))
        }
        return sync()
    }

    /** Stops syncing. The plan stays on this phone. */
    suspend fun leave() = lock.withLock {
        withSession { client, s -> client.deleteMember(s) } // best effort; offline the entry simply stays
        dao.deleteKv(MEMBERSHIP)
        dao.deleteKv(CURSOR)
        session = null
        _status.value = SyncStatus()
    }

    private suspend fun store(m: Membership) {
        dao.putKv(KvRow(MEMBERSHIP, DocCodec.json.encodeToString(Membership.serializer(), m)))
        _status.value = _status.value.copy(membership = m)
    }

    // --- planner sync ---

    /** Runs while the app is on screen: at once, every [POLL_MS], and right after each edit. */
    suspend fun runWhileVisible() {
        loaded.join()
        overlap = true
        while (true) {
            if (_status.value.membership != null) sync()
            if (withTimeoutOrNull(POLL_MS) { store.edited.receive() } != null) delay(EDIT_PAUSE_MS)
        }
    }

    suspend fun sync(): Outcome<Unit> = lock.withLock {
        _status.value = _status.value.copy(syncing = true)
        val result = withSession { client, s ->
            pullAll(client, s).orReturn { return@withSession it }
            pushAll(client, s).orReturn { return@withSession it }
            republish(client, s)
        }
        _status.value = _status.value.copy(
            syncing = false,
            lastSyncMillis = if (result is Outcome.Ok) clock() else _status.value.lastSyncMillis,
            error = (result as? Outcome.Err)?.error?.let(::syncError),
        )
        result
    }

    private fun syncError(e: AppError): String = when {
        e is AppError.Network && e.code == null -> "Offline. Changes are kept and sent later."
        e is AppError.Network && e.code == 403 -> "Refused by the family library. Publish the planner's Firebase rules (see below)."
        else -> e.text()
    }

    private suspend fun pullAll(client: FirestoreClient, s: FirebaseSession): Outcome<Unit> {
        var cursor = dao.kv(CURSOR)?.let { runCatching { DocCodec.json.decodeFromString(PullCursor.serializer(), it) }.getOrNull() }
        if (overlap && cursor != null) {
            // Uploads can become visible slightly out of order; look back once per app start.
            cursor = PullCursor((Instant.parse(cursor.syncedAt) - 10.minutes).toString(), "0")
        }
        do {
            val page = client.pull(s, cursor).orReturn { return it }
            store.merge(page.rows)
            if (page.cursor != null && page.rows.isNotEmpty()) {
                cursor = page.cursor
                dao.putKv(KvRow(CURSOR, DocCodec.json.encodeToString(PullCursor.serializer(), page.cursor)))
            }
        } while (page.full)
        overlap = false
        return Outcome.Ok(Unit)
    }

    private suspend fun pushAll(client: FirestoreClient, s: FirebaseSession): Outcome<Unit> {
        while (true) {
            val rows = dao.dirty(BATCH)
            if (rows.isEmpty()) return Outcome.Ok(Unit)
            val batch = client.push(s, rows)
            if (batch is Outcome.Ok) {
                rows.forEach { dao.markClean(it.key, it.editedAt) }
                continue
            }
            if (!batch.isRefused()) return batch
            // The other phone was faster with one of them: send one by one, the next pull brings theirs.
            var refused: Outcome<Unit>? = null
            for (row in rows) {
                val one = client.push(s, listOf(row))
                when {
                    one is Outcome.Ok -> dao.markClean(row.key, row.editedAt)
                    one.isRefused() -> refused = one
                    else -> return one
                }
            }
            if (refused != null) {
                overlap = true
                return refused
            }
        }
    }

    private fun Outcome<*>.isRefused() = ((this as? Outcome.Err)?.error as? AppError.Network)?.code == 403

    // --- MyHealth library ---

    suspend fun libraryItems(): Outcome<List<SharedItem>> = lock.withLock {
        withSession { client, s -> client.listItems(s) }
    }.let { r ->
        if (r is Outcome.Ok) Outcome.Ok(r.value.filter { it.kind == MyHealthFormat.INGREDIENT || it.kind == MyHealthFormat.MEAL }) else r
    }

    /** Imports or updates [item] with the ingredients it needs from [all]. Returns what could not be brought along. */
    suspend fun import(item: SharedItem, all: List<SharedItem>): Outcome<Unit> {
        val state = store.state.first { it != null }!!
        val changes = LibraryImport.plan(state, item, all) ?: return invalid("\"${item.name}\" could not be read or misses an ingredient in the library.")
        store.write(changes.map(DocCodec::put))
        return Outcome.Ok(Unit)
    }

    /** Puts [doc] (an own ingredient or recipe) into the library; a recipe brings its ingredients. */
    suspend fun publish(doc: Doc): Outcome<Unit> = lock.withLock {
        val state = store.state.first { it != null }!!
        withSession { client, s -> publishAll(client, s, state, doc) }
    }

    private suspend fun publishAll(client: FirestoreClient, s: FirebaseSession, state: PlannerState, doc: Doc): Outcome<Unit> {
        if ((doc as? Recipe)?.origin != null || (doc as? Ingredient)?.origin != null) return invalid("This already comes from the library.")
        val ingredients = when (doc) {
            is Ingredient -> listOf(doc)
            is Recipe -> doc.items.map { it.ingredientId }.distinct().map {
                state.ingredients[it] ?: return invalid("An ingredient of this recipe is missing.")
            }
            else -> return invalid("Only recipes and ingredients can be shared.")
        }
        ingredients.firstOrNull { it.origin == null && MyHealthFormat.missing(it).isNotEmpty() }?.let {
            return invalid("MyHealth needs ${MyHealthFormat.missing(it).joinToString()} for ${it.name}. Add it to the ingredient first.")
        }
        val shareIds = HashMap<String, String>()
        for (i in ingredients) {
            shareIds[i.id] = i.origin?.shareId ?: i.published?.shareId ?: run {
                val p = send(client, s, MyHealthFormat.INGREDIENT, i.name, MyHealthFormat.encode(i), null).orReturn { return it }
                store.update(i) { it.copy(published = p) }
                p.shareId
            }
        }
        if (doc is Recipe && doc.published == null) {
            val payload = MyHealthFormat.encode(doc) { shareIds.getValue(it) }
            val p = send(client, s, MyHealthFormat.MEAL, doc.name, payload, null).orReturn { return it }
            store.update(doc) { it.copy(published = p) }
        }
        return Outcome.Ok(Unit)
    }

    suspend fun unpublish(doc: Doc): Outcome<Unit> = lock.withLock {
        val p = (doc as? Recipe)?.published ?: (doc as? Ingredient)?.published ?: return@withLock Outcome.Ok(Unit)
        withSession { client, s ->
            if (p.ownerUid != s.uid) return@withSession invalid("This was shared from the other phone. Stop sharing it there.")
            client.deleteItem(s, p.shareId).orReturn { return@withSession it }
            if (doc is Recipe) store.update(doc) { it.copy(published = null) } else store.update(doc as Ingredient) { it.copy(published = null) }
            Outcome.Ok(Unit)
        }
    }

    /** Edits to shared items, from either phone, are published by the phone that shared them. */
    private suspend fun republish(client: FirestoreClient, s: FirebaseSession): Outcome<Unit> {
        val state = store.state.value ?: return Outcome.Ok(Unit)
        for (i in state.ingredients.values) {
            val p = i.published?.takeIf { it.ownerUid == s.uid } ?: continue
            if (MyHealthFormat.missing(i).isNotEmpty()) continue
            val payload = MyHealthFormat.encode(i)
            if (payload.hashCode() == p.payloadHash) continue
            val new = send(client, s, MyHealthFormat.INGREDIENT, i.name, payload, p).orReturn { return it }
            store.update(i) { it.copy(published = new) }
        }
        for (r in state.recipes.values) {
            val p = r.published?.takeIf { it.ownerUid == s.uid } ?: continue
            val ids = r.items.associate { item ->
                val i = state.ingredients[item.ingredientId]
                item.ingredientId to (i?.origin?.shareId ?: i?.published?.shareId)
            }
            if (ids.values.any { it == null }) {
                // A new ingredient was added: share it too. Without nutrition facts it has to wait.
                val open = r.items.mapNotNull { state.ingredients[it.ingredientId] }.filter { ids[it.id] == null }
                if (open.all { MyHealthFormat.missing(it).isEmpty() }) open.forEach { i ->
                    publishAll(client, s, state, i).orReturn { return it }
                }
                continue // the next sync sends the recipe
            }
            val payload = MyHealthFormat.encode(r) { ids.getValue(it)!! }
            if (payload.hashCode() == p.payloadHash) continue
            val new = send(client, s, MyHealthFormat.MEAL, r.name, payload, p).orReturn { return it }
            store.update(r) { it.copy(published = new) }
        }
        return Outcome.Ok(Unit)
    }

    private suspend fun send(
        client: FirestoreClient, s: FirebaseSession, kind: String, name: String, payload: String, before: Published?,
    ): Outcome<Published> {
        val id = before?.shareId ?: Store.newId()
        val version = (before?.version ?: 0L) + 1
        val author = _status.value.membership?.name.orEmpty()
        client.putItem(s, SharedItem(id, kind, s.uid, author, name, version, clock(), payload), create = before == null).orReturn { return it }
        return Outcome.Ok(Published(id, s.uid, version, payload.hashCode()))
    }

    // --- session ---

    private suspend fun <T> withSession(block: suspend (FirestoreClient, FirebaseSession) -> Outcome<T>): Outcome<T> {
        val m = _status.value.membership ?: return invalid("Not connected to a family library.")
        val client = FirestoreClient(m.projectId, m.apiKey, http, clock)
        val current = session?.takeIf { it.uid == m.uid && it.expiresAtMillis - 60_000 > clock() } ?: renew(client, m).orReturn { return it }
        val first = block(client, current)
        if (((first as? Outcome.Err)?.error as? AppError.Network)?.code != 401) return first
        return block(client, renew(client, m).orReturn { return it })
    }

    private suspend fun renew(client: FirestoreClient, m: Membership): Outcome<FirebaseSession> {
        val s = client.refresh(m.refreshToken).orReturn { return it }
        session = s
        if (s.refreshToken != m.refreshToken) store(m.copy(refreshToken = s.refreshToken))
        return Outcome.Ok(s)
    }

    private fun invalid(message: String) = Outcome.Err(AppError.Validation(message))

    companion object {
        const val MAX_NAME = 40
        private const val MEMBERSHIP = "membership"
        private const val CURSOR = "cursor"
        private const val POLL_MS = 15_000L
        private const val EDIT_PAUSE_MS = 800L
        private const val BATCH = 100
    }
}
