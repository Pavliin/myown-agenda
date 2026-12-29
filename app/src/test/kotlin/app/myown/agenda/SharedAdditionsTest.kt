package app.myown.agenda

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.myown.agenda.data.AgendaDb
import app.myown.agenda.data.AgendaRepository
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.Scope
import app.myown.agenda.data.SharedAdditions
import app.myown.agenda.ui.AdditionsToggle
import app.myown.core.android.auth.AccountStore
import app.myown.core.dav.CalDavClient
import app.myown.core.dav.DavClient
import app.myown.core.dav.NcAccount
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.dtEnd
import app.myown.core.ical.dtStart
import app.myown.core.ical.summary
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** Un serveur CalDAV minimal : des agendas, leurs objets, et la synchro par différence. */
private class FakeCalDav : Dispatcher() {
    class Cal(val owner: String = "ana", val invite: String = "", val tasks: Boolean = false)

    val cals = mutableMapOf<String, Cal>()
    /** Chaque écriture : adresse et contenu (null : supprimé). Le jeton est le nombre d'écritures déjà vues. */
    private val log = mutableListOf<Pair<String, String?>>()
    /** Agenda dont la synchro échoue. */
    var broken: String? = null
    /** Le serveur ne reconnaît plus les anciens jetons. */
    var tokensExpired = false

    fun put(path: String, ics: String?) { log += path to ics }

    private fun multistatus(body: String) = MockResponse().setResponseCode(207).setBody(
        """<d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:oc="http://owncloud.org/ns">$body</d:multistatus>""")

    private fun response(href: String, props: String) =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop>$props</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path!!
        val body = request.body.readUtf8()
        val now = log.toList()
        return when (request.method) {
            "PROPFIND" -> if (request.getHeader("Depth") == "0") multistatus(response(path,
                "<d:current-user-principal><d:href>/p/robin/</d:href></d:current-user-principal><c:calendar-home-set><d:href>/cal/</d:href></c:calendar-home-set>"))
            else multistatus(cals.entries.joinToString("") { (url, c) ->
                response(url, "<d:resourcetype><d:collection/><c:calendar/></d:resourcetype><d:displayname>${url.trim('/').substringAfterLast('/')}</d:displayname>" +
                    """<c:supported-calendar-component-set><c:comp name="${if (c.tasks) "VTODO" else "VEVENT"}"/></c:supported-calendar-component-set>""" +
                    "<oc:owner-principal>principals/users/${c.owner}</oc:owner-principal><oc:invite>${c.invite}</oc:invite>")
            })
            "PUT" -> { put(path, body); MockResponse().setResponseCode(201).setHeader("ETag", "\"${log.size}\"") }
            "REPORT" -> when {
                broken == path -> MockResponse().setResponseCode(503)
                "calendar-multiget" in body -> multistatus(Regex("<d:href>([^<]+)</d:href>").findAll(body).joinToString("") { m ->
                    val i = now.indexOfLast { it.first == m.groupValues[1] }
                    response(m.groupValues[1], "<d:getetag>\"${i + 1}\"</d:getetag><c:calendar-data>${now[i].second}</c:calendar-data>")
                })
                else -> {
                    val token = Regex("<d:sync-token>(\\d*)</d:sync-token>").find(body)!!.groupValues[1]
                    if (tokensExpired && token.isNotEmpty()) MockResponse().setResponseCode(403)
                    else multistatus(now.drop(token.toIntOrNull() ?: 0).filter { it.first.startsWith(path) }.map { it.first }.distinct().joinToString("") { href ->
                        if (now.last { it.first == href }.second != null) response(href, "<d:getetag>x</d:getetag>")
                        else "<d:response><d:href>$href</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>"
                    } + "<d:sync-token>${now.size}</d:sync-token>")
                }
            }
            else -> MockResponse().setResponseCode(405)
        }
    }
}

