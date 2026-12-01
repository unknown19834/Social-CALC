package com.example.myapplication

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException
import java.nio.file.Files
import java.util.Date
import kotlin.io.encoding.Base64

/**
 * Unit tests for [GeminiEventExtractor]: multimodal JPEG + prompt request building,
 * Gemini 3.8+ parameter compliance, thinking-part filtering, automatic 404 model
 * deprecation recovery (`gemini-2.5-flash` -> `gemini-3.8-flash`), dynamic `models.list`
 * fallback, Interactions API response support, and end-to-end [ScanPipeline] flow.
 */
class GeminiEventExtractorTest {

    private val sampleJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)

    @Test
    fun buildRequestBody_encodesJpeg_includesXmlPrompt_andOmitsDeprecatedSamplingParams() {
        val prompt = GeminiConfig.buildRecognitionXmlPrompt(Date(1_764_590_400_000L))
        val body = GeminiEventExtractor.buildRequestBody(jpeg = sampleJpeg, prompt = prompt)

        assertTrue(body.has("systemInstruction"))
        val contents = body.getJSONArray("contents")
        assertEquals(1, contents.length())

        val parts = contents.getJSONObject(0).getJSONArray("parts")
        assertEquals(2, parts.length())

        val inlineData = parts.getJSONObject(0).getJSONObject("inline_data")
        assertEquals("image/jpeg", inlineData.getString("mime_type"))
        assertEquals(Base64.encode(sampleJpeg), inlineData.getString("data"))

        val promptText = parts.getJSONObject(1).getString("text")
        assertTrue(promptText.contains("<events recognized=\"true\">"))
        assertTrue(promptText.contains("<event>"))

        // Gemini 3.6 / 3.8+ deprecate temperature, topP, and topK, and use low-latency thinkingConfig
        val generationConfig = body.getJSONObject("generationConfig")
        assertFalse(generationConfig.has("temperature"))
        assertFalse(generationConfig.has("topP"))
        assertFalse(generationConfig.has("topK"))
        assertTrue(generationConfig.getInt("maxOutputTokens") >= 4096)
        assertEquals("LOW", generationConfig.getJSONObject("thinkingConfig").getString("thinkingLevel"))

        val liteBody = GeminiEventExtractor.buildRequestBody(
            jpeg = sampleJpeg,
            prompt = prompt,
            model = "gemini-3.5-flash-lite",
        )
        assertEquals(
            "MINIMAL",
            liteBody.getJSONObject("generationConfig").getJSONObject("thinkingConfig").getString("thinkingLevel"),
        )
    }

    @Test
    fun parseResponseToXml_skipsGeminiThoughtPartsAndReturnsCleanXml() {
        val xmlPayload = """
            ```xml
            <events recognized="true">
              <event>
                <title>Festiwal Filmowy</title>
                <date>2026-12-18</date>
                <time>19:30</time>
                <endTime>22:00</endTime>
                <location>Kino Nowe Horyzonty</location>
                <description>Pokaz specjalny na plakacie filmowym.</description>
              </event>
            </events>
            ```
        """.trimIndent()

        val geminiJson = JSONObject().put(
            "candidates",
            JSONArray().put(
                JSONObject()
                    .put("finishReason", "STOP")
                    .put(
                        "content",
                        JSONObject().put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("thought", true).put("text", "Let me read the poster text..."))
                                .put(JSONObject().put("text", xmlPayload)),
                        ),
                    ),
            ),
        ).toString()

        val xml = GeminiEventExtractor.parseResponseToXml(200, geminiJson)
        assertTrue(xml.startsWith("<?xml"))
        assertTrue(xml.contains("<title>Festiwal Filmowy</title>"))
        assertFalse(xml.contains("Let me read the poster"))
    }

    @Test
    fun parseResponseToXml_supportsInteractionsApiStepsFormat() {
        val interactionsJson = JSONObject()
            .put("id", "int_123")
            .put("status", "completed")
            .put(
                "steps",
                JSONArray()
                    .put(JSONObject().put("type", "thought").put("status", "done"))
                    .put(
                        JSONObject()
                            .put("type", "model_output")
                            .put("status", "done")
                            .put(
                                "content",
                                JSONArray().put(
                                    JSONObject()
                                        .put("type", "text")
                                        .put(
                                            "text",
                                            """
                                            <events recognized="true">
                                              <event>
                                                <title>Wystawa Plakatu</title>
                                                <date>2026-12-22</date>
                                                <time>18:00</time>
                                              </event>
                                            </events>
                                            """.trimIndent(),
                                        ),
                                ),
                            ),
                    ),
            ).toString()

        val xml = GeminiEventExtractor.parseResponseToXml(200, interactionsJson)
        assertTrue(xml.startsWith("<?xml"))
        assertTrue(xml.contains("<title>Wystawa Plakatu</title>"))
    }

    @Test
    fun endToEndPipeline_sendsPhotoToGemini38Flash_savesXml_andExtractsEvent() = runBlocking {
        var capturedUrl = ""
        var capturedApiKey = ""
        var savedXml: String? = null

        val geminiResponseBody = successCandidateXmlResponse(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <events recognized="true">
              <event>
                <title>Koncert Jazzowy</title>
                <date>2026-12-20</date>
                <time>20:00</time>
                <endTime>22:30</endTime>
                <location>Filharmonia</location>
                <description>Wieczór muzyki improwizowanej rozpoznany ze zdjęcia plakatu.</description>
              </event>
            </events>
            """.trimIndent(),
        )

        val extractor = GeminiEventExtractor(
            apiKeyProvider = { "AIzaTestKey123" },
            transport = { url, apiKey, _ ->
                capturedUrl = url
                capturedApiKey = apiKey
                GeminiHttpResponse(statusCode = 200, body = geminiResponseBody)
            },
            onXmlReceived = { xml -> savedXml = xml },
        )

        val pipeline = ScanPipeline(extractor = extractor, isOnline = { true })
        val event = pipeline.process(sampleJpeg)

        assertEquals("gemini-3.8-flash", AppConfig.GEMINI_MODEL)
        assertTrue(capturedUrl.endsWith("/models/gemini-3.8-flash:generateContent"))
        assertEquals("AIzaTestKey123", capturedApiKey)
        assertNotNull(savedXml)
        assertEquals("Koncert Jazzowy", event.title)
        assertEquals("2026-12-20", event.date)
        assertEquals("20:00", event.time)
        assertEquals("22:30", event.endTime)
        assertEquals("Filharmonia", event.location)
        assertEquals("xml", event.sourceFormat)
    }

    @Test
    fun deprecatedModel404_automaticallyRetriesSuggestedModelAndCachesIt() = runBlocking {
        val calledUrls = mutableListOf<String>()
        var resolvedModelCallback: String? = null

        val deprecation404Body = JSONObject().put(
            "error",
            JSONObject()
                .put("code", 404)
                .put(
                    "message",
                    "This model models/gemini-2.5-flash is no longer available to new users. " +
                        "Please update your code to use models/gemini-3.8-flash for the latest features and improvements. " +
                        "We recommend you to use the Interactions API (https://aistudio.google.com/docs/get-started).",
                )
                .put("status", "NOT_FOUND"),
        ).toString()

        val validXmlBody = successCandidateXmlResponse(
            """
            <events recognized="true">
              <event>
                <title>Stand-up Wieczorny</title>
                <date>2026-12-28</date>
                <time>19:00</time>
                <location>Klub Stodoła</location>
              </event>
            </events>
            """.trimIndent(),
        )

        val extractor = GeminiEventExtractor(
            apiKeyProvider = { "AIzaNewUserKey" },
            modelProvider = { "gemini-2.5-flash" },
            fallbackModels = emptyList(),
            transport = { url, _, _ ->
                calledUrls += url
                if (url.contains("gemini-2.5-flash")) {
                    GeminiHttpResponse(statusCode = 404, body = deprecation404Body)
                } else {
                    GeminiHttpResponse(statusCode = 200, body = validXmlBody)
                }
            },
            onModelResolved = { resolvedModelCallback = it },
        )

        val pipeline = ScanPipeline(extractor = extractor, isOnline = { true })

        // First scan hits 404 on gemini-2.5-flash, extracts gemini-3.8-flash, and succeeds
        val event = pipeline.process(sampleJpeg)
        assertEquals("Stand-up Wieczorny", event.title)
        assertEquals(2, calledUrls.size)
        assertTrue(calledUrls[0].endsWith("/models/gemini-2.5-flash:generateContent"))
        assertTrue(calledUrls[1].endsWith("/models/gemini-3.8-flash:generateContent"))
        assertEquals("gemini-3.8-flash", resolvedModelCallback)

        // Second scan uses cached gemini-3.8-flash directly without hitting 404 again
        pipeline.process(sampleJpeg)
        assertEquals(3, calledUrls.size)
        assertTrue(calledUrls[2].endsWith("/models/gemini-3.8-flash:generateContent"))
    }

    @Test
    fun allStaticModels404_discoversAvailableModelViaModelsList() = runBlocking {
        val calledPostUrls = mutableListOf<String>()
        var listModelsCalled = false

        val modelsListJson = """
            {
              "models": [
                {"name": "models/gemini-2.5-flash", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.8-flash-tts", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-4-neon", "supportedGenerationMethods": ["generateContent"]}
              ]
            }
        """.trimIndent()

        val validXmlBody = successCandidateXmlResponse(
            """
            <events recognized="true">
              <event>
                <title>Targi Książki</title>
                <date>2027-01-15</date>
              </event>
            </events>
            """.trimIndent(),
        )

        val transport = object : GeminiTransport {
            override fun postGenerateContent(url: String, apiKey: String, requestJson: String): GeminiHttpResponse {
                calledPostUrls += url
                return if (url.contains("gemini-4-neon")) {
                    GeminiHttpResponse(200, validXmlBody)
                } else {
                    GeminiHttpResponse(404, """{"error":{"code":404,"message":"Model not found"}}""")
                }
            }

            override fun getModels(url: String, apiKey: String): GeminiHttpResponse {
                listModelsCalled = true
                return GeminiHttpResponse(200, modelsListJson)
            }
        }

        val extractor = GeminiEventExtractor(
            apiKeyProvider = { "AIzaTestKey" },
            modelProvider = { "gemini-retired-model" },
            fallbackModels = emptyList(),
            transport = transport,
        )

        val event = ScanPipeline(extractor = extractor, isOnline = { true }).process(sampleJpeg)
        assertTrue(listModelsCalled)
        assertEquals("Targi Książki", event.title)
        assertTrue(calledPostUrls.last().endsWith("/models/gemini-4-neon:generateContent"))
    }

    @Test
    fun unrecognizedPhotoXml_surfacesGeminiExplanationAsValidationException() = runBlocking {
        val noEventXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <events recognized="false">
              <error>Na zdjęciu widać kubek kawy – nie znaleziono danych o wydarzeniu.</error>
            </events>
        """.trimIndent()

        val extractor = GeminiEventExtractor(
            apiKeyProvider = { "AIzaTestKey123" },
            transport = { _, _, _ -> GeminiHttpResponse(200, successCandidateXmlResponse(noEventXml)) },
        )
        val pipeline = ScanPipeline(extractor = extractor, isOnline = { true })

        val ex = assertThrows(ScanException.Validation::class.java) {
            runBlocking { pipeline.process(sampleJpeg) }
        }
        assertTrue(ex.userMessage.contains("kubek kawy"))
    }

    @Test
    fun missingApiKey_throwsClearLlmException() {
        val extractor = GeminiEventExtractor(apiKeyProvider = { "" })
        val pipeline = ScanPipeline(extractor = extractor, isOnline = { true })

        val ex = assertThrows(ScanException.Llm::class.java) {
            runBlocking { pipeline.process(sampleJpeg) }
        }
        assertTrue(ex.userMessage.contains("GEMINI_API_KEY"))
    }

    @Test
    fun httpErrorFromGemini_isMappedToLlmExceptionWithDetails() {
        val errorBody = """{"error": {"code": 403, "message": "API key not valid. Please pass a valid API key."}}"""
        val ex = assertThrows(ScanException.Llm::class.java) {
            GeminiEventExtractor.parseResponseToXml(403, errorBody)
        }
        assertTrue(ex.userMessage.contains("403"))
        assertTrue(ex.userMessage.contains("API key not valid"))
    }

    @Test
    fun http503Overloaded_retriesAndFallsBackToHealthyModel_andWritesFullDiagnosticsToLogFile() = runBlocking {
        val tempDir = Files.createTempDirectory("social_cal_log_test").toFile()
        val logFile = java.io.File(tempDir, "social_cal_debug.log")
        DebugLog.clear()
        DebugLog.configureLogFileForTest(logFile)

        try {
            val calledUrls = mutableListOf<String>()
            var resolvedCallbackModel: String? = null

            val overload503Json = """
                {
                  "error": {
                    "code": 503,
                    "message": "The model is overloaded. Please try again later.",
                    "status": "UNAVAILABLE"
                  }
                }
            """.trimIndent()

            val validXml = successCandidateXmlResponse(
                """
                <events recognized="true">
                  <event>
                    <title>Noc Muzeów</title>
                    <date>2027-05-16</date>
                    <time>19:00</time>
                  </event>
                </events>
                """.trimIndent(),
            )

            val extractor = GeminiEventExtractor(
                apiKeyProvider = { "AIzaSecretKey9876" },
                modelProvider = { "gemini-3.8-flash" },
                fallbackModels = listOf("gemini-4-hydrogen"),
                retryDelayMs = 0L,
                transport = { url, _, _ ->
                    calledUrls += url
                    if (url.contains("gemini-3.8-flash")) {
                        GeminiHttpResponse(
                            statusCode = 503,
                            body = overload503Json,
                            statusMessage = "Service Unavailable",
                            headers = mapOf("Retry-After" to "5", "Content-Type" to "application/json"),
                            durationMs = 842L,
                        )
                    } else {
                        GeminiHttpResponse(
                            statusCode = 200,
                            body = validXml,
                            statusMessage = "OK",
                            durationMs = 610L,
                        )
                    }
                },
                onModelResolved = { resolvedCallbackModel = it },
            )

            val event = ScanPipeline(extractor = extractor, isOnline = { true }).process(sampleJpeg)
            assertEquals("Noc Muzeów", event.title)
            // Attempt 1: 3.8-flash (503) -> immediately switches to Attempt 2: fallback 4-hydrogen (200)
            assertEquals(2, calledUrls.size)
            assertTrue(calledUrls[0].contains("gemini-3.8-flash"))
            assertTrue(calledUrls[1].contains("gemini-4-hydrogen"))
            // Transient 503 should NOT overwrite user's preferred model permanently
            assertNull(resolvedCallbackModel)

            val persistedLog = DebugLog.readFullLogText()
            assertTrue(logFile.exists() && logFile.length() > 0L)
            assertTrue(persistedLog.contains("503"))
            assertTrue(persistedLog.contains("The model is overloaded"))
            assertTrue(persistedLog.contains("Retry-After: 5"))
            // API key must be masked in logs
            assertFalse(persistedLog.contains("AIzaSecretKey9876"))
            assertTrue(persistedLog.contains("AIza...9876"))
        } finally {
            DebugLog.configureLogFileForTest(null)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun http503FollowedByTransientUnknownHostDnsDrop_recoversAutomaticallyOnRetry() = runBlocking {
        val callSequence = mutableListOf<String>()
        var dnsFailedOnce = false

        val highDemand503 = """
            {
              "error": {
                "code": 503,
                "message": "This model is currently experiencing high demand. Spikes in demand are usually temporary. Please try again later.",
                "status": "UNAVAILABLE"
              }
            }
        """.trimIndent()

        val validXml = successCandidateXmlResponse(
            """
            <events recognized="true">
              <event>
                <title>Spotkanie Koła Naukowego</title>
                <date>2026-12-10</date>
                <time>17:30</time>
                <location>Politechnika, Sala 204</location>
              </event>
            </events>
            """.trimIndent(),
        )

        val extractor = GeminiEventExtractor(
            apiKeyProvider = { "AQ.Abcdefghijklmnopqrstuvwxyz123456Ly0Q" },
            modelProvider = { "gemini-4-hydrogen" },
            fallbackModels = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash"),
            retryDelayMs = 0L,
            maxTransientNetworkRetries = 3,
            transport = { url, _, _ ->
                callSequence += url
                when {
                    url.contains("gemini-4-hydrogen") ->
                        GeminiHttpResponse(503, highDemand503, "Service Unavailable", durationMs = 17_688L)
                    !dnsFailedOnce -> {
                        dnsFailedOnce = true
                        throw UnknownHostException(
                            "Unable to resolve host \"generativelanguage.googleapis.com\": No address associated with hostname",
                        )
                    }
                    else ->
                        GeminiHttpResponse(200, validXml, "OK", durationMs = 950L)
                }
            },
        )

        val event = ScanPipeline(extractor = extractor, isOnline = { true }).process(sampleJpeg)
        assertEquals("Spotkanie Koła Naukowego", event.title)
        assertEquals("2026-12-10", event.date)
        assertEquals(3, callSequence.size)
        assertTrue(callSequence[0].contains("gemini-4-hydrogen"))
        assertTrue(callSequence[1].contains("gemini-3.5-flash-lite"))
        assertTrue(callSequence[2].contains("gemini-3.5-flash-lite"))
    }

    @Test
    fun allModelsReturn503_writesLastErrorLogSnapshotWithFullServerBody() {
        val tempDir = Files.createTempDirectory("social_cal_err_log_test").toFile()
        val logFile = java.io.File(tempDir, "social_cal_debug.log")
        val lastErrorFile = java.io.File(tempDir, "last_error.log")
        DebugLog.clear()
        DebugLog.configureLogFileForTest(logFile)

        try {
            val raw503Body = """{"error":{"code":503,"message":"Backend capacity exhausted in region.","status":"UNAVAILABLE"}}"""
            val extractor = GeminiEventExtractor(
                apiKeyProvider = { "AIzaTestKey1234" },
                modelProvider = { "gemini-3.8-flash" },
                fallbackModels = emptyList(),
                retryDelayMs = 0L,
                transport = { _, _, _ ->
                    GeminiHttpResponse(
                        statusCode = 503,
                        body = raw503Body,
                        statusMessage = "Service Unavailable",
                        headers = mapOf("x-goog-request-id" to "req-abc-503"),
                        durationMs = 1230L,
                    )
                },
            )

            val ex = assertThrows(ScanException.Llm::class.java) {
                runBlocking { ScanPipeline(extractor = extractor, isOnline = { true }).process(sampleJpeg) }
            }
            assertTrue(ex.userMessage.contains("503"))
            assertTrue(ex.userMessage.contains("UNAVAILABLE"))
            assertTrue(ex.userMessage.contains("Backend capacity exhausted"))

            DebugLog.flushPendingWrites()
            assertTrue(lastErrorFile.exists())
            val errSnapshot = lastErrorFile.readText(Charsets.UTF_8)
            assertTrue(errSnapshot.contains("req-abc-503"))
            assertTrue(errSnapshot.contains("Backend capacity exhausted in region."))
        } finally {
            DebugLog.configureLogFileForTest(null)
            tempDir.deleteRecursively()
        }
    }

    private fun successCandidateXmlResponse(xmlText: String): String =
        JSONObject().put(
            "candidates",
            JSONArray().put(
                JSONObject().put(
                    "content",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", xmlText)),
                    ),
                ),
            ),
        ).toString()
}
