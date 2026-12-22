package io.github.jeelnadaa.waypoint.core.search

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Opening hours from OpenStreetMap's `opening_hours` tag. Covers what shops really write ("Mo-Sa 10:00-21:00; Su off",
 * "24/7", "09:00-13:00,16:00-20:00"); [parse] returns null for anything it does not fully understand, so the app never
 * states hours it is unsure of.
 */
class OpeningHours private constructor(private val week: Map<DayOfWeek, List<Span>>) {
    /** Minutes from midnight; [to] may pass 1440 for places open past midnight. */
    data class Span(val from: Int, val to: Int)

    sealed interface Status {
        data object AlwaysOpen : Status
        data class Open(val until: LocalTime) : Status

        /** [day] is null when it opens later today; [opens] is null when it never opens. */
        data class Closed(val opens: LocalTime?, val day: DayOfWeek?) : Status
    }

    val always: Boolean get() = DayOfWeek.entries.all { week[it] == listOf(Span(0, DAY)) }

    fun on(day: DayOfWeek): List<Span> = week[day].orEmpty()

    fun isOpen(now: LocalDateTime): Boolean = status(now) !is Status.Closed

    fun status(now: LocalDateTime): Status {
        if (always) return Status.AlwaysOpen
        val minute = now.hour * 60 + now.minute
        on(now.dayOfWeek).firstOrNull { minute >= it.from && minute < it.to }?.let { return Status.Open(time(it.to)) }
        // Yesterday's late evening may still be running.
        on(now.dayOfWeek.minus(1)).firstOrNull { it.to > DAY && minute < it.to - DAY }?.let { return Status.Open(time(it.to)) }
        on(now.dayOfWeek).filter { it.from > minute }.minByOrNull { it.from }?.let { return Status.Closed(time(it.from), null) }
        for (d in 1L..7L) {
            val day = now.dayOfWeek.plus(d)
            on(day).minByOrNull { it.from }?.let { return Status.Closed(time(it.from), day) }
        }
        return Status.Closed(null, null)
    }

    companion object {
        private const val DAY = 24 * 60
        private val DAYS = listOf("mo", "tu", "we", "th", "fr", "sa", "su")
        private val TIMES = Regex("""(\d{1,2}):(\d{2})\s*-\s*(\d{1,2}):(\d{2})""")
        private val RULE = Regex("""^((?:(?:mo|tu|we|th|fr|sa|su|ph)(?:\s*-\s*(?:mo|tu|we|th|fr|sa|su))?\s*,?\s*)*)(.*)$""")

        fun time(minutes: Int): LocalTime = LocalTime.of(minutes % DAY / 60, minutes % 60)

        fun parse(text: String): OpeningHours? {
            val s = text.trim().lowercase()
            if (s == "24/7") return OpeningHours(DayOfWeek.entries.associateWith { listOf(Span(0, DAY)) })
            val week = HashMap<DayOfWeek, List<Span>>()
            for (rule in s.split(';').map { it.trim() }.filter { it.isNotEmpty() }) {
                val m = RULE.find(rule) ?: return null
                val named = m.groupValues[1]
                val days = days(named) ?: return null
                if (named.isNotBlank() && days.isEmpty()) continue // public holidays only
                val rest = m.groupValues[2].trim()
                val spans = when {
                    rest == "off" || rest == "closed" -> emptyList()
                    rest.isEmpty() || rest == "open" -> listOf(Span(0, DAY))
                    else -> rest.split(',').map { span(it.trim()) ?: return null }
                }
                days.ifEmpty { DayOfWeek.entries }.forEach { week[it] = spans }
            }
            return if (week.isEmpty()) null else OpeningHours(week)
        }

        private fun span(text: String): Span? {
            val (h1, m1, h2, m2) = TIMES.matchEntire(text)?.destructured ?: return null
            if (m1.toInt() > 59 || m2.toInt() > 59) return null
            val from = h1.toInt() * 60 + m1.toInt()
            val to = h2.toInt() * 60 + m2.toInt()
            if (from >= DAY || to > 2 * DAY) return null
            return Span(from, if (to <= from) to + DAY else to)
        }

        /** "mo-we, sa" -> those days; empty when none are named or only holidays; null when not understood. */
        private fun days(text: String): List<DayOfWeek>? {
            val out = ArrayList<DayOfWeek>()
            for (part in text.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "ph" }) {
                val ends = part.split('-').map { DAYS.indexOf(it.trim()) }
                if (ends.size > 2 || ends.any { it < 0 }) return null
                var d = ends.first()
                while (true) {
                    out += DayOfWeek.of(d + 1)
                    if (d == ends.last()) break
                    d = (d + 1) % 7
                }
            }
            return out
        }
    }
}
