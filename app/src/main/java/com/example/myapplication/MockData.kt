package com.example.myapplication

/**
 * ============================================================================
 *  SCREEN 3 ("Wrap up") & GEMINI XML SAMPLE DATA
 * ============================================================================
 *
 * In the real app the extraction payload comes back from Gemini (as `.xml` or JSON).
 * In the prototype [MockEventExtractor] returns [DEFAULT_LLM_RESPONSE_JSON] (or
 * [DEFAULT_LLM_RESPONSE_XML] when `AppConfig.USE_XML_MOCK_RESPONSE = true`), and it
 * goes through the real parser ([EventPayloadParser] -> [EventXmlParser] / [EventJsonParser])
 * and validator ([EventValidator]).
 *
 * Contract:
 *   title        – required
 *   date         – required, ISO format  yyyy-MM-dd
 *   time         – optional, 24h format  HH:mm   (null / "" = all-day event)
 *   endTime      – optional, 24h format  HH:mm
 *   location     – optional
 *   description  – optional
 */
object MockData {

    const val DEFAULT_LLM_RESPONSE_JSON = """
{
  "title": "Bus Drivers Link Up",
  "date": "2027-01-06",
  "time": "19:00",
  "location": "British Place or whatnot",
  "description": "Really interesting"
}
"""

    /** Single-event XML response matching what Gemini returns for a scanned poster (dated Jan 2027 for easy cleanup). */
    const val DEFAULT_LLM_RESPONSE_XML = """<?xml version="1.0" encoding="UTF-8"?>
<event>
  <title>Bus Drivers Link Up</title>
  <date>2027-01-06</date>
  <time>19:00</time>
  <endTime>22:00</endTime>
  <location>British Place or whatnot</location>
  <description>Really interesting</description>
</event>
"""

    /** Sample multi-event `.xml` file payload compatible with Gemini batch/file output (dated Jan 2027). */
    const val SAMPLE_GEMINI_EVENTS_XML = """<?xml version="1.0" encoding="UTF-8"?>
<events source="Gemini">
  <event>
    <title>Noc Muzeów i Galerii</title>
    <date>2027-01-19</date>
    <time>18:00</time>
    <endTime>23:30</endTime>
    <location>Muzeum Narodowe</location>
    <description>Bezpłatne zwiedzanie wystaw specjalnych i warsztaty artystyczne.</description>
  </event>
  <event>
    <title>Zimowy Targ Rzemiosła</title>
    <date>2027-01-20</date>
    <time/>
    <location>Rynek Główny</location>
    <description>Całodniowe targi lokalnego wzornictwa i rękodzieła.</description>
  </event>
</events>
"""
}
