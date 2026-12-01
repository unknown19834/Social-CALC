package com.example.myapplication

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory

/**
 * ============================================================================
 *  GEMINI XML PARSER & SERIALIZER
 * ============================================================================
 *
 * Parses both:
 *  1. Raw XML text answers from Gemini (including ```xml markdown code fences)
 *  2. `.xml` files containing one `<event>` or a collection `<events><event>...</event></events>`
 *
 * Also exports [EventEntity] / [ExtractedEvent] lists back to the canonical XML schema
 * so app data can be exchanged, backed up, or re-imported seamlessly.
 *
 * Supported XML format (also accepts common Gemini tag aliases like <summary>, <startDate>,
 * <startTime>, <endTime>, <venue>, ISO-8601 timestamps like 2026-12-12T19:00:00):
 * ```xml
 * <?xml version="1.0" encoding="UTF-8"?>
 * <events>
 *   <event>
 *     <title>Jazz Night at the Riverside</title>
 *     <date>2026-12-12</date>
 *     <time>20:30</time>
 *     <endTime>23:00</endTime>
 *     <location>Riverside Club</location>
 *     <description>Live jazz quartet</description>
 *   </event>
 * </events>
 * ```
 */
object EventXmlParser {

    private val EVENT_TAG_NAMES = setOf("event", "item", "entry", "calendarevent")
    private val CONTAINER_TAG_NAMES = setOf("events", "calendar", "calendarevents", "schedule", "socialcalsync")

    /** Precompiled patterns (avoid re-compiling a Regex on every parse call). */
    private val CODE_FENCE_REGEX = Regex("```(?:xml)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
    private val LEADING_TIME_REGEX = Regex("^(\\d{1,2}:\\d{2})")

    /**
     * XXE-hardened DOM builder cached per thread (`DocumentBuilder` is not thread-safe), so the
     * factory lookup + feature configuration runs once per thread instead of on every parse.
     */
    private val DOCUMENT_BUILDER = object : ThreadLocal<DocumentBuilder>() {
        override fun initialValue(): DocumentBuilder =
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isExpandEntityReferences = false
                // Harden against XXE across both Android DOM and standard JVM Xerces
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }.newDocumentBuilder()
    }

    /** Parses a single event from a Gemini XML response (or the first event if wrapped in `<events>`). */
    fun parseSingle(raw: String): ExtractedEvent {
        val events = parseMultiple(raw, validateAll = false)
        if (events.isEmpty()) {
            throw ScanException.Parse("The XML response does not contain any <event> element.")
        }
        return events.first()
    }

    /**
     * Parses one or more events from raw XML text.
     * @param validateAll when true, validates every parsed event with [EventValidator.validate].
     */
    fun parseMultiple(raw: String, validateAll: Boolean = true): List<ExtractedEvent> {
        val xmlPayload = extractXmlBody(raw)
        val document = parseDom(xmlPayload)
        val root = document.documentElement
            ?: throw ScanException.Parse("XML document has no root element.")

        val rootName = root.tagName.lowercase()
        if (rootName == "error") {
            val msg = root.textContent?.trim().orEmpty()
                .ifEmpty { "Gemini nie rozpoznało wydarzenia na zdjęciu." }
            throw ScanException.Validation(msg)
        }

        val eventElements = when {
            rootName in EVENT_TAG_NAMES -> listOf(root)
            rootName in CONTAINER_TAG_NAMES -> collectEventElements(root)
            else -> collectEventElements(root).ifEmpty {
                throw ScanException.Parse("Unsupported XML root <${root.tagName}> (expected <event> or <events>).")
            }
        }

        if (eventElements.isEmpty()) {
            // Surface explicit <error> message returned by Gemini when the photo is not an event poster
            val explicitError = root.firstText("error", "message", "reason")
            if (explicitError.isNotEmpty()) {
                throw ScanException.Validation(explicitError)
            }
            if (root.getAttribute("recognized").equals("false", ignoreCase = true)) {
                throw ScanException.Validation("Na zdjęciu nie rozpoznano plakatu ani danych wydarzenia.")
            }
            throw ScanException.Parse("No <event> entries found in XML.")
        }

        return eventElements.map { el ->
            val extracted = elementToExtractedEvent(el)
            if (validateAll) EventValidator.validate(extracted) else extracted
        }
    }

    /** Reads and validates events from an `.xml` [InputStream] (e.g. ContentResolver / Gemini file). */
    fun parseStream(inputStream: InputStream, validateAll: Boolean = true): List<ExtractedEvent> {
        val content = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseMultiple(content, validateAll = validateAll)
    }

