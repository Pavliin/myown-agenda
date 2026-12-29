package app.myown.agenda

import app.myown.agenda.data.CalObject
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.InstanceExpander
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Pending
import app.myown.agenda.ui.EventDraft
import app.myown.core.ical.Alarm
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.ICalParser
import app.myown.core.ical.RRule
import app.myown.core.ical.alarms
import app.myown.core.ical.master
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Préremplissage de l'écran d'édition, surtout pour « Dupliquer ». */
class EventDraftTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val cal = CalendarEntity("c/", "Perso", "#3366CC", true, false, null, true, true, null, 0, true, true)

    private fun obj(vararg lines: String): CalObject {
        val ics = (listOf("BEGIN:VCALENDAR") + lines + "END:VCALENDAR").joinToString("\r\n", postfix = "\r\n")
        return CalObject.from("c/x.ics", "c/", "e1", ics, ics, Pending.NONE, zone)!!
    }

    private fun alarm(trigger: String) = arrayOf("BEGIN:VALARM", "ACTION:DISPLAY", trigger, "END:VALARM")

    private fun occurrence(o: CalObject, day: LocalDate): Occurrence =
        InstanceExpander(zone).expand(listOf(o), mapOf("c/" to cal), day, day.plusDays(1)).single { it.startDate == day }

    private fun meeting(vararg extra: String) = obj(
        "BEGIN:VEVENT", "UID:x",
        "DTSTART;TZID=Europe/Paris:20261207T100000", "DTEND;TZID=Europe/Paris:20261207T113000",
        "SUMMARY:Réunion", "LOCATION:Salle 2", "DESCRIPTION:Ordre du jour", *extra, "END:VEVENT",
    )

    private val threeAlarms = arrayOf(
        *alarm("TRIGGER:-PT15M"), *alarm("TRIGGER;RELATED=END:-PT5M"), *alarm("TRIGGER;VALUE=DATE-TIME:20261206T170000Z"),
    )

    private fun List<Alarm>.fixed(): List<LocalDateTime> = mapNotNull { it.absolute?.localDateTime(zone) }

    @Test fun copyKeepsContentWithoutRecurrence() {
        val o = meeting("RRULE:FREQ=WEEKLY")
        val d = EventDraft.from(o, null, duplicate = true, zone)!!
        assertEquals("Réunion", d.title)
        assertEquals("Salle 2", d.location)
        assertEquals("Ordre du jour", d.notes)
        assertEquals("c/", d.calendarUrl)
        assertEquals(LocalDateTime.of(2026, 12, 7, 10, 0), d.start)
        assertEquals(LocalDateTime.of(2026, 12, 7, 11, 30), d.end)
        assertNull(d.rule)
    }

    @Test fun editKeepsRecurrence() {
        val d = EventDraft.from(meeting("RRULE:FREQ=WEEKLY"), null, duplicate = false, zone)!!
        assertNotNull(d.rule)
        assertEquals(RRule.Freq.WEEKLY, d.rule!!.freq)
    }

    @Test fun copyKeepsEveryKindOfAlarm() {
        val d = EventDraft.from(meeting(*threeAlarms), null, duplicate = true, zone)!!
        assertEquals(listOf(15), d.alarms)
        assertEquals(1, d.otherAlarms.count { it.relatedToEnd && it.trigger == Duration.ofMinutes(-5) })
        assertEquals(listOf(LocalDateTime.of(2026, 12, 6, 18, 0)), d.otherAlarms.fixed())
    }

    /** Ce qui est écrit à l'enregistrement se relit à l'identique. */
    @Test fun alarmsSurviveSaving() {
        val source = meeting(*threeAlarms)
        val ev = ICalFactory.newComponent("VEVENT")
        ev.alarms = EventDraft.from(source, null, duplicate = true, zone)!!.allAlarms()
        val saved = ICalParser.parse(ICalFactory.newCalendar(ev).serialize()).master("VEVENT")!!.alarms
        assertEquals(ICalParser.parse(source.ics).master("VEVENT")!!.alarms.toSet(), saved.toSet())
    }

    @Test fun fixedAlarmFollowsTheCopyOnly() {
        val d = EventDraft.from(meeting(*threeAlarms), null, duplicate = true, zone)!!
        val newStart = LocalDateTime.of(2026, 12, 14, 9, 0)
        val copy = d.movedTo(newStart, moveFixedAlarms = true, zone)
        assertEquals(newStart, copy.start)
        assertEquals(LocalDateTime.of(2026, 12, 14, 10, 30), copy.end)
        assertEquals(listOf(LocalDateTime.of(2026, 12, 13, 17, 0)), copy.otherAlarms.fixed())
        assertEquals(1, copy.otherAlarms.count { it.relatedToEnd && it.trigger == Duration.ofMinutes(-5) })
        assertEquals(d.otherAlarms, d.movedTo(newStart, moveFixedAlarms = false, zone).otherAlarms)
    }

    @Test fun copyOfALaterOccurrenceUsesItsDate() {
        val o = meeting("RRULE:FREQ=WEEKLY", *threeAlarms)
        val d = EventDraft.from(o, occurrence(o, LocalDate.of(2026, 12, 21)), duplicate = true, zone)!!
        assertEquals(LocalDateTime.of(2026, 12, 21, 10, 0), d.start)
        assertEquals(LocalDateTime.of(2026, 12, 21, 11, 30), d.end)
        assertNull(d.rule)
        assertEquals(listOf(LocalDateTime.of(2026, 12, 20, 18, 0)), d.otherAlarms.fixed())
    }

    @Test fun copyOfAModifiedOccurrenceUsesItsContent() {
        val o = obj(
            "BEGIN:VEVENT", "UID:x", "DTSTART;TZID=Europe/Paris:20261207T100000", "DTEND;TZID=Europe/Paris:20261207T110000",
            "RRULE:FREQ=WEEKLY;COUNT=4", "SUMMARY:Réunion", "END:VEVENT",
            "BEGIN:VEVENT", "UID:x", "RECURRENCE-ID;TZID=Europe/Paris:20261221T100000",
            "DTSTART;TZID=Europe/Paris:20261222T150000", "DTEND;TZID=Europe/Paris:20261222T170000", "SUMMARY:Réunion décalée", "END:VEVENT",
        )
        val d = EventDraft.from(o, occurrence(o, LocalDate.of(2026, 12, 22)), duplicate = true, zone)!!
        assertEquals("Réunion décalée", d.title)
        assertEquals(LocalDateTime.of(2026, 12, 22, 15, 0), d.start)
        assertEquals(LocalDateTime.of(2026, 12, 22, 17, 0), d.end)
    }

    @Test fun allDayCopyEndsOnItsLastDay() {
        val o = obj("BEGIN:VEVENT", "UID:x", "DTSTART;VALUE=DATE:20261224", "DTEND;VALUE=DATE:20261227", "SUMMARY:Congés", "END:VEVENT")
        val d = EventDraft.from(o, null, duplicate = true, zone)!!
        assertEquals(true, d.allDay)
        assertEquals(LocalDate.of(2026, 12, 24), d.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 26), d.end.toLocalDate())
    }

    @Test fun sourceIsNotModified() {
        val o = meeting("RRULE:FREQ=WEEKLY", *threeAlarms)
        val before = o.copy()
        EventDraft.from(o, null, duplicate = true, zone)!!.movedTo(LocalDateTime.of(2027, 1, 4, 10, 0), moveFixedAlarms = true, zone)
        assertEquals(before, o)
    }
}
