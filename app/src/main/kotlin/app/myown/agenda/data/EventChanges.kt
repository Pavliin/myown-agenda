package app.myown.agenda.data

import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.ICalParser
import app.myown.core.ical.ICalProperty
import app.myown.core.ical.dtStart
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import app.myown.core.ical.recurrenceId
import app.myown.core.ical.rrule
import app.myown.core.ical.touch
import java.time.Duration
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * Modifications et suppressions d'un événement, pour chaque portée. Rien d'Android ni de base
 * locale ici : du texte iCalendar en entrée, du texte iCalendar en sortie, donc testable tel quel.
 */
internal object EventChanges {

    /** [ics] : l'événement modifié, null s'il faut le supprimer. [newSeries] : la suite, détachée en une nouvelle série. */
    class Result(val ics: String?, val newSeries: String? = null)

    /** [rid] : début d'origine de l'occurrence visée, null hors série. */
    fun save(ics: String, rid: ICalDate?, scope: Scope, zone: ZoneId, edit: (ICalComponent) -> Unit): Result? {
        val cal = ICalParser.parse(ics)
        val master = cal.master("VEVENT") ?: return null
        when {
            rid == null || scope == Scope.ALL || (scope == Scope.FOLLOWING && master.startsAt(rid, zone)) -> editSeries(cal, master, zone, edit)
            scope == Scope.THIS -> {
                val ov = cal.override(rid, zone) ?: master.deepCopy().also { c ->
                    listOf("RRULE", "RDATE", "EXDATE").forEach { c.remove(it) }
                    rid.writeTo(c, "RECURRENCE-ID")
                    cal.components += c
                }
                edit(ov)
                ov.touch(bumpSequence = true)
            }
            else -> { // FOLLOWING : la série d'origine s'arrête avant, une nouvelle commence ici.
                val newSeries = master.deepCopy()
                newSeries.set("UID", UUID.randomUUID().toString())
                newSeries.remove("EXDATE"); newSeries.remove("RECURRENCE-ID")
                newSeries.rrule = newSeries.rrule?.let { it.copy(count = remaining(it.count, master, rid, zone)) }
                rid.writeTo(newSeries, "DTSTART")
                edit(newSeries)
                newSeries.touch()
                endSeriesBefore(cal, master, rid, zone)
                val ncal = ICalFactory.newCalendar(newSeries)
                cal.children("VTIMEZONE").forEach { ncal.components.add(0, it.deepCopy()) }
                return Result(cal.serialize(), ncal.serialize())
            }
        }
        return Result(cal.serialize())
    }

    fun delete(ics: String, rid: ICalDate?, scope: Scope, zone: ZoneId): Result? {
        if (rid == null || scope == Scope.ALL) return Result(null)
        val cal = ICalParser.parse(ics)
        val master = cal.master("VEVENT") ?: return null
        if (scope == Scope.THIS) {
            cal.components.removeAll { it.name == "VEVENT" && it.recurrenceId?.localDateTime(zone) == rid.localDateTime(zone) }
            master.properties += property("EXDATE", rid)
            master.touch(bumpSequence = true)
        } else {
            if (master.startsAt(rid, zone)) return Result(null)
            endSeriesBefore(cal, master, rid, zone)
        }
        return Result(cal.serialize())
    }

    /**
     * Modifie l'événement ou toute la série. Si l'heure de début change, les occurrences supprimées
     * et modifiées à part suivent : elles sont repérées par leur début d'origine, sinon une
     * occurrence supprimée réapparaîtrait.
     */
    private fun editSeries(cal: ICalComponent, master: ICalComponent, zone: ZoneId, edit: (ICalComponent) -> Unit) {
        val before = master.dtStart
        edit(master)
        master.touch(bumpSequence = true)
        val after = master.dtStart ?: return
        if (before == null || after == before) return
        // Décalage en heure locale de l'événement : le même toute l'année, malgré l'heure d'été.
        val z = before.zone(zone)
        val delta = Duration.between(before.localDateTime(z), after.localDateTime(z))
        fun moved(d: ICalDate) = after.withLocal(d.localDateTime(z).plus(delta).atZone(z).withZoneSameInstant(after.zone(z)).toLocalDateTime())
        val excluded = master.props("EXDATE").flatMap { p -> p.value.split(',').mapNotNull { ICalDate.parse(it, p.param("TZID"), p.param("VALUE")) } }
        master.remove("EXDATE")
        excluded.forEach { master.properties += property("EXDATE", moved(it)) }
        cal.overrides("VEVENT").forEach { ov -> ov.recurrenceId?.let { moved(it).writeTo(ov, "RECURRENCE-ID") } }
    }

    /** Termine une série juste avant [rid] (UNTIL) et retire les exceptions postérieures. */
    private fun endSeriesBefore(cal: ICalComponent, master: ICalComponent, rid: ICalDate, zone: ZoneId) {
        val rule = master.rrule ?: return
        val until: ICalDate = if (rid.isAllDay) ICalDate.Day(rid.localDate(zone).minusDays(1))
        else ICalDate.Zoned(rid.toInstant(zone).minusSeconds(1).atZone(ZoneOffset.UTC), true)
        master.rrule = rule.copy(until = until, count = null)
        cal.components.removeAll { it.name == "VEVENT" && it.recurrenceId?.let { r -> r >= rid } == true }
        master.touch(bumpSequence = true)
    }

    /** Occurrences restantes à partir de [rid]. COUNT compte aussi les occurrences supprimées. */
    private fun remaining(count: Int?, master: ICalComponent, rid: ICalDate, zone: ZoneId): Int? {
        val rule = master.rrule ?: return null
        val start = master.dtStart ?: return count
        if (count == null) return null
        val z = start.zone(zone)
        return (count - rule.expand(start.localDateTime(z), rid.localDateTime(z)).count()).coerceAtLeast(1)
    }

    private fun ICalComponent.startsAt(rid: ICalDate, zone: ZoneId) = dtStart?.localDateTime(zone) == rid.localDateTime(zone)

    private fun ICalComponent.override(rid: ICalDate, zone: ZoneId) =
        overrides("VEVENT").firstOrNull { it.recurrenceId?.localDateTime(zone) == rid.localDateTime(zone) }

    private fun ICalDate.zone(default: ZoneId): ZoneId = (this as? ICalDate.Zoned)?.dateTime?.zone ?: default

    /** Écrit par le socle, pour garder le nom de fuseau et le type (jour, heure) tels quels. */
    private fun property(name: String, d: ICalDate): ICalProperty = ICalComponent("VEVENT").also { d.writeTo(it, name) }.prop(name)!!
}
