package com.example.myapplication

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException
import kotlin.io.encoding.Base64

/** Resolves the active Gemini API key and constructs context-aware XML prompts. */
object GeminiConfig {

    /**
     * Priority order for the Gemini API key:
     *  1. Key entered by the user at runtime in Settings (`AppSettings.geminiApiKey`)
     *  2. `AppConfig.GEMINI_API_KEY`
     *  3. `BuildConfig.GEMINI_API_KEY` (loaded from `local.properties` or env `GEMINI_API_KEY`)
     */
    fun resolveApiKey(settingsApiKey: String = ""): String {
        val fromSettings = settingsApiKey.trim()
        if (fromSettings.isNotEmpty()) return fromSettings
        val fromConfig = AppConfig.GEMINI_API_KEY.trim()
        if (fromConfig.isNotEmpty()) return fromConfig
        return BuildConfig.GEMINI_API_KEY.trim()
    }

    fun isConfigured(settingsApiKey: String = ""): Boolean {
        val key = resolveApiKey(settingsApiKey)
        return key.isNotBlank() && !key.startsWith("YOUR_")
    }

    /** System instruction ensuring Gemini acts strictly as an XML event recognizer. */
    const val SYSTEM_INSTRUCTION = """
You are an expert multimodal event-recognition assistant inside the Social-CAL Android app.
Your task is to inspect an input photo (poster, flyer, concert banner, ticket, conference schedule, social media screenshot, notice board, or handwritten note), recognize what is on the photo, extract structured calendar event details, and respond ONLY with raw, well-formed UTF-8 XML.
Never wrap the output in markdown fences or add explanations outside the XML document.
"""

    /**
     * Builds the multimodal user prompt sent alongside the JPEG photo, anchored to [now]
     * so relative expressions ("jutro", "w najbliższą sobotę", "next Friday", missing year)
     * resolve to exact `yyyy-MM-dd` dates.
     */
    fun buildRecognitionXmlPrompt(now: Date = Date()): String {
        // Reuses thread-local cached formatters from EventFormats (no per-call SimpleDateFormat allocation)
        val todayIso = EventFormats.format(EventFormats.ISO_DATE, now)
        val weekday = EventFormats.format("EEEE", now)
        return """
Today's reference date is $todayIso ($weekday).

1. Carefully examine what is visible on the attached photo (printed text, stylized typography, Polish or foreign dates/times, venue names, handwritten notes, or digital screens).
2. If you recognize one or more events on the photo, return ONLY valid UTF-8 XML in this exact schema:
<?xml version="1.0" encoding="UTF-8"?>
<events recognized="true">
  <event>
    <title>Concise event title from the photo</title>
    <date>yyyy-MM-dd</date>
    <time>HH:mm</time>
    <endTime>HH:mm</endTime>
    <location>Venue name, city, or street address (or empty if not shown)</location>
    <description>1-2 short sentences describing what is on the photo / event details (in the language of the poster)</description>
  </event>
</events>

Rules for fields:
- <title>: required, never empty when recognized="true".
- <date>: required, strict ISO format yyyy-MM-dd. Resolve relative dates using today ($todayIso). If no year is printed on the poster, choose the nearest upcoming occurrence on or after $todayIso.
- <time>: 24-hour format HH:mm (e.g. 19:30). Leave <time/> empty if it is an all-day event or no start time is given.
- <endTime>: 24-hour format HH:mm if an end time is visible, otherwise omit or leave empty.
- Escape XML special characters (&amp;, &lt;, &gt;, &quot;, &apos;).

3. If the photo does NOT contain any recognizable event, poster, invitation, or date:
<?xml version="1.0" encoding="UTF-8"?>
<events recognized="false">
  <error>Na zdjęciu nie rozpoznano plakatu ani danych wydarzenia.</error>
</events>
""".trimIndent()
    }
}

/** HTTP response wrapper for Gemini REST calls (includes status, timing, headers, and raw body). */
data class GeminiHttpResponse(
    val statusCode: Int,
    val body: String,
    val statusMessage: String = "",
    val headers: Map<String, String> = emptyMap(),
    val durationMs: Long = 0L,
)

/** Transport abstraction for calling the Gemini REST API. */
fun interface GeminiTransport {
    fun postGenerateContent(url: String, apiKey: String, requestJson: String): GeminiHttpResponse

    /** Optional `models.list` discovery used only when all static model candidates return 404. */
    fun getModels(url: String, apiKey: String): GeminiHttpResponse =
        GeminiHttpResponse(statusCode = 404, body = "")
}

/**
 * Default `HttpURLConnection` transport using `x-goog-api-key` header (keeps key out of URLs).
 *
 * Includes multi-network DNS/connection failover: if the default Wi-Fi network fails DNS lookup
 * (`UnknownHostException` / `EAI_NODATA`) while mobile data (`LTE`/`5G`) or another validated
 * network is available on the device, automatically retries on that validated Android [Network].
 */
