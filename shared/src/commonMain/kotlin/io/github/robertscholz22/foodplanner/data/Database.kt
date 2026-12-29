package io.github.robertscholz22.foodplanner.data

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow

/**
 * One synced document, exactly as it travels: [key] is `KIND~id`, [json] its content. [editedAt]
 * decides which version wins; [dirty] rows still have to be uploaded. Deleted rows stay as markers.
 */
@Entity(tableName = "doc")
data class DocRow(
    @PrimaryKey val key: String,
    val json: String,
    val editedAt: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
)

/** Settings of this phone only (sync sign-in, cursor). */
@Entity(tableName = "kv")
data class KvRow(@PrimaryKey val key: String, val value: String)

@Dao
interface DocDao {
    @Query("SELECT * FROM doc")
    fun observe(): Flow<List<DocRow>>

    @Query("SELECT * FROM doc WHERE `key` = :key")
    suspend fun get(key: String): DocRow?

    @Query("SELECT * FROM doc WHERE dirty = 1 LIMIT :limit")
    suspend fun dirty(limit: Int): List<DocRow>

    @Query("SELECT COUNT(*) FROM doc WHERE dirty = 1")
    fun observeDirtyCount(): Flow<Int>

    @Upsert
    suspend fun put(row: DocRow)

    @Query("UPDATE doc SET dirty = 0 WHERE `key` = :key AND editedAt = :editedAt")
    suspend fun markClean(key: String, editedAt: Long)

    @Query("UPDATE doc SET dirty = 1")
    suspend fun markAllDirty()

    @Query("SELECT value FROM kv WHERE `key` = :key")
    suspend fun kv(key: String): String?

    @Upsert
    suspend fun putKv(row: KvRow)

    @Query("DELETE FROM kv WHERE `key` = :key")
    suspend fun deleteKv(key: String)

    /** Local edits: [editedAt] always moves forward, even when this phone's clock is behind. */
    @Transaction
    suspend fun edit(changes: List<DocChange>, now: Long) {
        for (change in changes) {
            val old = get(change.key)
            if (old == null && change.json == null) continue
            put(DocRow(change.key, change.json ?: old!!.json, maxOf(now, (old?.editedAt ?: 0L) + 1), change.json == null, true))
        }
    }

    /** Documents from the other phone: the newer edit wins; at a tie an edit still to upload stays. */
    @Transaction
    suspend fun merge(remote: List<DocRow>) {
        for (row in remote) {
            val old = get(row.key)
            if (old == null || row.editedAt > old.editedAt || (row.editedAt == old.editedAt && !old.dirty)) {
                if (old != row.copy(dirty = false)) put(row.copy(dirty = false))
            }
        }
    }
}

/** [json] null deletes. */
data class DocChange(val key: String, val json: String?)

@Database(entities = [DocRow::class, KvRow::class], version = 1)
@ConstructedBy(PlannerDatabaseConstructor::class)
abstract class PlannerDatabase : RoomDatabase() {
    abstract fun docs(): DocDao

    companion object {
        const val NAME = "food-planner.db"

        fun open(builder: Builder<PlannerDatabase>): PlannerDatabase =
            builder.setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object PlannerDatabaseConstructor : RoomDatabaseConstructor<PlannerDatabase> {
    override fun initialize(): PlannerDatabase
}
