package com.example.myapplication

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** App color theme preference: follow Android system setting, or force Light / Dark. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Jasny"),
    DARK("Ciemny"),
}

/**
 * User settings: Gemini API key & offline mock switch, theme mode, Google Calendar auto-sync,
 * history retention / phone storage limits, text size (50 / 100 / 150 %), vibration,
 * and debug HUD visibility. Stored in SharedPreferences.
 */
class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var themeMode by mutableStateOf(loadThemeMode())
        private set

    var textScale by mutableFloatStateOf(prefs.getFloat(KEY_TEXT_SCALE, 1f))
        private set

    var vibrationEnabled by mutableStateOf(prefs.getBoolean(KEY_VIBRATION, true))
        private set

    /** Automatically sync newly scanned or `.xml`-imported events with Google Calendar. */
    var autoSyncCalendar by mutableStateOf(
        prefs.getBoolean(KEY_AUTO_SYNC_CALENDAR, AppConfig.AUTO_SYNC_GOOGLE_CALENDAR_DEFAULT),
    )
        private set

    /** Epoch millis of the last successful Google Calendar sync (0 = never). */
    var lastCalendarSyncMillis by mutableLongStateOf(prefs.getLong(KEY_LAST_CALENDAR_SYNC, 0L))
        private set

    /** Active history retention policy: limit by event count or by phone storage (MB). */
    var historyLimitMode by mutableStateOf(loadHistoryLimitMode())
        private set

    /** Maximum number of real events stored in app history (`0` = [UNLIMITED_HISTORY]). */
    var maxHistoryEvents by mutableIntStateOf(
        prefs.getInt(KEY_MAX_HISTORY_EVENTS, AppConfig.DEFAULT_MAX_HISTORY_EVENTS).coerceAtLeast(0),
    )
        private set

    /** Maximum phone storage in MB allowed when [historyLimitMode] is [HistoryLimitMode.STORAGE_MB]. */
    var maxStorageMb by mutableIntStateOf(
        prefs.getInt(KEY_MAX_STORAGE_MB, AppConfig.DEFAULT_MAX_STORAGE_MB).coerceAtLeast(1),
    )
        private set

    /** Optional Gemini API key entered directly in the Settings UI (overrides local.properties when non-blank). */
    var geminiApiKey by mutableStateOf(prefs.getString(KEY_GEMINI_API_KEY, "").orEmpty())
        private set

    /** Active multimodal Gemini model ID (auto-migrates retired 2.5 defaults to [AppConfig.GEMINI_MODEL]). */
    var geminiModel by mutableStateOf(loadGeminiModel())
        private set

    /** Developer toggle: when true, bypasses live Gemini network call and returns offline sample `.xml`. */
    var useMockExtractor by mutableStateOf(prefs.getBoolean(KEY_USE_MOCK_EXTRACTOR, false))
        private set

    var showDebugOverlay by mutableStateOf(prefs.getBoolean(KEY_SHOW_DEBUG_OVERLAY, AppConfig.SHOW_DEBUG_OVERLAY))
        private set

    var showDebugErrorButton by mutableStateOf(
        prefs.getBoolean(KEY_SHOW_DEBUG_ERROR_BUTTON, AppConfig.SHOW_DEBUG_ERROR_BUTTON),
    )
        private set

    /** Developer toggle: shows/inserts built-in example events ([SeedData]) when enabled (`false` by default). */
    var showExampleEvents by mutableStateOf(
        prefs.getBoolean(KEY_SHOW_EXAMPLE_EVENTS, AppConfig.SHOW_EXAMPLE_EVENTS_DEFAULT),
    )
        private set

    /** Internal one-time migration flag so pre-existing SeedData rows from older builds are cleaned up. */
    val legacySeedCleaned: Boolean
        get() = prefs.getBoolean(KEY_LEGACY_SEED_CLEANED, false)

    private fun loadThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    private fun loadHistoryLimitMode(): HistoryLimitMode {
        val raw = prefs.getString(KEY_HISTORY_LIMIT_MODE, HistoryLimitMode.EVENT_COUNT.name)
        return HistoryLimitMode.entries.firstOrNull { it.name == raw } ?: HistoryLimitMode.EVENT_COUNT
    }

    private fun loadGeminiModel(): String {
        val stored = prefs.getString(KEY_GEMINI_MODEL, null)?.trim().orEmpty()
        if (stored.isEmpty() || stored.startsWith("gemini-2.5") || stored.startsWith("gemini-2.0") || stored.startsWith("gemini-1.")) {
            return AppConfig.GEMINI_MODEL
        }
        return stored
    }

    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
        DebugLog.info("SETTINGS", "Theme mode set to ${mode.name}")
    }

    fun updateTextScale(scale: Float) {
        textScale = scale
        prefs.edit { putFloat(KEY_TEXT_SCALE, scale) }
        DebugLog.info("SETTINGS", "Text size set to ${(scale * 100).toInt()}%")
    }

    fun updateVibration(enabled: Boolean) {
        vibrationEnabled = enabled
        prefs.edit { putBoolean(KEY_VIBRATION, enabled) }
        DebugLog.info("SETTINGS", "Vibration ${if (enabled) "ON" else "OFF"}")
    }

    fun updateAutoSyncCalendar(enabled: Boolean) {
        autoSyncCalendar = enabled
        prefs.edit { putBoolean(KEY_AUTO_SYNC_CALENDAR, enabled) }
        DebugLog.info("SETTINGS", "Google Calendar auto-sync ${if (enabled) "ON" else "OFF"}")
    }

    fun recordCalendarSync(timestampMillis: Long = System.currentTimeMillis()) {
        lastCalendarSyncMillis = timestampMillis
        prefs.edit { putLong(KEY_LAST_CALENDAR_SYNC, timestampMillis) }
    }

    fun updateHistoryLimitMode(mode: HistoryLimitMode) {
        historyLimitMode = mode
        prefs.edit { putString(KEY_HISTORY_LIMIT_MODE, mode.name) }
        DebugLog.info("SETTINGS", "History limit mode set to ${mode.name}")
    }

    fun updateMaxHistoryEvents(limit: Int) {
        val normalized = limit.coerceAtLeast(UNLIMITED_HISTORY)
        maxHistoryEvents = normalized
        prefs.edit { putInt(KEY_MAX_HISTORY_EVENTS, normalized) }
        DebugLog.info(
            "SETTINGS",
            "Max history events set to ${if (normalized == UNLIMITED_HISTORY) "UNLIMITED" else normalized}",
        )
    }

    fun updateMaxStorageMb(limitMb: Int) {
        val normalized = limitMb.coerceAtLeast(1)
        maxStorageMb = normalized
        prefs.edit { putInt(KEY_MAX_STORAGE_MB, normalized) }
        DebugLog.info("SETTINGS", "Max app storage set to $normalized MB")
    }

    fun updateGeminiApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        geminiApiKey = trimmed
        prefs.edit { putString(KEY_GEMINI_API_KEY, trimmed) }
        DebugLog.info("SETTINGS", "Gemini API key ${if (trimmed.isNotEmpty()) "saved" else "cleared"}")
    }

    fun updateGeminiModel(model: String) {
        val normalized = model.trim().removePrefix("models/").ifEmpty { AppConfig.GEMINI_MODEL }
        if (geminiModel == normalized) return
        geminiModel = normalized
        prefs.edit { putString(KEY_GEMINI_MODEL, normalized) }
        DebugLog.info("SETTINGS", "Gemini model set to $normalized")
    }

    fun updateUseMockExtractor(enabled: Boolean) {
        useMockExtractor = enabled
        prefs.edit { putBoolean(KEY_USE_MOCK_EXTRACTOR, enabled) }
        DebugLog.info("SETTINGS", "Offline Mock XML extractor ${if (enabled) "ENABLED" else "DISABLED (using Gemini AI)"}")
    }

    fun updateShowDebugOverlay(enabled: Boolean) {
        showDebugOverlay = enabled
        prefs.edit { putBoolean(KEY_SHOW_DEBUG_OVERLAY, enabled) }
        DebugLog.info("SETTINGS", "Debug console ${if (enabled) "SHOWN" else "HIDDEN"}")
    }

    fun updateShowDebugErrorButton(enabled: Boolean) {
        showDebugErrorButton = enabled
        prefs.edit { putBoolean(KEY_SHOW_DEBUG_ERROR_BUTTON, enabled) }
        DebugLog.info("SETTINGS", "Debug error button ${if (enabled) "SHOWN" else "HIDDEN"}")
    }

    fun updateShowExampleEvents(enabled: Boolean) {
        showExampleEvents = enabled
        prefs.edit { putBoolean(KEY_SHOW_EXAMPLE_EVENTS, enabled) }
        DebugLog.info("SETTINGS", "Example events (debug) ${if (enabled) "ENABLED" else "DISABLED"}")
    }

    fun markLegacySeedCleaned() {
        prefs.edit { putBoolean(KEY_LEGACY_SEED_CLEANED, true) }
    }

    companion object {
        private const val PREFS_NAME = "app_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_TEXT_SCALE = "text_scale"
        private const val KEY_VIBRATION = "vibration"
        private const val KEY_AUTO_SYNC_CALENDAR = "auto_sync_calendar"
        private const val KEY_LAST_CALENDAR_SYNC = "last_calendar_sync"
        private const val KEY_HISTORY_LIMIT_MODE = "history_limit_mode"
        private const val KEY_MAX_HISTORY_EVENTS = "max_history_events"
        private const val KEY_MAX_STORAGE_MB = "max_storage_mb"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_USE_MOCK_EXTRACTOR = "use_mock_extractor"
        private const val KEY_SHOW_DEBUG_OVERLAY = "show_debug_overlay"
        private const val KEY_SHOW_DEBUG_ERROR_BUTTON = "show_debug_error_button"
        private const val KEY_SHOW_EXAMPLE_EVENTS = "show_example_events"
        private const val KEY_LEGACY_SEED_CLEANED = "legacy_seed_cleaned"

        const val UNLIMITED_HISTORY = 0

        val EVENT_COUNT_LIMIT_OPTIONS = listOf(30, 60, 90, UNLIMITED_HISTORY)
        val STORAGE_MB_LIMIT_OPTIONS = listOf(10, 50, 100, 250, 500, 1000)

        val TEXT_SCALES = listOf(0.5f, 1.0f, 1.5f)

        val GEMINI_MODEL_OPTIONS = listOf(
            "gemini-3.8-flash" to "3.8 Flash",
            "gemini-4-hydrogen" to "4 Hydrogen",
            "gemini-3.6-flash" to "3.6 Flash",
            "gemini-3.5-flash-lite" to "3.5 Lite",
        )
    }
}

