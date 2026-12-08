package com.example.myapplication

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.TimeZone

/** Outcome of syncing a single [EventEntity] with Google Calendar. */
sealed interface SingleEventSyncOutcome {
    data class Synced(
        val event: EventEntity,
        val googleEventId: String,
        val backend: String,
        val wasUpdated: Boolean,
    ) : SingleEventSyncOutcome

    data class NeedsAuthorization(val reason: SyncAuthRequirement) : SingleEventSyncOutcome

    data class Failed(val message: String, val cause: Throwable? = null) : SingleEventSyncOutcome
}

enum class SyncAuthRequirement {
    /** OAuth client is configured; request/refresh Google Calendar OAuth access token. */
    OAUTH_CONSENT,
    /** Using device Google account; request Android READ_CALENDAR + WRITE_CALENDAR permissions. */
    CALENDAR_PERMISSION,
}

/** Summary of a batch synchronization pass across app events. */
data class CalendarSyncSummary(
    val syncedNewCount: Int,
    val updatedCount: Int,
    val alreadySyncedCount: Int,
    val failedCount: Int,
    val backend: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val authRequirement: SyncAuthRequirement? = null,
    val errorMessage: String? = null,
) {
    val totalProcessed: Int get() = syncedNewCount + updatedCount

    fun toUserMessage(): String = when {
        authRequirement == SyncAuthRequirement.OAUTH_CONSENT ->
            "Wymagana autoryzacja Google Calendar OAuth."
        authRequirement == SyncAuthRequirement.CALENDAR_PERMISSION ->
            "Zezwól na dostęp do kalendarza, aby zsynchronizować wydarzenia z kontem Google."
        errorMessage != null && totalProcessed == 0 ->
            "Błąd synchronizacji: $errorMessage"
        totalProcessed == 0 && alreadySyncedCount > 0 && failedCount == 0 ->
            "Wszystkie wydarzenia ($alreadySyncedCount) są już zsynchronizowane z Google Calendar."
        totalProcessed == 0 && failedCount == 0 ->
            "Brak wydarzeń do synchronizacji."
        failedCount > 0 ->
            "Zsynchronizowano $totalProcessed wydarzeń, błędy: $failedCount ($backend)."
        else ->
            "Zsynchronizowano z Google Calendar: +$syncedNewCount nowych, $updatedCount zaktualizowanych ($backend)."
    }
}

/** Result of importing events from a Gemini `.xml` file into Room. */
data class XmlImportResult(
    val insertedEvents: List<EventEntity>,
    val skippedDuplicates: Int,
)

internal class SyncAuthExpiredException(message: String) : Exception(message)

/**
 * ============================================================================
 *  GOOGLE CALENDAR SYNCHRONIZATION ENGINE
 * ============================================================================
 *
 * Syncs recognised app events (from poster scans or Gemini `.xml` files) with the user's
 * Google Calendar using the best available transport:
 *  1. **Google Calendar REST API v3** (`https://www.googleapis.com/calendar/v3/calendars/primary/events`)
 *     when an OAuth2 `calendar.events` access token is active.
 *  2. **Android `CalendarContract` Google Calendar Provider** (`account_type = "com.google"`)
 *     when `READ_CALENDAR` / `WRITE_CALENDAR` runtime permissions are granted on the device.
 *  3. **Demo Cloud Sync** when signed in with the prototype Demo Google Account.
 */
object GoogleCalendarSyncManager {

    private const val PREFIX_PROVIDER = "provider:"
    private const val PREFIX_DEMO = "demo:"

