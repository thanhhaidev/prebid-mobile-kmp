package org.prebid.mobile.internal.rendering

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * MRAID `createCalendarEvent`: a W3C calendar event, read as the native Android SDK reads it. A field it can't read
 * is left out; times without a zone are the device's local time.
 */
internal data class MraidCalendarEvent(
    val summary: String,
    val description: String,
    val location: String,
    val start: MraidDateTime?,
    val end: MraidDateTime?,
    val recurrence: MraidRecurrence?,
    val reminder: MraidReminder?,
) {
    /**
     * The event in absolute times. [localOffsetMillis]: the device zone's offset from UTC at a UTC time. As Android:
     * it starts now without a start, and lasts 30 minutes without an end.
     */
    fun resolve(nowMillis: Long, localOffsetMillis: (Long) -> Int): ResolvedCalendarEvent {
        val startMillis = start?.epochMillis(localOffsetMillis) ?: nowMillis
        val endMillis = end?.epochMillis(localOffsetMillis)?.takeIf { it >= startMillis } ?: (startMillis + DEFAULT_DURATION_MILLIS)
        val alarm = when (reminder) {
            is MraidReminder.Relative -> reminder.millis
            is MraidReminder.Absolute -> reminder.time.epochMillis(localOffsetMillis) - startMillis
            null -> null
        }
        return ResolvedCalendarEvent(
            title = summary.ifEmpty { description },
            notes = description,
            location = location,
            startMillis = startMillis,
            endMillis = endMillis,
            recurrence = recurrence,
            untilMillis = recurrence?.expires?.epochMillis(localOffsetMillis),
            alarmOffsetMillis = alarm,
        )
    }

    companion object {
        private const val DEFAULT_DURATION_MILLIS = 30 * 60 * 1000L

        /** The event of `mraid.createCalendarEvent(parameters)`. */
        fun parse(json: JsonObject): MraidCalendarEvent = MraidCalendarEvent(
            summary = json.text("summary").orEmpty(),
            description = json.text("description").orEmpty(),
            location = json.text("location").orEmpty(),
            start = json.text("start")?.let(MraidDateTime::parse),
            end = json.text("end")?.let(MraidDateTime::parse),
            recurrence = (json["recurrence"] as? JsonObject)?.let(MraidRecurrence::parse),
            reminder = json.text("reminder")?.let(MraidReminder::parse),
        )
    }
}

/** A calendar event in absolute times, as the platform's calendar screen takes it. */
internal data class ResolvedCalendarEvent(
    val title: String,
    val notes: String,
    val location: String,
    val startMillis: Long,
    val endMillis: Long,
    val recurrence: MraidRecurrence?,
    val untilMillis: Long?,
    /** When the alarm rings, from the start (negative: before it); null without a reminder. */
    val alarmOffsetMillis: Long?,
) {
    /** The recurrence as an RFC 5545 `RRULE` value, as Android's calendar takes it. */
    val rrule: String? get() = recurrence?.let { r ->
        buildString {
            append("FREQ=").append(r.frequency.uppercase())
            r.interval?.let { append(";INTERVAL=").append(it) }
            if (r.daysInWeek.isNotEmpty()) {
                // With weeksInMonth, each day of each listed week of the month: 2MO is the second Monday.
                val weeks = r.weeksInMonth.takeIf { r.frequency == "monthly" }.orEmpty()
                val days = if (weeks.isEmpty()) r.daysInWeek.map { WEEKDAYS[it] }
                    else weeks.flatMap { w -> r.daysInWeek.map { "$w${WEEKDAYS[it]}" } }
                append(";BYDAY=").append(days.joinToString(","))
            }
            if (r.daysInMonth.isNotEmpty()) append(";BYMONTHDAY=").append(r.daysInMonth.joinToString(","))
            if (r.daysInYear.isNotEmpty()) append(";BYYEARDAY=").append(r.daysInYear.joinToString(","))
            if (r.monthsInYear.isNotEmpty()) append(";BYMONTH=").append(r.monthsInYear.joinToString(","))
            untilMillis?.let { append(";UNTIL=").append(utcStamp(it)) }
        }
    }

    companion object {
        private val WEEKDAYS = listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA")
    }
}

/**
 * A W3C date (`2026-12-24`) or date-time (`2026-12-24T19:30`, with seconds, fraction, `Z` or an offset such as
 * `+01:00`, `T` or a space between), as Android reads it; [offsetMinutes] null: local time.
 */
