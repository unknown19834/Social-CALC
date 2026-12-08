package com.example.myapplication

/**
 * ============================================================================
 *  PROTOTYPE CONFIGURATION – the one place to tweak how the MVP behaves.
 * ============================================================================
 *
 *  Logcat filter for all debug messages:  tag:EventScanner
 */
object AppConfig {

    /** Logcat tag used by [DebugLog]. */
    const val LOG_TAG = "EventScanner"

    /** Shows the last few pipeline debug lines on screen (black strip). */
    const val SHOW_DEBUG_OVERLAY = true

    /**
     * TEMPORARY: orange "DEBUG: test error" button on the camera screen.
     * Each tap shows the next error type on the Error screen. Set to false to hide it.
     */
    const val SHOW_DEBUG_ERROR_BUTTON = true

    /**
     * Force an error to test the Error screen and exception handling.
     * Set back to [SimulatedError.NONE] for the normal "happy path".
     */
    val SIMULATED_ERROR: SimulatedError = SimulatedError.NONE

    /** How long the fake LLM "thinks" – keeps the Loading screen visible. */
    const val MOCK_PROCESSING_DELAY_MS = 1_500L

    /** Max time we wait for the extractor (LLM) before throwing E_TIMEOUT (`0L` = no time limit). */
    const val EXTRACTOR_TIMEOUT_MS = 0L

    /** Local pre-compression before upload (see docs: "Przetwarzanie lokalne"). */
    const val IMAGE_MAX_DIMENSION_PX = 1280
    const val IMAGE_JPEG_QUALITY = 80

    /** Size of thumbnails stored for the Event History screen. */
    const val THUMBNAIL_MAX_DIMENSION_PX = 240

    /** Default event length passed to the calendar when the poster has a start time. */
    const val DEFAULT_EVENT_DURATION_MS = 2 * 60 * 60 * 1000L

    /**
     * Default state for built-in example events ([SeedData]).
     * `false` -> app starts with a clean event list for real Gemini AI testing; example events
     *            can be toggled ON/OFF anytime via the debug button in Settings.
     */
    const val SHOW_EXAMPLE_EVENTS_DEFAULT = false

    /**
     * Legacy helper flag: when `true`, wipes the database on every start and refills [SeedData].
     * Keep `false` during normal use so real scanned events are preserved.
     */
    const val RESEED_DATABASE_ON_START = false

    /**
     * Optional override for the Google Cloud OAuth 2.0 Web Client ID (type "Web application").
     * Preferred: set `GOOGLE_WEB_CLIENT_ID=...` in `local.properties` (kept out of git).
     *
     * When set, "Sign in with Google" uses Credential Manager OAuth + Google Calendar API tokens.
     * When blank, "Sign in with Google" uses Android's native Google Account Picker so users can
     * still sign in with their real device Google account immediately.
     */
    const val GOOGLE_WEB_CLIENT_ID = ""

    /** OAuth scope requested via AuthorizationClient so Gemini/app can write to Google Calendar. */
    const val GOOGLE_CALENDAR_SCOPE = "https://www.googleapis.com/auth/calendar.events"

    /** Google Calendar REST API v3 base URL for direct event synchronization. */
    const val GOOGLE_CALENDAR_API_BASE = "https://www.googleapis.com/calendar/v3"

    /**
     * Optional override for the Gemini Developer API key (Google AI Studio).
     * Preferred: set `GEMINI_API_KEY=...` in `local.properties` (kept out of git)
     * OR paste the key directly in the in-app Settings ("Ustawienia") screen.
     */
    const val GEMINI_API_KEY = ""

    /** Multimodal Gemini model used to recognize event posters and output `.xml`. */
    const val GEMINI_MODEL = "gemini-3.8-flash"

    /** Ordered fallback multimodal models tried automatically on HTTP 404 or 503 high-demand spikes. */
    val GEMINI_FALLBACK_MODELS = listOf(
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-3.1-flash-lite",
        "gemini-4-hydrogen",
    )

    /** Gemini Developer REST API v1beta base URL. */
    const val GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta"

    /**
     * true  -> MockEventExtractor returns Gemini-compatible XML (`MockData.DEFAULT_LLM_RESPONSE_XML`)
     * false -> MockEventExtractor returns legacy JSON (`MockData.DEFAULT_LLM_RESPONSE_JSON`)
     */
    const val USE_XML_MOCK_RESPONSE = true

    /** Default state for automatic Google Calendar sync after scanning or importing `.xml`. */
    const val AUTO_SYNC_GOOGLE_CALENDAR_DEFAULT = true

    /** Default event history count limit (`0` = unlimited; options: 30, 60, 90, or unlimited). */
    const val DEFAULT_MAX_HISTORY_EVENTS = 0

    /** Default phone storage limit in MB when storage-based retention is selected. */
    const val DEFAULT_MAX_STORAGE_MB = 100

    /** Shows a secondary demo account option (useful on emulators with no Google account added). */
    const val ALLOW_DEMO_GOOGLE_SIGN_IN = true
}

/** Errors that can be simulated without a real LLM / API. */
enum class SimulatedError {
    NONE,
    NO_NETWORK,        // -> E_NO_NETWORK
    LLM_FAILURE,       // -> E_LLM        (e.g. HTTP 500 from the model API)
    LLM_TIMEOUT,       // -> E_TIMEOUT    (model does not answer in EXTRACTOR_TIMEOUT_MS)
    INVALID_JSON,      // -> E_PARSE      (model answered with prose instead of JSON)
    MISSING_TITLE,     // -> E_VALIDATION (JSON ok, but required field empty)
    INVALID_DATE,      // -> E_VALIDATION (date not in yyyy-MM-dd)
    NO_CALENDAR_APP,   // -> E_CALENDAR   (no app can handle ACTION_INSERT)
}
