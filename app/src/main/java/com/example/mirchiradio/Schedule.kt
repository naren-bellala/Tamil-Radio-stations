package com.example.mirchiradio

import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One show slot. Times are minutes after midnight, India time; end 24*60 = midnight.
 * A show running past midnight has an end above 24*60 (e.g. 11 PM - 2 AM = 23*60 .. 26*60);
 * its days are the days it starts on.
 */
data class Show(
    val name: String,
    val rj: String,
    val days: Set<DayOfWeek>,
    val start: Int,
    val end: Int,
) {
    fun label(): String = "$name · $rj"
}

/**
 * Weekly program schedules, typed in by hand from advertising-agency listings
 * (Dec 2026). They are not official and may drift; correct them here.
 *   Radio Mirchi: excellentpublicity.com/radio/radio-mirchi-983-chennai
 *   Suryan FM:    bookmyad.com/services/radio/suryan-fm-chennai
 *   Radio City:   bookmyad.com/services/radio/radio-city-chennai
 *   Big FM:       bookmyad.com/services/radio/big-fm-chennai
 *   Hello FM:     bookmyad.com/services/radio/hello-fm-chennai
 * Where two shows overlap, the one that started later is treated as on air.
 */
object Schedule {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    private fun t(h: Int, m: Int = 0) = h * 60 + m
    private val MON_SAT = (MONDAY..SATURDAY)
    private val MON_FRI = (MONDAY..FRIDAY)
    private val MON_THU = (MONDAY..THURSDAY)
    private val DAILY = DayOfWeek.values().toSet()
    private operator fun DayOfWeek.rangeTo(o: DayOfWeek): Set<DayOfWeek> =
        DayOfWeek.values().filter { it.value in this.value..o.value }.toSet()

    /** The schedule as typed in here; [shows] is this with the owner's approved changes. */
    val base: Map<String, List<Show>> = mapOf(
        "radio-mirchi" to listOf(
            Show("Hello Chennai", "RJ Mirchi Suchi", MON_SAT, t(7), t(12)),
            Show("12 to 2 with Mirchi Ash", "RJ Mirchi Ash", MON_SAT, t(12), t(14)),
            Show("Sutta Kadhai 2.0", "RJ Mirchi Senthil", MON_SAT, t(14), t(17)),
            Show("Semma Evening", "RJ Jolly Joe", MON_FRI, t(17), t(21)),
            // Listed as "9:00 AM to 12:00 PM" on the source page: a typo for 9 PM - 12 AM.
            Show("The Late Night Show", "RJ Mirchi Shivshankari", MON_THU, t(21), t(24)),
            Show("Club Mirchi", "RJ Jolly Joe", setOf(FRIDAY, SATURDAY), t(19), t(24)),
        ),
        "suryan-fm" to listOf(
            Show("Degree Kaapi Show", "RJ Abinaya", MON_SAT, t(7), t(9)),
            Show("Blade No. 1", "RJ Blade Shankar", MON_SAT, t(9), t(10)),
            Show("Chinna Thambi Periya Thambi", "RJ Kavi", MON_SAT, t(10), t(11)),
            Show("Cinema Scope", "RJ Keerthi", MON_SAT, t(11), t(12)),
            Show("Sama Comedy Sir", "RJ Ranjith", MON_FRI, t(12), t(15)),
            Show("Dishyum Dishyum", "RJ Vicky", MON_FRI, t(15), t(18)),
            Show("Chennai 360", "RJ Ranjith", MON_FRI, t(17), t(18)),
            Show("Kisu Kisu Geetha", "RJ Navalakshmi", MON_FRI, t(18), t(19)),
            Show("Iniya Iravu", "RJ Arun", MON_FRI, t(21), t(23)),
        ),
        "radio-city" to listOf(
            Show("Udhaya Ragam", "RJ Shakthi", MON_SAT, t(5), t(7)),
            Show("Vanakkam Chennai", "RJ Munna", MON_SAT, t(7), t(11)),
            Show("Pengal Special", "RJ Maria", MON_FRI, t(11), t(14)),
            Show("Cinema Cinema", "RJ Appu", MON_SAT, t(14), t(17)),
            Show("Dhool Chennai Dhool", "RJ Bharath", MON_FRI, t(17), t(21)),
            Show("Freedom Hour", "RJ Wiki", setOf(SATURDAY), t(17), t(18)),
            Show("Radio City Top 25", "RJ Bharath", setOf(SATURDAY), t(18), t(21)),
            Show("Love Guru", "RJ Love Guru", MON_SAT, t(21), t(25)),   // 9 PM - 1 AM
        ),
        "big-fm" to listOf(
            Show("Tea Kada Bench", "RJ Giri Giri", MON_FRI, t(8), t(10)),
            // Listed as "10:00AM - 12:00AM": a typo for noon (next show starts at 12 PM).
            Show("BIG Madras Café", "RJ Vignesh Karthick", MON_FRI, t(10), t(12)),
            Show("Ulley Veliye", "RJ Miruthula", MON_FRI, t(12), t(14)),
            Show("Kollywood Super Top 10", "RJ Archana", MON_FRI, t(14), t(16)),
            Show("Take It Easy", "RJ Balaji", MON_FRI, t(18), t(21)),
            Show("Doo Paa Doo", "RJ Madhan Karky", setOf(SATURDAY), t(18), t(21)),
            Show("Time Pass", "RJ Miruthula", setOf(SUNDAY), t(12), t(14)),
            Show("BIG Unplugged", "RJ Giri Giri", setOf(SUNDAY), t(20), t(22)),
        ),
        "hello-fm" to listOf(
            Show("Aathi Soodi", "RJ Jayaram", DAILY, t(5), t(7)),
            Show("Hello Thamizhaa", "RJ Balaji", MON_SAT, t(7), t(10)),
            Show("Moondraam Paarvai", "RJ Deepa", MON_SAT, t(10), t(12)),
            Show("Laysa Laysa", "RJ Kay Kay", MON_SAT, t(12), t(14)),
            Show("Touring Talkies", "RJ Booshitha", MON_SAT, t(14), t(16)),
            Show("Naalu Mani Vaalu", "RJ Aloysious", MON_SAT, t(16), t(18)),
            Show("Kutti Story", "RJ Suresh", MON_SAT, t(18), t(21)),
            Show("Diary", "RJ Maya", MON_SAT, t(21), t(23)),
            Show("Raakozhi", "RJ Vishnu", DAILY, t(23), t(26)),        // 11 PM - 2 AM
        ),
    )

