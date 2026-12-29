package app.myown.agenda

import android.app.AlarmManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.myown.agenda.data.AgendaDb
import app.myown.agenda.data.AgendaRepository
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.IcsFile
import app.myown.agenda.data.InstanceExpander
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Pending
import app.myown.agenda.data.Scope
import app.myown.core.android.auth.AccountStore
import app.myown.core.dav.CalDavClient
import app.myown.core.dav.DavClient
import app.myown.core.dav.DavException
import app.myown.core.dav.NcAccount
import app.myown.core.ical.Alarm
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalParser
import app.myown.core.ical.alarms
import app.myown.core.ical.dtEnd
import app.myown.core.ical.dtStart
import app.myown.core.ical.master
import app.myown.core.ical.summary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDateTime

/** Base locale, rappels et envoi au serveur, avec un Android simulé et un faux serveur. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private lateinit var db: AgendaDb
    private lateinit var repo: AgendaRepository
    private lateinit var url: String
    private val start = LocalDateTime.now().plusHours(3).withNano(0)

    @Before fun setUp() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        server.start()
        url = server.url("/cal/perso/").toString()
        db = Room.inMemoryDatabaseBuilder(context, AgendaDb::class.java).allowMainThreadQueries().build()
        repo = AgendaRepository(context, db, AccountStore(context, "test"))
        db.dao().upsertCalendar(CalendarEntity(url, "Perso", "#3366CC", true, false, null, true, false, "jeton", 0))
    }

    @After fun tearDown() { db.close(); server.shutdown() }

    /** Rappels réellement programmés dans le téléphone simulé (WorkManager y met aussi une alarme à lui). */
    private fun alarms() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .filter { shadowOf(it.operation).savedIntent.action == "app.myown.REMINDER" }.map { it.triggerAtTime }

    private suspend fun create(title: String = "Dentiste") = repo.saveEvent(null, url, null, Scope.ALL) {
        it.summary = title
        it.dtStart = ICalDate.zoned(start)
        it.dtEnd = ICalDate.zoned(start.plusHours(1))
        it.alarms = listOf(Alarm(Duration.ofMinutes(-15)))
    }

    private suspend fun only() = repo.dao.objectsOf(url).single()

    private suspend fun push() = repo.push(CalDavClient(DavClient(NcAccount(server.url("/").toString(), "u", "p"), "test")))

    /** Un événement déjà connu du serveur. */
    private suspend fun synced(): CalObject {
        create()
        repo.dao.upsert(only().let { it.copy(etag = "\"1\"", baseIcs = it.ics, pending = Pending.NONE) })
        return only()
    }

    private suspend fun rename(o: CalObject, title: String) = repo.saveEvent(o, url, null, Scope.ALL) { it.summary = title }

    // ------------------------------------------------------------ Rappels hors ligne (AGE-02)

    @Test fun remindersFollowLocalChangesWithoutSync() = runBlocking {
        create()
        val expected = ICalDate.zoned(start.minusMinutes(15)).epochMillis()
        assertEquals(listOf(expected), alarms())

        repo.saveEvent(only(), url, null, Scope.ALL) {
            it.dtStart = ICalDate.zoned(start.plusHours(2)); it.dtEnd = ICalDate.zoned(start.plusHours(3))
        }
        assertEquals(listOf(expected + 7_200_000), alarms())

        repo.deleteEvent(only(), null, Scope.ALL)
        assertTrue(alarms().isEmpty())
    }

    @Test fun hiddenCalendarDoesNotRing() = runBlocking {
        create()
        repo.setVisible(url, false)
        assertTrue(alarms().isEmpty())
        repo.setVisible(url, true)
        assertEquals(1, alarms().size)
    }

    // ------------------------------------------------------------ Refus du serveur (AGE-04)

    @Test fun refusedChangeIsKeptAndReported() = runBlocking {
        for (code in listOf(403, 404)) {
            repo.dao.clearObjects()
            rename(synced(), "Dentiste (déplacé)")
            server.enqueue(MockResponse().setResponseCode(code))
            push()
            val o = repo.dao.observeRefused().first().single()
            assertEquals("Dentiste (déplacé)", o.summary)
            assertEquals(Pending.UPSERT_REFUSED, o.pending)
            // Pas renvoyée toute seule.
            assertTrue(repo.dao.pending().isEmpty())
        }
    }

    @Test fun refusedChangeCanBeRetried() = runBlocking {
        rename(synced(), "Dentiste (déplacé)")
        server.enqueue(MockResponse().setResponseCode(403))
        push()
        repo.retryRefused(only())
        server.enqueue(MockResponse().setResponseCode(204).setHeader("ETag", "\"2\""))
        push()
        val o = only()
        assertEquals(Pending.NONE, o.pending)
        assertEquals("\"2\"", o.etag)
        assertEquals("Dentiste (déplacé)", o.summary)
    }

    @Test fun refusedChangeCanBeDiscarded() = runBlocking {
        rename(synced(), "Dentiste (déplacé)")
        server.enqueue(MockResponse().setResponseCode(403))
        push()
        repo.discardRefused(only())
        assertEquals("Dentiste", only().summary)
        assertEquals(Pending.NONE, only().pending)
        // La prochaine synchro relira tout l'agenda.
        assertNull(repo.dao.calendars().single().syncToken)
    }

    @Test fun refusedCreationDisappearsWhenDiscarded() = runBlocking {
        create()
        server.enqueue(MockResponse().setResponseCode(403))
        push()
        repo.discardRefused(only())
        assertTrue(repo.dao.objectsOf(url).isEmpty())
        assertTrue(alarms().isEmpty())
    }

    @Test fun refusedDeletionShowsTheEventAgain() = runBlocking {
        repo.deleteEvent(synced(), null, Scope.ALL)
        server.enqueue(MockResponse().setResponseCode(403))
        push()
        assertEquals(Pending.DELETE_REFUSED, only().pending)
        assertEquals(1, repo.dao.eventsInRange(0, Long.MAX_VALUE).size)
        repo.retryRefused(only())
        assertEquals(Pending.DELETE, only().pending)
    }

    @Test fun temporaryErrorStaysPending() = runBlocking {
        rename(synced(), "Dentiste (déplacé)")
        server.enqueue(MockResponse().setResponseCode(503))
        push()
        assertEquals(Pending.UPSERT, only().pending)
    }

    // ------------------------------------------------------------ Annuler une suppression (AGE-14)

    private fun weekly() = synced("FREQ=DAILY;COUNT=5")

    private fun synced(rule: String): CalObject = runBlocking {
        val o = synced()
        val c = ICalParser.parse(o.ics).also { it.master("VEVENT")!!.set("RRULE", rule) }.serialize()
        CalObject.from(o.href, url, "\"1\"", c, c, Pending.NONE)!!.also { repo.dao.upsert(it) }
    }

    private suspend fun occurrence(o: CalObject, index: Int): Occurrence =
        InstanceExpander().expand(listOf(o), repo.dao.calendars().associateBy { it.url }, start.toLocalDate(), start.toLocalDate().plusDays(10))[index]

    @Test fun undoRestoresEveryScopeBeforeAndAfterSync() = runBlocking {
        for (scope in Scope.entries) for (syncedMeanwhile in listOf(false, true)) {
            repo.dao.clearObjects()
            val before = weekly()
            repo.deleteEvent(before, occurrence(before, 2), scope)
            if (syncedMeanwhile) {
                server.enqueue(MockResponse().setResponseCode(204).setHeader("ETag", "\"2\""))
                push()
                server.takeRequest()
            }
            repo.undoDelete(before)
            assertEquals("$scope $syncedMeanwhile", before.ics, only().ics)
            assertEquals(Pending.UPSERT, only().pending)

            server.enqueue(MockResponse().setResponseCode(204).setHeader("ETag", "\"3\""))
            push()
            val sent = server.takeRequest()
            assertEquals("PUT", sent.method)
            assertEquals(before.ics, sent.body.readUtf8())
            // Partie du serveur : on la recrée. Sinon, on remplace la version connue.
            if (scope == Scope.ALL && syncedMeanwhile) assertEquals("*", sent.getHeader("If-None-Match"))
            else assertEquals(if (syncedMeanwhile) "\"2\"" else "\"1\"", sent.getHeader("If-Match"))
            assertEquals(Pending.NONE, only().pending)
        }
    }

    @Test fun undoRestoresAnEventNeverSent() = runBlocking {
        create()
        val before = only()
        repo.deleteEvent(before, null, Scope.ALL)
        assertTrue(repo.dao.objectsOf(url).isEmpty())
        repo.undoDelete(before)
        assertEquals(before.ics, only().ics)
        assertEquals(1, alarms().size)
    }

    // ------------------------------------------------------------ Recherche (AGE-13)

    @Test fun searchIgnoresCaseAndAccents() = runBlocking {
        create("Fête de l'école"); create("Dentiste"); create("100 % coton")
        assertEquals(listOf("Fête de l'école"), repo.search("ECOLE").map { it.title })
        assertEquals(listOf("100 % coton"), repo.search("%").map { it.title })
        assertTrue(repo.search("piscine").isEmpty())
        assertTrue(repo.search("  ").isEmpty())
        assertEquals(start, repo.search("fete").single().start)
        repo.setVisible(url, false)
        assertTrue(repo.search("ecole").isEmpty())
    }

    // ------------------------------------------------------------ Import (AGE-20)

    @Test fun importTwiceAddsOnce() = runBlocking {
        val events = IcsFile.read("BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:a/b c\r\nDTSTART:20270101T100000Z\r\nSUMMARY:Voeux\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n")
        assertEquals(1, repo.import(events, url))
        assertEquals(0, repo.import(events, url))
        assertEquals("a/b c", only().uid)
        // L'UID vient d'ailleurs : il ne doit pas changer l'adresse d'enregistrement.
        assertEquals(url, only().href.substringBeforeLast('/') + "/")
        assertEquals(Pending.UPSERT, only().pending)
    }

    // ------------------------------------------------------------ Modifier et supprimer un agenda (AGE-22, AGE-23)

    private fun dav() = DavClient(NcAccount(server.url("/").toString(), "u", "p"), "test")

    private fun propstat(status: String) = MockResponse().setResponseCode(207).setBody(
        """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/cal/perso/</d:href><d:propstat><d:prop><d:displayname/></d:prop><d:status>HTTP/1.1 $status</d:status></d:propstat></d:response></d:multistatus>""")

    @Test fun renamedCalendarKeepsServerAnswer() = runBlocking {
        server.enqueue(propstat("200 OK"))
        repo.editCalendar(dav(), url, "Famille & amis", "#112233")
        assertEquals("Famille & amis" to "#112233", repo.dao.calendars().single().let { it.name to it.color })
        val sent = server.takeRequest()
        assertEquals("PROPPATCH", sent.method)
        assertTrue(sent.body.readUtf8().contains("Famille &amp; amis"))

        // Refus caché dans une réponse globalement réussie.
        server.enqueue(propstat("403 Forbidden"))
        assertTrue(runCatching { repo.editCalendar(dav(), url, "Autre", "#112233") }.exceptionOrNull() is DavException)
        assertEquals("Famille & amis", repo.dao.calendars().single().name)
    }

    @Test fun deletedCalendarTakesItsEventsAndReminders() = runBlocking {
        create()
        server.enqueue(MockResponse().setResponseCode(403))
        assertTrue(runCatching { repo.deleteCalendar(dav(), url) }.isFailure)
        assertEquals(1, alarms().size)

        server.enqueue(MockResponse().setResponseCode(204))
        repo.deleteCalendar(dav(), url)
        assertTrue(repo.dao.calendars().isEmpty())
        assertTrue(repo.dao.objectsOf(url).isEmpty())
        assertTrue(alarms().isEmpty())
    }
}
