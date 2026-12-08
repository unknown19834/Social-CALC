package com.example.myapplication

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.TimeZone

/**
 * Unit tests for Gemini `.xml` parsing/serialization, pipeline XML compatibility,
 * and Google Calendar API v3 synchronization payloads.
 */
class XmlAndCalendarSyncTest {

    // ---------------------------------------------------------------- Gemini XML parsing

    @Test
    fun xmlParser_readsDefaultGeminiSingleEventXml() {
        val event = EventXmlParser.parseSingle(MockData.DEFAULT_LLM_RESPONSE_XML)
        assertEquals("Bus Drivers Link Up", event.title)
        assertEquals("2027-01-06", event.date)
        assertEquals("19:00", event.time)
        assertEquals("22:00", event.endTime)
        assertEquals("British Place or whatnot", event.location)
        assertEquals("Really interesting", event.description)
        assertEquals("xml", event.sourceFormat)
    }

    @Test
    fun xmlParser_toleratesMarkdownXmlFenceAndSurroundingText() {
        val raw = """
            Here is the extracted event XML:
            ```xml
            <event>
              <title>Jazz &amp; Blues Night</title>
              <date>2026-12-12</date>
              <time>20:30</time>
              <location>Riverside Club</location>
            </event>
            ```
            Let me know if you need anything else!
        """.trimIndent()

        val event = EventPayloadParser.parseSingle(raw)
        assertEquals("Jazz & Blues Night", event.title)
        assertEquals("2026-12-12", event.date)
        assertEquals("20:30", event.time)
        assertEquals("Riverside Club", event.location)
        assertEquals("xml", event.sourceFormat)
    }