internal data class MraidDateTime(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int = 0,
    val minute: Int = 0,
    val second: Int = 0,
    val millis: Int = 0,
    val offsetMinutes: Int? = null,
) {
    fun epochMillis(localOffsetMillis: (Long) -> Int): Long {
        val asUtc = daysFromCivil(year, month, day) * DAY_MILLIS +
            ((hour * 60L + minute) * 60L + second) * 1000L + millis
        if (offsetMinutes != null) return asUtc - offsetMinutes * 60_000L
        // The local zone's offset at that time, then again at the result, for the day the clocks change.
        val first = asUtc - localOffsetMillis(asUtc)
        return asUtc - localOffsetMillis(first)
    }

    companion object {
        private val PATTERN = Regex(
            """(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?(Z|[+-]\d{2}:?\d{2})?)?""",
        )

        fun parse(text: String): MraidDateTime? {
            val m = PATTERN.matchEntire(text.trim()) ?: return null
            val g = m.groupValues
            val zone = g[8]
            val offset = when {
                zone.isEmpty() -> null
                zone == "Z" -> 0
                else -> {
                    val digits = zone.substring(1).replace(":", "")
                    val minutes = digits.substring(0, 2).toInt() * 60 + digits.substring(2).toInt()
                    if (zone[0] == '-') -minutes else minutes
                }
            }
            val time = MraidDateTime(
                year = g[1].toInt(),
                month = g[2].toInt(),
                day = g[3].toInt(),
                hour = g[4].toIntOrNull() ?: 0,
                minute = g[5].toIntOrNull() ?: 0,
                second = g[6].toIntOrNull() ?: 0,
                millis = g[7].takeIf { it.isNotEmpty() }?.padEnd(3, '0')?.take(3)?.toInt() ?: 0,
                offsetMinutes = offset,
            )
            val valid = time.month in 1..12 && time.day in 1..31 && time.hour in 0..23 && time.minute in 0..59 && time.second in 0..60
            return time.takeIf { valid }
        }
    }
}

/** The W3C recurrence of a calendar event. [frequency]: daily, weekly, monthly or yearly. Days of the week: 0 is Sunday. */
internal data class MraidRecurrence(
    val frequency: String,
    val interval: Int?,
    val expires: MraidDateTime?,
    val daysInWeek: List<Int>,
    val daysInMonth: List<Int>,
    val daysInYear: List<Int>,
    val weeksInMonth: List<Int>,
    val monthsInYear: List<Int>,
) {
    companion object {
        private val FREQUENCIES = setOf("daily", "weekly", "monthly", "yearly")

        /** Null without a known frequency: the event happens once, as on Android. */
        fun parse(json: JsonObject): MraidRecurrence? {
            val frequency = json.text("frequency")?.lowercase()?.takeIf { it in FREQUENCIES } ?: return null
            return MraidRecurrence(
                frequency = frequency,
                interval = json.text("interval")?.toIntOrNull()?.takeIf { it > 0 },
                expires = json.text("expires")?.let(MraidDateTime::parse),
                daysInWeek = json.numbers("daysInWeek").filter { it in 0..6 },
                daysInMonth = json.numbers("daysInMonth").filter { it in -31..31 && it != 0 },
                daysInYear = json.numbers("daysInYear").filter { it in -366..366 && it != 0 },
                weeksInMonth = json.numbers("weeksInMonth").filter { it in -5..5 && it != 0 },
                monthsInYear = json.numbers("monthsInYear").filter { it in 1..12 },
            )
        }
    }
}

/** The reminder of a calendar event: a time, or milliseconds from the start (a negative number: before it). */
internal sealed class MraidReminder {
    data class Absolute(val time: MraidDateTime) : MraidReminder()
    data class Relative(val millis: Long) : MraidReminder()

    companion object {
        fun parse(text: String): MraidReminder? =
            text.trim().toLongOrNull()?.let(::Relative) ?: MraidDateTime.parse(text)?.let(::Absolute)
    }
}

private const val DAY_MILLIS = 86_400_000L

private fun JsonObject.text(key: String): String? = when (val value = this[key]) {
    is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }
    else -> null
}

/** Numbers of a JSON array, also as strings, as Android reads them. */
private fun JsonObject.numbers(key: String): List<Int> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull() }

/** Days since 1970-01-01 of a proleptic Gregorian date (H. Hinnant's algorithm). */
private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val mp = (month + 9) % 12
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}

/** `yyyyMMdd'T'HHmmss'Z'` of a UTC time, as RFC 5545 wants `UNTIL`. */
internal fun utcStamp(epochMillis: Long): String {
    val days = epochMillis.floorDiv(DAY_MILLIS)
    val secondsOfDay = (epochMillis - days * DAY_MILLIS) / 1000
    val z = days + 719_468
    val era = (if (z >= 0) z else z - 146_096) / 146_097
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = doy - (153 * mp + 2) / 5 + 1
    val month = if (mp < 10) mp + 3 else mp - 9
    val year = yoe + era * 400 + if (month <= 2) 1 else 0
    fun two(n: Long) = n.toString().padStart(2, '0')
    return "$year${two(month)}${two(day)}T${two(secondsOfDay / 3600)}${two(secondsOfDay / 60 % 60)}${two(secondsOfDay % 60)}Z"
}
