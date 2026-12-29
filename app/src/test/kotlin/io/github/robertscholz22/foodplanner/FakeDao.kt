package io.github.robertscholz22.foodplanner

import io.github.robertscholz22.foodplanner.data.DocDao
import io.github.robertscholz22.foodplanner.data.DocRow
import io.github.robertscholz22.foodplanner.data.KvRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** The database in memory; [edit] and [merge] are the real ones from the interface. */
class FakeDao : DocDao {
    val rows = MutableStateFlow<Map<String, DocRow>>(emptyMap())
    private val kv = HashMap<String, String>()

    override fun observe(): Flow<List<DocRow>> = rows.map { it.values.toList() }
    override suspend fun get(key: String) = rows.value[key]
    override suspend fun dirty(limit: Int) = rows.value.values.filter { it.dirty }.take(limit)
    override fun observeDirtyCount() = rows.map { all -> all.values.count { it.dirty } }
    override suspend fun put(row: DocRow) = rows.update { it + (row.key to row) }
    override suspend fun markClean(key: String, editedAt: Long) =
        rows.update { all -> all[key]?.takeIf { it.editedAt == editedAt }?.let { all + (key to it.copy(dirty = false)) } ?: all }
    override suspend fun markAllDirty() = rows.update { all -> all.mapValues { it.value.copy(dirty = true) } }
    override suspend fun kv(key: String) = kv[key]
    override suspend fun putKv(row: KvRow) { kv[row.key] = row.value }
    override suspend fun deleteKv(key: String) { kv.remove(key) }
}
