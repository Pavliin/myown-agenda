package app.myown.agenda

import app.myown.agenda.data.CalObject
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.EventChanges
import app.myown.agenda.data.InstanceExpander
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Pending
import app.myown.agenda.data.Scope
import app.myown.agenda.ui.EventDraft
import app.myown.core.ical.ICalParser
import app.myown.core.ical.RRule
import app.myown.core.ical.master
import app.myown.core.ical.rrule
import app.myown.core.ical.summary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Modifier et supprimer un événement récurrent, pour les trois portées, comme le fait l'écran d'édition. */
class EventChangesTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val cal = CalendarEntity("c/", "Perso", "#3366CC", true, false, null, true, true, null, 0, true, true)

    private fun ics(vararg lines: String) =
        (listOf("BEGIN:VCALENDAR", "BEGIN:VEVENT", "UID:x") + lines + listOf("END:VEVENT", "END:VCALENDAR")).joinToString("\r\n", postfix = "\r\n")

    /** Chaque jour à 10 h, à partir du 7 décembre 2026. */
    private fun timed(rule: String, vararg extra: String) = ics(
        "DTSTART;TZID=Europe/Paris:20261207T100000", "DTEND;TZID=Europe/Paris:20261207T110000", "SUMMARY:Cours", "RRULE:$rule", *extra)

    private fun allDay(rule: String) = ics("DTSTART;VALUE=DATE:20261207", "DTEND;VALUE=DATE:20261208", "SUMMARY:Cours", "RRULE:$rule")

    private fun obj(ics: String) = CalObject.from("c/x.ics", "c/", "e1", ics, ics, Pending.NONE, zone)!!

    private fun occurrences(ics: String): List<Occurrence> =
        InstanceExpander(zone).expand(listOf(obj(ics)), mapOf("c/" to cal), LocalDate.of(2026, 12, 1), LocalDate.of(2027, 2, 1)).sortedBy { it.start }

    private fun days(ics: String) = occurrences(ics).map { it.start.dayOfMonth }

    /** Ouvre l'occurrence n° [index], la modifie dans l'écran, enregistre avec la portée [scope]. */
    private fun edit(ics: String, index: Int, scope: Scope, change: (EventDraft) -> EventDraft): EventChanges.Result {
        val occ = occurrences(ics)[index]
        val original = EventDraft.from(obj(ics), occ, duplicate = false, zone)!!
        val draft = change(original)
        return EventChanges.save(ics, occ.originalStart, scope, zone) { draft.applyTo(it, original, occ, scope, zone, "Sans titre") }!!
    }

    private fun delete(ics: String, index: Int, scope: Scope) = EventChanges.delete(ics, occurrences(ics)[index].originalStart, scope, zone)!!

    private fun EventDraft.later(hours: Long) = copy(start = start.plusHours(hours), end = end.plusHours(hours))

    // ------------------------------------------------------------ Modifier

    @Test fun editThisOccurrenceOnly() {
        val r = edit(timed("FREQ=DAILY;COUNT=5"), 2, Scope.THIS) { it.copy(title = "Examen").later(2) }
        assertNull(r.newSeries)
        val occs = occurrences(r.ics!!)
        assertEquals(listOf("Cours", "Cours", "Examen", "Cours", "Cours"), occs.map { it.title })
        assertEquals(LocalDateTime.of(2026, 12, 9, 12, 0), occs[2].start)
        assertEquals(LocalDateTime.of(2026, 12, 9, 13, 0), occs[2].end)
        assertEquals(LocalDateTime.of(2026, 12, 10, 10, 0), occs[3].start)
    }

    @Test fun editSameOccurrenceTwiceKeepsOneException() {
        val once = edit(timed("FREQ=DAILY;COUNT=5"), 2, Scope.THIS) { it.copy(title = "Examen") }.ics!!
        val twice = edit(once, 2, Scope.THIS) { it.copy(title = "Examen final") }.ics!!
        assertEquals(listOf("Cours", "Cours", "Examen final", "Cours", "Cours"), occurrences(twice).map { it.title })
    }

    @Test fun editFollowingSplitsALimitedSeries() {
        val r = edit(timed("FREQ=DAILY;COUNT=10"), 3, Scope.FOLLOWING) { it.copy(title = "Nouveau") }
        assertEquals(listOf(7, 8, 9), days(r.ics!!))
        assertEquals(listOf(10, 11, 12, 13, 14, 15, 16), days(r.newSeries!!))
        assertTrue(occurrences(r.newSeries!!).all { it.title == "Nouveau" })
        assertNotEquals("x", ICalParser.parse(r.newSeries!!).master("VEVENT")!!.value("UID"))
    }

    @Test fun editFollowingCountsDeletedOccurrences() {
        // La 2e est supprimée : elle compte quand même dans les 10 de la règle.
        val r = edit(timed("FREQ=DAILY;COUNT=10", "EXDATE;TZID=Europe/Paris:20261208T100000"), 2, Scope.FOLLOWING) { it.copy(title = "Nouveau") }
        assertEquals(listOf(7, 9), days(r.ics!!))
        assertEquals(listOf(10, 11, 12, 13, 14, 15, 16), days(r.newSeries!!))
    }

    @Test fun editFollowingKeepsEndDate() {
        val r = edit(timed("FREQ=DAILY;UNTIL=20261212T225959Z"), 3, Scope.FOLLOWING) { it.copy(title = "Nouveau") }
        assertEquals(listOf(7, 8, 9), days(r.ics!!))
        assertEquals(listOf(10, 11, 12), days(r.newSeries!!))
    }

    @Test fun editFollowingKeepsEndlessSeriesEndless() {
        val r = edit(timed("FREQ=WEEKLY"), 1, Scope.FOLLOWING) { it.later(1) }
        assertEquals(1, occurrences(r.ics!!).size)
        val rule = ICalParser.parse(r.newSeries!!).master("VEVENT")!!.rrule!!
        assertNull(rule.count)
        assertNull(rule.until)
        assertEquals(LocalDateTime.of(2026, 12, 14, 11, 0), occurrences(r.newSeries!!).first().start)
    }

    @Test fun editFollowingUsesTheRecurrenceChosenOnScreen() {
        val r = edit(timed("FREQ=DAILY;COUNT=10"), 3, Scope.FOLLOWING) { it.copy(rule = RRule(RRule.Freq.DAILY, interval = 2, count = 3)) }
        assertEquals(listOf(7, 8, 9), days(r.ics!!))
        assertEquals(listOf(10, 12, 14), days(r.newSeries!!))
    }

    @Test fun editFollowingFromTheFirstChangesTheWholeSeries() {
        val r = edit(timed("FREQ=DAILY;COUNT=3"), 0, Scope.FOLLOWING) { it.copy(title = "Nouveau") }
        assertNull(r.newSeries)
        assertEquals(listOf("Nouveau", "Nouveau", "Nouveau"), occurrences(r.ics!!).map { it.title })
    }

    @Test fun editAllFromALaterOccurrence() {
        val r = edit(timed("FREQ=DAILY;COUNT=3"), 2, Scope.ALL) { it.copy(title = "Nouveau").later(1) }
        assertNull(r.newSeries)
        val occs = occurrences(r.ics!!)
        assertEquals(listOf(7, 8, 9), occs.map { it.start.dayOfMonth })
        assertTrue(occs.all { it.start.hour == 11 && it.title == "Nouveau" })
    }

    @Test fun editAllKeepsDeletedAndChangedOccurrences() {
        val deleted = delete(timed("FREQ=DAILY;COUNT=4"), 1, Scope.THIS).ics!!
        val changed = edit(deleted, 1, Scope.THIS) { it.copy(title = "Examen") }.ics!!
        val occs = occurrences(edit(changed, 0, Scope.ALL) { it.later(1) }.ics!!)
        assertEquals(listOf(7, 9, 10), occs.map { it.start.dayOfMonth })
        assertEquals(listOf("Cours", "Examen", "Cours"), occs.map { it.title })
    }

    @Test fun editAllDaySeries() {
        val ics = allDay("FREQ=DAILY;COUNT=10")
        val one = occurrences(edit(ics, 2, Scope.THIS) { it.copy(title = "Pont") }.ics!!)
        assertEquals(10, one.size)
        assertEquals("Pont", one[2].title)
        assertTrue(one[2].allDay)

        val split = edit(ics, 3, Scope.FOLLOWING) { it.copy(title = "Pont") }
        assertEquals(listOf(7, 8, 9), days(split.ics!!))
        assertEquals(listOf(10, 11, 12, 13, 14, 15, 16), days(split.newSeries!!))

        val all = occurrences(edit(ics, 3, Scope.ALL) { it.copy(start = it.start.plusDays(1), end = it.end.plusDays(1)) }.ics!!)
        assertEquals(10, all.size)
        assertEquals(8, all.first().start.dayOfMonth)
        assertTrue(all.all { it.allDay && !it.multiDay })
    }

    @Test fun editKeepsUntouchedRuleAsWritten() {
        val r = edit(timed("FREQ=DAILY;COUNT=5;X-RIEN=1"), 0, Scope.ALL) { it.copy(title = "Nouveau") }
        assertTrue(r.ics!!.contains("RRULE:FREQ=DAILY;COUNT=5;X-RIEN=1"))
        assertEquals("Nouveau", ICalParser.parse(r.ics!!).master("VEVENT")!!.summary)
    }

    @Test fun editKeepsTheZoneOfTheEvent() {
        val ny = ics("DTSTART;TZID=America/New_York:20261207T100000", "DTEND;TZID=America/New_York:20261207T110000", "SUMMARY:Call", "RRULE:FREQ=DAILY;COUNT=3")
        val r = edit(ny, 1, Scope.THIS) { it.copy(title = "Appel") }.ics!!
        // 10 h à New York s'affiche à 16 h ; enregistrer sans toucher l'heure ne la change pas.
        assertTrue(r, r.contains("DTSTART;TZID=America/New_York:20261208T100000"))
        assertEquals(listOf(16, 16, 16), occurrences(r).map { it.start.hour })
    }

    // ------------------------------------------------------------ Déplacer d'un jour (AGE-16)

    private fun rule(ics: String) = ICalParser.parse(ics).master("VEVENT")!!.value("RRULE")

    @Test fun movingASeriesMovesItsRule() {
        val weekly = timed("FREQ=WEEKLY;COUNT=3;BYDAY=MO")
        val r = edit(weekly, 1, Scope.ALL) { it.copy(start = it.start.plusDays(1), end = it.end.plusDays(1)) }
        assertEquals("FREQ=WEEKLY;COUNT=3;BYDAY=TU", rule(r.ics!!))
        assertEquals(listOf(8, 15, 22), days(r.ics!!))

        val split = edit(weekly, 1, Scope.FOLLOWING) { it.copy(start = it.start.plusDays(2), end = it.end.plusDays(2)) }
        assertEquals(listOf(7), days(split.ics!!))
        assertEquals(listOf(16, 23), days(split.newSeries!!))
    }

    @Test fun movingAMonthlySeriesKeepsItsShape() {
        fun moved(rule: String, days: Long) = rule(edit(timed(rule), 0, Scope.ALL) { it.copy(start = it.start.plusDays(days), end = it.end.plusDays(days)) }.ics!!)
        // Le 7 décembre 2026 est le 1er lundi du mois.
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=9", moved("FREQ=MONTHLY;BYMONTHDAY=7", 2))
        assertEquals("FREQ=MONTHLY;BYDAY=2TU", moved("FREQ=MONTHLY;BYDAY=1MO", 1))
        assertEquals("FREQ=MONTHLY;BYDAY=TU;BYSETPOS=2", moved("FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1", 1))
        assertEquals("FREQ=YEARLY;BYMONTHDAY=8;BYMONTH=12", moved("FREQ=YEARLY;BYMONTH=12;BYMONTHDAY=7", 1))
    }

    @Test fun movingASeriesMovesItsEndDate() {
        val r = edit(timed("FREQ=DAILY;UNTIL=20261209T090000Z"), 0, Scope.ALL) { it.copy(start = it.start.plusDays(1), end = it.end.plusDays(1)) }
        assertEquals(listOf(8, 9, 10), days(r.ics!!))
    }

    // ------------------------------------------------------------ Supprimer

    @Test fun deleteThisOccurrenceOnly() {
        assertEquals(listOf(7, 8, 10, 11), days(delete(timed("FREQ=DAILY;COUNT=5"), 2, Scope.THIS).ics!!))
        assertEquals(listOf(7, 8, 10, 11), days(delete(allDay("FREQ=DAILY;COUNT=5"), 2, Scope.THIS).ics!!))
    }

    @Test fun deleteAChangedOccurrence() {
        val changed = edit(timed("FREQ=DAILY;COUNT=5"), 2, Scope.THIS) { it.copy(title = "Examen").later(2) }.ics!!
        val r = delete(changed, 2, Scope.THIS).ics!!
        assertEquals(listOf(7, 8, 10, 11), days(r))
        assertTrue(occurrences(r).none { it.title == "Examen" })
    }

    @Test fun deleteFollowing() {
        assertEquals(listOf(7, 8), days(delete(timed("FREQ=DAILY;COUNT=5"), 2, Scope.FOLLOWING).ics!!))
        assertEquals(listOf(7, 8), days(delete(timed("FREQ=DAILY"), 2, Scope.FOLLOWING).ics!!))
        assertEquals(listOf(7, 8), days(delete(allDay("FREQ=DAILY;COUNT=5"), 2, Scope.FOLLOWING).ics!!))
        assertNull(delete(timed("FREQ=DAILY;COUNT=5"), 0, Scope.FOLLOWING).ics)
    }

    @Test fun deleteAll() {
        assertNull(delete(timed("FREQ=DAILY;COUNT=5"), 2, Scope.ALL).ics)
        assertNull(delete(allDay("FREQ=DAILY;COUNT=5"), 2, Scope.ALL).ics)
        assertNotNull(EventChanges.delete(timed("FREQ=DAILY;COUNT=5"), null, Scope.ALL, zone))
    }
}
