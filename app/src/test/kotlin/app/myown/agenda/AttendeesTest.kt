package app.myown.agenda

import app.myown.agenda.data.Attendee
import app.myown.agenda.data.Attendees
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.Pending
import app.myown.agenda.data.Scope
import app.myown.agenda.ui.EventDraft
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalParser
import app.myown.core.ical.dtEnd
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Répondre à une invitation (AGE-24) et inviter (AGE-25). */
class AttendeesTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val me = setOf("moi@exemple.org")

    private fun ics(vararg lines: String) = (listOf("BEGIN:VCALENDAR", "BEGIN:VEVENT", "UID:x", "SEQUENCE:3", "SUMMARY:Repas",
        "DTSTART;TZID=Europe/Paris:20261207T100000", "DTEND;TZID=Europe/Paris:20261207T110000") + lines + listOf("END:VEVENT", "END:VCALENDAR")).joinToString("\r\n", postfix = "\r\n")

    private val invited = arrayOf("ORGANIZER;CN=Ana:mailto:ana@exemple.org", "ATTENDEE;CN=Moi;PARTSTAT=NEEDS-ACTION;RSVP=TRUE;X-A=1:MAILTO:Moi@exemple.org",
        "ATTENDEE;CN=\"Léo, le grand\";PARTSTAT=ACCEPTED:mailto:leo@exemple.org")

    private fun master(ics: String) = ICalParser.parse(ics).master("VEVENT")!!

    @Test fun buttonsOnlyForInvitedPeople() {
        val e = master(ics(*invited))
        assertEquals("NEEDS-ACTION", Attendees.invitation(e, me)!!.status)
        assertNull(Attendees.invitation(e, setOf("autre@exemple.org")))
        assertNull(Attendees.invitation(e, emptySet()))
        // L'organisateur qui figure dans sa propre liste ne se répond pas à lui-même.
        assertNull(Attendees.invitation(master(ics("ORGANIZER:mailto:moi@exemple.org", "ATTENDEE:mailto:moi@exemple.org")), me))
    }

    @Test fun answerOnlyChangesMyLine() {
        val out = Attendees.respond(ics(*invited), null, me, "ACCEPTED", zone)!!
        val e = master(out)
        assertEquals(listOf("ACCEPTED", "ACCEPTED"), Attendees.of(e).map { it.status })
        assertEquals("1", e.props("ATTENDEE")[0].param("X-A"))
        assertEquals("Léo, le grand", Attendees.of(e)[1].name)
        assertEquals("3", e.value("SEQUENCE"))
        assertNull(Attendees.respond(ics(*invited), null, setOf("autre@exemple.org"), "ACCEPTED", zone))
    }

    @Test fun answerForOneOccurrenceOrTheWholeSeries() {
        val series = ics("RRULE:FREQ=DAILY;COUNT=5", *invited)
        val rid = ICalDate.zoned(LocalDateTime.of(2026, 12, 9, 10, 0), zone)
        val one = ICalParser.parse(Attendees.respond(series, rid, me, "DECLINED", zone)!!)
        assertEquals("NEEDS-ACTION", Attendees.invitation(one.master("VEVENT")!!, me)!!.status)
        val ov = one.overrides("VEVENT").single()
        assertEquals("DECLINED", Attendees.invitation(ov, me)!!.status)
        assertEquals(LocalDateTime.of(2026, 12, 9, 11, 0), ov.dtEnd!!.localDateTime(zone))

        // Pour toute la série, l'exception suit aussi.
        val all = ICalParser.parse(Attendees.respond(one.serialize(), null, me, "TENTATIVE", zone)!!)
        assertTrue(all.children("VEVENT").all { Attendees.invitation(it, me)!!.status == "TENTATIVE" })
    }

    @Test fun addresses() {
        for (ok in listOf("a@b.fr", "prenom.nom+tri@sous.domaine.org")) assertTrue(ok, Attendees.isValidEmail(ok))
        for (bad in listOf("", "a", "a@b", "a b@c.fr", "a@b.fr, c@d.fr", "a@@b.fr", "a@b..fr", "x;y@b.fr", "a@b.fr\r\nX:1")) assertFalse(bad, Attendees.isValidEmail(bad))
    }

    private fun edit(ics: String, change: (EventDraft) -> EventDraft): String {
        val o = CalObject.from("c/x.ics", "c/", "e", ics, ics, Pending.NONE, zone)!!
        val original = EventDraft.from(o, null, duplicate = false, zone)!!
        val cal = ICalParser.parse(ics)
        change(original).applyTo(cal.master("VEVENT")!!, original, null, Scope.ALL, zone, "", "moi@exemple.org", "Robin: moi")
        return cal.serialize()
    }

    @Test fun invitingMakesMeTheOrganizer() {
        val e = master(edit(ics()) { it.copy(attendees = listOf(Attendee("ana@exemple.org"))) })
        assertEquals("moi@exemple.org", Attendees.organizer(e))
        assertEquals("NEEDS-ACTION", e.prop("ATTENDEE")!!.param("PARTSTAT"))
        assertEquals("TRUE", e.prop("ATTENDEE")!!.param("RSVP"))
        assertTrue(Attendees.canInvite(e, me))
        assertFalse(Attendees.canInvite(master(ics(*invited)), me))
        assertFalse(Attendees.canInvite(null, emptySet()))
        // Plus personne : l'événement redevient ordinaire.
        assertNull(Attendees.organizer(master(edit(e.let { ics("ORGANIZER:mailto:moi@exemple.org", "ATTENDEE:mailto:ana@exemple.org") }) { it.copy(attendees = emptyList()) })))
    }

    @Test fun editingAnythingElseKeepsAnswers() {
        val before = master(ics(*invited)).props("ATTENDEE").map { it.toString() }
        assertEquals(before, master(edit(ics(*invited)) { it.copy(title = "Dîner") }).props("ATTENDEE").map { it.toString() })
        // Ajouter quelqu'un ne touche pas les autres lignes non plus.
        assertEquals(before, master(edit(ics(*invited)) { it.copy(attendees = it.attendees + Attendee("zoe@exemple.org")) }).props("ATTENDEE").take(2).map { it.toString() })
    }

    @Test fun copyInvitesNobody() {
        val i = ics(*invited)
        assertTrue(EventDraft.from(CalObject.from("c/x.ics", "c/", "e", i, i, Pending.NONE, zone)!!, null, duplicate = true, zone)!!.attendees.isEmpty())
    }
}
