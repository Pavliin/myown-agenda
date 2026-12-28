package app.myown.agenda

import app.myown.agenda.data.IcsFile
import app.myown.core.ical.ICalParser
import app.myown.core.ical.dtStart
import app.myown.core.ical.master
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Fichiers .ics reçus (AGE-20) et partagés (AGE-21). */
class IcsFileTest {
    private fun cal(vararg lines: String) = (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "METHOD:REQUEST") + lines + "END:VCALENDAR").joinToString("\r\n", postfix = "\r\n")
    private fun event(vararg lines: String) = arrayOf("BEGIN:VEVENT", *lines, "END:VEVENT")
    private val paris = arrayOf("BEGIN:VTIMEZONE", "TZID:Europe/Paris", "BEGIN:STANDARD", "DTSTART:19701025T030000", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "END:STANDARD", "END:VTIMEZONE")

    @Test fun readsSeveralEventsWithTheirExceptions() {
        val file = cal(
            *paris,
            *event("UID:a", "DTSTART;TZID=Europe/Paris:20270104T100000", "RRULE:FREQ=WEEKLY", "SUMMARY:Judo"),
            *event("UID:a", "RECURRENCE-ID;TZID=Europe/Paris:20270111T100000", "DTSTART;TZID=Europe/Paris:20270111T110000", "SUMMARY:Judo (décalé)"),
            *event("UID:b", "DTSTART;VALUE=DATE:20270105", "SUMMARY:Férié"),
        )
        val (judo, holiday) = IcsFile.read(file).also { assertEquals(2, it.size) }
        assertEquals("Judo", judo.title)
        assertEquals(2, ICalParser.parse(judo.ics).children("VEVENT").size)
        assertTrue(judo.ics.contains("BEGIN:VTIMEZONE"))
        // Un objet CalDAV n'a ni METHOD, ni fuseau inutile.
        assertFalse(judo.ics.contains("METHOD"))
        assertEquals("Férié", holiday.title)
        assertFalse(holiday.ics.contains("VTIMEZONE"))
    }

    @Test fun readsSeveralCalendarsInOneFile() {
        val file = "\uFEFF" + cal(*event("UID:a", "DTSTART:20270104T100000Z")) + cal(*event("UID:b", "DTSTART:20270104T100000Z"))
        assertEquals(listOf("a", "b"), IcsFile.read(file).map { it.uid })
    }

    @Test fun missingUidIsStable() {
        val file = cal(*event("DTSTART:20270104T100000Z", "SUMMARY:Sans UID"))
        assertEquals(IcsFile.read(file).single().uid, IcsFile.read(file).single().uid)
    }

    @Test fun rejectsOtherFiles() {
        for (bad in listOf("", "<html></html>", "BEGIN:VCARD\r\nEND:VCARD\r\n")) assertThrows(Exception::class.java) { IcsFile.read(bad) }
        assertTrue(IcsFile.read(cal("BEGIN:VTODO", "UID:t", "SUMMARY:Tâche", "END:VTODO")).isEmpty())
    }

    @Test fun sharedFileOnlyDescribesTheEvent() {
        val ics = cal(
            *paris,
            *event("UID:a", "DTSTART;TZID=Europe/Paris:20270104T100000", "DTEND;TZID=Europe/Paris:20270104T110000", "SUMMARY:Dîner\\, chez nous", "LOCATION:Lyon",
                "ORGANIZER;CN=Robin:mailto:robin@cloud.exemple.fr", "ATTENDEE:mailto:ami@exemple.fr", "ATTACH:https://cloud.exemple.fr/f/12", "URL:https://cloud.exemple.fr/apps/calendar",
                "X-NC-OWNER:robin", "BEGIN:VALARM", "ACTION:EMAIL", "TRIGGER:-PT5M", "ATTENDEE:mailto:robin@cloud.exemple.fr", "END:VALARM"),
        )
        val out = IcsFile.share(ics)
        assertFalse(out, out.contains("exemple") || out.contains("robin", ignoreCase = true))
        val back = IcsFile.read(out).single()
        assertEquals("Dîner, chez nous", back.title)
        val e = ICalParser.parse(back.ics).master("VEVENT")!!
        assertEquals("Lyon", e.value("LOCATION"))
        assertEquals(LocalDateTime.of(2027, 1, 4, 10, 0), e.dtStart!!.localDateTime(ZoneId.of("Europe/Paris")))
    }

    @Test fun fileNameIsSafe() {
        assertEquals("Dîner chez nous.ics", IcsFile.fileName("Dîner / chez: nous?"))
        assertEquals("event.ics", IcsFile.fileName("../"))
    }
}
