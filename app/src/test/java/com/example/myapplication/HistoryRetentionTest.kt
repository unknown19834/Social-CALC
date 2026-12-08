package com.example.myapplication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HistoryRetentionTest {

    @Test
    fun settingsPresets_includeAllRequestedEventCountsAndStorageMbOptions() {
        assertEquals(
            listOf(30, 60, 90, AppSettings.UNLIMITED_HISTORY),
            AppSettings.EVENT_COUNT_LIMIT_OPTIONS,
        )
        assertEquals(
            listOf(10, 50, 100, 250, 500, 1000),
            AppSettings.STORAGE_MB_LIMIT_OPTIONS,
        )
    }

    @Test
    fun countLimit_unlimitedRemovesNothing() {
        val events = (1L..120L).map { idx ->
            EventEntity(id = idx, title = "Event $idx", date = "2026-12-10", createdAt = idx * 1000L)
        }
        val toRemove = HistoryRetentionManager.selectEventsOverCountLimit(
            oldestFirstRealEvents = events,
            maxEvents = AppSettings.UNLIMITED_HISTORY,
        )
        assertTrue(toRemove.isEmpty())
    }

    @Test
    fun countLimit_overflowRemovesExactOldestEvents() {
        val events = (1L..35L).map { idx ->
            EventEntity(id = idx, title = "Event $idx", date = "2026-12-10", createdAt = idx * 1000L)
        }
        val toRemove = HistoryRetentionManager.selectEventsOverCountLimit(
            oldestFirstRealEvents = events,
            maxEvents = 30,
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), toRemove.map { it.id })
    }

    @Test
    fun countLimit_protectsNewlyAddedIdsAndSkipsDebugExamples() {
        val events = listOf(
            EventEntity(id = 1, title = "Example", date = "2027-01-06", createdAt = 100L, sourceFormat = EventEntity.SOURCE_EXAMPLE),
            EventEntity(id = 2, title = "Protected", date = "2026-12-01", createdAt = 200L),
            EventEntity(id = 3, title = "Oldest Evictable", date = "2026-12-02", createdAt = 300L),
            EventEntity(id = 4, title = "Middle", date = "2026-12-03", createdAt = 400L),
            EventEntity(id = 5, title = "Newest", date = "2026-12-04", createdAt = 500L),
        )
        val realOnly = events.filter { !it.isExampleEvent } // 4 real events
        val toRemove = HistoryRetentionManager.selectEventsOverCountLimit(
            oldestFirstRealEvents = realOnly,
            maxEvents = 3,
            protectedIds = setOf(2L),
        )
        assertEquals(listOf(3L), toRemove.map { it.id })
    }

    @Test
    fun storageBudget_evictsOldestEventsUntilExcessBytesCovered() {
        val fakeSizes = mapOf(
            "/tmp/t1.jpg" to 400_000L,
            "/tmp/t2.jpg" to 400_000L,
            "/tmp/t3.jpg" to 400_000L,
            "/tmp/t4.jpg" to 400_000L,
        )
        val events = listOf(
            EventEntity(id = 10, title = "E1", date = "2026-12-01", thumbnailPath = "/tmp/t1.jpg", createdAt = 1000L),
            EventEntity(id = 11, title = "E2", date = "2026-12-02", thumbnailPath = "/tmp/t2.jpg", createdAt = 2000L),
            EventEntity(id = 12, title = "E3", date = "2026-12-03", thumbnailPath = "/tmp/t3.jpg", createdAt = 3000L),
            EventEntity(id = 13, title = "E4", date = "2026-12-04", thumbnailPath = "/tmp/t4.jpg", createdAt = 4000L),
        )

        // Need to free ~700 KB -> oldest two events (10 and 11) cover ~804 KB, leaving 12 & 13 intact
        val evicted = HistoryRetentionManager.selectEventsOverStorageBudget(
            oldestFirstRealEvents = events,
            excessBytes = 700_000L,
            fileSizeProvider = { fakeSizes[it] ?: 0L },
        )
        assertEquals(listOf(10L, 11L), evicted.map { it.id })
    }

    @Test
    fun directorySizeAndRootDeduplication_doNotDoubleCountNestedFolders() {
        val rootDir = Files.createTempDirectory("social_cal_storage_test_").toFile()
        try {
            val subDir = File(rootDir, "thumbnails").apply { mkdirs() }
            File(rootDir, "events.db").writeBytes(ByteArray(4096))
            File(subDir, "thumb_1.jpg").writeBytes(ByteArray(2048))

            val deduped = HistoryRetentionManager.deduplicateRoots(listOf(subDir, rootDir))
            assertEquals(1, deduped.size)
            assertEquals(6144L, deduped.sumOf(HistoryRetentionManager::directorySizeBytes))
        } finally {
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun formatStorageSize_andUsageFraction_formatCleanly() {
        assertEquals("512 B", HistoryRetentionManager.formatStorageSize(512L))
        assertEquals("256 KB", HistoryRetentionManager.formatStorageSize(256L * 1024L))
        assertEquals("12.5 MB", HistoryRetentionManager.formatStorageSize((12.5 * 1024 * 1024).toLong()))
        assertEquals("250 MB", HistoryRetentionManager.formatStorageSize(250L * 1024L * 1024L))

        val usage = StorageUsageInfo(
            totalBytes = 25L * HistoryRetentionManager.BYTES_PER_MB,
            realEventsCount = 15,
        )
        assertNull(usage.usageFraction(HistoryLimitMode.EVENT_COUNT, maxEvents = 0, maxStorageMb = 100))
        assertEquals(0.5f, usage.usageFraction(HistoryLimitMode.EVENT_COUNT, maxEvents = 30, maxStorageMb = 100)!!, 0.001f)
        assertEquals(0.5f, usage.usageFraction(HistoryLimitMode.STORAGE_MB, maxEvents = 30, maxStorageMb = 50)!!, 0.001f)
    }
}