/** Short vibrations as feedback (no sounds in the prototype). */
object Haptics {

    enum class Kind { TAP, SUCCESS, ERROR }

    fun vibrate(context: Context, enabled: Boolean, kind: Kind) {
        if (!enabled) return
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = when (kind) {
                    Kind.TAP -> VibrationEffect.createOneShot(30L, VibrationEffect.DEFAULT_AMPLITUDE)
                    Kind.SUCCESS -> VibrationEffect.createOneShot(120L, VibrationEffect.DEFAULT_AMPLITUDE)
                    Kind.ERROR -> VibrationEffect.createWaveform(longArrayOf(0L, 80L, 80L, 80L), -1)
                }
                vibrator.vibrate(effect)
            } else {
                vibrateLegacy(vibrator, kind)
            }
        } catch (e: SecurityException) {
            DebugLog.warn("HAPTICS", "Vibration not allowed: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateLegacy(vibrator: Vibrator, kind: Kind) {
        when (kind) {
            Kind.TAP -> vibrator.vibrate(30L)
            Kind.SUCCESS -> vibrator.vibrate(120L)
            Kind.ERROR -> vibrator.vibrate(longArrayOf(0L, 80L, 80L, 80L), -1)
        }
    }

    @Suppress("DEPRECATION")
    private fun getVibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
}