    fun hasCalendarPermissions(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** True when we can sync directly in the background without prompting the user first. */
    fun canSyncImmediately(
        context: Context,
        user: GoogleUser?,
        accessToken: String?,
    ): Boolean {
        if (user?.isDemo == true) return true
        if (!accessToken.isNullOrBlank()) return true
        if (hasCalendarPermissions(context)) return true
        return false
    }

    /** Determines what authorization step is needed before background sync can run. */
    fun requiredAuthorization(user: GoogleUser?): SyncAuthRequirement =
        if (user?.authMode == GoogleAuthMode.OAUTH && GoogleAuthClient.isConfigured()) {
            SyncAuthRequirement.OAUTH_CONSENT
        } else {
            SyncAuthRequirement.CALENDAR_PERMISSION
        }

    /** Syncs a single [EventEntity] with Google Calendar and persists sync metadata in Room. */
    suspend fun syncSingleEvent(
        context: Context,
        dao: EventDao,
        event: EventEntity,
        user: GoogleUser?,
        accessToken: String?,
    ): SingleEventSyncOutcome = withContext(Dispatchers.IO) {
        if (AppConfig.SIMULATED_ERROR == SimulatedError.NO_CALENDAR_APP) {
            return@withContext SingleEventSyncOutcome.Failed("Symulowany błąd braku kalendarza.")
        }

        val hadRemoteId = event.isSyncedWithGoogle
        return@withContext try {
            val (remoteId, backend) = when {
                !accessToken.isNullOrBlank() -> {
                    if (!NetworkChecker.isOnline(context)) {
                        return@withContext SingleEventSyncOutcome.Failed("Brak połączenia z internetem do Google Calendar API.")
                    }
                    val id = GoogleCalendarRestClient.upsertEvent(accessToken = accessToken, event = event)
                    id to "Google Calendar API"
                }
                user?.isDemo == true -> {
                    val existing = event.googleEventId?.takeIf { it.startsWith(PREFIX_DEMO) }
                    val id = existing ?: "${PREFIX_DEMO}gcal_${if (event.id > 0) event.id else System.currentTimeMillis()}"
                    id to "Google Calendar (Demo)"
                }
                hasCalendarPermissions(context) -> {
                    val rowId = AndroidCalendarProviderSync.upsertEvent(
                        context = context,
                        event = event,
                        preferredGoogleEmail = user?.email,
                    )
                    "$PREFIX_PROVIDER$rowId" to "Google Calendar"
                }
                else -> {
                    return@withContext SingleEventSyncOutcome.NeedsAuthorization(
                        requiredAuthorization(user),
                    )
                }
            }

            val now = System.currentTimeMillis()
            if (event.id > 0) {
                dao.markSynced(event.id, remoteId, now)
            }
            val updatedEntity = event.copy(
                saved = true,
                googleEventId = remoteId,
                syncedAt = now,
            )
            DebugLog.ok("GCAL_SYNC", "Synced event #${event.id} '${event.title}' -> $remoteId via $backend")
            SingleEventSyncOutcome.Synced(
                event = updatedEntity,
                googleEventId = remoteId,
                backend = backend,
                wasUpdated = hadRemoteId,
            )
        } catch (e: SyncAuthExpiredException) {
            DebugLog.warn("GCAL_SYNC", "OAuth token expired: ${e.message}")
            SingleEventSyncOutcome.NeedsAuthorization(SyncAuthRequirement.OAUTH_CONSENT)
        } catch (e: Exception) {
            DebugLog.fail("GCAL_SYNC", "Could not sync '${event.title}': ${e.message}", e)
            SingleEventSyncOutcome.Failed(e.message ?: "Nie udało się zsynchronizować wydarzenia.", e)
        }
    }

    /**
     * Synchronizes all unsynced events (or all events when [forceResyncAll] is true)
     * from the local Room database with Google Calendar.
     */
    suspend fun syncAllEvents(
        context: Context,
        dao: EventDao,
        user: GoogleUser?,
        accessToken: String?,
        forceResyncAll: Boolean = false,
    ): CalendarSyncSummary = withContext(Dispatchers.IO) {
        if (!canSyncImmediately(context, user, accessToken)) {
            val req = requiredAuthorization(user)
            return@withContext CalendarSyncSummary(
                syncedNewCount = 0,
                updatedCount = 0,
                alreadySyncedCount = 0,
                failedCount = 0,
                backend = "Brak autoryzacji",
                authRequirement = req,
            )
        }

        val totalCount = dao.countRealEvents().toInt()
        if (totalCount == 0) {
            return@withContext CalendarSyncSummary(
                syncedNewCount = 0,
                updatedCount = 0,
                alreadySyncedCount = 0,
                failedCount = 0,
                backend = "Google Calendar",
            )
        }

        // Query only real unsynced rows in SQLite (example debug events are excluded from bulk sync)
        val eventsToSync = if (forceResyncAll) {
            dao.getAllRealEvents().asReversed()
        } else {
            dao.getUnsynced()
        }
        val skippedCount = if (forceResyncAll) 0 else (totalCount - eventsToSync.size).coerceAtLeast(0)

        if (eventsToSync.isEmpty()) {
            return@withContext CalendarSyncSummary(
                syncedNewCount = 0,
                updatedCount = 0,
                alreadySyncedCount = skippedCount,
                failedCount = 0,
                backend = "Google Calendar",
            )
        }

        var newCount = 0
        var updatedCount = 0
        var failedCount = 0
        var backendUsed = "Google Calendar"
        var lastError: String? = null

        for (event in eventsToSync) {
            when (val outcome = syncSingleEvent(context, dao, event, user, accessToken)) {
                is SingleEventSyncOutcome.Synced -> {
                    backendUsed = outcome.backend
                    if (outcome.wasUpdated) updatedCount++ else newCount++
                }
                is SingleEventSyncOutcome.NeedsAuthorization -> {
                    return@withContext CalendarSyncSummary(
                        syncedNewCount = newCount,
                        updatedCount = updatedCount,
                        alreadySyncedCount = skippedCount,
                        failedCount = failedCount,
                        backend = backendUsed,
                        authRequirement = outcome.reason,
                    )
                }
                is SingleEventSyncOutcome.Failed -> {
                    failedCount++
                    lastError = outcome.message
                }
            }
        }

        CalendarSyncSummary(
            syncedNewCount = newCount,
            updatedCount = updatedCount,
            alreadySyncedCount = skippedCount,
            failedCount = failedCount,
            backend = backendUsed,
            errorMessage = lastError,
        )
    }

    /**
     * Imports validated [ExtractedEvent] items (e.g. from a Gemini `.xml` file) into Room,
     * skipping duplicates that already exist in the database.
     */
    suspend fun importExtractedEvents(
        dao: EventDao,
        extractedEvents: List<ExtractedEvent>,
    ): XmlImportResult = withContext(Dispatchers.IO) {
        // Validate first (throws on invalid data before touching the DB), then insert in one transaction
        val drafts = extractedEvents.map { EventEntity.fromExtracted(EventValidator.validate(it)) }
        val inserted = dao.insertSkippingDuplicates(drafts)
        val duplicates = drafts.size - inserted.size
        DebugLog.ok("XML_IMPORT", "Imported ${inserted.size} new events from XML ($duplicates duplicates skipped)")
        XmlImportResult(insertedEvents = inserted, skippedDuplicates = duplicates)
    }

    /**
     * Best-effort removal of a synced event from the user's Google Calendar (`CalendarContract`
     * provider or REST API v3) when the user deletes a recognised event in the app.
     */
    suspend fun deleteRemoteEventIfSynced(
        context: Context,
        event: EventEntity,
        accessToken: String?,
    ): Boolean = withContext(Dispatchers.IO) {
        val remoteId = event.googleEventId?.takeIf { it.isNotBlank() } ?: return@withContext false
        return@withContext try {
            when {
                remoteId.startsWith(PREFIX_DEMO) -> true
                remoteId.startsWith(PREFIX_PROVIDER) -> {
                    if (!hasCalendarPermissions(context)) return@withContext false
                    val rowId = remoteId.removePrefix(PREFIX_PROVIDER).toLongOrNull() ?: return@withContext false
                    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, rowId)
                    context.contentResolver.delete(uri, null, null) > 0
                }
                !accessToken.isNullOrBlank() && NetworkChecker.isOnline(context) -> {
                    GoogleCalendarRestClient.deleteEvent(accessToken = accessToken, eventId = remoteId)
                }
                else -> false
            }
        } catch (e: Exception) {
            DebugLog.warn("GCAL_SYNC", "Remote calendar delete skipped for '${event.title}': ${e.message}")
            false
        }
    }
}

