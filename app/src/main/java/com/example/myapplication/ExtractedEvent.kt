package com.example.myapplication

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Structured data extracted from a poster or Gemini XML/JSON payload. */
data class ExtractedEvent(
    val title: String,
    /** ISO date: yyyy-MM-dd */
    val date: String,
    /** 24h time: HH:mm, null = all-day */
    val time: String?,
    val location: String,
    val description: String,
    /** Optional 24h end time: HH:mm (supported in Gemini XML & Google Calendar sync). */
    val endTime: String? = null,
    /** Origin payload format: "json", "xml", or "manual". */
    val sourceFormat: String = "json",
)

/** Editable form on the "Wrap up" screen (display formats: dd.MM.yyyy / 7:00 PM). */
data class WrapUpForm(
    val title: String,
    val date: String,
    val time: String,
    val location: String,
    val description: String,
    val endTime: String? = null,
    val sourceFormat: String = "json",
) {
    /** Converts user-editable text back to the ISO model. Throws [ScanException.Validation]. */
    fun toExtractedEvent(): ExtractedEvent {
        val isoDate = EventFormats.displayToIsoDate(date)
            ?: throw ScanException.Validation("Date must look like 06.07.2025 (dd.MM.yyyy).")
        val isoTime = if (time.isBlank()) {
            null
        } else {
            EventFormats.displayToIsoTime(time)
                ?: throw ScanException.Validation("Time must look like 7:00 PM or 19:00.")
        }
        val isoEndTime = endTime?.takeIf { it.isNotBlank() }?.let { rawEnd ->
            EventFormats.displayToIsoTime(rawEnd) ?: EventFormats.normalizeTime(rawEnd)
        }
        return ExtractedEvent(
            title = title.trim(),
            date = isoDate,
            time = isoTime,
            location = location.trim(),
            description = description.trim(),
            endTime = if (isoTime != null) isoEndTime else null,
            sourceFormat = sourceFormat,
        )
    }

    companion object {
        val EMPTY = WrapUpForm("", "", "", "", "")

        fun from(event: ExtractedEvent) = WrapUpForm(
            title = event.title,
            date = EventFormats.isoToDisplayDate(event.date) ?: event.date,
            time = event.time?.let { EventFormats.isoToDisplayTime(it) ?: it } ?: "",
            location = event.location,
            description = event.description,
            endTime = event.endTime,
            sourceFormat = event.sourceFormat,
        )
    }
}

/** Date / time helpers (java.text, works from minSdk 24 and in JVM unit tests). */
object EventFormats {
    const val ISO_DATE = "yyyy-MM-dd"
    const val ISO_TIME = "HH:mm"
    const val DISPLAY_DATE = "dd.MM.yyyy"
    const val DISPLAY_TIME = "h:mm a"
    private const val ONE_DAY_MS = 24 * 60 * 60 * 1000L

    private val ISO_TIME_INPUTS = listOf("HH:mm", "H:mm")
    private val DISPLAY_TIME_INPUTS = listOf("h:mm a", "h:mma", "H:mm")
    private val FLEXIBLE_TIME_INPUTS = listOf("HH:mm", "H:mm", "HH:mm:ss", "h:mm a", "h:mma")
    private val FLEXIBLE_DATE_INPUTS = listOf("yyyy-MM-dd", "dd.MM.yyyy", "yyyy/MM/dd")

    /** Thread-safe per-pattern cache avoiding repeated SimpleDateFormat allocations during list scrolling. */
    private val FORMAT_CACHE = object : ThreadLocal<MutableMap<String, SimpleDateFormat>>() {
        override fun initialValue(): MutableMap<String, SimpleDateFormat> = HashMap()
    }

    private fun cachedFormat(pattern: String): SimpleDateFormat =
        FORMAT_CACHE.get()!!.getOrPut(pattern) {
            SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
        }

    /** Parses the whole string strictly (no lenient dates like 31.02, no trailing text). */
    fun parseStrict(pattern: String, text: String): Date? {
        val input = text.trim()
        if (input.isEmpty()) return null
        val format = cachedFormat(pattern)
        val position = ParsePosition(0)
        val result = format.parse(input, position) ?: return null
        return if (position.index == input.length) result else null
    }

    fun format(pattern: String, date: Date): String =
        cachedFormat(pattern).format(date)

    fun parseIsoDate(text: String): Date? = parseStrict(ISO_DATE, text)

