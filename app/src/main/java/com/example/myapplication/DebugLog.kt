package com.example.myapplication

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Central diagnostic & debug logger for every step of the app.
 *
 *  - **Logcat**: filter with `tag:EventScanner`
 *  - **On screen**: recent compact lines are shown by `DebugOverlay`
 *  - **Persistent file**: automatically appends full timestamped logs, HTTP headers/bodies,
 *    and exception stack traces to `Android/data/<pkg>/files/logs/social_cal_debug.log`
 *    (plus `last_error.log` snapshot on every `[FAIL]`), and can be exported to `.txt`
 *    directly from the Error screen or Settings.
 */
object DebugLog {

    const val OK = "[OK]"
    const val INFO = "[INFO]"
    const val WARN = "[WARN]"
    const val FAIL = "[FAIL]"

    private const val MAX_OVERLAY_LINES = 60
    private const val MAX_MEMORY_ENTRIES = 250
    private const val MAX_LOG_FILE_BYTES = 2L * 1024L * 1024L // 2 MB per rotated file
    private const val LOG_FILE_NAME = "social_cal_debug.log"
    private const val PREV_LOG_FILE_NAME = "social_cal_debug.prev.log"
    private const val LAST_ERROR_FILE_NAME = "last_error.log"

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _logFilePath = MutableStateFlow<String?>(null)
    val logFilePath: StateFlow<String?> = _logFilePath.asStateFlow()

    private val _lastErrorDetails = MutableStateFlow<String?>(null)
    val lastErrorDetails: StateFlow<String?> = _lastErrorDetails.asStateFlow()

    /**
     * Current size of the persistent log file in bytes. Updated on the background writer thread
     * after every batch, so the UI never has to call `File.length()` on the main thread.
     */
    private val _logSizeBytes = MutableStateFlow(0L)
    val logSizeBytes: StateFlow<Long> = _logSizeBytes.asStateFlow()

    private val fileLock = Any()
    private val memoryEntries = ArrayDeque<String>(MAX_MEMORY_ENTRIES)

    /** Entries waiting to be appended to disk; drained in batches with a single file open. */
    private val pendingDiskEntries = ConcurrentLinkedQueue<String>()
    private val drainScheduled = AtomicBoolean(false)
    private val errorSnapshotPending = AtomicBoolean(false)

    @Volatile
    private var activeLogFile: File? = null

    @Volatile
    private var lastErrorFile: File? = null

    @Volatile
    private var initialized = false

