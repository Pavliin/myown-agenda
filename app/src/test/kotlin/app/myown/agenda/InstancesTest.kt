package app.myown.agenda

import app.myown.agenda.ui.hourLabel
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.InstanceExpander
import app.myown.agenda.data.OccKind
import app.myown.agenda.data.Pending
import app.myown.agenda.ui.layoutColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class InstancesTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val cal = CalendarEntity("c/", "Perso", "#3366CC", true, false, null, true, true, null, 0, true, true)

    private fun obj(ics: String) = CalObject.from("c/x.ics", "c/", "e1", ics, ics, Pending.NONE, zone)!!

    @Test fun weeklyWithOverrideAndExdate() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:x
            DTSTART;TZID=Europe/Paris:20261207T100000
            DTEND;TZID=Europe/Paris:20261207T110000
            RRULE:FREQ=WEEKLY;COUNT=4
            EXDATE;TZID=Europe/Paris:20261214T100000
            SUMMARY:Réunion
            END:VEVENT
            BEGIN:VEVENT
            UID:x
            RECURRENCE-ID;TZID=Europe/Paris:20261221T100000
            DTSTART;TZID=Europe/Paris:20261222T150000
            DTEND;TZID=Europe/Paris:20261222T160000
            SUMMARY:Réunion décalée
            END:VEVENT
            END:VCALENDAR
        """.trimIndent().replace("\n", "\r\n")
        val o = obj(ics)
        val occ = InstanceExpander(zone).expand(listOf(o), mapOf("c/" to cal), LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        assertEquals(listOf("2026-12-07T10:00", "2026-12-22T15:00", "2026-12-28T10:00"), occ.map { it.start.toString() }.sorted())
        assertEquals("Réunion décalée", occ.first { it.start.dayOfMonth == 22 }.title)
        assertTrue(o.lastEnd > o.firstStart)
    }

    @Test fun deadlineHasLeadDays() {
        val ics = "BEGIN:VCALENDAR\r\nBEGIN:VTODO\r\nUID:t\r\nDUE;VALUE=DATE:20261220\r\nSUMMARY:Rapport\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"
        val occ = InstanceExpander(zone).expand(listOf(obj(ics)), mapOf("c/" to cal), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)).single()
        assertEquals(OccKind.DEADLINE, occ.kind)
        assertEquals(LocalDate.of(2026, 12, 14), occ.leadFrom)
        assertEquals(LocalDate.of(2026, 12, 20), occ.startDate)
    }

    @Test fun overlappingEventsSplitInColumns() {
        val ics = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:a\r\nDTSTART:20261216T090000\r\nDTEND:20261216T100000\r\nSUMMARY:A\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val base = InstanceExpander(zone).expand(listOf(obj(ics)), mapOf("c/" to cal), LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 17)).single()
        val b = base.copy(key = "b", start = LocalDateTime.of(2026, 12, 16, 9, 30), end = LocalDateTime.of(2026, 12, 16, 11, 0))
        val c = base.copy(key = "c", start = LocalDateTime.of(2026, 12, 16, 12, 0), end = LocalDateTime.of(2026, 12, 16, 13, 0))
        val laid = layoutColumns(listOf(base, b, c)).associate { it.first.key to (it.second to it.third) }
        assertEquals(0 to 2, laid[base.key]); assertEquals(1 to 2, laid["b"]); assertEquals(0 to 1, laid["c"])
    }

    @Test fun hourColumnFollowsThePhoneFormat() {
        assertEquals("09:00", hourLabel(9, h24 = true, Locale.FRENCH))
        assertEquals("13:00", hourLabel(13, h24 = true, Locale.FRENCH))
        assertEquals("9 AM", hourLabel(9, h24 = false, Locale.ENGLISH))
        assertEquals("12 PM", hourLabel(12, h24 = false, Locale.ENGLISH))
        assertEquals("1 PM", hourLabel(13, h24 = false, Locale.ENGLISH))
    }
}
