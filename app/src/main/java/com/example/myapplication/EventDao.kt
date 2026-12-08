package com.example.myapplication

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * ROOM DAO (Data Access Object) = all operations on the `events` table.
 *
 * You only write the function signature + SQL; Room generates the code.
 * The SQL inside @Query is CHECKED WHILE BUILDING – a typo in a table or
 * column name is a compile error, not a crash on the phone.
 *
 * - `suspend fun`  -> runs on Room's background thread, call it from a coroutine
 * - `Flow<...>`    -> a live query: emits a new list every time the table changes
 */
@Dao
abstract class EventDao {

    @Insert
    abstract suspend fun insert(event: EventEntity): Long

    @Insert
    abstract suspend fun insertAll(events: List<EventEntity>)

    @Query("SELECT * FROM events ORDER BY created_at DESC, id DESC")
    abstract suspend fun getAll(): List<EventEntity>

    /** All real user/AI events (excludes debug example events). */
    @Query(
        "SELECT * FROM events WHERE source_format != '${EventEntity.SOURCE_EXAMPLE}' " +
            "ORDER BY created_at DESC, id DESC",
    )
    abstract suspend fun getAllRealEvents(): List<EventEntity>

    /** All real user/AI events ordered oldest-first (used for FIFO history & storage eviction). */
    @Query(
        "SELECT * FROM events WHERE source_format != '${EventEntity.SOURCE_EXAMPLE}' " +
            "ORDER BY created_at ASC, id ASC",
    )
    abstract suspend fun getAllRealEventsOldestFirst(): List<EventEntity>

    /** Real events not yet synced to Google Calendar (chronological oldest-first order). */
    @Query(
        "SELECT * FROM events WHERE source_format != '${EventEntity.SOURCE_EXAMPLE}' " +
            "AND (saved = 0 OR google_event_id IS NULL OR google_event_id = '') " +
            "ORDER BY created_at ASC, id ASC",
    )
    abstract suspend fun getUnsynced(): List<EventEntity>

    /** Deduplication lookup used when importing `.xml` files or syncing. */
    @Query(
        "SELECT * FROM events WHERE LOWER(title) = LOWER(:title) AND date = :date " +
            "AND ((time IS NULL AND :time IS NULL) OR time = :time) LIMIT 1",
    )
    abstract suspend fun findMatching(title: String, date: String, time: String?): EventEntity?

    /** Live list for the History screen – updates automatically after insert / markSaved / markSynced. */
    @Query("SELECT * FROM events ORDER BY created_at DESC, id DESC")
    abstract fun observeAll(): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE id = :id")
    abstract suspend fun getById(id: Long): EventEntity?

    @Query("SELECT COUNT(*) FROM events")
    abstract suspend fun count(): Long

    @Query("SELECT COUNT(*) FROM events WHERE source_format != '${EventEntity.SOURCE_EXAMPLE}'")
    abstract suspend fun countRealEvents(): Long

    @Query("DELETE FROM events WHERE id = :id")
    abstract suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM events WHERE id IN (:ids)")
    protected abstract suspend fun deleteByIdsChunk(ids: List<Long>): Int

    @Transaction
    open suspend fun deleteEventsByIds(ids: List<Long>): Int {
        if (ids.isEmpty()) return 0
        return ids.chunked(500).sumOf { chunk -> deleteByIdsChunk(chunk) }
    }

    /** Removes all debug/example events while keeping every real AI-scanned event untouched. */
    @Query("DELETE FROM events WHERE source_format = :sourceFormat")
    abstract suspend fun deleteBySourceFormat(sourceFormat: String = EventEntity.SOURCE_EXAMPLE): Int

    /** @return number of updated rows (0 = no event with this id) */
    @Query("UPDATE events SET saved = :saved WHERE id = :id")
    abstract suspend fun markSaved(id: Long, saved: Boolean): Int

    /** Marks an event as synced with Google Calendar and stores its remote identifier + sync timestamp. */
    @Query("UPDATE events SET saved = 1, google_event_id = :googleEventId, synced_at = :syncedAt WHERE id = :id")
    abstract suspend fun markSynced(id: Long, googleEventId: String, syncedAt: Long): Int

    @Query("DELETE FROM events")
    abstract suspend fun deleteAll()

    /** Delete everything and insert [seed] – both or nothing (one transaction). */
    @Transaction
    open suspend fun reseed(seed: List<EventEntity>) {
        deleteAll()
        insertAll(seed)
    }

    /**
     * Inserts every draft that does not already exist (same title/date/time) in ONE transaction:
     * a single SQLite commit/fsync and a single Room `observeAll()` re-emission for the whole
     * batch, instead of one per event. Also de-duplicates within the batch itself.
     *
     * @return the inserted entities with their generated ids (skipped duplicates are omitted).
     */
    @Transaction
    open suspend fun insertSkippingDuplicates(drafts: List<EventEntity>): List<EventEntity> {
        val inserted = ArrayList<EventEntity>(drafts.size)
        for (draft in drafts) {
            if (findMatching(draft.title, draft.date, draft.time) != null) continue
            inserted.add(draft.copy(id = insert(draft)))
        }
        return inserted
    }
}
