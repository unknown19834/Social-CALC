package com.example.myapplication

import android.content.Context
import kotlinx.coroutines.delay

/**
 * ============================================================================
 *  LLM / GEMINI CONNECTION POINT
 * ============================================================================
 *
 * Anything that turns a poster photo into event XML or JSON implements this interface.
 * By default [ExtractorFactory.create] uses [GeminiEventExtractor], which sends the
 * compressed JPEG photo + [GeminiConfig.buildRecognitionXmlPrompt] to Google Gemini
 * and returns a UTF-8 `.xml` document parsed by [EventXmlParser].
 *
 * [MockEventExtractor] is kept for unit tests and offline developer testing in Settings.
 */
interface EventExtractor {
    /** Shown in logs and on the Wrap up / Settings screen. */
    val name: String

    /** If true, the pipeline checks the internet connection first. */
    val requiresNetwork: Boolean

    /** Returns the RAW text answer of the model (`.xml` from Gemini, or JSON/XML in tests). */
    suspend fun extractJson(jpeg: ByteArray): String
}

/**
 * Switches dynamically between real [GeminiEventExtractor] (default) and offline
 * [MockEventExtractor] when the developer explicitly enables offline mock mode in Settings
 * or simulates prototype errors via [AppConfig.SIMULATED_ERROR].
 */
class ConfigurableEventExtractor(
    private val geminiExtractor: GeminiEventExtractor,
    private val mockExtractor: MockEventExtractor,
    private val useMockProvider: () -> Boolean = { false },
    private val onXmlReceived: ((String) -> Unit)? = null,
) : EventExtractor {

    private val active: EventExtractor
        get() = if (useMockProvider() || AppConfig.SIMULATED_ERROR != SimulatedError.NONE) {
            mockExtractor
        } else {
            geminiExtractor
        }

    override val name: String
        get() = active.name

    override val requiresNetwork: Boolean
        get() = active.requiresNetwork

    override suspend fun extractJson(jpeg: ByteArray): String {
        val delegate = active
        val result = delegate.extractJson(jpeg)
        if (delegate === mockExtractor && EventPayloadParser.looksLikeXml(result)) {
            runCatching { onXmlReceived?.invoke(result) }
        }
        return result
    }
}

/** The single place that decides which extractor the app uses. */
object ExtractorFactory {

    fun create(
        context: Context? = null,
        settings: AppSettings? = null,
        onXmlReceived: ((String) -> Unit)? = null,
    ): EventExtractor {
        val gemini = GeminiEventExtractor(
            apiKeyProvider = { GeminiConfig.resolveApiKey(settings?.geminiApiKey.orEmpty()) },
            modelProvider = { settings?.geminiModel ?: AppConfig.GEMINI_MODEL },
            transport = HttpUrlConnectionGeminiTransport(appContext = context?.applicationContext),
            onXmlReceived = onXmlReceived,
            onModelResolved = { resolvedModel -> settings?.updateGeminiModel(resolvedModel) },
        )
        val mock = MockEventExtractor()
        return ConfigurableEventExtractor(
            geminiExtractor = gemini,
            mockExtractor = mock,
            useMockProvider = { settings?.useMockExtractor == true },
            onXmlReceived = onXmlReceived,
        )
    }
}

/** Legacy JSON prompt preserved for compatibility. */
const val EXTRACTION_PROMPT = """
You read photos of posters, flyers and notice boards (also handwriting).
Find the event and answer ONLY with one JSON object, no markdown, no comments:
{"title": string, "date": "yyyy-MM-dd", "time": "HH:mm" or null, "location": string, "description": string}
Resolve relative dates (e.g. "next Friday") using today's date. If there is no year, use the nearest future date.
"description" = one short sentence in English.
"""

/** Static XML prompt template compatible with [EventXmlParser] (for dynamic date-aware prompt see [GeminiConfig.buildRecognitionXmlPrompt]). */
const val EXTRACTION_XML_PROMPT = """
You read photos of posters, flyers and notice boards (also handwriting).
Extract the recognised event(s) and answer ONLY with valid UTF-8 XML matching this schema:
<?xml version="1.0" encoding="UTF-8"?>
<events recognized="true">
  <event>
    <title>Event title</title>
    <date>yyyy-MM-dd</date>
    <time>HH:mm or empty for all-day</time>
    <endTime>HH:mm or empty</endTime>
    <location>Venue or address</location>
    <description>Short summary</description>
  </event>
</events>
Resolve relative dates using today's date. If no year is printed, pick the nearest future date.
"""

/**
 * Offline / test extractor. Returns [MockData.DEFAULT_LLM_RESPONSE_XML] (when
 * [AppConfig.USE_XML_MOCK_RESPONSE] is true) or [MockData.DEFAULT_LLM_RESPONSE_JSON],
 * or simulates errors when [AppConfig.SIMULATED_ERROR] is set.
 */
class MockEventExtractor(
    private val simulatedError: SimulatedError = AppConfig.SIMULATED_ERROR,
    private val delayMs: Long = AppConfig.MOCK_PROCESSING_DELAY_MS,
    private val response: String = if (AppConfig.USE_XML_MOCK_RESPONSE) {
        MockData.DEFAULT_LLM_RESPONSE_XML
    } else {
        MockData.DEFAULT_LLM_RESPONSE_JSON
    },
) : EventExtractor {

    override val name: String = "MockEventExtractor (.xml)"
    override val requiresNetwork: Boolean = false

    override suspend fun extractJson(jpeg: ByteArray): String {
        DebugLog.info("EXTRACT", "MOCK: offline test mode, returning sample XML/JSON (simulatedError=$simulatedError)")
        delay(delayMs)
        return when (simulatedError) {
            SimulatedError.LLM_FAILURE ->
                throw ScanException.Llm("Simulated: model API returned HTTP 500.")
            SimulatedError.LLM_TIMEOUT ->
                throw ScanException.Timeout(AppConfig.EXTRACTOR_TIMEOUT_MS)
            SimulatedError.INVALID_JSON ->
                "Sorry, I could not read this poster."
            SimulatedError.MISSING_TITLE ->
                """{"title": "", "date": "2025-07-06", "time": "19:00", "location": "", "description": ""}"""
            SimulatedError.INVALID_DATE ->
                """{"title": "Bus Drivers Link Up", "date": "next sunday", "time": "19:00"}"""
            else -> response
        }
    }
}