/** Notifications « pour info » des agendas partagés (AGE-32), avec un Android simulé et un faux serveur. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr")
class SharedAdditionsTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val dav = FakeCalDav()
    private lateinit var db: AgendaDb
    private lateinit var repo: AgendaRepository
    private val tomorrow = LocalDate.now().plusDays(1).atTime(19, 30)

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        server.dispatcher = dav
        server.start()
        dav.cals["/cal/Famille/"] = FakeCalDav.Cal()
        db = Room.inMemoryDatabaseBuilder(context, AgendaDb::class.java).allowMainThreadQueries().build()
        repo = AgendaRepository(context, db, AccountStore(context, "test"))
    }

    @After fun tearDown() { db.close(); server.shutdown() }

    private fun url(path: String) = server.url(path).toString()

    private fun sync() = runBlocking { repo.sync(DavClient(NcAccount(server.url("/").toString(), "robin", "p"), "test")) }

    private fun event(title: String, start: LocalDateTime, uid: String = title, extra: String = "") = ICalFactory.newCalendar(ICalFactory.newComponent("VEVENT").also {
        it.set("UID", uid); it.summary = title; it.dtStart = ICalDate.zoned(start); it.dtEnd = ICalDate.zoned(start.plusHours(1))
        if (extra.isNotEmpty()) it.set(extra.substringBefore('='), extra.substringAfter('='))
    }).serialize()

    private fun task(title: String, due: LocalDate?, done: Boolean = false) = ICalFactory.newCalendar(ICalFactory.newComponent("VTODO").also { t ->
        t.set("UID", title); t.summary = title; due?.let { t.set("DUE", it.toString().replace("-", "")) }; if (done) t.set("STATUS", "COMPLETED")
    }).serialize()

    private fun add(title: String, start: LocalDateTime = tomorrow, cal: String = "/cal/Famille/", extra: String = "") =
        dav.put("$cal$title.ics", event(title, start, extra = extra))

    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private fun shown() = shadowOf(manager).allNotifications.filter { it.channelId == SharedAdditions.CHANNEL }
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.lines() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString().lines()
    private fun titles() = shown().flatMap { n -> n.lines().map { it.substringBefore(',') } }

    @Test fun additionBySomeoneElseIsAnnouncedOnceAndOpensTheEvent() {
        assertTrue(sync())
        add("Dîner")
        assertTrue(sync()); assertTrue(sync())
        val n = shown().single()
        assertEquals("Nouveau dans Famille", n.title())
        assertTrue(n.lines().single(), n.lines().single().let { it.startsWith("Dîner, ") && it.contains("19:30") })
        assertEquals(Launch.Open(url("/cal/Famille/") + "D%C3%AEner.ics@$tomorrow").key.substringAfterLast('@'),
            (Launch.of(shadowOf(n.contentIntent).savedIntent) as Launch.Open).key.substringAfterLast('@'))
        // L'adresse est bien celle d'un objet connu.
        val key = (Launch.of(shadowOf(n.contentIntent).savedIntent) as Launch.Open).key
        assertEquals("Dîner", runBlocking { repo.dao.get(key.substringBeforeLast('@')) }!!.summary)
        assertEquals("Ajouts dans les agendas partagés", manager.getNotificationChannel(SharedAdditions.CHANNEL).name)
    }

    @Test fun firstSyncIsSilent() {
        add("Dîner")
        sync(); sync()
        assertTrue(shown().isEmpty())
        // Un agenda partagé plus tard : ce qu'il contenait déjà n'est pas nouveau non plus.
        dav.cals["/cal/Club/"] = FakeCalDav.Cal()
        add("Match", cal = "/cal/Club/")
        sync()
        assertTrue(shown().isEmpty())
        add("Tournoi", cal = "/cal/Club/")
        sync()
        assertEquals(listOf("Tournoi"), titles())
    }

    @Test fun ownAdditionIsSilent() {
        sync()
        runBlocking {
            repo.saveEvent(null, url("/cal/Famille/"), null, Scope.ALL) {
                it.summary = "Piscine"; it.dtStart = ICalDate.zoned(tomorrow); it.dtEnd = ICalDate.zoned(tomorrow.plusHours(1))
            }
        }
        sync(); sync()
        assertEquals("Piscine", runBlocking { repo.dao.objectsOf(url("/cal/Famille/")) }.single().summary)
        assertTrue(shown().isEmpty())
    }

    @Test fun severalAdditionsMakeOneNotification() {
        dav.cals["/cal/Club/"] = FakeCalDav.Cal()
        sync()
        add("Cinéma", tomorrow.plusDays(3)); add("Dîner")
        sync()
        assertEquals("2 nouveautés dans Famille", shown().single().title())
        assertEquals(listOf("Dîner", "Cinéma"), titles())

        manager.cancelAll()
        repeat(7) { add("F$it", tomorrow.plusDays(it.toLong())) }
        add("Match", tomorrow.minusHours(1), "/cal/Club/")
        sync()
        val n = shown().single()
        assertEquals("8 nouveautés dans les agendas partagés", n.title())
        assertTrue(n.lines().first().let { it.startsWith("Match, ") && it.endsWith("(Club)") })
        assertEquals(6, n.lines().size)
        assertEquals("et 3 autres", n.lines().last())
    }

    @Test fun pastAndCancelledEventsAreSilentButARunningSeriesIsNot() {
        sync()
        val yesterday = LocalDateTime.now().minusDays(1).withNano(0)
        add("Hier", yesterday)
        add("Annulé", extra = "STATUS=CANCELLED")
        add("Yoga", yesterday.minusDays(6).minusHours(1), extra = "RRULE=FREQ=DAILY")
        sync()
        assertEquals(listOf("Yoga"), titles())
    }

    @Test fun bellAndVisibilityAreRespected() {
        sync()
        val famille = url("/cal/Famille/")
        runBlocking { repo.setNotifyAdditions(famille, false) }
        add("Dîner"); sync()
        assertTrue(shown().isEmpty())
        // Le choix survit à la synchro, et réactiver n'annonce pas ce qui est déjà là.
        assertFalse(runBlocking { repo.dao.calendars() }.single().notifyAdditions)
        runBlocking { repo.setNotifyAdditions(famille, true) }
        sync()
        assertTrue(shown().isEmpty())

        runBlocking { repo.setVisible(famille, false) }
        add("Cinéma"); sync()
        assertTrue(shown().isEmpty())
    }

    @Test fun onlyCalendarsOthersCanWriteToAreAnnounced() {
        fun invite(access: String) = "<oc:user><d:href>principal:principals/users/ana</d:href><oc:access><oc:$access/></oc:access></oc:user>"
        dav.cals["/cal/Maison/"] = FakeCalDav.Cal("robin", invite("read-write"))
        dav.cals["/cal/Lecture/"] = FakeCalDav.Cal("robin", invite("read"))
        dav.cals["/cal/Perso/"] = FakeCalDav.Cal("robin")
        sync()
        for (c in listOf("Maison", "Lecture", "Perso")) add("Dans $c", cal = "/cal/$c/")
        sync()
        assertEquals(listOf("Dans Maison"), titles())
    }

    @Test fun movedOrChangedEventIsNotAnAddition() {
        dav.cals["/cal/Perso/"] = FakeCalDav.Cal("robin")
        add("Dîner", cal = "/cal/Perso/"); add("Cinéma")
        sync()
        dav.put("/cal/Perso/Dîner.ics", null); add("Dîner")
        dav.put("/cal/Famille/Cinéma.ics", event("Cinéma (21 h)", tomorrow, uid = "Cinéma"))
        sync()
        assertTrue(shown().isEmpty())
    }

    @Test fun expiredTokenAnnouncesOnlyWhatIsNew() {
        add("Dîner"); sync()
        add("Cinéma")
        dav.tokensExpired = true
        sync()
        assertEquals(listOf("Cinéma"), titles())
    }

    @Test fun interruptedSyncStillAnnouncesWhatItStored() {
        dav.cals["/cal/Zoo/"] = FakeCalDav.Cal()
        sync()
        add("Dîner")
        dav.broken = "/cal/Zoo/"
        assertFalse(sync())
        assertEquals(listOf("Dîner"), titles())
        dav.broken = null; manager.cancelAll()
        assertTrue(sync())
        assertTrue(shown().isEmpty())
    }

    @Test fun tasksOfAShownListAreAnnouncedUnlessTheyComeFromTheTasksApp() {
        dav.cals.clear(); dav.cals["/cal/Taches/"] = FakeCalDav.Cal(tasks = true)
        sync()
        val day = tomorrow.toLocalDate()
        dav.put("/cal/Taches/a.ics", task("Pain", day)); dav.put("/cal/Taches/b.ics", task("Fait", day, done = true))
        dav.put("/cal/Taches/c.ics", task("Un jour", null))
        sync()
        assertEquals(listOf("Pain"), titles())
        assertFalse(shown().single().lines().single().contains(":"))

        manager.cancelAll()
        repo.requestSyncAfterTasksApp()
        dav.put("/cal/Taches/d.ics", task("Lait", day))
        // La synchro échoue d'abord : on s'en souvient jusqu'à la suivante.
        dav.broken = "/cal/Taches/"; assertFalse(sync()); dav.broken = null
        sync()
        assertTrue(shown().isEmpty())
        dav.put("/cal/Taches/e.ics", task("Œufs", day))
        sync()
        assertEquals(listOf("Œufs"), titles())
    }

    @Test fun bellSaysItsStateAndSwitches() {
        var c by mutableStateOf(CalendarEntity("c/", "Famille", null, true, true, "Ana", true, false, null, 0))
        compose.setContent { MaterialTheme { AdditionsToggle(c) { c = c.copy(notifyAdditions = it) } } }
        val bell = compose.onNodeWithContentDescription("Me prévenir des ajouts dans Famille")
        bell.assertIsOn().performClick()
        bell.assertIsOff()
        assertFalse(c.notifyAdditions)
    }

    /** Mise à jour de l'appli : la base existante est gardée, cloches actives. */
    @Test fun existingDatabaseIsKept() {
        val schema = JSONObject(File("schemas/app.myown.agenda.data.AgendaDb/1.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("agenda.db").apply { parentFile!!.mkdirs(); delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) entities.getJSONObject(i).let { e ->
                val table = e.getString("tableName")
                old.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                val idx = e.optJSONArray("indices") ?: return@let
                for (j in 0 until idx.length()) old.execSQL(idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO calendars (url, name, writable, shared, supportsEvents, supportsTodos, syncToken, position, visible, showTasks) VALUES ('c/', 'Famille', 1, 1, 1, 0, '7', 0, 1, 0)")
            old.version = 1
        }
        val new = AgendaDb.create(context)
        val c = runBlocking { new.dao().calendars() }.single()
        new.close()
        assertEquals("Famille" to "7", c.name to c.syncToken)
        assertTrue(c.notifyAdditions && !c.sharedByMe)
    }

    /**
     * Sur un vrai Nextcloud, avec deux comptes et un agenda « famille » de l'un partagé en écriture avec
     * l'autre : MYOWN_SHARED_URL, MYOWN_SHARED_OWNER, MYOWN_SHARED_GUEST et MYOWN_SHARED_PASSWORD (le même pour les deux).
     */
    @Test fun realServerAnnouncesToBothSides() = runBlocking {
        val base = System.getenv("MYOWN_SHARED_URL")
        assumeTrue(base != null)
        val names = listOf("MYOWN_SHARED_OWNER", "MYOWN_SHARED_GUEST").map { System.getenv(it)!! }
        val clients = names.map { DavClient(NcAccount(base!!, it, System.getenv("MYOWN_SHARED_PASSWORD")!!), "test") }
        val dbs = names.map { Room.inMemoryDatabaseBuilder(context, AgendaDb::class.java).allowMainThreadQueries().build() }
        val repos = dbs.map { AgendaRepository(context, it, AccountStore(context, "test")) }
        repos.forEachIndexed { i, r -> assertTrue(r.sync(clients[i])) }
        for ((from, to) in listOf(0 to 1, 1 to 0)) {
            val title = "Dîner de ${names[from]}"
            val cal = repos[from].dao.calendars().single { it.common }
            CalDavClient(clients[from]).put(cal.url + UUID.randomUUID() + ".ics", event(title, tomorrow, UUID.randomUUID().toString()), null)
            assertTrue(repos[to].sync(clients[to]))
            assertEquals(listOf(title), titles())
            manager.cancelAll()
            assertTrue(repos[from].sync(clients[from]))
            manager.cancelAll()
        }
        dbs.forEach { it.close() }
    }
}