/**
 * Direct client for Google Calendar REST API v3 (`calendars/primary/events`).
 * Pure Kotlin + `org.json` + `HttpURLConnection` (zero heavy SDK overhead, JVM unit-testable).
 */
object GoogleCalendarRestClient {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 15_000

    /** Builds the Google Calendar API v3 `Events` resource JSON body for [event]. */
    fun buildEventJson(
        event: EventEntity,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): JSONObject {
        val body = JSONObject()
        body.put("summary", event.title)
        if (event.location.isNotBlank()) {
            body.put("location", event.location)
        }
        if (event.description.isNotBlank()) {
            body.put("description", event.description)
        }

        if (event.time == null) {
            // All-day event: start.date (inclusive) and end.date (exclusive next day)
            val endDate = EventFormats.nextIsoDate(event.date) ?: event.date
            body.put("start", JSONObject().put("date", event.date))
            body.put("end", JSONObject().put("date", endDate))
        } else {
            val startMs = EventFormats.startMillis(event.date, event.time, timeZone)
                ?: throw ScanException.CalendarSync("Invalid event start date/time: ${event.date} ${event.time}")
            val endMs = EventFormats.endMillis(
                isoDate = event.date,
                isoTime = event.time,
                isoEndTime = event.endTime,
                defaultDurationMs = AppConfig.DEFAULT_EVENT_DURATION_MS,
                timeZone = timeZone,
            ) ?: (startMs + AppConfig.DEFAULT_EVENT_DURATION_MS)

            val tzId = timeZone.id
            body.put(
                "start",
                JSONObject()
                    .put("dateTime", EventFormats.formatRfc3339(startMs, timeZone))
                    .put("timeZone", tzId),
            )
            body.put(
                "end",
                JSONObject()
                    .put("dateTime", EventFormats.formatRfc3339(endMs, timeZone))
                    .put("timeZone", tzId),
            )
        }

        if (event.id > 0) {
            val privateProps = JSONObject()
                .put("socialCalLocalId", event.id.toString())
                .put("source", "Social-CAL")
                .put("sourceFormat", event.sourceFormat)
            body.put("extendedProperties", JSONObject().put("private", privateProps))
        }

        return body
    }

