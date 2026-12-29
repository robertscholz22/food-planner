package io.github.robertscholz22.foodplanner.data.share

import io.github.robertscholz22.foodplanner.data.AppError
import io.github.robertscholz22.foodplanner.data.DocRow
import io.github.robertscholz22.foodplanner.data.Outcome
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** An anonymous sign-in; [uid] is the author id. */
data class FirebaseSession(val uid: String, val idToken: String, val refreshToken: String, val expiresAtMillis: Long)

/** A document of MyHealth's `items` collection. [kind] is MyHealth's `ShareKind` name. */
data class SharedItem(
    val shareId: String,
    val kind: String,
    val ownerUid: String,
    val authorName: String,
    val name: String,
    val version: Long,
    val updatedAtMillis: Long,
    val payload: String,
    val schema: Int = 1,
)

/** Where the last pull ended: the server time and id of the last document seen. */
@Serializable
data class PullCursor(val syncedAt: String, val docId: String)

data class PullPage(val rows: List<DocRow>, val cursor: PullCursor?, val full: Boolean)

/**
 * The family library over plain REST, from MyHealth's client (auth, members, items), extended
 * with the shared `planner` collection. HTTP 403 is the rules saying no.
 */
class FirestoreClient(
    private val projectId: String,
    private val apiKey: String,
    private val http: HttpClient,
    private val clock: () -> Long,
    private val endpoints: FirebaseEndpoints = FirebaseEndpoints.of(projectId),
) {
    private val root = "projects/$projectId/databases/(default)/documents"
    private val documents = "${endpoints.firestore}/v1/$root"

    // --- auth and members ---

    suspend fun signUpAnonymous(): Outcome<FirebaseSession> = call {
        http.post("${endpoints.auth}/v1/accounts:signUp") {
            parameter("key", apiKey)
            contentType(ContentType.Application.Json)
            setBody("""{"returnSecureToken":true}""")
        }.json { FirebaseSession(it.text("localId"), it.text("idToken"), it.text("refreshToken"), expiry(it["expiresIn"]?.jsonPrimitive?.contentOrNull)) }
    }

    suspend fun refresh(refreshToken: String): Outcome<FirebaseSession> = call {
        http.submitForm(
            url = "${endpoints.token}/v1/token?key=$apiKey",
            formParameters = parameters {
                append("grant_type", "refresh_token")
                append("refresh_token", refreshToken)
            },
        ).json { FirebaseSession(it.text("user_id"), it.text("id_token"), it.text("refresh_token"), expiry(it["expires_in"]?.jsonPrimitive?.contentOrNull)) }
    }

    suspend fun putMember(session: FirebaseSession, name: String, joinCode: String): Outcome<Unit> = call {
        http.patch("$documents/members/${session.uid}") {
            body(session, document { string("name", name); string("joinCode", joinCode); integer("joinedAt", clock()) })
        }.unit()
    }

    suspend fun deleteMember(session: FirebaseSession): Outcome<Unit> = call {
        http.delete("$documents/members/${session.uid}") { auth(session) }.unit()
    }

    // --- MyHealth library items ---

    suspend fun listItems(session: FirebaseSession): Outcome<List<SharedItem>> = call {
        val out = mutableListOf<SharedItem>()
        var page: String? = null
        do {
            val response = http.get("$documents/items") {
                auth(session)
                parameter("pageSize", PAGE)
                page?.let { parameter("pageToken", it) }
            }
            if (!response.status.isSuccess()) return@call response.failed()
            val body = JSON.parseToJsonElement(response.bodyAsText()).jsonObject
            body["documents"]?.jsonArray?.forEach { doc -> item(doc.jsonObject)?.let(out::add) }
            page = body["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (page != null)
        Outcome.Ok(out)
    }

    suspend fun putItem(session: FirebaseSession, item: SharedItem, create: Boolean): Outcome<Unit> = call {
        http.patch("$documents/items/${item.shareId}") {
            if (create) parameter("currentDocument.exists", "false")
            body(
                session,
                document {
                    string("type", item.kind)
                    string("ownerUid", item.ownerUid)
                    string("authorName", item.authorName)
                    string("name", item.name)
                    integer("version", item.version)
                    integer("updatedAt", item.updatedAtMillis)
                    integer("schema", item.schema.toLong())
                    string("payload", item.payload)
                },
            )
        }.unit()
    }

    suspend fun deleteItem(session: FirebaseSession, shareId: String): Outcome<Unit> = call {
        http.delete("$documents/items/$shareId") { auth(session) }.unit()
    }

    private fun item(doc: JsonObject): SharedItem? {
        val f = doc["fields"]?.jsonObject ?: return null
        return SharedItem(
            shareId = doc.text("name").substringAfterLast('/'),
            kind = f.string("type") ?: return null,
            ownerUid = f.string("ownerUid") ?: return null,
            authorName = f.string("authorName").orEmpty(),
            name = f.string("name").orEmpty(),
            version = f.integer("version") ?: 0L,
            updatedAtMillis = f.integer("updatedAt") ?: 0L,
            payload = f.string("payload") ?: return null,
            schema = (f.integer("schema") ?: 1L).toInt(),
        )
    }

    // --- planner documents ---

    /** Uploads all [rows] or none. The server stamps `syncedAt`, which [pull] pages by. */
    suspend fun push(session: FirebaseSession, rows: List<DocRow>): Outcome<Unit> = call {
        val request = buildJsonObject {
            putJsonArray("writes") {
                for (row in rows) addJsonObject {
                    putJsonObject("update") {
                        put("name", "$root/planner/${row.key}")
                        putJsonObject("fields") {
                            string("json", row.json)
                            integer("editedAt", row.editedAt)
                            putJsonObject("deleted") { put("booleanValue", row.deleted) }
                        }
                    }
                    putJsonArray("updateTransforms") {
                        addJsonObject { put("fieldPath", "syncedAt"); put("setToServerValue", "REQUEST_TIME") }
                    }
                }
            }
        }
        http.post("$documents:commit") { body(session, request) }.unit()
    }

    /** Documents uploaded after [cursor], oldest first. An empty answer costs one Firestore read. */
    suspend fun pull(session: FirebaseSession, cursor: PullCursor?): Outcome<PullPage> = call {
        val request = buildJsonObject {
            putJsonObject("structuredQuery") {
                putJsonArray("from") { addJsonObject { put("collectionId", "planner") } }
                putJsonArray("orderBy") {
                    for (field in listOf("syncedAt", "__name__")) addJsonObject {
                        putJsonObject("field") { put("fieldPath", field) }
                        put("direction", "ASCENDING")
                    }
                }
                if (cursor != null) putJsonObject("startAt") {
                    put("before", false)
                    putJsonArray("values") {
                        addJsonObject { put("timestampValue", cursor.syncedAt) }
                        addJsonObject { put("referenceValue", "$root/planner/${cursor.docId}") }
                    }
                }
                put("limit", PAGE)
            }
        }
        val response = http.post("$documents:runQuery") { body(session, request) }
        if (!response.status.isSuccess()) return@call response.failed()
        val docs = (JSON.parseToJsonElement(response.bodyAsText()) as JsonArray).mapNotNull { it.jsonObject["document"]?.jsonObject }
        var last: PullCursor? = cursor
        val rows = docs.mapNotNull { doc ->
            val id = doc.text("name").substringAfterLast('/')
            val f = doc.getValue("fields").jsonObject
            last = PullCursor(f.getValue("syncedAt").jsonObject.text("timestampValue"), id)
            DocRow(
                key = id,
                json = f.string("json") ?: return@mapNotNull null,
                editedAt = f.integer("editedAt") ?: return@mapNotNull null,
                deleted = f["deleted"]?.jsonObject?.get("booleanValue")?.jsonPrimitive?.booleanOrNull ?: false,
                dirty = false,
            )
        }
        Outcome.Ok(PullPage(rows, last, docs.size == PAGE))
    }

    // --- plumbing ---

    private fun HttpRequestBuilder.auth(session: FirebaseSession) = header(HttpHeaders.Authorization, "Bearer ${session.idToken}")

    private fun HttpRequestBuilder.body(session: FirebaseSession, json: JsonObject) {
        auth(session)
        contentType(ContentType.Application.Json)
        setBody(json.toString())
    }

    private fun expiry(seconds: String?): Long = clock() + (seconds?.toLongOrNull() ?: 3600L) * 1000L

    private suspend fun HttpResponse.failed() = Outcome.Err(AppError.Network(status.value, bodyAsText().take(300)))

    private suspend fun HttpResponse.unit(): Outcome<Unit> = if (status.isSuccess()) Outcome.Ok(Unit) else failed()

    private suspend fun <T> HttpResponse.json(map: (JsonObject) -> T): Outcome<T> =
        if (status.isSuccess()) Outcome.Ok(map(JSON.parseToJsonElement(bodyAsText()).jsonObject)) else failed()

    private suspend fun <T> call(block: suspend () -> Outcome<T>): Outcome<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Outcome.Err(AppError.Parse(e.message.orEmpty()))
    } catch (e: NoSuchElementException) {
        Outcome.Err(AppError.Parse(e.message.orEmpty()))
    } catch (e: Exception) {
        Outcome.Err(AppError.Network(null, e.message))
    }

    private companion object {
        const val PAGE = 300
        val JSON = Json { ignoreUnknownKeys = true }

        fun document(fields: JsonObjectBuilder.() -> Unit) = buildJsonObject { putJsonObject("fields", fields) }
        fun JsonObjectBuilder.string(key: String, value: String) = putJsonObject(key) { put("stringValue", value) }
        fun JsonObjectBuilder.integer(key: String, value: Long) = putJsonObject(key) { put("integerValue", value.toString()) }
        fun JsonObject.string(key: String): String? = this[key]?.jsonObject?.get("stringValue")?.jsonPrimitive?.contentOrNull
        fun JsonObject.integer(key: String): Long? = this[key]?.jsonObject?.get("integerValue")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        fun JsonObject.text(key: String): String = requireNotNull(this[key]?.jsonPrimitive?.contentOrNull) { "missing $key" }
    }
}