class HttpUrlConnectionGeminiTransport(
    private val appContext: Context? = null,
    private val connectTimeoutMs: Int = 0,
    private val readTimeoutMs: Int = 0,
) : GeminiTransport {

    override fun postGenerateContent(url: String, apiKey: String, requestJson: String): GeminiHttpResponse {
        val payloadBytes = requestJson.toByteArray(Charsets.UTF_8)
        return executeWithAlternateNetworkFallback(url) { conn ->
            conn.requestMethod = "POST"
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.doInput = true
            conn.doOutput = true
            conn.setRequestProperty("x-goog-api-key", apiKey)
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("Accept", "application/json")
            // Stream the (~200-300 KB) body directly instead of HttpURLConnection buffering a full copy in memory
            conn.setFixedLengthStreamingMode(payloadBytes.size)
            conn.outputStream.use { out -> out.write(payloadBytes) }
        }
    }

    override fun getModels(url: String, apiKey: String): GeminiHttpResponse {
        return executeWithAlternateNetworkFallback(url) { conn ->
            conn.requestMethod = "GET"
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.doInput = true
            conn.setRequestProperty("x-goog-api-key", apiKey)
            conn.setRequestProperty("Accept", "application/json")
        }
    }

    private fun executeWithAlternateNetworkFallback(
        url: String,
        prepareAndSend: (HttpURLConnection) -> Unit,
    ): GeminiHttpResponse {
        val parsedUrl = URL(url)
        val primaryError: IOException = try {
            return runConnection(parsedUrl.openConnection() as HttpURLConnection, prepareAndSend)
        } catch (e: UnknownHostException) {
            e
        } catch (e: ConnectException) {
            e
        } catch (e: NoRouteToHostException) {
            e
        }

        // If default network (e.g. weak Wi-Fi) lost DNS or route, try any other validated network (e.g. LTE/5G)
        val altNetworks = findAlternateInternetNetworks()
        for ((netLabel, network) in altNetworks) {
            try {
                DebugLog.warn(
                    step = "GEMINI_NET",
                    message = "Default network failed (${primaryError.javaClass.simpleName}); retrying via $netLabel",
                )
                val altConn = network.openConnection(parsedUrl) as HttpURLConnection
                return runConnection(altConn, prepareAndSend)
            } catch (altErr: IOException) {
                DebugLog.warn(
                    step = "GEMINI_NET",
                    message = "Alternate network $netLabel also failed: ${altErr.javaClass.simpleName}: ${altErr.message}",
                )
            }
        }

        throw primaryError
    }

    private fun runConnection(
        conn: HttpURLConnection,
        prepareAndSend: (HttpURLConnection) -> Unit,
    ): GeminiHttpResponse {
        val startNanos = System.nanoTime()
        return try {
            prepareAndSend(conn)
            val code = conn.responseCode
            val statusMsg = runCatching { conn.responseMessage.orEmpty() }.getOrDefault("")
            val headers = extractHeaders(conn)
            val stream = if ((code in 200..299)) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            GeminiHttpResponse(
                statusCode = code,
                body = body,
                statusMessage = statusMsg,
                headers = headers,
                durationMs = elapsedMs,
            )
        } finally {
            conn.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun findAlternateInternetNetworks(): List<Pair<String, Network>> {
        val ctx = appContext ?: return emptyList()
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return emptyList()
        val active = runCatching { cm.activeNetwork }.getOrNull()
        val all = runCatching { cm.allNetworks }.getOrNull() ?: return emptyList()

        val candidates = mutableListOf<Triple<Int, String, Network>>()
        for (net in all) {
            if (net == null) continue
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val isDifferentFromActive = (net != active)

            // Prioritize: different network + validated + cellular (bypasses broken router DNS)
            var priority = 0
            if (isDifferentFromActive) priority += 100
            if (validated) priority += 50
            if (isCellular) priority += 25
            val label = buildString {
                when {
                    isCellular -> append("CELLULAR")
                    isWifi -> append("WIFI")
                    else -> append("NET")
                }
                if (validated) append("+VALIDATED")
            }
            if (isDifferentFromActive || validated) {
                candidates += Triple(priority, label, net)
            }
        }
        return candidates
            .sortedByDescending { it.first }
            .map { it.second to it.third }
    }

    private fun extractHeaders(conn: HttpURLConnection): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val rawHeaders = runCatching { conn.headerFields }.getOrNull() ?: return result
        for ((key, values) in rawHeaders) {
            if (key.isNullOrBlank() || values.isNullOrEmpty()) continue
            result[key] = values.asSequence().filterNotNull().joinToString("; ")
        }
        return result
    }
}

/**
 * ============================================================================
 *  REAL GEMINI MULTIMODAL EXTRACTOR (Photo + Prompt -> `.xml` Event Data)
 * ============================================================================
 *
 * Sends the compressed poster JPEG + [GeminiConfig.buildRecognitionXmlPrompt] to the
 * Google Gemini API (`gemini-3.8-flash` by default, using low-latency `thinkingConfig`
 * to avoid deep-reasoning queue congestion) and returns a UTF-8 `.xml` document.
 *
 * Automatically handles:
 *  - **HTTP `503` / `502` / `504` / `429` high-demand spikes**: immediately rotates across
 *    unloaded fallback models (`gemini-3.5-flash-lite`, `gemini-3.6-flash`, etc.), with a
 *    backoff second pass if every model is busy.
 *  - **Transient network / DNS drops** (`UnknownHostException`, Wi-Fi <-> LTE handoff,
 *    `SocketException`): retries automatically with backoff instead of aborting the scan.
 *  - **HTTP `404` retired models**: switches to Google's suggested replacement or `models.list`.
 */
class GeminiEventExtractor(
    private val apiKeyProvider: () -> String = { GeminiConfig.resolveApiKey() },
    private val modelProvider: () -> String = { AppConfig.GEMINI_MODEL },
    private val fallbackModels: List<String> = AppConfig.GEMINI_FALLBACK_MODELS,
    private val promptProvider: () -> String = { GeminiConfig.buildRecognitionXmlPrompt() },
    private val transport: GeminiTransport = HttpUrlConnectionGeminiTransport(),
    private val retryDelayMs: Long = 1_500L,
    private val maxTransientNetworkRetries: Int = 3,
    private val onXmlReceived: ((String) -> Unit)? = null,
    private val onModelResolved: ((String) -> Unit)? = null,
) : EventExtractor {

    @Volatile
    private var lastConfiguredModel: String? = null

    @Volatile
    private var cachedWorkingModel: String? = null

    override val name: String
        get() {
            val configured = normalizeModelId(modelProvider())
            val active = if (lastConfiguredModel == configured) {
                cachedWorkingModel ?: configured
            } else {
                configured
            }
            return "Gemini ($active)"
        }

    override val requiresNetwork: Boolean = true

    override suspend fun extractJson(jpeg: ByteArray): String {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty() || apiKey.startsWith("YOUR_")) {
            throw ScanException.Llm(
                "Brak klucza Gemini API. Wklej klucz GEMINI_API_KEY w zakładce Ustawienia lub w pliku local.properties.",
            )
        }

        val configuredModel = normalizeModelId(modelProvider())
        if (lastConfiguredModel != configuredModel) {
            lastConfiguredModel = configuredModel
            cachedWorkingModel = null
        }

        val initialModel = cachedWorkingModel ?: configuredModel
        val prompt = promptProvider()
        val maskedKey = maskApiKey(apiKey)

        val distinctModelOrder = buildList {
            add(initialModel)
            fallbackModels.asSequence()
                .map(::normalizeModelId)
                .filter { it.isNotEmpty() && it != initialModel }
                .forEach { add(it) }
        }

        val attemptedModels = linkedSetOf<String>()
        val overloadedModelsFirstPass = mutableListOf<String>()
        val modelsWithoutThinkingRetry = mutableSetOf<String>()
        val candidateQueue = ArrayDeque<String>(distinctModelOrder)

        // The JPEG is Base64-encoded exactly once per scan (off the UI thread so the scan-beam
        // animation never stutters), and the serialized request JSON is cached per thinking level.
        val base64Image = withContext(Dispatchers.Default) { Base64.encode(jpeg) }
        val requestJsonByThinkingLevel = HashMap<String, String>(4)

        var secondOverloadPassQueued = false
        var dynamicDiscoveryDone = false
        var saw404OnConfiguredModel = false
        var transientNetworkErrors = 0
        var lastResponse: GeminiHttpResponse? = null
        var activeModel = initialModel
        var attemptNumber = 0

        while (candidateQueue.isNotEmpty()) {
            val candidate = candidateQueue.removeFirst()
            activeModel = candidate
            attemptedModels.add(candidate)
            attemptNumber++

            val useThinkingCfg = candidate !in modelsWithoutThinkingRetry
            val effectiveThinkingLevel = if (useThinkingCfg) recommendedThinkingLevel(candidate) else null
            val cacheKey = effectiveThinkingLevel ?: NO_THINKING_KEY
            val requestJson = requestJsonByThinkingLevel[cacheKey] ?: withContext(Dispatchers.Default) {
                buildRequestBodyFromBase64(
                    base64Image = base64Image,
                    prompt = prompt,
                    thinkingLevel = effectiveThinkingLevel,
                ).toString()
            }.also { requestJsonByThinkingLevel[cacheKey] = it }

            val encodedModel = encodeModelPathSegment(candidate)
            val endpoint = "${AppConfig.GEMINI_API_BASE}/models/$encodedModel:generateContent"
            val thinkingTag = effectiveThinkingLevel ?: "DEFAULT"

            DebugLog.info(
                step = "GEMINI_HTTP",
                message = "Attempt #$attemptNumber -> POST $candidate [thinking=$thinkingTag] (jpeg=${jpeg.size / 1024} KB)",
                details = buildString {
                    appendLine("Endpoint: $endpoint")
                    appendLine("Model: $candidate (configured=$configuredModel, thinking=$thinkingTag)")
                    appendLine("API Key: $maskedKey (len=${apiKey.length})")
                    appendLine("JPEG bytes: ${jpeg.size} | JSON chars: ${requestJson.length}")
                },
            )

            val callStartMs = System.currentTimeMillis()
            val response = try {
                withContext(Dispatchers.IO) {
                    transport.postGenerateContent(
                        url = endpoint,
                        apiKey = apiKey,
                        requestJson = requestJson,
                    )
                }
            } catch (e: SocketTimeoutException) {
                val elapsed = System.currentTimeMillis() - callStartMs
                DebugLog.fail(
                    step = "GEMINI_HTTP",
                    message = "SocketTimeoutException after $elapsed ms on model $candidate",
                    error = e,
                    details = "Endpoint: $endpoint\nElapsed: $elapsed ms",
                )
                throw ScanException.Timeout(AppConfig.EXTRACTOR_TIMEOUT_MS)
            } catch (e: IOException) {
                val elapsed = System.currentTimeMillis() - callStartMs
                val isTransientNet = isTransientNetworkError(e)
                if (isTransientNet && transientNetworkErrors < maxTransientNetworkRetries) {
                    transientNetworkErrors++
                    val waitMs = retryDelayMs * transientNetworkErrors
                    DebugLog.warn(
                        step = "GEMINI_HTTP",
                        message = "Transient network/DNS error (${e.javaClass.simpleName}) after $elapsed ms -> retry #$transientNetworkErrors/$maxTransientNetworkRetries in $waitMs ms",
                        error = e,
                        details = "Endpoint: $endpoint\nElapsed: $elapsed ms\nError: ${e.javaClass.name}: ${e.message}",
                    )
                    if (waitMs > 0L) delay(waitMs)
                    candidateQueue.addFirst(candidate)
                    continue
                }

                DebugLog.fail(
                    step = "GEMINI_HTTP",
                    message = "IOException after $elapsed ms on model $candidate: ${e.javaClass.simpleName}: ${e.message}",
                    error = e,
                    details = "Endpoint: $endpoint\nElapsed: $elapsed ms\nRetries exhausted: $transientNetworkErrors",
                )
                throw mapNetworkIoException(candidate, e)
            }

            // Network succeeded -> reset consecutive network blip counter
            transientNetworkErrors = 0
            lastResponse = response

            val diagDetails = formatHttpDiagnosticDetails(
                attempt = attemptNumber,
                model = candidate,
                endpoint = endpoint,
                response = response,
            )

            if (response.statusCode in 200..299) {
                DebugLog.ok(
                    step = "GEMINI_HTTP",
                    message = "HTTP ${response.statusCode} OK from $candidate in ${response.durationMs} ms",
                    details = diagDetails,
                )
                break
            }

            // If a custom/older model rejected `thinkingConfig` with HTTP 400, retry once without it
            if (response.statusCode == 400 &&
                useThinkingCfg &&
                response.body.contains("thinking", ignoreCase = true) &&
                modelsWithoutThinkingRetry.add(candidate)
            ) {
                DebugLog.warn(
                    step = "GEMINI_HTTP",
                    message = "Model $candidate rejected thinkingConfig (400) -> retrying without thinkingConfig",
                    details = diagDetails,
                )
                candidateQueue.addFirst(candidate)
                continue
            }

            // --- Handle HTTP 404 (retired / restricted model)
            if (response.statusCode == 404) {
                if (candidate == configuredModel) saw404OnConfiguredModel = true
                val suggested = extractSuggestedReplacementModel(response.body, failedModel = candidate)
                if (suggested != null && suggested !in attemptedModels && suggested !in candidateQueue) {
                    DebugLog.warn(
                        step = "GEMINI_HTTP",
                        message = "HTTP 404 on $candidate -> retrying Google's suggested model '$suggested'",
                        details = diagDetails,
                    )
                    candidateQueue.addFirst(suggested)
                    continue
                }

                if (candidateQueue.isEmpty() && !dynamicDiscoveryDone) {
                    dynamicDiscoveryDone = true
                    discoverFallbackModels(apiKey, attemptedModels).forEach { discovered ->
                        if (discovered !in attemptedModels) candidateQueue.addLast(discovered)
                    }
                }

                if (candidateQueue.isNotEmpty()) {
                    DebugLog.warn(
                        step = "GEMINI_HTTP",
                        message = "HTTP 404 on $candidate -> falling back to '${candidateQueue.first()}'",
                        details = diagDetails,
                    )
                    continue
                }
            }

            // --- Handle HTTP 503 / 502 / 504 / 429 (high-demand spike / overloaded)
            if (response.statusCode == 503 ||
                response.statusCode == 502 ||
                response.statusCode == 504 ||
                (response.statusCode == 429 && candidateQueue.isNotEmpty())
            ) {
                val briefReason = extractApiErrorMessage(response.body, response.statusMessage)
                if (!secondOverloadPassQueued && candidate !in overloadedModelsFirstPass) {
                    overloadedModelsFirstPass += candidate
                }

                // Immediately rotate to the next unloaded fallback model first (avoids waiting twice on a congested queue)
                if (candidateQueue.isNotEmpty()) {
                    DebugLog.warn(
                        step = "GEMINI_HTTP",
                        message = "HTTP ${response.statusCode} on $candidate ($briefReason) -> immediately switching to '${candidateQueue.first()}'",
                        details = diagDetails,
                    )
                    if (retryDelayMs > 0L) delay(retryDelayMs / 3)
                    continue
                }

                // Every distinct model returned 503 -> do one second pass after backoff
                if (!secondOverloadPassQueued && overloadedModelsFirstPass.isNotEmpty()) {
                    secondOverloadPassQueued = true
                    DebugLog.warn(
                        step = "GEMINI_HTTP",
                        message = "All initial models busy (HTTP ${response.statusCode}) -> waiting ${retryDelayMs} ms for final retry pass",
                        details = diagDetails,
                    )
                    if (retryDelayMs > 0L) delay(retryDelayMs)
                    overloadedModelsFirstPass.forEach { candidateQueue.addLast(it) }
                    continue
                }
            }

            // Non-recoverable status or all retries exhausted
            DebugLog.fail(
                step = "GEMINI_HTTP",
                message = "HTTP ${response.statusCode} ${response.statusMessage} on $candidate (tried: ${attemptedModels.joinToString()})",
                details = diagDetails,
            )
            break
        }

        val finalResponse = lastResponse
            ?: throw ScanException.Llm("Brak odpowiedzi z Gemini API.")

        val xmlDocument = withContext(Dispatchers.Default) {
            parseResponseToXml(
                statusCode = finalResponse.statusCode,
                responseBody = finalResponse.body,
                statusMessage = finalResponse.statusMessage,
                attemptedModels = attemptedModels.toList(),
            )
        }

        if (saw404OnConfiguredModel && activeModel != configuredModel) {
            cachedWorkingModel = activeModel
            runCatching { onModelResolved?.invoke(activeModel) }
        } else if (activeModel == configuredModel) {
            cachedWorkingModel = activeModel
        }

        DebugLog.ok(
            step = "GEMINI",
            message = "Parsed .xml event payload from $activeModel (${xmlDocument.length} chars)",
            details = xmlDocument.take(4_000),
        )
        runCatching { onXmlReceived?.invoke(xmlDocument) }
        return xmlDocument
    }

    private fun isTransientNetworkError(e: IOException): Boolean =
        e is UnknownHostException ||
            e is ConnectException ||
            e is NoRouteToHostException ||
            e is SocketException ||
            e is EOFException ||
            (e is SSLException && (
                e.message?.contains("reset", ignoreCase = true) == true ||
                    e.message?.contains("abort", ignoreCase = true) == true ||
                    e.message?.contains("broken pipe", ignoreCase = true) == true ||
                    e.message?.contains("closed", ignoreCase = true) == true
                ))

    private fun mapNetworkIoException(model: String, e: IOException): ScanException.Llm {
        val message = when (e) {
            is UnknownHostException ->
                "Nie udało się połączyć z serwerem Gemini (błąd DNS na Wi-Fi / sieci komórkowej). " +
                    "Sprawdź połączenie z internetem (lub przełącz Wi-Fi / LTE) i spróbuj ponownie."
            is ConnectException, is NoRouteToHostException ->
                "Brak połączenia z serwerem Gemini API ($model). Sprawdź dostęp do internetu i spróbuj ponownie."
            else ->
                "Przerwano połączenie sieciowe podczas analizy zdjęcia ($model: ${e.message ?: e.javaClass.simpleName}). Spróbuj ponownie."
        }
        return ScanException.Llm(message, e)
    }

    private suspend fun discoverFallbackModels(
        apiKey: String,
        alreadyAttempted: Set<String>,
    ): List<String> = try {
        val listUrl = "${AppConfig.GEMINI_API_BASE}/models"
        val response = withContext(Dispatchers.IO) {
            transport.getModels(listUrl, apiKey)
        }
        DebugLog.info(
            step = "GEMINI_MODELS",
            message = "GET /models -> HTTP ${response.statusCode} (${response.body.length} chars)",
        )
        if (response.statusCode in 200..299) {
            selectCandidateModelsFromListJson(response.body, alreadyAttempted)
        } else {
            emptyList()
        }
    } catch (e: Exception) {
        DebugLog.warn("GEMINI_MODELS", "Could not list fallback models: ${e.message}", e)
        emptyList()
    }

    companion object {

        private const val MAX_OUTPUT_TOKENS = 4096
        private const val MAX_LOGGED_BODY_CHARS = 16_000
        private const val NO_THINKING_KEY = "<none>"

        private val EXPLICIT_USE_MODEL_REGEX = Regex(
            pattern = """use\s+models/([A-Za-z0-9._-]+)""",
            option = RegexOption.IGNORE_CASE,
        )
        private val ANY_MODELS_REF_REGEX = Regex(
            pattern = """models/([A-Za-z0-9._-]+)""",
            option = RegexOption.IGNORE_CASE,
        )
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val WHITESPACE_REGEX = Regex("\\s+")

        fun normalizeModelId(raw: String): String =
            raw.trim().removePrefix("models/").ifEmpty { AppConfig.GEMINI_MODEL }

        /** URL-encodes a model ID for the REST path (pure CPU work, no thread switch needed). */
        private fun encodeModelPathSegment(modelId: String): String =
            URLEncoder.encode(modelId, "UTF-8")

        /**
         * Selects the fastest supported `thinkingLevel` for poster OCR / `.xml` extraction
         * based on Google's Gemini 3 & Gemini 4 specification:
         * - Flash-Lite (`gemini-3.5-flash-lite`, `gemini-3.1-flash-lite`) -> `"MINIMAL"`
         * - Gemini 3.6 / 3.8 Flash & Gemini 4 (`gemini-4-*`) -> `"LOW"`
         */
        fun recommendedThinkingLevel(modelId: String): String? {
            val lower = normalizeModelId(modelId).lowercase(Locale.US)
            return when {
                lower.startsWith("gemini-3.5-flash-lite") || lower.startsWith("gemini-3.1-flash-lite") -> "MINIMAL"
                lower.startsWith("gemini-3.") || lower.startsWith("gemini-3-") || lower.startsWith("gemini-4") -> "LOW"
                else -> null
            }
        }

        private fun maskApiKey(apiKey: String): String {
            if (apiKey.length <= 8) return "***"
            return "${apiKey.take(4)}...${apiKey.takeLast(4)}"
        }

        private fun formatHttpDiagnosticDetails(
            attempt: Int,
            model: String,
            endpoint: String,
            response: GeminiHttpResponse,
        ): String = buildString {
            appendLine("Attempt: #$attempt")
            appendLine("Model: $model")
            appendLine("Endpoint: POST $endpoint")
            appendLine("HTTP Status: ${response.statusCode} ${response.statusMessage}".trim())
            appendLine("Duration: ${response.durationMs} ms")
            if (response.headers.isNotEmpty()) {
                appendLine("Response Headers:")
                for ((k, v) in response.headers) {
                    appendLine("  $k: $v")
                }
            }
            if (response.statusCode in 200..299) {
                extractUsageSummary(response.body)?.let { usage ->
                    appendLine("Usage Metadata: $usage")
                }
            }
            val bodyPreview = if (response.body.length > MAX_LOGGED_BODY_CHARS) {
                response.body.take(MAX_LOGGED_BODY_CHARS) + "\n... [truncated ${response.body.length - MAX_LOGGED_BODY_CHARS} chars]"
            } else {
                response.body.ifBlank { "<empty body>" }
            }
            appendLine("Raw Response Body (${response.body.length} chars):")
            append(bodyPreview)
        }

        private fun extractUsageSummary(responseBody: String): String? = runCatching {
            val root = JSONObject(responseBody)
            val usage = root.optJSONObject("usageMetadata") ?: return@runCatching null
            val prompt = usage.optInt("promptTokenCount", -1)
            val candidates = usage.optInt("candidatesTokenCount", -1)
            val thoughts = usage.optInt("thoughtsTokenCount", -1)
            val total = usage.optInt("totalTokenCount", -1)
            "promptTokens=$prompt, outputTokens=$candidates, thoughtTokens=$thoughts, totalTokens=$total"
        }.getOrNull()

        /**
         * Parses a replacement model suggested inside a Gemini HTTP 404 response body, e.g.:
         * `"This model models/gemini-2.5-flash is no longer available to new users. Please update your code to use models/gemini-3.8-flash..."`
         */
        fun extractSuggestedReplacementModel(responseBody: String, failedModel: String): String? {
            if (responseBody.isBlank()) return null
            val normalizedFailed = normalizeModelId(failedModel)
            val message = extractApiErrorMessage(responseBody)

            EXPLICIT_USE_MODEL_REGEX.find(message)?.groupValues?.getOrNull(1)?.let { candidate ->
                val clean = candidate.trimEnd('.', ',', ')', ';')
                if (clean.isNotEmpty() && !clean.equals(normalizedFailed, ignoreCase = true)) {
                    return clean
                }
            }

            return ANY_MODELS_REF_REGEX.findAll(message)
                .map { it.groupValues[1].trimEnd('.', ',', ')', ';') }
                .firstOrNull { it.isNotEmpty() && !it.equals(normalizedFailed, ignoreCase = true) }
        }

        /**
         * Selects up to 2 multimodal text-capable Gemini models from a `GET /v1beta/models` response,
         * prioritizing Flash-Lite / Flash / Hydrogen models and excluding TTS/Live/Image-gen models.
         */
        fun selectCandidateModelsFromListJson(
            modelsResponseBody: String,
            excludeModels: Set<String> = emptySet(),
        ): List<String> {
            if (modelsResponseBody.isBlank()) return emptyList()
            val excludedLower = excludeModels.map { normalizeModelId(it).lowercase(Locale.US) }.toSet()
            val root = runCatching { JSONObject(modelsResponseBody) }.getOrNull() ?: return emptyList()
            val models = root.optJSONArray("models") ?: return emptyList()

            val candidates = mutableListOf<String>()
            for (i in 0 until models.length()) {
                val item = models.optJSONObject(i) ?: continue
                val id = normalizeModelId(item.optString("name", ""))
                val lower = id.lowercase(Locale.US)
                if (!lower.startsWith("gemini-")) continue
                if (lower in excludedLower) continue
                if (lower.startsWith("gemini-1.") || lower.startsWith("gemini-2.0") || lower.startsWith("gemini-2.5")) {
                    continue
                }
                if (
                    lower.contains("tts") ||
                    lower.contains("live") ||
                    lower.contains("image") ||
                    lower.contains("embedding") ||
                    lower.contains("transcribe") ||
                    lower.contains("banana") ||
                    lower.contains("robotics") ||
                    lower.contains("computer-use")
                ) {
                    continue
                }

                val methods = item.optJSONArray("supportedGenerationMethods")
                if (methods != null) {
                    var supportsGenerateContent = false
                    for (m in 0 until methods.length()) {
                        if (methods.optString(m) == "generateContent") {
                            supportsGenerateContent = true
                            break
                        }
                    }
                    if (!supportsGenerateContent) continue
                }
                candidates += id
            }

            return candidates
                .distinct()
                .sortedWith(
                    compareByDescending<String> { modelPriorityScore(it) }
                        .thenByDescending { it },
                )
                .take(2)
        }

        private fun modelPriorityScore(modelId: String): Int {
            val lower = modelId.lowercase(Locale.US)
            var score = when {
                lower.startsWith("gemini-3.8") -> 390
                lower.startsWith("gemini-3.5-flash-lite") -> 385
                lower.startsWith("gemini-3.6") -> 375
                lower.startsWith("gemini-4") -> 370
                lower.startsWith("gemini-3") -> 330
                else -> 200
            }
            if (lower.contains("flash") || lower.contains("hydrogen") || lower.contains("argon")) {
                score += 25
            }
            if (!lower.contains("preview") && !lower.contains("exp")) {
                score += 10
            }
            return score
        }

        /**
         * Builds the Gemini `generateContent` multimodal JSON payload (JPEG `inline_data` + text prompt).
         * Configures low-latency `thinkingConfig.thinkingLevel` (`LOW` / `MINIMAL`) on Gemini 3 & 4
         * models so poster extraction finishes in seconds and avoids high-demand queue shedding.
         */
        fun buildRequestBody(
            jpeg: ByteArray,
            prompt: String,
            systemInstruction: String = GeminiConfig.SYSTEM_INSTRUCTION.trim(),
            model: String = AppConfig.GEMINI_MODEL,
            includeThinkingConfig: Boolean = true,
        ): JSONObject = buildRequestBodyFromBase64(
            base64Image = Base64.encode(jpeg),
            prompt = prompt,
            systemInstruction = systemInstruction,
            thinkingLevel = if (includeThinkingConfig) recommendedThinkingLevel(model) else null,
        )

        /**
         * Same as [buildRequestBody] but takes an already Base64-encoded JPEG, so callers that send
         * the same photo multiple times (model fallback / retries) only encode it once.
         */
        fun buildRequestBodyFromBase64(
            base64Image: String,
            prompt: String,
            systemInstruction: String = GeminiConfig.SYSTEM_INSTRUCTION.trim(),
            thinkingLevel: String? = null,
        ): JSONObject {
            val inlineDataPart = JSONObject().put(
                "inline_data",
                JSONObject()
                    .put("mime_type", "image/jpeg")
                    .put("data", base64Image),
            )
            val textPromptPart = JSONObject().put("text", prompt)

            val userContent = JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(inlineDataPart).put(textPromptPart))

            val generationConfig = JSONObject()
                .put("maxOutputTokens", MAX_OUTPUT_TOKENS)
                .apply {
                    if (thinkingLevel != null) {
                        put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel))
                    }
                }

            return JSONObject().apply {
                if (systemInstruction.isNotBlank()) {
                    put(
                        "systemInstruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", systemInstruction)),
                        ),
                    )
                }
                put("contents", JSONArray().put(userContent))
                put("generationConfig", generationConfig)
            }
        }

        /**
         * Validates the HTTP status, extracts non-thought text output from either `generateContent`
         * (`candidates[0].content.parts`) or Interactions API (`steps[type=model_output]`), and
         * normalizes the answer into a standalone UTF-8 `.xml` string.
         */
        fun parseResponseToXml(
            statusCode: Int,
            responseBody: String,
            statusMessage: String = "",
            attemptedModels: List<String> = emptyList(),
        ): String {
            if (statusCode !in 200..299) {
                val apiError = extractApiErrorMessage(responseBody, statusMessage)
                val modelsInfo = if (attemptedModels.isNotEmpty()) {
                    " [modele: ${attemptedModels.joinToString(", ")}]"
                } else {
                    ""
                }
                val message = when (statusCode) {
                    400 -> "Nieprawidłowe zapytanie do Gemini API (400): $apiError$modelsInfo"
                    401, 403 -> "Nieprawidłowy lub nieaktywny klucz Gemini API ($statusCode): $apiError"
                    404 -> "Nie znaleziono modelu Gemini ($statusCode): $apiError$modelsInfo"
                    429 -> "Przekroczono limit zapytań Gemini API (429): $apiError$modelsInfo"
                    503 -> "Serwer Gemini jest chwilowo przeciążony (HTTP 503): $apiError$modelsInfo"
                    else -> "Błąd serwera Gemini API (HTTP $statusCode): $apiError$modelsInfo"
                }
                throw ScanException.Llm(message)
            }

            if (responseBody.isBlank()) {
                throw ScanException.Llm("Gemini API zwróciło pustą odpowiedź.")
            }

            val root = try {
                JSONObject(responseBody)
            } catch (e: Exception) {
                throw ScanException.Llm("Nieprawidłowy format odpowiedzi Gemini API.", e)
            }

            root.optJSONObject("promptFeedback")?.let { feedback ->
                val blockReason = feedback.optString("blockReason", "").trim()
                if (blockReason.isNotEmpty()) {
                    throw ScanException.Llm("Gemini zablokowało analizę zdjęcia ($blockReason).")
                }
            }

            val rawText = if (root.has("steps")) {
                extractTextFromInteractionsSteps(root.optJSONArray("steps"))
            } else {
                extractTextFromGenerateContentCandidates(root.optJSONArray("candidates"))
            }

            if (rawText.isEmpty()) {
                throw ScanException.Parse("Gemini zwróciło pustą treść odpowiedzi.")
            }

            val xmlBody = EventXmlParser.extractXmlBody(rawText)
            return if (xmlBody.startsWith("<?xml", ignoreCase = true)) {
                xmlBody
            } else {
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n$xmlBody"
            }
        }

        private fun extractTextFromGenerateContentCandidates(candidates: JSONArray?): String {
            if (candidates == null || candidates.length() == 0) {
                throw ScanException.Llm("Gemini nie zwróciło żadnego kandydata odpowiedzi.")
            }

            val firstCandidate = candidates.getJSONObject(0)
            val finishReason = firstCandidate.optString("finishReason", "")
            if (finishReason == "SAFETY" || finishReason == "BLOCKLIST" || finishReason == "PROHIBITED_CONTENT") {
                throw ScanException.Llm("Odpowiedź Gemini została zatrzymana przez filtr bezpieczeństwa ($finishReason).")
            }

            val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
                ?: throw ScanException.Llm("Brak sekcji 'parts' w odpowiedzi Gemini.")

            return buildString {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought", false)) continue
                    val text = part.optString("text", "")
                    if (text.isNotEmpty()) {
                        append(text)
                    }
                }
            }.trim()
        }

        private fun extractTextFromInteractionsSteps(steps: JSONArray?): String {
            if (steps == null || steps.length() == 0) {
                throw ScanException.Llm("Gemini nie zwróciło żadnych kroków odpowiedzi (Interactions API).")
            }
            return buildString {
                for (i in 0 until steps.length()) {
                    val step = steps.optJSONObject(i) ?: continue
                    if (step.optString("type") != "model_output") continue
                    val content = step.optJSONArray("content") ?: continue
                    for (j in 0 until content.length()) {
                        val item = content.optJSONObject(j) ?: continue
                        if (item.optString("type", "text") == "text") {
                            val text = item.optString("text", "")
                            if (text.isNotEmpty()) append(text)
                        }
                    }
                }
            }.trim()
        }

        private fun extractApiErrorMessage(responseBody: String, statusMessage: String = ""): String {
            if (responseBody.isBlank()) {
                return statusMessage.ifBlank { "brak treści odpowiedzi z serwera" }
            }
            return try {
                val errObj = JSONObject(responseBody).optJSONObject("error")
                if (errObj != null) {
                    val status = errObj.optString("status", "").trim()
                    val msg = errObj.optString("message", "").trim()
                    when {
                        status.isNotEmpty() && msg.isNotEmpty() -> "[$status] $msg"
                        msg.isNotEmpty() -> msg
                        status.isNotEmpty() -> status
                        else -> responseBody.take(300)
                    }
                } else {
                    cleanNonJsonBody(responseBody, statusMessage)
                }
            } catch (_: Exception) {
                cleanNonJsonBody(responseBody, statusMessage)
            }
        }

        private fun cleanNonJsonBody(raw: String, statusMessage: String): String {
            val stripped = raw
                .replace(HTML_TAG_REGEX, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
            return stripped.take(280).ifBlank { statusMessage.ifBlank { "brak szczegółów" } }
        }
    }
}