    /** Inserts or updates [event] in the user's primary Google Calendar and returns its remote ID. */
    fun upsertEvent(
        accessToken: String,
        event: EventEntity,
        calendarId: String = "primary",
    ): String {
        val payloadBytes = buildEventJson(event).toString().toByteArray(Charsets.UTF_8)
        val encodedCalId = URLEncoder.encode(calendarId, "UTF-8")
        val existingRemoteId = event.googleEventId?.takeIf {
            it.isNotBlank() && !it.startsWith("provider:") && !it.startsWith("demo:")
        }

        if (existingRemoteId != null) {
            val encodedEventId = URLEncoder.encode(existingRemoteId, "UTF-8")
            val putUrl = "${AppConfig.GOOGLE_CALENDAR_API_BASE}/calendars/$encodedCalId/events/$encodedEventId"
            val putResult = executeRequest(method = "PUT", url = putUrl, accessToken = accessToken, body = payloadBytes)
            if (putResult != null) return putResult
            // null means 404/410 (deleted remotely) -> recreate via POST below
        }

        val postUrl = "${AppConfig.GOOGLE_CALENDAR_API_BASE}/calendars/$encodedCalId/events"
        return executeRequest(method = "POST", url = postUrl, accessToken = accessToken, body = payloadBytes)
            ?: throw ScanException.CalendarSync("Google Calendar API did not return an event ID.")
    }

