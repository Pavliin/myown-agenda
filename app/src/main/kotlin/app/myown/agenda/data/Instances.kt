package app.myown.agenda.data

import app.myown.core.android.util.tr
import app.myown.agenda.R
import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalParser
import app.myown.core.ical.Recurrence
import app.myown.core.ical.TaskTiming
import app.myown.core.ical.dtStart
import app.myown.core.ical.due
import app.myown.core.ical.eventDuration
import app.myown.core.ical.isCompleted
import app.myown.core.ical.location
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import app.myown.core.ical.recurrenceId
import app.myown.core.ical.summary
import app.myown.core.ical.taskTiming
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

enum class OccKind { EVENT, TASK, DEADLINE }

/** Une occurrence affichable : un événement à une date donnée, ou une tâche. */
data class Occurrence(
    val key: String,
    val href: String,
    val calendarUrl: String,
    val kind: OccKind,
    val title: String,
    val location: String?,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val color: String?,
    val recurring: Boolean,
    /** Début d'origine de l'occurrence (RECURRENCE-ID) pour modifier « cette occurrence ». */
    val originalStart: ICalDate?,
    val completed: Boolean = false,
    /** Pour une échéance : premier jour de la barre d'approche. */
    val leadFrom: LocalDate? = null,
    val cancelled: Boolean = false,
) {
    val startDate: LocalDate get() = start.toLocalDate()
    /** Dernier jour couvert (une fin à minuit appartient au jour précédent). */
    val endDate: LocalDate get() = if (end > start && end.toLocalTime() == java.time.LocalTime.MIDNIGHT) end.toLocalDate().minusDays(1) else end.toLocalDate()
    val multiDay get() = endDate > startDate
}

/**
 * Développe les objets CalDAV en occurrences sur une période. Les composants analysés sont mis
 * en cache par ETag : naviguer de mois en mois ne ré-analyse rien.
 */