    private val writerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SocialCal-DebugLogWriter").apply { isDaemon = true }
    }

    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    /**
     * Initializes automatic file logging in `<externalFilesDir>/logs/social_cal_debug.log`
     * (falling back to `<filesDir>/logs/social_cal_debug.log`) and installs a crash hook.
     */
    fun init(context: Context) {
        if (initialized && activeLogFile != null) return
        val appCtx = context.applicationContext
        val logDir = runCatching {
            appCtx.getExternalFilesDir("logs") ?: File(appCtx.filesDir, "logs")
        }.getOrElse {
            File(appCtx.filesDir, "logs")
        }.apply { mkdirs() }

        val mainFile = File(logDir, LOG_FILE_NAME)
        val errFile = File(logDir, LAST_ERROR_FILE_NAME)
        activeLogFile = mainFile
        lastErrorFile = errFile
        _logFilePath.value = mainFile.absolutePath
        initialized = true

        installUncaughtExceptionHook()

        val sessionHeader = buildString {
            appendLine("========================================================================")
            appendLine("SESSION START: ${formatNow()}")
            appendLine("App: Social-CAL (${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME}, debug=${BuildConfig.DEBUG})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Default Gemini Model: ${AppConfig.GEMINI_MODEL} | API Base: ${AppConfig.GEMINI_API_BASE}")
            appendLine("Log File: ${mainFile.absolutePath}")
            append("========================================================================")
        }
        enqueueDiskWrite(entryText = sessionHeader, isError = false, synchronous = false)
    }

    /** Test helper allowing JVM unit tests to direct `DebugLog` writes to a temporary file. */
    internal fun configureLogFileForTest(file: File?) {
        flushPendingWrites()
        synchronized(fileLock) {
            activeLogFile = file
            lastErrorFile = file?.parentFile?.let { File(it, LAST_ERROR_FILE_NAME) }
            _logFilePath.value = file?.absolutePath
            initialized = file != null
        }
    }

    fun getLogFile(): File? = activeLogFile

    fun ok(step: String, message: String, details: String? = null) =
        write(OK, step, message, error = null, details = details)

    fun info(step: String, message: String, details: String? = null) =
        write(INFO, step, message, error = null, details = details)

    fun warn(step: String, message: String, error: Throwable? = null, details: String? = null) =
        write(WARN, step, message, error = error, details = details)

    fun fail(step: String, message: String, error: Throwable? = null, details: String? = null) =
        write(FAIL, step, message, error = error, details = details)

    fun clear() {
        _lines.value = emptyList()
        _lastErrorDetails.value = null
        synchronized(fileLock) {
            memoryEntries.clear()
        }
    }

    /** Clears both the in-memory log buffer and the persistent log files on disk. */
    fun clearAllLogs() {
        clear()
        flushPendingWrites()
        synchronized(fileLock) {
            runCatching { activeLogFile?.writeText("", Charsets.UTF_8) }
            runCatching {
                activeLogFile?.parentFile?.let { File(it, PREV_LOG_FILE_NAME) }?.delete()
            }
            runCatching { lastErrorFile?.delete() }
            _logSizeBytes.value = 0L
        }
        info("LOG", "Debug log file cleared by user")
    }

    /** Flushes queued disk writes and returns the complete diagnostic log text (up to [maxChars]). */
    fun readFullLogText(maxChars: Int = 512_000): String {
        flushPendingWrites()
        synchronized(fileLock) {
            val mainFile = activeLogFile
            if (mainFile != null && mainFile.exists() && mainFile.length() > 0L) {
                val prevFile = mainFile.parentFile?.let { File(it, PREV_LOG_FILE_NAME) }
                val combined = buildString {
                    if (prevFile != null && prevFile.exists() && prevFile.length() > 0L) {
                        append(readTailChars(prevFile, maxChars / 3))
                        appendLine()
                    }
                    append(readTailChars(mainFile, maxChars))
                }
                if (combined.isNotBlank()) {
                    return if (combined.length > maxChars) combined.takeLast(maxChars) else combined
                }
            }
            return memoryEntries.joinToString(separator = "\n")
        }
    }

    /** Waits briefly for all queued background log writes to reach disk. */
    fun flushPendingWrites() {
        runCatching {
            writerExecutor.submit {}.get(2, TimeUnit.SECONDS)
        }
    }

    private fun write(
        level: String,
        step: String,
        message: String,
        error: Throwable?,
        details: String?,
    ) {
        val compactLine = "$level [$step] $message"
        val timestamp = formatNow()
        val threadName = Thread.currentThread().name

        try {
            when (level) {
                FAIL -> Log.e(AppConfig.LOG_TAG, compactLine, error)
                WARN -> Log.w(AppConfig.LOG_TAG, compactLine, error)
                else -> Log.d(AppConfig.LOG_TAG, compactLine)
            }
            if (!details.isNullOrBlank()) {
                Log.d(AppConfig.LOG_TAG, "[$step DETAILS]\n$details")
            }
        } catch (_: RuntimeException) {
            // Plain JVM unit tests: android.util.Log is not available -> print instead.
            println("$timestamp $compactLine" + (error?.let { "  ($it)" } ?: ""))
        }

        val fullEntry = formatFullEntry(
            timestamp = timestamp,
            threadName = threadName,
            level = level,
            step = step,
            message = message,
            details = details,
            error = error,
        )

        synchronized(fileLock) {
            if (memoryEntries.size >= MAX_MEMORY_ENTRIES) {
                memoryEntries.removeFirst()
            }
            memoryEntries.addLast(fullEntry)
        }

        if (level == FAIL) {
            _lastErrorDetails.value = fullEntry
        }

        _lines.update { current ->
            val dropCount = (current.size + 1 - MAX_OVERLAY_LINES).coerceAtLeast(0)
            ArrayList<String>(current.size - dropCount + 1).apply {
                for (i in dropCount until current.size) add(current[i])
                add(compactLine)
            }
        }

        enqueueDiskWrite(entryText = fullEntry, isError = (level == FAIL), synchronous = false)
    }

    private fun formatFullEntry(
        timestamp: String,
        threadName: String,
        level: String,
        step: String,
        message: String,
        details: String?,
        error: Throwable?,
    ): String = buildString {
        append(timestamp)
        append(" [")
        append(threadName)
        append("] ")
        append(level)
        append(" [")
        append(step)
        append("] ")
        append(message)

        if (!details.isNullOrBlank()) {
            appendLine()
            details.trimEnd().lineSequence().forEach { line ->
                append("    | ")
                appendLine(line)
            }
        }

        if (error != null) {
            if (details.isNullOrBlank()) appendLine()
            error.stackTraceToString().trimEnd().lineSequence().forEach { traceLine ->
                append("    ! ")
                appendLine(traceLine)
            }
        }
    }.trimEnd()

    /**
     * Queues [entryText] for disk. Entries are coalesced: a single background task drains every
     * queued entry with one `FileOutputStream` open/close (instead of one per log line), which
     * matters during HTTP retries where dozens of large entries are logged in quick succession.
     */
    private fun enqueueDiskWrite(entryText: String, isError: Boolean, synchronous: Boolean) {
        if (activeLogFile == null) return
        pendingDiskEntries.add(entryText)
        if (isError) errorSnapshotPending.set(true)

        if (synchronous) {
            drainPendingDiskEntries()
        } else if (drainScheduled.compareAndSet(false, true)) {
            val scheduled = runCatching { writerExecutor.execute(::drainPendingDiskEntries) }.isSuccess
            if (!scheduled) drainScheduled.set(false)
        }
    }

    private fun drainPendingDiskEntries() {
        // Reset before polling: entries added after this point schedule a new drain (never lost).
        drainScheduled.set(false)
        synchronized(fileLock) {
            val file = activeLogFile
            if (file == null) {
                pendingDiskEntries.clear()
                return
            }
            try {
                if (pendingDiskEntries.isNotEmpty()) {
                    file.parentFile?.mkdirs()
                    rotateIfNeededLocked(file)
                    FileOutputStream(file, true).bufferedWriter(Charsets.UTF_8).use { writer ->
                        while (true) {
                            val next = pendingDiskEntries.poll() ?: break
                            writer.write(next)
                            writer.newLine()
                        }
                    }
                }
                if (errorSnapshotPending.getAndSet(false)) {
                    lastErrorFile?.let { errFile ->
                        val recentTail = memoryEntries.takeLast(25).joinToString("\n")
                        errFile.writeText(recentTail + "\n", Charsets.UTF_8)
                    }
                }
                _logSizeBytes.value = file.length()
            } catch (_: Exception) {
                // Never crash the app due to logging I/O issues.
            }
        }
    }

    private fun rotateIfNeededLocked(file: File) {
        if (!file.exists() || file.length() < MAX_LOG_FILE_BYTES) return
        val prev = File(file.parentFile, PREV_LOG_FILE_NAME)
        runCatching {
            if (prev.exists()) prev.delete()
            file.renameTo(prev)
        }
    }

    /**
     * Reads only the tail of [file] via [RandomAccessFile] seek instead of loading the whole
     * (up to 2 MB) file into memory and discarding most of it.
     */
    private fun readTailChars(file: File, maxChars: Int): String =
        runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                // UTF-8 log text is mostly ASCII; 2 bytes/char budget covers Polish diacritics.
                val maxBytes = (maxChars.toLong() * 2L).coerceAtMost(length)
                val start = length - maxBytes
                val buffer = ByteArray(maxBytes.toInt())
                raf.seek(start)
                raf.readFully(buffer)
                var text = String(buffer, Charsets.UTF_8)
                if (start > 0L) {
                    // Drop the (possibly cut mid-character) first partial line.
                    val firstNewline = text.indexOf('\n')
                    if (firstNewline in 0 until text.length - 1) text = text.substring(firstNewline + 1)
                }
                if (text.length > maxChars) text.takeLast(maxChars) else text
            }
        }.getOrDefault("")

    private fun installUncaughtExceptionHook() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is DebugLogUncaughtHandler) return
        Thread.setDefaultUncaughtExceptionHandler(DebugLogUncaughtHandler(previous))
    }

    private class DebugLogUncaughtHandler(
        private val delegate: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            runCatching {
                val crashEntry = formatFullEntry(
                    timestamp = formatNow(),
                    threadName = thread.name,
                    level = FAIL,
                    step = "CRASH",
                    message = "Uncaught exception: ${throwable.javaClass.name}: ${throwable.message}",
                    details = null,
                    error = throwable,
                )
                enqueueDiskWrite(entryText = crashEntry, isError = true, synchronous = true)
            }
            delegate?.uncaughtException(thread, throwable)
        }
    }

    private fun formatNow(): String =
        timestampFormat.get()?.format(Date()) ?: Date().toString()
}