    /** Reads and validates events from an `.xml` [File]. */
    fun parseFile(file: File, validateAll: Boolean = true): List<ExtractedEvent> {
        if (!file.exists()) {
            throw ScanException.Parse("XML file does not exist: ${file.name}")
        }
        return file.inputStream().use { parseStream(it, validateAll = validateAll) }
    }

    /** Serializes local [EventEntity] items into a Gemini-compatible UTF-8 `.xml` document. */
    fun toXml(events: List<EventEntity>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<events source="Social-CAL" version="1.0">""")
        for (event in events) {
            val attrs = buildString {
                if (event.id > 0) append(""" localId="${event.id}"""")
                if (!event.googleEventId.isNullOrBlank()) {
                    append(""" googleEventId="${escapeXml(event.googleEventId)}"""")
                }
                append(""" synced="${event.isSyncedWithGoogle}"""")
            }
            appendLine("  <event$attrs>")
            appendLine("    <title>${escapeXml(event.title)}</title>")
            appendLine("    <date>${escapeXml(event.date)}</date>")
            if (!event.time.isNullOrBlank()) {
                appendLine("    <time>${escapeXml(event.time)}</time>")
            } else {
                appendLine("    <time/>")
            }
            if (!event.endTime.isNullOrBlank()) {
                appendLine("    <endTime>${escapeXml(event.endTime)}</endTime>")
            }
            appendLine("    <location>${escapeXml(event.location)}</location>")
            appendLine("    <description>${escapeXml(event.description)}</description>")
            appendLine("  </event>")
        }
        appendLine("</events>")
    }

    /** Serializes [ExtractedEvent] items into a Gemini-compatible UTF-8 `.xml` document. */
    fun toXmlFromExtracted(events: List<ExtractedEvent>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("<events>")
        for (event in events) {
            appendLine("  <event>")
            appendLine("    <title>${escapeXml(event.title)}</title>")
            appendLine("    <date>${escapeXml(event.date)}</date>")
            if (!event.time.isNullOrBlank()) {
                appendLine("    <time>${escapeXml(event.time)}</time>")
            } else {
                appendLine("    <time/>")
            }
            if (!event.endTime.isNullOrBlank()) {
                appendLine("    <endTime>${escapeXml(event.endTime)}</endTime>")
            }
            appendLine("    <location>${escapeXml(event.location)}</location>")
            appendLine("    <description>${escapeXml(event.description)}</description>")
            appendLine("  </event>")
        }
        appendLine("</events>")
    }

    // ---------------------------------------------------------------- internals

    /** Strips optional UTF-8 BOM, markdown ```xml fences, and surrounding LLM commentary. */
    internal fun extractXmlBody(raw: String): String {
        val cleaned = raw.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) {
            throw ScanException.Parse("The XML input is empty.")
        }

        // Check for ```xml ... ``` or ``` ... ``` code fence first
        val fenced = CODE_FENCE_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
        val candidate = if (!fenced.isNullOrEmpty()) fenced else cleaned

        val firstLt = candidate.indexOf('<')
        val lastGt = candidate.lastIndexOf('>')
        if (firstLt < 0 || lastGt <= firstLt) {
            throw ScanException.Parse("The response does not contain valid XML tags.")
        }
        return candidate.substring(firstLt, lastGt + 1).trim()
    }

    private fun parseDom(xml: String): Document {
        return try {
            val builder = DOCUMENT_BUILDER.get()!!.apply { reset() }
            builder.parse(InputSource(StringReader(xml)))
        } catch (e: Exception) {
            throw ScanException.Parse("Malformed XML payload: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    private fun collectEventElements(parent: Element): List<Element> {
        val direct = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) {
                val el = node as Element
                if (el.tagName.lowercase() in EVENT_TAG_NAMES) {
                    direct.add(el)
                }
            }
        }
        if (direct.isNotEmpty()) return direct

        // Fallback: search one level deeper if Gemini nested <events><list><event>...
        val nested = mutableListOf<Element>()
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) {
                val subChildren = (node as Element).childNodes
                for (j in 0 until subChildren.length) {
                    val sub = subChildren.item(j)
                    if (sub.nodeType == Node.ELEMENT_NODE && (sub as Element).tagName.lowercase() in EVENT_TAG_NAMES) {
                        nested.add(sub)
                    }
                }
            }
        }
        return nested
    }

    private fun elementToExtractedEvent(el: Element): ExtractedEvent {
        val title = el.firstText("title", "name", "summary")
        val rawDate = el.firstText("date", "startDate", "start_date", "start", "day")
        val rawTime = el.firstText("time", "startTime", "start_time")
        val rawEnd = el.firstText("endTime", "end_time", "end")
        val allDayAttr = el.getAttribute("allDay").equals("true", ignoreCase = true) ||
            el.firstText("allDay", "all_day").equals("true", ignoreCase = true)

        // Support ISO-8601 combined datetime in <date> or <start>, e.g. "2026-12-12T19:30:00+01:00"
        val (datePart, embeddedTime) = splitIsoDateTimeIfPresent(rawDate)
        val normalizedDate = EventFormats.normalizeDate(datePart) ?: datePart

        val effectiveRawTime = when {
            allDayAttr -> null
            rawTime.isNotBlank() && !rawTime.equals("null", ignoreCase = true) -> rawTime
            embeddedTime != null -> embeddedTime
            else -> null
        }
        val normalizedTime = effectiveRawTime?.let { EventFormats.normalizeTime(it) ?: it }

        val (_, embeddedEndTime) = splitIsoDateTimeIfPresent(rawEnd)
        val candidateEnd = embeddedEndTime ?: rawEnd.takeIf {
            it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.contains('-')
        }
        val normalizedEndTime = if (normalizedTime != null && candidateEnd != null) {
            EventFormats.normalizeTime(candidateEnd) ?: candidateEnd
        } else {
            null
        }

        val location = el.firstText("location", "place", "venue", "address")
        val description = if (el.hasDirectTag("title") || el.hasDirectTag("name")) {
            el.firstText("description", "details", "notes", "summary")
        } else {
            el.firstText("description", "details", "notes")
        }

        return ExtractedEvent(
            title = title,
            date = normalizedDate,
            time = normalizedTime,
            location = location,
            description = description,
            endTime = normalizedEndTime,
            sourceFormat = "xml",
        )
    }

    /** Splits e.g. `"2026-12-12T19:30:00Z"` or `"2026-12-12T19:30+01:00"` into `("2026-12-12", "19:30")`. */
    private fun splitIsoDateTimeIfPresent(value: String): Pair<String, String?> {
        val trimmed = value.trim()
        val tIndex = trimmed.indexOf('T').takeIf { it == 10 } ?: trimmed.indexOf(' ').takeIf { it == 10 }
            ?: return trimmed to null
        val datePart = trimmed.substring(0, tIndex).trim()
        val rest = trimmed.substring(tIndex + 1).trim()
        // Extract HH:mm from beginning of time portion (before seconds or timezone offset)
        val timeMatch = LEADING_TIME_REGEX.find(rest)?.groupValues?.getOrNull(1)
        return datePart to timeMatch
    }

    private fun Element.hasDirectTag(tagName: String): Boolean {
        val target = tagName.lowercase()
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && (node as Element).tagName.lowercase() == target) {
                return true
            }
        }
        return false
    }

    private fun Element.firstText(vararg tagNames: String): String {
        val nodes = childNodes
        for (wanted in tagNames) {
            val target = wanted.lowercase()
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node.nodeType == Node.ELEMENT_NODE && (node as Element).tagName.lowercase() == target) {
                    val value = node.textContent?.trim().orEmpty()
                    if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                        return value
                    }
                }
            }
            // Fallback to XML attribute on <event title="..." date="...">
            for (i in 0 until attributes.length) {
                val attr = attributes.item(i)
                if (attr.nodeName.lowercase() == target) {
                    val value = attr.nodeValue?.trim().orEmpty()
                    if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                        return value
                    }
                }
            }
        }
        return ""
    }

    internal fun escapeXml(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}

/**
 * Unified response parser used by [ScanPipeline]: automatically detects whether the model
 * (e.g. Gemini) answered in XML (`.xml` / `<event>` / ```xml) or JSON (`{...}`).
 */
object EventPayloadParser {

    private val XML_ROOT_HINT_REGEX = Regex("^<\\s*(\\?xml|events?|calendar|item)\\b", RegexOption.IGNORE_CASE)

    fun looksLikeXml(raw: String): Boolean {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.contains("```xml", ignoreCase = true)) return true
        if (trimmed.startsWith("<?xml", ignoreCase = true)) return true
        if (trimmed.startsWith("<")) return true
        val firstLt = trimmed.indexOf('<')
        val firstBrace = trimmed.indexOf('{')
        if (firstLt >= 0 && (firstBrace < 0 || firstLt < firstBrace)) {
            val snippet = trimmed.substring(firstLt)
            if (XML_ROOT_HINT_REGEX.containsMatchIn(snippet)) {
                return true
            }
        }
        return false
    }

    fun parseSingle(raw: String): ExtractedEvent =
        if (looksLikeXml(raw)) {
            EventXmlParser.parseSingle(raw)
        } else {
            EventJsonParser.parse(raw)
        }
}