    @Test
    fun xmlParser_readsMultiEventGeminiXmlStreamAndFile() {
        val bytes = MockData.SAMPLE_GEMINI_EVENTS_XML.toByteArray(Charsets.UTF_8)
        val fromStream = EventXmlParser.parseStream(ByteArrayInputStream(bytes))
        assertEquals(2, fromStream.size)
        assertEquals("Noc Muzeów i Galerii", fromStream[0].title)
        assertEquals("18:00", fromStream[0].time)
        assertEquals("23:30", fromStream[0].endTime)
        assertEquals("Zimowy Targ Rzemiosła", fromStream[1].title)
        assertNull(fromStream[1].time) // all-day event

        val tempFile = File.createTempFile("gemini_events_", ".xml")
        try {
            tempFile.writeText(MockData.SAMPLE_GEMINI_EVENTS_XML, Charsets.UTF_8)
            val fromFile = EventXmlParser.parseFile(tempFile)
            assertEquals(fromStream, fromFile)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun xmlParser_supportsAlternativeGeminiTagsAndIsoDateTime() {
        val altXml = """
            <calendar>
              <item>
                <summary>Tech Meetup</summary>
                <start>2026-11-15T18:30:00+01:00</start>
                <end>2026-11-15T21:00:00+01:00</end>
                <venue>Hub Coworking</venue>
                <notes>Bring laptop</notes>
              </item>
            </calendar>
        """.trimIndent()

        val events = EventXmlParser.parseMultiple(altXml)
        assertEquals(1, events.size)
        val ev = events.first()
        assertEquals("Tech Meetup", ev.title)
        assertEquals("2026-11-15", ev.date)
        assertEquals("18:30", ev.time)
        assertEquals("21:00", ev.endTime)
        assertEquals("Hub Coworking", ev.location)
        assertEquals("Bring laptop", ev.description)
    }

    @Test
    fun xmlSerializer_roundTripsWithEscapedCharacters() {
        val originalEntities = listOf(
            EventEntity(
                id = 7,
                title = "Rock & Roll <Live>",
                date = "2026-12-24",
                time = "19:00",
                endTime = "22:30",
                location = "Club \"A\" & 'B'",
                description = "50% off <early>",
                saved = true,
                googleEventId = "gcal_abc123",
                sourceFormat = "xml",
            ),
            EventEntity(
                id = 8,
                title = "All Day Fair",
                date = "2026-12-25",
                time = null,
                location = "Main Square",
                description = "",
            ),
        )

        val xml = EventXmlParser.toXml(originalEntities)
        assertTrue(xml.contains("googleEventId=\"gcal_abc123\""))

        val reparsed = EventXmlParser.parseMultiple(xml)
        assertEquals(2, reparsed.size)
        assertEquals("Rock & Roll <Live>", reparsed[0].title)
        assertEquals("19:00", reparsed[0].time)
        assertEquals("22:30", reparsed[0].endTime)
        assertEquals("Club \"A\" & 'B'", reparsed[0].location)
        assertEquals("50% off <early>", reparsed[0].description)
        assertNull(reparsed[1].time)
    }

    @Test
    fun xmlParser_malformedXml_throwsParse() {
        assertThrows(ScanException.Parse::class.java) {
            EventXmlParser.parseSingle("<event><title>Unclosed</event>")
        }
    }

    // ---------------------------------------------------------------- ScanPipeline + XML

    @Test
    fun scanPipeline_acceptsGeminiXmlExtractorResponse() = runBlocking<Unit> {
        val pipeline = ScanPipeline(
            extractor = MockEventExtractor(
                simulatedError = SimulatedError.NONE,
                delayMs = 0,
                response = MockData.DEFAULT_LLM_RESPONSE_XML,
            ),
            isOnline = { true },
        )
        val event = pipeline.process(ByteArray(512) { 1 })
        assertEquals("Bus Drivers Link Up", event.title)
        assertEquals("2027-01-06", event.date)
        assertEquals("19:00", event.time)
        assertEquals("22:00", event.endTime)
        assertEquals("xml", event.sourceFormat)
    }

    // ---------------------------------------------------------------- Google Calendar REST v3 payload

    @Test
    fun googleCalendarRestJson_buildsTimedEventWithRfc3339AndExtendedProps() {
        val utc = TimeZone.getTimeZone("UTC")
        val entity = EventEntity(
            id = 42,
            title = "Noc Muzeów",
            date = "2026-12-19",
            time = "18:00",
            endTime = "23:30",
            location = "Muzeum Narodowe",
            description = "Wstęp wolny",
            sourceFormat = "xml",
        )

        val json = GoogleCalendarRestClient.buildEventJson(entity, timeZone = utc)
        assertEquals("Noc Muzeów", json.getString("summary"))
        assertEquals("Muzeum Narodowe", json.getString("location"))
        assertEquals("Wstęp wolny", json.getString("description"))

        val start = json.getJSONObject("start")
        val end = json.getJSONObject("end")
        assertEquals("2026-12-19T18:00:00+00:00", start.getString("dateTime"))
        assertEquals("2026-12-19T23:30:00+00:00", end.getString("dateTime"))
        assertEquals("UTC", start.getString("timeZone"))

        val privateProps = json.getJSONObject("extendedProperties").getJSONObject("private")
        assertEquals("42", privateProps.getString("socialCalLocalId"))
        assertEquals("xml", privateProps.getString("sourceFormat"))
    }

    @Test
    fun googleCalendarRestJson_handlesOvernightEndTimeAndAllDayEvents() {
        val utc = TimeZone.getTimeZone("UTC")

        // Overnight event: 22:00 -> 01:30 next day
        val overnight = EventEntity(
            id = 1,
            title = "New Year Party",
            date = "2026-12-31",
            time = "22:00",
            endTime = "01:30",
        )
        val overnightJson = GoogleCalendarRestClient.buildEventJson(overnight, timeZone = utc)
        assertEquals("2026-12-31T22:00:00+00:00", overnightJson.getJSONObject("start").getString("dateTime"))
        assertEquals("2027-01-01T01:30:00+00:00", overnightJson.getJSONObject("end").getString("dateTime"))

        // All-day event: start.date inclusive, end.date exclusive next day
        val allDay = EventEntity(
            id = 2,
            title = "Book Fair",
            date = "2026-12-05",
            time = null,
        )
        val allDayJson = GoogleCalendarRestClient.buildEventJson(allDay, timeZone = utc)
        assertEquals("2026-12-05", allDayJson.getJSONObject("start").getString("date"))
        assertEquals("2026-12-06", allDayJson.getJSONObject("end").getString("date"))
        assertFalse(allDayJson.getJSONObject("start").has("dateTime"))
    }

    @Test
    fun seedData_entriesAreTaggedAsExampleInJanuary2027AndDefaultDisabled() {
        assertFalse(AppConfig.SHOW_EXAMPLE_EVENTS_DEFAULT)
        assertTrue(SeedData.ENTRIES.isNotEmpty())
        assertTrue(SeedData.ENTRIES.all { it.isExampleEvent })
        assertTrue(SeedData.ENTRIES.all { it.date.startsWith("2027-01-") })

        val sampleXmlEvents = EventXmlParser.parseMultiple(MockData.SAMPLE_GEMINI_EVENTS_XML)
        assertTrue(sampleXmlEvents.all { it.date.startsWith("2027-01-") })
    }
}