    /** Deletes an event by ID from Google Calendar REST API v3 (treats 204/404/410 as deleted). */
    fun deleteEvent(
        accessToken: String,
        eventId: String,
        calendarId: String = "primary",
    ): Boolean {
        val encodedCalId = URLEncoder.encode(calendarId, "UTF-8")
        val encodedEventId = URLEncoder.encode(eventId, "UTF-8")
        val url = "${AppConfig.GOOGLE_CALENDAR_API_BASE}/calendars/$encodedCalId/events/$encodedEventId"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        return try {
            val code = conn.responseCode
            code in 200..299 || code == 404 || code == 410
        } finally {
            conn.disconnect()
        }
    }

    /** Returns remote event ID on 2xx, `null` on 404/410 during PUT, or throws on error. */
    private fun executeRequest(
        method: String,
        url: String,
        accessToken: String,
        body: ByteArray,
    ): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doInput = true
            doOutput = true
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setFixedLengthStreamingMode(body.size)
        }
        return try {
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            when {
                code in 200..299 -> {
                    val responseText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(responseText)
                    json.optString("id").takeIf { it.isNotBlank() }
                        ?: throw ScanException.CalendarSync("Missing event 'id' in Google Calendar API response.")
                }
                code == 401 -> {
                    throw SyncAuthExpiredException("Google Calendar access token expired (HTTP 401).")
                }
                method == "PUT" && (code == 404 || code == 410) -> null
                else -> {
                    val errText = runCatching {
                        conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    }.getOrDefault("")
                    throw ScanException.CalendarSync("Google Calendar API HTTP $code: ${errText.take(160)}")
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Direct synchronization via Android's `CalendarContract` provider, targeting the user's
 * synced Google Calendar account (`com.google`) on the device.
 */
internal object AndroidCalendarProviderSync {

    private const val GOOGLE_ACCOUNT_TYPE = "com.google"
    private const val CALENDAR_ID_CACHE_TTL_MS = 30_000L

    /**
     * Short-lived cache of the resolved target calendar so a batch sync of N events performs
     * one `Calendars` provider query instead of N (cleared automatically after 30 s).
     */
    private data class CachedCalendarId(val email: String?, val calendarId: Long, val resolvedAtMs: Long)

    @Volatile
    private var cachedCalendarId: CachedCalendarId? = null

    private fun resolveTargetCalendarId(context: Context, preferredGoogleEmail: String?): Long? {
        val now = System.currentTimeMillis()
        cachedCalendarId?.let { cached ->
            if (cached.email == preferredGoogleEmail && now - cached.resolvedAtMs < CALENDAR_ID_CACHE_TTL_MS) {
                return cached.calendarId
            }
        }
        return findTargetCalendarId(context, preferredGoogleEmail)?.also { id ->
            cachedCalendarId = CachedCalendarId(preferredGoogleEmail, id, now)
        }
    }

    fun upsertEvent(
        context: Context,
        event: EventEntity,
        preferredGoogleEmail: String?,
    ): Long {
        val resolver = context.contentResolver
        val calendarId = resolveTargetCalendarId(context, preferredGoogleEmail)
            ?: throw ScanException.CalendarSync(
                "Nie znaleziono zapisywalnego Kalendarza Google na tym urządzeniu. Dodaj konto Google w ustawieniach systemu.",
            )

        val allDay = event.time == null
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, event.title)
            put(CalendarContract.Events.EVENT_LOCATION, event.location)
            put(CalendarContract.Events.DESCRIPTION, event.description)
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)

            if (allDay) {
                // CalendarContract requires UTC midnight for ALL_DAY events
                val utcZone = TimeZone.getTimeZone("UTC")
                val startUtc = EventFormats.startMillis(event.date, null, utcZone)
                    ?: CalendarHelper.startMillis(event)
                val endUtc = EventFormats.endMillis(event.date, null, null, timeZone = utcZone)
                    ?: (startUtc + 24 * 60 * 60 * 1000L)
                put(CalendarContract.Events.DTSTART, startUtc)
                put(CalendarContract.Events.DTEND, endUtc)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
            } else {
                val localZone = TimeZone.getDefault()
                val startMs = EventFormats.startMillis(event.date, event.time, localZone)
                    ?: CalendarHelper.startMillis(event)
                val endMs = EventFormats.endMillis(
                    isoDate = event.date,
                    isoTime = event.time,
                    isoEndTime = event.endTime,
                    defaultDurationMs = AppConfig.DEFAULT_EVENT_DURATION_MS,
                    timeZone = localZone,
                ) ?: CalendarHelper.endMillis(event)
                put(CalendarContract.Events.DTSTART, startMs)
                put(CalendarContract.Events.DTEND, endMs)
                put(CalendarContract.Events.EVENT_TIMEZONE, localZone.id)
            }
        }

        val existingRowId = event.googleEventId
            ?.removePrefix("provider:")
            ?.toLongOrNull()

        if (existingRowId != null && existingRowId > 0L) {
            val updateUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingRowId)
            val updatedRows = runCatching { resolver.update(updateUri, values, null, null) }.getOrDefault(0)
            if (updatedRows > 0) return existingRowId
        }

        val insertedUri = resolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: throw ScanException.CalendarSync("Systemowy dostawca kalendarza odrzucił zapis wydarzenia.")
        return ContentUris.parseId(insertedUri)
    }

    /**
     * Picks the best writable calendar on the device:
     *  1. Primary Google Calendar matching [preferredGoogleEmail] (`account_type = com.google`)
     *  2. Any writable Google Calendar (`account_type = com.google`)
     *  3. Primary writable device calendar
     */
    private fun findTargetCalendarId(context: Context, preferredGoogleEmail: String?): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val selection = "${CalendarContract.Calendars.VISIBLE} = 1 AND " +
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}"

        data class CalRow(
            val id: Long,
            val accountName: String,
            val accountType: String,
            val isPrimary: Boolean,
        )

        val candidates = mutableListOf<CalRow>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            selection,
            null,
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
            val nameCol = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
            val typeCol = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)
            val primaryCol = cursor.getColumnIndex(CalendarContract.Calendars.IS_PRIMARY)

            while (cursor.moveToNext()) {
                candidates.add(
                    CalRow(
                        id = cursor.getLong(idCol),
                        accountName = cursor.getString(nameCol).orEmpty(),
                        accountType = cursor.getString(typeCol).orEmpty(),
                        isPrimary = primaryCol >= 0 && cursor.getInt(primaryCol) == 1,
                    ),
                )
            }
        }

        if (candidates.isEmpty()) return null

        val targetEmail = preferredGoogleEmail?.trim()?.lowercase()
        if (!targetEmail.isNullOrEmpty()) {
            candidates.firstOrNull {
                it.accountType == GOOGLE_ACCOUNT_TYPE &&
                    it.accountName.lowercase() == targetEmail &&
                    it.isPrimary
            }?.let { return it.id }

            candidates.firstOrNull {
                it.accountType == GOOGLE_ACCOUNT_TYPE &&
                    it.accountName.lowercase() == targetEmail
            }?.let { return it.id }
        }

        candidates.firstOrNull { it.accountType == GOOGLE_ACCOUNT_TYPE && it.isPrimary }?.let { return it.id }
        candidates.firstOrNull { it.accountType == GOOGLE_ACCOUNT_TYPE }?.let { return it.id }
        candidates.firstOrNull { it.isPrimary }?.let { return it.id }
        return candidates.first().id
    }
}
