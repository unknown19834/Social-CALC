package com.example.myapplication

import android.content.Context
import java.io.File
import java.util.Locale

/** How the app bounds stored event history: by maximum event count or by phone storage (MB). */
enum class HistoryLimitMode(val label: String) {
    EVENT_COUNT("Liczba wydarzeń"),
    STORAGE_MB("Pamięć (MB)"),
}

/** Snapshot of local phone storage used by the app and real (non-example) event count. */
data class StorageUsageInfo(
    val totalBytes: Long = 0L,
    val thumbnailsBytes: Long = 0L,
    val databaseBytes: Long = 0L,
    val logsAndXmlBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val realEventsCount: Int = 0,
) {
    val formattedTotal: String
        get() = HistoryRetentionManager.formatStorageSize(totalBytes)

    /** 0f..1f progress fraction for the active limit, or `null` when unlimited. */
    fun usageFraction(mode: HistoryLimitMode, maxEvents: Int, maxStorageMb: Int): Float? =
        when (mode) {
            HistoryLimitMode.EVENT_COUNT -> {
                if (maxEvents <= 0) {
                    null
                } else {
                    (realEventsCount.toFloat() / maxEvents.toFloat()).coerceIn(0f, 1f)
                }
            }
            HistoryLimitMode.STORAGE_MB -> {
                if (maxStorageMb <= 0) {
                    null
                } else {
                    val limitBytes = maxStorageMb.toLong() * HistoryRetentionManager.BYTES_PER_MB
                    (totalBytes.toFloat() / limitBytes.toFloat()).coerceIn(0f, 1f)
                }
            }
        }
}

/** Outcome of enforcing the configured history / storage limit. */
data class RetentionResult(
    val removedEventsCount: Int,
    val removedThumbnailPaths: List<String>,
    val freedHousekeepingBytes: Long,
    val storageAfter: StorageUsageInfo,
)

/**
 * Measures phone storage used by Social-CAL and enforces the user-configured retention policy:
 *  - **Event count limit** (e.g. 30 / 60 / 90 / unlimited): deletes the oldest recognised events
 *    (`ORDER BY created_at ASC, id ASC`) together with their local JPEG thumbnails.
 *  - **Phone storage limit** (e.g. 10 / 50 / 100 / 250 / 500 / 1000 MB): cleans temporary caches
 *    and orphaned files first, then deletes the oldest recognised events until total app storage
 *    drops within budget.
 *
 * Note: Automatic local history eviction NEVER deletes events from the user's Google Calendar.
 */
object HistoryRetentionManager {

    const val BYTES_PER_KB = 1024L
    const val BYTES_PER_MB = 1024L * 1024L
    private const val ESTIMATED_SQLITE_ROW_OVERHEAD_BYTES = 2_048L
    private const val MAX_STORAGE_EVICTION_BATCH = 25

