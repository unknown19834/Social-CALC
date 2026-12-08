package com.example.myapplication

import android.content.ContentValues
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * ROOM ENTITY = one table in the database.
 *
 * Room reads this class at compile time (KSP) and generates the SQL for it:
 *   CREATE TABLE events (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, ...)
 *
 * - every constructor property = one column
 * - String  -> TEXT NOT NULL,  String? -> TEXT (nullable)
 * - Boolean -> INTEGER (0/1),   Long    -> INTEGER
 * - @ColumnInfo(name = ...) only changes the column name in SQL
 *
 * Adding a column: add a property here + bump EventDatabase.DB_VERSION.
 */
@Entity(tableName = EventEntity.TABLE)
data class EventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    /** yyyy-MM-dd */
    val date: String,
    /** HH:mm or null (all-day) */
    val time: String? = null,
    val location: String = "",
    val description: String = "",
    /** true = added to the calendar / synced with Google Calendar */
    val saved: Boolean = false,
    @ColumnInfo(name = "thumbnail_path")
    val thumbnailPath: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    /** Optional 24h end time (HH:mm) from Gemini XML/JSON. */
    @ColumnInfo(name = "end_time")
    val endTime: String? = null,
    /** Remote Google Calendar event ID (REST v3 ID, `provider:<id>`, or `demo:<id>`). */
    @ColumnInfo(name = "google_event_id")
    val googleEventId: String? = null,
    /** Epoch millis when this event was last synced with Google Calendar. */
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long? = null,
    /** Payload origin: "json", "xml", "manual", or [SOURCE_EXAMPLE] ("example"). */
    @ColumnInfo(name = "source_format")
    val sourceFormat: String = "json",
) {
    companion object {
        const val TABLE = "events"
        const val SOURCE_EXAMPLE = "example"

        fun fromExtracted(event: ExtractedEvent, thumbnailPath: String? = null) = EventEntity(
            title = event.title,
            date = event.date,
            time = event.time,
            location = event.location,
            description = event.description,
            thumbnailPath = thumbnailPath,
            endTime = event.endTime,
            sourceFormat = event.sourceFormat,
        )
    }
}

// Display helpers are extension properties (outside the class) so Room
// does not treat them as columns.

val EventEntity.isSyncedWithGoogle: Boolean
    get() = !googleEventId.isNullOrBlank()

/** True when this row is a built-in debug/sample event (toggled via Developer Options). */
val EventEntity.isExampleEvent: Boolean
    get() = sourceFormat == EventEntity.SOURCE_EXAMPLE

val EventEntity.displayDate: String
    get() = EventFormats.isoToDisplayDate(date) ?: date

val EventEntity.displayDateTime: String
    get() = displayDate + (time?.let { " • " + (EventFormats.isoToDisplayTime(it) ?: it) } ?: "")

/** Date & 24h time formatted like "12.12.2026, 19:00" (or "19:00–22:00") for event cards. */
val EventEntity.cardDateTime: String
    get() = buildString {
        append(displayDate)
        if (time != null) {
            append(", ")
            append(time)
            if (!endTime.isNullOrBlank()) {
                append("–")
                append(endTime)
            }
        }
    }

/** Used only for inserting SeedData while the database is being created (see EventDatabase). */
internal fun EventEntity.toContentValues(): ContentValues = ContentValues().apply {
    put("title", title)
    put("date", date)
    put("time", time)
    put("location", location)
    put("description", description)
    put("saved", if (saved) 1 else 0)
    put("thumbnail_path", thumbnailPath)
    put("created_at", createdAt)
    put("end_time", endTime)
    put("google_event_id", googleEventId)
    put("synced_at", syncedAt)
    put("source_format", sourceFormat)
}