    fun parseIsoTime(text: String): Date? =
        ISO_TIME_INPUTS.firstNotNullOfOrNull { parseStrict(it, text) }

    fun isoToDisplayDate(iso: String): String? = parseIsoDate(iso)?.let { format(DISPLAY_DATE, it) }

    fun isoToDisplayTime(iso: String): String? = parseIsoTime(iso)?.let { format(DISPLAY_TIME, it) }

    fun displayToIsoDate(display: String): String? =
        parseStrict(DISPLAY_DATE, display)?.let { format(ISO_DATE, it) }

    fun displayToIsoTime(display: String): String? =
        DISPLAY_TIME_INPUTS.firstNotNullOfOrNull { parseStrict(it, display) }?.let { format(ISO_TIME, it) }

    /** Normalizes common date representations (yyyy-MM-dd, dd.MM.yyyy, yyyy/MM/dd) to yyyy-MM-dd. */
    fun normalizeDate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return FLEXIBLE_DATE_INPUTS.firstNotNullOfOrNull { pattern ->
            parseStrict(pattern, trimmed)?.let { format(ISO_DATE, it) }
        }
    }

    /** Normalizes common time representations (HH:mm, H:mm, HH:mm:ss, h:mm a) to 24h HH:mm. */
    fun normalizeTime(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
        return FLEXIBLE_TIME_INPUTS.firstNotNullOfOrNull { pattern ->
            parseStrict(pattern, trimmed)?.let { format(ISO_TIME, it) }
        }
    }

    /** Returns the next calendar day in yyyy-MM-dd (used for exclusive all-day end dates in Google Calendar). */
    fun nextIsoDate(isoDate: String): String? {
        val parsed = parseIsoDate(isoDate) ?: return null
        val cal = Calendar.getInstance().apply {
            time = parsed
            add(Calendar.DAY_OF_MONTH, 1)
        }
        return format(ISO_DATE, cal.time)
    }

    /** Event start in epoch millis (given [timeZone]). All-day events start at 00:00. */
    fun startMillis(
        isoDate: String,
        isoTime: String?,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long? {
        val date = parseIsoDate(isoDate) ?: return null
        val parsedDateCal = Calendar.getInstance().apply { time = date }
        val calendar = Calendar.getInstance(timeZone).apply {
            clear()
            set(
                parsedDateCal.get(Calendar.YEAR),
                parsedDateCal.get(Calendar.MONTH),
                parsedDateCal.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0,
            )
        }
        if (isoTime != null) {
            val time = parseIsoTime(isoTime) ?: return null
            val timeCalendar = Calendar.getInstance().apply { this.time = time }
            calendar.set(Calendar.HOUR_OF_DAY, timeCalendar.get(Calendar.HOUR_OF_DAY))
            calendar.set(Calendar.MINUTE, timeCalendar.get(Calendar.MINUTE))
        }
        return calendar.timeInMillis
    }

    /** Event end in epoch millis, respecting optional [isoEndTime] (including overnight wrap-around). */
    fun endMillis(
        isoDate: String,
        isoTime: String?,
        isoEndTime: String? = null,
        defaultDurationMs: Long = AppConfig.DEFAULT_EVENT_DURATION_MS,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long? {
        val start = startMillis(isoDate, isoTime, timeZone) ?: return null
        if (isoTime == null) return start + ONE_DAY_MS
        if (!isoEndTime.isNullOrBlank()) {
            val explicitEnd = startMillis(isoDate, isoEndTime, timeZone)
            if (explicitEnd != null) {
                return if (explicitEnd > start) explicitEnd else explicitEnd + ONE_DAY_MS
            }
        }
        return start + defaultDurationMs
    }

    /** Formats epoch millis as RFC 3339 (e.g. `2026-12-12T19:00:00+01:00`) for Google Calendar API v3. */
    fun formatRfc3339(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        // Thread-local cached formatter (only used here, so updating its time zone per call is safe)
        val sdf = cachedFormat("yyyy-MM-dd'T'HH:mm:ssZ").apply {
            this.timeZone = timeZone
        }
        val raw = sdf.format(Date(epochMillis))
        // Convert trailing +0100 -> +01:00 as required by RFC 3339
        return if (raw.length >= 5) {
            raw.substring(0, raw.length - 2) + ":" + raw.substring(raw.length - 2)
        } else {
            raw
        }
    }
}
