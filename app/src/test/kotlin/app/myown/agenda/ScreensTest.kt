package app.myown.agenda

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextReplacement
import app.myown.agenda.data.Attendee
import app.myown.agenda.ui.AttendeesField
import app.myown.agenda.ui.DeleteCalendarDialog
import app.myown.agenda.ui.MonthView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.ImportedEvent
import app.myown.agenda.data.InstanceExpander
import app.myown.agenda.data.OccKind
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Pending
import app.myown.agenda.ui.ImportPreview
import app.myown.agenda.ui.ImportScreen
import app.myown.agenda.ui.SearchScreen
import app.myown.agenda.ui.TimelineView
import app.myown.agenda.ui.draggedStart
import app.myown.agenda.widget.WidgetRow
import app.myown.agenda.widget.widgetRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Écrans, ouvertures directes et widget, avec un Android simulé. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now()
    private val cal = CalendarEntity("c/", "Perso", "#3366CC", true, false, null, true, true, null, 0, true, true)

    private fun event(title: String, start: LocalDateTime, hours: Long = 1, key: String = title, kind: OccKind = OccKind.EVENT, allDay: Boolean = false) =
        Occurrence(key, "c/$title.ics", "c/", kind, title, null, start, start.plusHours(hours), allDay, "#3366CC", false, null)

    // ------------------------------------------------------------ Glisser un événement (AGE-16)

    private fun timeline(days: Int, writable: Boolean = true, onMove: (LocalDateTime) -> Unit) {
        val o = event("Judo", today.atTime(9, 10))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(400.dp, 800.dp)) {
                    TimelineView(days, today, mapOf(today to listOf(o)), {}, {}, {}, {}, canMove = { writable }, onMove = { _, t -> onMove(t) })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun drag(x: Float, y: Float) = compose.onNodeWithContentDescription("Judo", substring = true).performTouchInput {
        down(center); advanceEventTime(800)
        repeat(10) { moveBy(Offset(x / 10, y / 10), 20) }
        up()
    }

    @Test fun longPressAndDragMovesByQuarterHours() {
        var moved: LocalDateTime? = null
        timeline(1) { moved = it }
        val hour = 56 * context.resources.displayMetrics.density
        drag(0f, hour * 1.5f)
        // 9 h 10 + 1 h 30 = 10 h 40, calé à 10 h 45.
        assertEquals(today.atTime(10, 45), moved)
    }

    @Test fun dragToAnotherDay() {
        var moved: LocalDateTime? = null
        timeline(3) { moved = it }
        drag(120 * context.resources.displayMetrics.density, 0f)
        assertEquals(today.plusDays(1).atTime(9, 10), moved)
    }

    @Test fun readOnlyCalendarDoesNotMove() {
        var moved: LocalDateTime? = null
        timeline(1, writable = false) { moved = it }
        drag(0f, 200f)
        assertNull(moved)
    }

    @Test fun draggedStartStaysInTheDayAndTheView() {
        val s = LocalDateTime.of(2026, 12, 28, 9, 0)
        assertEquals(s.withHour(8).withMinute(45), draggedStart(s, -0.2f, 0f, 0..0))
        assertEquals(s.withHour(0), draggedStart(s, -20f, 0f, 0..0))
        assertEquals(s.withHour(23).withMinute(45), draggedStart(s, 20f, 0f, 0..0))
        assertEquals(s.plusDays(2), draggedStart(s, 0f, 5f, -4..2))
    }

    // ------------------------------------------------------------ Recherche et import (AGE-13, AGE-20)

    @Test fun searchShowsResultsOrAMessage() {
        var opened: Occurrence? = null
        val judo = event("Judo", today.atTime(9, 0))
        compose.setContent { MaterialTheme { SearchScreen({ q -> if (q == "jud") listOf(judo) else emptyList() }, { opened = it }, {}) } }
        val field = compose.onNodeWithText("Rechercher un événement ou une tâche")
        field.performTextInput("jud")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Judo").performClick()
        assertEquals(judo, opened)
        compose.onNodeWithText("jud").performTextInput("xx")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Aucun résultat").assertIsDisplayed()
    }

    private fun imported(uid: String) = ImportedEvent(uid, "Événement $uid", "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:$uid\r\nDTSTART:20270104T100000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n")

    @Test fun importShowsAPreviewFirst() {
        var added: List<ImportedEvent>? = null
        val a = imported("a"); val b = imported("b")
        compose.setContent { MaterialTheme { ImportScreen({ ImportPreview(listOf(a, b), setOf("a")) }, listOf(cal), null, { e, _ -> added = e }, {}) } }
        compose.onNodeWithText("1 nouvel événement").assertIsDisplayed()
        compose.onNodeWithText("Déjà dans l'agenda", substring = true).assertIsDisplayed()
        assertNull(added)
        compose.onNodeWithText("Ajouter").assertIsEnabled().performClick()
        assertEquals(listOf(b), added)
    }

    @Test fun unreadableFileShowsAnError() {
        compose.setContent { MaterialTheme { ImportScreen({ null }, listOf(cal), null, { _, _ -> }, {}) } }
        compose.onNodeWithText("Ce fichier n'est pas un fichier d'agenda lisible.").assertIsDisplayed()
        compose.onNodeWithText("Ajouter").assertIsNotEnabled()
    }

    // ------------------------------------------------------------ Ouvertures directes (AGE-17, AGE-19)

    @Test fun intentsOpenTheRightThing() {
        val key = "https://nuage.exemple/cal/perso/a b.ics@2026-12-28T10:00"
        assertEquals(Launch.Open(key), Launch.of(Launch.open(context, key)))
        assertNull(Launch.of(Launch.open(context, null)))
        assertEquals(Launch.NewEvent, Launch.of(Launch.intent(context, Launch.NEW_EVENT)))
        assertEquals(Launch.Today, Launch.of(Launch.intent(context, Launch.TODAY)))
        assertEquals(Launch.Import(Uri.parse("content://x/1")), Launch.of(Intent(Intent.ACTION_VIEW, Uri.parse("content://x/1"))))
    }

    private fun obj(vararg lines: String): CalObject {
        val ics = (listOf("BEGIN:VCALENDAR", "BEGIN:VEVENT", "UID:x") + lines + listOf("END:VEVENT", "END:VCALENDAR")).joinToString("\r\n", postfix = "\r\n")
        return CalObject.from("c/x.ics", "c/", "e1", ics, ics, Pending.NONE)!!
    }

    @Test fun reminderFindsItsOccurrence() {
        val x = InstanceExpander(zone)
        val weekly = obj("DTSTART:20261207T100000", "RRULE:FREQ=WEEKLY;COUNT=3")
        assertEquals(LocalDateTime.of(2026, 12, 14, 10, 0), x.find(weekly, cal, "c/x.ics@2026-12-14T10:00")!!.start)
        // Occurrence supprimée ou déplacée : rien plutôt qu'une autre date.
        assertNull(x.find(weekly, cal, "c/x.ics@2026-12-15T10:00"))
        // Un événement simple déplacé depuis le rappel reste le bon.
        assertEquals(LocalDateTime.of(2026, 12, 7, 10, 0), x.find(obj("DTSTART:20261207T100000"), cal, "c/x.ics@2026-12-07T09:00")!!.start)
    }

    @Test fun closestOccurrenceIsTheNextOneOrTheLast() {
        val x = InstanceExpander(zone)
        val weekly = obj("DTSTART:20261207T100000", "RRULE:FREQ=WEEKLY;COUNT=3")
        assertEquals(14, x.closest(weekly, cal, LocalDate.of(2026, 12, 8))!!.start.dayOfMonth)
        assertEquals(21, x.closest(weekly, cal, LocalDate.of(2027, 6, 1))!!.start.dayOfMonth)
        assertEquals(7, x.closest(weekly, cal.copy(visible = false), LocalDate.of(2020, 1, 1))!!.start.dayOfMonth)
        assertEquals(2028, x.closest(obj("DTSTART;VALUE=DATE:20240229", "RRULE:FREQ=YEARLY"), cal, LocalDate.of(2026, 1, 1))!!.start.year)
    }

    // ------------------------------------------------------------ Widget (AGE-18)

    @Test fun widgetListsWhatIsLeft() {
        val now = today.atTime(12, 0)
        val past = event("Passé", today.atTime(9, 0))
        val running = event("Séjour", today.minusDays(2).atTime(9, 0), hours = 72)
        val lunch = event("Déjeuner", today.atTime(12, 30))
        val holiday = event("Férié", today.plusDays(3).atStartOfDay(), hours = 24, allDay = true)
        val later = event("Rendez-vous", today.plusDays(3).atTime(8, 0))
        val done = event("Faite", today.atTime(18, 0), kind = OccKind.TASK).copy(completed = true)
        val deadline = event("Impôts", today.plusDays(1).atStartOfDay(), kind = OccKind.DEADLINE, allDay = true)
        val rows = widgetRows(listOf(later, past, running, lunch, holiday, done, deadline), now)
        assertEquals(
            listOf(WidgetRow(today, null), WidgetRow(today, running), WidgetRow(today, lunch), WidgetRow(today.plusDays(1), null), WidgetRow(today.plusDays(1), deadline),
                WidgetRow(today.plusDays(3), null), WidgetRow(today.plusDays(3), holiday), WidgetRow(today.plusDays(3), later)),
            rows,
        )
    }

    // ------------------------------------------------------------ Agendas et invités (AGE-22, 23, 25)

    // L'écran de saisie du nom n'est pas testé ici : un champ de texte dans un dialogue tourne sans fin sous Robolectric.
    @Test fun deletingACalendarNamesItAndWarns() {
        var deleted = false
        compose.setContent { MaterialTheme { DeleteCalendarDialog("Perso", {}) { deleted = true } } }
        compose.onNodeWithText("Supprimer « Perso » ?").assertIsDisplayed()
        compose.onNodeWithText("Tous ses événements", substring = true).assertIsDisplayed()
        assertEquals(false, deleted)
        compose.onNodeWithText("Supprimer").performClick()
        assertEquals(true, deleted)
    }

    @Test fun invalidAddressIsRefused() {
        var list by mutableStateOf(listOf<Attendee>())
        compose.setContent { MaterialTheme { Column { AttendeesField(list, enabled = true, mine = setOf("moi@exemple.org")) { list = it } } } }
        fun type(s: String) { compose.onNode(hasSetTextAction()).performTextReplacement(s); compose.onNodeWithContentDescription("Ajouter").performClick() }
        type("ami@exemple")
        compose.onNodeWithText("Cette adresse n'est pas valide.").assertIsDisplayed()
        assertEquals(0, list.size)
        type("Ami@Exemple.org")
        assertEquals(listOf("ami@exemple.org"), list.map { it.email })
        type("moi@exemple.org")
        compose.onNodeWithText("Cette personne est déjà dans l'événement.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Retirer ami@exemple.org").performClick()
        assertEquals(0, list.size)
    }

    // ------------------------------------------------------------ Accessibilité (AGE-26)

    @Test fun everyDayOfTheMonthIsAnnounced() {
        var selected: LocalDate? = null
        val day = today.withDayOfMonth(15)
        compose.setContent { MaterialTheme { MonthView(today, today, mapOf(day to listOf(event("Judo", day.atTime(9, 0)), event("Dentiste", day.atTime(11, 0)))), {}, { selected = it }, {}, {}) } }
        compose.onNodeWithContentDescription("2 éléments : Judo, Dentiste", substring = true).performClick()
        assertEquals(day, selected)
        // Le mois voisin, déjà préparé à côté, peut montrer aussi ce jour.
        compose.onAllNodesWithContentDescription("Aujourd'hui", substring = true).onFirst().assertIsSelected()
    }

    @Test fun eventsInTheGridAreAnnouncedWithTheirTime() {
        timeline(1) {}
        compose.onNodeWithContentDescription("Judo, ", substring = true).assertContentDescriptionContains("09:10 – 10:10", substring = true)
    }

    @Test @Config(fontScale = 2f) fun largeTextKeepsEveryDayAndEventAnnounced() {
        // Le 15 : au début et à la fin d'un mois, le mois voisin, préparé hors de l'écran, montre aussi le jour.
        val day = today.withDayOfMonth(15)
        compose.setContent { MaterialTheme { MonthView(day, day, mapOf(day to listOf(event("Judo", day.atTime(9, 0)))), {}, {}, {}, {}) } }
        compose.onNodeWithContentDescription("Judo", substring = true).assertIsDisplayed()
        compose.onNodeWithText("09:00").assertIsDisplayed()
    }
}
