package app.myown.agenda.ui

import app.myown.agenda.data.Attendee
import app.myown.agenda.data.Attendees
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Scope
import app.myown.core.ical.Alarm
import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalParser
import app.myown.core.ical.RRule
import app.myown.core.ical.alarms
import app.myown.core.ical.description
import app.myown.core.ical.dtEnd
import app.myown.core.ical.dtStart
import app.myown.core.ical.eventDuration
import app.myown.core.ical.location
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import app.myown.core.ical.recurrenceId
import app.myown.core.ical.rrule
import app.myown.core.ical.summary
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/** Contenu de l'écran d'édition d'un événement, sans rien d'Android : testable tel quel. */
internal data class EventDraft(
    val title: String = "",
    val allDay: Boolean = false,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val location: String = "",
    val notes: String = "",
    val calendarUrl: String?,
    val rule: RRule? = null,
    val alarms: List<Int> = emptyList(), // minutes avant le début
    val otherAlarms: List<Alarm> = emptyList(), // à date fixe, ou calés sur la fin
    val attendees: List<Attendee> = emptyList(),
) {
    /** Tous les rappels à écrire dans l'événement. */
    fun allAlarms(): List<Alarm> = alarms.map { Alarm(Duration.ofMinutes(-it.toLong())) } + otherAlarms

    /**
     * Change le début en gardant la durée. Pour une copie, les rappels à date fixe suivent
     * ([moveFixedAlarms]) : sinon ils resteraient à la date de l'original, souvent déjà passée.
     */
    fun movedTo(newStart: LocalDateTime, moveFixedAlarms: Boolean, zone: ZoneId): EventDraft = copy(
        start = newStart, end = newStart.plus(Duration.between(start, end)),
        otherAlarms = if (moveFixedAlarms) otherAlarms.shifted(Duration.between(start, newStart), zone) else otherAlarms,
    )

    /**
     * Écrit le brouillon dans l'événement [c]. [original] : le brouillon à l'ouverture, null pour
     * une création. [occ] : l'occurrence ouverte d'une série.
     */
    fun applyTo(c: ICalComponent, original: EventDraft?, occ: Occurrence?, scope: Scope, zone: ZoneId, untitled: String, me: String? = null, myName: String? = null) {
        c.summary = title.trim().ifEmpty { untitled }
        val oldStart = c.dtStart
        // « Tous les événements » depuis une occurrence : on applique le décalage à la
        // série (sinon toute la série partirait de la date de cette occurrence).
        val newStart = if (scope == Scope.ALL && occ?.originalStart != null && oldStart != null)
            oldStart.localDateTime(zone).plus(Duration.between(occ.start, start)) else start
        val newEnd = newStart.plus(Duration.between(start, end))
        if (allDay) {
            c.dtStart = ICalDate.Day(newStart.toLocalDate())
            c.dtEnd = ICalDate.Day(newEnd.toLocalDate().plusDays(1))
        } else {
            // On garde le fuseau d'origine de l'événement s'il en avait un.
            val zoned = (oldStart as? ICalDate.Zoned)?.takeIf { !it.utc }
            fun date(d: LocalDateTime): ICalDate =
                zoned?.withLocal(d.atZone(zone).withZoneSameInstant(zoned.dateTime.zone).toLocalDateTime()) ?: ICalDate.zoned(d, zone)
            c.dtStart = date(newStart)
            c.dtEnd = date(newEnd)
        }
        c.remove("DURATION")
        c.location = location.ifBlank { null }
        c.description = notes.ifBlank { null }
        // Règle non touchée : on garde celle de l'événement, déjà ajustée pour « et les suivants ».
        if (c.recurrenceId == null && (original == null || rule != original.rule)) c.rrule = rule
        if (original == null || allAlarms() != original.allAlarms()) c.alarms = allAlarms()
        if (attendees != original?.attendees.orEmpty()) Attendees.write(c, attendees, me, myName)
    }

    companion object {
        /**
         * Préremplit l'écran depuis l'événement [o], ou son occurrence [occ] s'il se répète.
         * [duplicate] : pour une copie, donc sans la récurrence. Null si [o] ne contient pas d'événement.
         */
        fun from(o: CalObject, occ: Occurrence?, duplicate: Boolean, zone: ZoneId): EventDraft? {
            val root = ICalParser.parse(o.ics)
            val master = root.master("VEVENT") ?: return null
            val comp = occ?.originalStart?.let { rid -> root.overrides("VEVENT").firstOrNull { it.recurrenceId?.localDateTime(zone) == rid.localDateTime(zone) } } ?: master
            val ownStart = comp.dtStart!!.localDateTime(zone)
            val start = occ?.start ?: ownStart
            val duration = comp.eventDuration(zone)
            val allDay = comp.dtStart?.isAllDay == true
            val (other, beforeStart) = comp.alarms.partition { it.relatedToEnd || it.absolute != null }
            return EventDraft(
                title = comp.summary ?: "", allDay = allDay, start = start,
                end = if (allDay) start.plus(duration).minusDays(1) else start.plus(duration),
                location = comp.location ?: "", notes = comp.description ?: "", calendarUrl = o.calendarUrl,
                rule = if (duplicate) null else master.rrule,
                alarms = beforeStart.map { (-it.trigger.toMinutes()).toInt() },
                // Une copie n'invite personne d'elle-même : le serveur enverrait des e-mails.
                attendees = if (duplicate) emptyList() else Attendees.of(comp),
                // Copie d'une occurrence suivante : la date fixe est décalée comme l'occurrence.
                otherAlarms = if (duplicate) other.shifted(Duration.between(ownStart, start), zone) else other,
            )
        }
    }
}

/** Décale les rappels à date fixe, à la même heure locale ; les autres suivent déjà l'événement. */
private fun List<Alarm>.shifted(delta: Duration, zone: ZoneId): List<Alarm> = if (delta.isZero) this else map { a ->
    a.absolute?.let { a.copy(absolute = ICalDate.of(it.localDateTime(zone).plus(delta).atZone(zone).toInstant())) } ?: a
}