    @Volatile private var shows: Map<String, List<Show>> = base

    /** Lays [changes] (from the relay, see [ScheduleChanges]) over [base]. */
    fun use(changes: List<ScheduleChanges.Change>) { shows = ScheduleChanges.apply(base, changes) }

    fun now(): ZonedDateTime = ZonedDateTime.now(IST)

    /** The show on air at [at] (India time), or null in a gap. */
    fun current(stationId: String, at: ZonedDateTime = now()): Show? {
        val local = at.withZoneSameInstant(IST)
        val minute = local.hour * 60 + local.minute
        val yesterday = local.dayOfWeek.minus(1)
        // Shows that started today, or started yesterday and run past midnight.
        val today = shows[stationId].orEmpty()
            .filter { local.dayOfWeek in it.days && minute >= it.start && minute < it.end }
        val spill = shows[stationId].orEmpty()
            .filter { yesterday in it.days && it.end > 24 * 60 && minute + 24 * 60 < it.end }
        // Later start wins; a show that started today beats one carried over from yesterday.
        return today.maxByOrNull { it.start } ?: spill.firstOrNull()
    }

    /** The next show to start after [at], within a week, with its start time. */
    fun next(stationId: String, at: ZonedDateTime = now()): Pair<Show, ZonedDateTime>? {
        val local = at.withZoneSameInstant(IST).withSecond(0).withNano(0)
        val day0 = local.toLocalDate()
        for (d in 0..7) {
            val date = day0.plusDays(d.toLong())
            val starts = shows[stationId].orEmpty()
                .filter { date.dayOfWeek in it.days }
                .map { it to date.atStartOfDay(IST).plusMinutes(it.start.toLong()) }
                .filter { it.second.isAfter(local) }
                .sortedBy { it.second }
            if (starts.isNotEmpty()) return starts.first()
        }
        return null
    }

    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    /** "Next: Blade No. 1 at 9:00 AM" (adds the day when it isn't today, and " · RJ" if [withRj]). */
    fun nextLabel(stationId: String, at: ZonedDateTime = now(), withRj: Boolean = false): String? {
        val (show, start) = next(stationId, at) ?: return null
        val local = at.withZoneSameInstant(IST)
        val day = when (start.toLocalDate()) {
            local.toLocalDate() -> ""
            local.toLocalDate().plusDays(1) -> "tomorrow "
            else -> start.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " "
        }
        return "Next: ${show.name} ${day}at ${start.format(TIME)}" + if (withRj && show.rj.isNotEmpty()) " · ${show.rj}" else ""
    }

    /** How far through [show] we are at [at]: 0..1 (handles shows past midnight). */
    fun progress(show: Show, at: ZonedDateTime = now()): Float {
        val local = at.withZoneSameInstant(IST)
        var minute = local.hour * 60 + local.minute
        if (minute < show.start) minute += 24 * 60
        return ((minute - show.start).toFloat() / (show.end - show.start)).coerceIn(0f, 1f)
    }

    /** "till 2:00 AM" for the show's end. */
    fun endLabel(show: Show): String {
        val end = show.end % (24 * 60)
        return "till " + java.time.LocalTime.of(end / 60, end % 60).format(TIME)
    }

    /** Minutes from [at] until [show] ends. */
    fun minutesLeft(show: Show, at: ZonedDateTime = now()): Int {
        val local = at.withZoneSameInstant(IST)
        var minute = local.hour * 60 + local.minute
        if (minute < show.start) minute += 24 * 60
        return (show.end - minute).coerceAtLeast(0)
    }

    /**
     * The day's line-up, in start order. Where two shows overlap, the later one is on
     * air from its start, so the earlier one is shown ending there.
     */
    fun daySchedule(stationId: String, day: DayOfWeek): List<Show> {
        val list = shows[stationId].orEmpty().filter { day in it.days }.sortedBy { it.start }
        return list.mapIndexed { i, s ->
            val next = list.getOrNull(i + 1)
            if (next != null && next.start < s.end) s.copy(end = next.start) else s
        }
    }

    /** "7:00 – 11:00 AM" or "11:00 PM – 2:00 AM". */
    fun formatRange(start: Int, end: Int): String {
        fun fmt(m: Int) = (m % (24 * 60)).let { java.time.LocalTime.of(it / 60, it % 60).format(TIME) }
        val a = fmt(start); val b = fmt(end)
        return (if (a.takeLast(2) == b.takeLast(2)) a.dropLast(3) else a) + " – " + b
    }
}