class InstanceExpander(private val zone: ZoneId = ZoneId.systemDefault()) {
    private val cache = object : LinkedHashMap<String, Pair<String, ICalComponent>>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, ICalComponent>>?) = size > 2000
    }

    private fun parse(o: CalObject): ICalComponent? {
        val sig = o.ics.length.toString() + ":" + o.ics.hashCode()
        synchronized(cache) { cache[o.href]?.let { if (it.first == sig) return it.second } }
        val c = runCatching { ICalParser.parse(o.ics) }.getOrNull() ?: return null
        synchronized(cache) { cache[o.href] = sig to c }
        return c
    }

    fun expand(objects: List<CalObject>, calendars: Map<String, CalendarEntity>, from: LocalDate, to: LocalDate): List<Occurrence> {
        val f = from.atStartOfDay()
        val t = to.atStartOfDay()
        val out = ArrayList<Occurrence>()
        for (o in objects) {
            val cal = calendars[o.calendarUrl] ?: continue
            val c = parse(o) ?: continue
            if (o.isTodo) {
                if (!cal.showTasks || !cal.visible) continue
                c.master("VTODO")?.let { todo -> task(o, cal, todo, f, t)?.let(out::add) }
            } else {
                if (!cal.visible) continue
                events(o, cal, c, f, t, out)
            }
        }
        return out
    }

    /** Toutes les occurrences de [o] entre deux jours, même si son agenda est masqué. */
    private fun expandShown(o: CalObject, cal: CalendarEntity, from: LocalDate, to: LocalDate) =
        expand(listOf(o), mapOf(cal.url to cal.copy(visible = true, showTasks = true)), from, to).sortedBy { it.start }

    /**
     * L'occurrence désignée par [key] (voir [Occurrence.key]), ou la seule possible hors série.
     * Null si elle n'existe plus.
     */
    fun find(o: CalObject, cal: CalendarEntity, key: String): Occurrence? {
        val day = runCatching { LocalDateTime.parse(key.substringAfterLast('@')).toLocalDate() }.getOrNull()
        if (day != null) expandShown(o, cal, day, day.plusDays(1)).firstOrNull { it.key == key }?.let { return it }
        return closest(o, cal, day ?: LocalDate.now(zone))?.takeIf { !it.recurring || o.isTodo || day == null }
    }

    /** La prochaine occurrence à partir de [day], sinon la dernière passée. Null pour une tâche sans date. */
    fun closest(o: CalObject, cal: CalendarEntity, day: LocalDate): Occurrence? {
        if (o.firstStart == Long.MAX_VALUE) return null
        fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val first = date(o.firstStart)
        val from = maxOf(day, first)
        if (o.lastEnd == Long.MAX_VALUE || date(o.lastEnd) >= day) {
            // Une série annuelle a sa prochaine occurrence dans l'année ; au-delà, on élargit.
            for (years in listOf(1L, 5L, 30L)) expandShown(o, cal, from, from.plusYears(years)).firstOrNull()?.let { return it }
        }
        val end = if (o.lastEnd == Long.MAX_VALUE) day else date(o.lastEnd)
        for (years in listOf(1L, 30L)) expandShown(o, cal, maxOf(first, end.minusYears(years)), end.plusDays(1)).lastOrNull()?.let { return it }
        return null
    }

    private fun events(o: CalObject, cal: CalendarEntity, root: ICalComponent, from: LocalDateTime, to: LocalDateTime, out: MutableList<Occurrence>) {
        val master = root.master("VEVENT") ?: return
        val overrides = root.overrides("VEVENT").associateBy { it.recurrenceId?.let(::local) }
        val start = master.dtStart ?: return
        val dur = master.eventDuration(zone)
        val recurring = master.prop("RRULE") != null || master.prop("RDATE") != null
        val starts: List<ICalDate> = if (recurring) {
            Recurrence.of(master)?.overlapping(from, to, if (dur.isZero) Duration.ofMinutes(1) else dur) ?: listOf(start)
        } else listOf(start)
        for (s in starts) {
            val ov = overrides[local(s)]
            val comp = ov ?: master
            out += occurrence(o, cal, comp, if (ov != null) ov.dtStart ?: s else s, if (ov != null) ov.eventDuration(zone) else dur, if (recurring) s else null, recurring) ?: continue
        }
        // Exceptions déplacées dans la période depuis une occurrence hors période.
        val shown = starts.map(::local).toSet()
        for ((rid, ov) in overrides) {
            if (rid == null || rid in shown) continue
            val s = ov.dtStart ?: continue
            val e = local(s).plus(ov.eventDuration(zone))
            if (local(s) < to && e > from) out += occurrence(o, cal, ov, s, ov.eventDuration(zone), ov.recurrenceId, true) ?: continue
        }
    }

    private fun occurrence(o: CalObject, cal: CalendarEntity, c: ICalComponent, s: ICalDate, dur: Duration, rid: ICalDate?, recurring: Boolean): Occurrence? {
        if (c.value("STATUS").equals("CANCELLED", true) && rid != null) return null
        val ls = local(s)
        val d = if (dur.isZero && s.isAllDay) Duration.ofDays(1) else dur
        return Occurrence(
            key = o.href + "@" + ls, href = o.href, calendarUrl = o.calendarUrl, kind = OccKind.EVENT,
            title = c.summary ?: tr(R.string.untitled), location = c.location,
            start = ls, end = ls.plus(d), allDay = s.isAllDay, color = c.value("COLOR")?.takeIf { it.startsWith("#") } ?: cal.color,
            recurring = recurring, originalStart = rid, cancelled = c.value("STATUS").equals("CANCELLED", true),
        )
    }

    private fun task(o: CalObject, cal: CalendarEntity, t: ICalComponent, from: LocalDateTime, to: LocalDateTime): Occurrence? {
        val timing = t.taskTiming(zone)
        val done = t.isCompleted
        return when (timing) {
            TaskTiming.NONE -> null
            TaskTiming.DATE -> {
                val s = t.dtStart!!
                val ls = local(s)
                if (ls >= to || ls.plusDays(1) <= from) return null
                Occurrence(o.href, o.href, o.calendarUrl, OccKind.TASK, t.summary ?: "", null, ls,
                    if (s.isAllDay) ls.plusDays(1) else ls.plusMinutes(30), s.isAllDay, cal.color, t.prop("RRULE") != null, null, done)
            }
            TaskTiming.DEADLINE, TaskTiming.RANGE -> {
                val d = t.due!!
                val ld = local(d)
                val dueDay = ld.toLocalDate()
                val lead = if (timing == TaskTiming.RANGE) t.dtStart!!.localDate(zone)
                else dueDay.minusDays(CalObject.LEAD_DAYS.toLong() - 1)
                val leadFrom = maxOf(lead, dueDay.minusDays(30))
                if (leadFrom.atStartOfDay() >= to || dueDay.plusDays(1).atStartOfDay() <= from) return null
                Occurrence(o.href, o.href, o.calendarUrl, OccKind.DEADLINE, t.summary ?: "", null, ld,
                    if (d.isAllDay) ld.plusDays(1) else ld.plusMinutes(1), d.isAllDay, cal.color, t.prop("RRULE") != null, null, done,
                    leadFrom = if (done) null else leadFrom)
            }
        }
    }

    private fun local(d: ICalDate): LocalDateTime = d.localDateTime(zone)
}