    fun formatStorageSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < BYTES_PER_KB -> "$safe B"
            safe < BYTES_PER_MB -> "${(safe + 512L) / BYTES_PER_KB} KB"
            safe < 100L * BYTES_PER_MB -> String.format(Locale.US, "%.1f MB", safe.toDouble() / BYTES_PER_MB)
            else -> "${(safe + BYTES_PER_MB / 2L) / BYTES_PER_MB} MB"
        }
    }

    /** Recursively sums byte lengths of all regular files inside [target] (safe on missing files). */
    fun directorySizeBytes(target: File?): Long {
        if (target == null || !target.exists()) return 0L
        if (target.isFile) return target.length().coerceAtLeast(0L)
        var sum = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(target)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isFile) {
                    sum += child.length().coerceAtLeast(0L)
                } else if (child.isDirectory) {
                    stack.addLast(child)
                }
            }
        }
        return sum
    }

    /**
     * Deduplicates storage roots so nested directories (e.g. `filesDir/logs` inside `filesDir`)
     * are never counted twice.
     */
    internal fun deduplicateRoots(roots: List<File>): List<File> {
        val normalized = roots
            .filter { it.exists() }
            .map { file -> runCatching { file.canonicalFile }.getOrElse { file.absoluteFile } }
            .sortedBy { it.path.length }

        val accepted = ArrayList<File>(normalized.size)
        for (candidate in normalized) {
            val alreadyCovered = accepted.any { parent ->
                candidate.path == parent.path ||
                    candidate.path.startsWith(parent.path + File.separator)
            }
            if (!alreadyCovered) {
                accepted.add(candidate)
            }
        }
        return accepted
    }

    /**
     * Pure FIFO selector for [HistoryLimitMode.EVENT_COUNT]: given real events ordered oldest-first,
     * returns the oldest events that exceed [maxEvents] (`<= 0` means unlimited).
     */
    internal fun selectEventsOverCountLimit(
        oldestFirstRealEvents: List<EventEntity>,
        maxEvents: Int,
        protectedIds: Set<Long> = emptySet(),
    ): List<EventEntity> {
        if (maxEvents <= 0) return emptyList()
        val overflow = oldestFirstRealEvents.size - maxEvents
        if (overflow <= 0) return emptyList()
        return oldestFirstRealEvents
            .asSequence()
            .filter { !it.isExampleEvent && it.id !in protectedIds }
            .take(overflow)
            .toList()
    }

    /**
     * Pure FIFO selector for [HistoryLimitMode.STORAGE_MB]: given real events ordered oldest-first
     * and the current [excessBytes] over budget, picks the oldest events whose combined thumbnail
     * and estimated database row footprint covers [excessBytes] (at least 1 event).
     */
    internal fun selectEventsOverStorageBudget(
        oldestFirstRealEvents: List<EventEntity>,
        excessBytes: Long,
        protectedIds: Set<Long> = emptySet(),
        maxBatchSize: Int = MAX_STORAGE_EVICTION_BATCH,
        fileSizeProvider: (String) -> Long = { path ->
            runCatching { File(path).takeIf { it.isFile }?.length() ?: 0L }.getOrDefault(0L)
        },
    ): List<EventEntity> {
        if (excessBytes <= 0L) return emptyList()
        val picked = ArrayList<EventEntity>()
        var accumulatedBytes = 0L
        for (event in oldestFirstRealEvents) {
            if (event.isExampleEvent || event.id in protectedIds) continue
            picked.add(event)
            val thumbBytes = event.thumbnailPath
                ?.takeIf { it.isNotBlank() }
                ?.let(fileSizeProvider)
                ?.coerceAtLeast(0L)
                ?: 0L
            val textChars = event.title.length + event.location.length + event.description.length
            val estimatedEventBytes = thumbBytes + ESTIMATED_SQLITE_ROW_OVERHEAD_BYTES + (textChars * 2L)
            accumulatedBytes += estimatedEventBytes
            if (accumulatedBytes >= excessBytes || picked.size >= maxBatchSize) {
                break
            }
        }
        return picked
    }

    /** Measures all app-owned directories on internal & app-specific external storage. */
    fun measureStorage(context: Context, realEventsCount: Int = 0): StorageUsageInfo {
        val appCtx = context.applicationContext
        val filesDir = appCtx.filesDir
        val thumbnailsDir = File(filesDir, "thumbnails")
        val geminiXmlDir = File(filesDir, "gemini_xml")
        val internalLogsDir = File(filesDir, "logs")
        val dbDir = appCtx.getDatabasePath(EventDatabase.DB_NAME).parentFile
        val cacheDir = appCtx.cacheDir
        val externalFilesDir = runCatching { appCtx.getExternalFilesDir(null) }.getOrNull()
        val externalCacheDir = runCatching { appCtx.externalCacheDir }.getOrNull()
        val sharedPrefsDir = File(appCtx.applicationInfo.dataDir, "shared_prefs")

        val roots = deduplicateRoots(
            listOfNotNull(
                filesDir,
                dbDir,
                cacheDir,
                externalFilesDir,
                externalCacheDir,
                sharedPrefsDir,
            ),
        )
        val totalBytes = roots.sumOf(::directorySizeBytes)
        val thumbnailsBytes = directorySizeBytes(thumbnailsDir)
        val databaseBytes = directorySizeBytes(dbDir)
        val cacheBytes = directorySizeBytes(cacheDir) + directorySizeBytes(externalCacheDir)
        val logsAndXmlBytes = directorySizeBytes(geminiXmlDir) +
            directorySizeBytes(internalLogsDir) +
            directorySizeBytes(externalFilesDir)

        return StorageUsageInfo(
            totalBytes = totalBytes,
            thumbnailsBytes = thumbnailsBytes,
            databaseBytes = databaseBytes,
            logsAndXmlBytes = logsAndXmlBytes,
            cacheBytes = cacheBytes,
            realEventsCount = realEventsCount,
        )
    }

    /**
     * Enforces the active limit from [settings] (`EVENT_COUNT` or `STORAGE_MB`).
     * Must be called on a background I/O dispatcher.
     */
    suspend fun enforceLimits(
        context: Context,
        dao: EventDao,
        settings: AppSettings,
        protectedIds: Set<Long> = emptySet(),
    ): RetentionResult {
        val appCtx = context.applicationContext
        return when (settings.historyLimitMode) {
            HistoryLimitMode.EVENT_COUNT -> enforceCountLimit(
                context = appCtx,
                dao = dao,
                maxEvents = settings.maxHistoryEvents,
                protectedIds = protectedIds,
            )
            HistoryLimitMode.STORAGE_MB -> enforceStorageLimit(
                context = appCtx,
                dao = dao,
                maxStorageMb = settings.maxStorageMb,
                protectedIds = protectedIds,
            )
        }
    }

    private suspend fun enforceCountLimit(
        context: Context,
        dao: EventDao,
        maxEvents: Int,
        protectedIds: Set<Long>,
    ): RetentionResult {
        val oldestFirst = dao.getAllRealEventsOldestFirst()
        val toRemove = selectEventsOverCountLimit(
            oldestFirstRealEvents = oldestFirst,
            maxEvents = maxEvents,
            protectedIds = protectedIds,
        )

        val removedPaths = ArrayList<String>(toRemove.size)
        if (toRemove.isNotEmpty()) {
            dao.deleteEventsByIds(toRemove.map { it.id })
            for (event in toRemove) {
                event.thumbnailPath?.takeIf { it.isNotBlank() }?.let { path ->
                    removedPaths.add(path)
                    runCatching { File(path).delete() }
                }
            }
            val orphanBytes = cleanupOrphanedThumbnails(context, dao)
            compactDatabase(context, vacuum = false)
            DebugLog.info(
                "RETENTION",
                "Event count limit ($maxEvents): removed ${toRemove.size} oldest event(s) (orphanClean=${orphanBytes}B)",
            )
        }

        val remainingCount = dao.countRealEvents().toInt()
        val after = measureStorage(context, realEventsCount = remainingCount)
        return RetentionResult(
            removedEventsCount = toRemove.size,
            removedThumbnailPaths = removedPaths,
            freedHousekeepingBytes = 0L,
            storageAfter = after,
        )
    }

    private suspend fun enforceStorageLimit(
        context: Context,
        dao: EventDao,
        maxStorageMb: Int,
        protectedIds: Set<Long>,
    ): RetentionResult {
        val initialCount = dao.countRealEvents().toInt()
        val initialUsage = measureStorage(context, realEventsCount = initialCount)
        if (maxStorageMb <= 0) {
            return RetentionResult(
                removedEventsCount = 0,
                removedThumbnailPaths = emptyList(),
                freedHousekeepingBytes = 0L,
                storageAfter = initialUsage,
            )
        }

        val limitBytes = maxStorageMb.toLong() * BYTES_PER_MB
        if (initialUsage.totalBytes <= limitBytes) {
            return RetentionResult(
                removedEventsCount = 0,
                removedThumbnailPaths = emptyList(),
                freedHousekeepingBytes = 0L,
                storageAfter = initialUsage,
            )
        }

        var freedHousekeeping = 0L

        // 1. Non-destructive cleanup first: temporary caches + orphaned thumbnails
        freedHousekeeping += clearDirectoryChildren(context.cacheDir)
        freedHousekeeping += clearDirectoryChildren(runCatching { context.externalCacheDir }.getOrNull())
        freedHousekeeping += cleanupOrphanedThumbnails(context, dao)

        var currentBytes = measureStorage(context, realEventsCount = initialCount).totalBytes

        // 2. If still over budget, trim archived Gemini XML copies (keeping latest_gemini_event.xml)
        //    and rotated previous debug log (keeping active social_cal_debug.log intact)
        if (currentBytes > limitBytes) {
            freedHousekeeping += trimXmlArchivesToBudget(
                xmlDir = File(context.filesDir, "gemini_xml"),
                bytesNeeded = currentBytes - limitBytes,
            )
            currentBytes = measureStorage(context, realEventsCount = initialCount).totalBytes
        }
        if (currentBytes > limitBytes) {
            val prevLog = DebugLog.getLogFile()?.parentFile?.let { File(it, "social_cal_debug.prev.log") }
            if (prevLog != null && prevLog.isFile) {
                val len = prevLog.length()
                if (runCatching { prevLog.delete() }.getOrDefault(false)) {
                    freedHousekeeping += len
                }
            }
            compactDatabase(context, vacuum = true)
            currentBytes = measureStorage(context, realEventsCount = initialCount).totalBytes
        }

        // 3. Evict oldest recognised events until total app storage fits within limitBytes
        var removedCount = 0
        val removedPaths = ArrayList<String>()

        while (currentBytes > limitBytes) {
            val candidates = dao.getAllRealEventsOldestFirst()
            val batch = selectEventsOverStorageBudget(
                oldestFirstRealEvents = candidates,
                excessBytes = currentBytes - limitBytes,
                protectedIds = protectedIds,
            )
            if (batch.isEmpty()) break

            dao.deleteEventsByIds(batch.map { it.id })
            removedCount += batch.size
            for (event in batch) {
                event.thumbnailPath?.takeIf { it.isNotBlank() }?.let { path ->
                    removedPaths.add(path)
                    runCatching { File(path).delete() }
                }
            }

            compactDatabase(context, vacuum = true)
            val updatedBytes = measureStorage(context).totalBytes
            val remainingEvictable = candidates.count { !it.isExampleEvent && it.id !in protectedIds } - batch.size
            currentBytes = updatedBytes
            if (remainingEvictable <= 0) {
                break
            }
        }

        val finalCount = dao.countRealEvents().toInt()
        val finalUsage = measureStorage(context, realEventsCount = finalCount)
        if (removedCount > 0 || freedHousekeeping > 0L) {
            DebugLog.info(
                "RETENTION",
                "Storage limit (${maxStorageMb} MB): removed $removedCount oldest event(s), " +
                    "housekeeping=${formatStorageSize(freedHousekeeping)}, usage=${finalUsage.formattedTotal}",
            )
        }

        return RetentionResult(
            removedEventsCount = removedCount,
            removedThumbnailPaths = removedPaths,
            freedHousekeepingBytes = freedHousekeeping,
            storageAfter = finalUsage,
        )
    }

    private suspend fun cleanupOrphanedThumbnails(context: Context, dao: EventDao): Long {
        val dir = File(context.filesDir, "thumbnails")
        val files = dir.listFiles() ?: return 0L
        if (files.isEmpty()) return 0L
        val activePaths = dao.getAll()
            .mapNotNullTo(HashSet()) { it.thumbnailPath?.takeIf(String::isNotBlank) }
        var freed = 0L
        for (file in files) {
            if (file.isFile && file.absolutePath !in activePaths) {
                val len = file.length().coerceAtLeast(0L)
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    freed += len
                }
            }
        }
        return freed
    }

    private fun clearDirectoryChildren(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        val children = dir.listFiles() ?: return 0L
        var freed = 0L
        for (child in children) {
            freed += deleteRecursivelyCountingBytes(child)
        }
        return freed
    }

    private fun deleteRecursivelyCountingBytes(target: File): Long {
        var freed = 0L
        if (target.isDirectory) {
            target.listFiles()?.forEach { child ->
                freed += deleteRecursivelyCountingBytes(child)
            }
        } else if (target.isFile) {
            val len = target.length().coerceAtLeast(0L)
            if (runCatching { target.delete() }.getOrDefault(false)) {
                freed += len
            }
            return freed
        }
        runCatching { target.delete() }
        return freed
    }

    private fun trimXmlArchivesToBudget(xmlDir: File, bytesNeeded: Long): Long {
        if (!xmlDir.isDirectory || bytesNeeded <= 0L) return 0L
        val archives = xmlDir.listFiles { file ->
            file.isFile && file.name.startsWith("gemini_") && file.name.endsWith(".xml")
        } ?: return 0L
        if (archives.isEmpty()) return 0L
        archives.sortBy { it.lastModified() } // oldest archive first
        var freed = 0L
        for (archive in archives) {
            val len = archive.length().coerceAtLeast(0L)
            if (runCatching { archive.delete() }.getOrDefault(false)) {
                freed += len
                if (freed >= bytesNeeded) break
            }
        }
        return freed
    }

    private fun compactDatabase(context: Context, vacuum: Boolean) {
        runCatching {
            val sqlDb = EventDatabase.get(context).openHelper.writableDatabase
            if (!sqlDb.inTransaction()) {
                sqlDb.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
                if (vacuum) {
                    sqlDb.execSQL("VACUUM")
                }
            }
        }
    }
}
