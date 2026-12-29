package app.myown.agenda.data

import app.myown.core.android.util.tr
import app.myown.agenda.R
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.myown.agenda.AgendaApp
import app.myown.agenda.widget.UpcomingWidget
import app.myown.core.android.auth.AccountStore
import app.myown.core.android.auth.describe
import app.myown.core.android.util.Reminders
import app.myown.core.dav.CalDavClient
import app.myown.core.dav.DavClient
import app.myown.core.dav.DavDiscovery
import app.myown.core.dav.DavException
import app.myown.core.dav.Ns
import app.myown.core.dav.childElements
import app.myown.core.dav.xmlEscape
import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.ICalMerge
import app.myown.core.ical.ICalParser
import app.myown.core.ical.alarms
import app.myown.core.ical.completeOccurrence
import app.myown.core.ical.dtStart
import app.myown.core.ical.due
import app.myown.core.ical.markCompleted
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import app.myown.core.ical.recurrenceId
import app.myown.core.ical.summary
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Portée d'une modification sur un événement récurrent. */
enum class Scope(private val labelRes: Int) {
    THIS(R.string.this_event), FOLLOWING(R.string.this_and_following_events), ALL(R.string.all_events);
    val label: String get() = tr(labelRes)
}

class AgendaRepository(private val context: Context, db: AgendaDb, private val store: AccountStore, private val onAddresses: (Set<String>) -> Unit = {}) {
    val dao = db.dao()
    private val mutex = Mutex()
    private val remindersMutex = Mutex()
    private val flags = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val zone get() = ZoneId.systemDefault()

    sealed class SyncState {
        data object Idle : SyncState()
        data object Running : SyncState()
        data class Failed(val message: String) : SyncState()
    }

    private companion object {
        /** Réponses qui ne changeront pas en réessayant : droits, adresse disparue, contenu refusé, quota. */
        val REFUSED = setOf(400, 403, 404, 405, 409, 413, 415, 422, 507)
        const val OWN_TASKS = "ownTasks"
    }

    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state
    val calendars = dao.observeCalendars()
    val expander = InstanceExpander()

    // ------------------------------------------------------------ Événements

    /**
     * Enregistre un événement. [edit] reçoit le composant à modifier ; pour une occurrence d'une
     * série, [scope] dit si l'on touche cette occurrence, la suite, ou toute la série.
     */
    suspend fun saveEvent(existing: CalObject?, calendarUrl: String, occ: Occurrence?, scope: Scope, edit: (ICalComponent) -> Unit) {
        if (existing == null) {
            val ev = ICalFactory.newComponent("VEVENT")
            edit(ev)
            put(null, calendarUrl, ICalFactory.newCalendar(ev).serialize())
            return
        }
        val rid = occ?.originalStart
        val r = EventChanges.save(existing.ics, rid, scope, zone, edit) ?: return
        val ics = r.ics ?: return
        r.newSeries?.let { put(null, existing.calendarUrl, it) }
        if (existing.calendarUrl != calendarUrl && (rid == null || scope == Scope.ALL)) {
            // Déplacement vers un autre agenda : même UID, nouvel objet, ancien supprimé.
            markDeleted(existing)
            put(null, calendarUrl, ics, existing.uid)
        } else {
            put(existing, existing.calendarUrl, ics)
        }
    }

    suspend fun deleteEvent(existing: CalObject, occ: Occurrence?, scope: Scope) {
        val r = EventChanges.delete(existing.ics, occ?.originalStart, scope, zone) ?: return
        if (r.ics == null) markDeleted(existing) else put(existing, existing.calendarUrl, r.ics)
    }

    // ------------------------------------------------------------ Tâches (liste « Tâches »)

    /** Crée une tâche depuis l'agenda : à faire ce jour-là, ou à faire avant ce jour. */
    suspend fun createTask(listUrl: String, title: String, day: LocalDate, time: LocalTime?, deadline: Boolean) {
        val t = ICalFactory.newComponent("VTODO")
        t.summary = title
        val d: ICalDate = time?.let { ICalDate.zoned(day.atTime(it), zone) } ?: ICalDate.Day(day)
        if (!deadline) t.dtStart = d
        t.due = d
        put(null, listUrl, ICalFactory.newCalendar(t).serialize())
    }

    suspend fun toggleTask(o: CalObject) {
        val cal = ICalParser.parse(o.ics)
        val t = cal.master("VTODO") ?: return
        val isDone = t.value("STATUS").equals("COMPLETED", true)
        if (isDone) t.markCompleted(false) else t.completeOccurrence()?.let { history ->
            put(null, o.calendarUrl, ICalFactory.newCalendar(history).serialize())
        }
        put(o, o.calendarUrl, cal.serialize())
    }

    suspend fun setVisible(url: String, v: Boolean) { dao.setVisible(url, v); scheduleReminders(); UpcomingWidget.refresh(context) }
    suspend fun setShowTasks(url: String, v: Boolean) { dao.setShowTasks(url, v); UpcomingWidget.refresh(context) }

    suspend fun setNotifyAdditions(url: String, v: Boolean) = dao.setNotifyAdditions(url, v)

    suspend fun createCalendar(name: String, color: String, tasks: Boolean): String? {
        val dav = store.client() ?: return null
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "agenda" } + "-" + UUID.randomUUID().toString().take(6)
        val url = CalDavClient(dav).createCalendar(slug, name, color, if (tasks) listOf("VTODO") else listOf("VEVENT"))
        sync()
        if (tasks) dao.setShowTasks(url, true)
        return url
    }

    /** Change le nom et la couleur d'un agenda, sur le serveur puis ici. Exception si le serveur refuse. */
    suspend fun editCalendar(url: String, name: String, color: String) {
        editCalendar(store.client() ?: return, url, name, color)
    }

    internal suspend fun editCalendar(dav: DavClient, url: String, name: String, color: String) {
        val body = """<?xml version="1.0" encoding="utf-8"?>
<d:propertyupdate xmlns:d="DAV:" xmlns:a="http://apple.com/ns/ical/"><d:set><d:prop><d:displayname>${name.xmlEscape()}</d:displayname><a:calendar-color>${color.xmlEscape()}</a:calendar-color></d:prop></d:set></d:propertyupdate>"""
        val r = DavClient.multistatus(dav.request(dav.resolve(url), "PROPPATCH", body, 0)).responses.firstOrNull()
        // La réponse est globalement un succès même quand chaque propriété est refusée.
        if (r?.has(Ns.DAV, "displayname") != true) throw DavException(403, "PROPPATCH")
        dao.calendars().firstOrNull { it.url == url }?.let { dao.upsertCalendar(it.copy(name = name, color = color)) }
        UpcomingWidget.refresh(context)
    }

    /** Supprime un agenda et tout son contenu, sur le serveur puis ici. Exception si le serveur refuse. */
    suspend fun deleteCalendar(url: String) { deleteCalendar(store.client() ?: return, url) }

    internal suspend fun deleteCalendar(dav: DavClient, url: String) {
        dav.delete(dav.resolve(url), null)
        dao.deleteObjectsOf(url)
        dao.deleteCalendar(url)
        scheduleReminders()
        UpcomingWidget.refresh(context)
    }

    /** Répond à une invitation ; le serveur prévient l'organisateur. [occ] null : pour toute la série. */
    suspend fun respond(o: CalObject, occ: Occurrence?, mine: Set<String>, status: String) {
        Attendees.respond(o.ics, occ?.originalStart, mine, status, zone)?.let { put(o, o.calendarUrl, it) }
    }

    /** Adresses e-mail de l'utilisateur selon le serveur (RFC 6638). Vide si son compte n'en a pas. */
    internal suspend fun myAddresses(dav: DavClient): Set<String> {
        val principal = DavDiscovery.principal(dav, DavDiscovery.Service.CALDAV)
        val body = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:c="${Ns.CALDAV}"><d:prop><c:calendar-user-address-set/></d:prop></d:propfind>"""
        return dav.propfind(principal.url, 0, body).responses.firstOrNull()?.prop(Ns.CALDAV, "calendar-user-address-set")
            ?.childElements(Ns.DAV, "href")?.mapNotNull { Attendees.email(it.textContent) }?.toSet().orEmpty()
    }

    private suspend fun put(existing: CalObject?, calendarUrl: String, ics: String, uid: String? = null) {
        val parsedUid = uid ?: ICalParser.parse(ics).components.firstOrNull { it.name == "VEVENT" || it.name == "VTODO" }?.value("UID")
        val href = existing?.href ?: (calendarUrl + fileName(parsedUid) + ".ics")
        val o = CalObject.from(href, calendarUrl, existing?.etag, ics, existing?.baseIcs, Pending.UPSERT) ?: return
        dao.upsert(o)
        changedLocally()
    }

    /** Un UID venu d'ailleurs peut contenir n'importe quoi : seul un nom sûr va dans l'adresse. */
    private fun fileName(uid: String?): String = when {
        uid == null -> UUID.randomUUID().toString()
        uid.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9@._-]{0,150}")) -> uid
        else -> UUID.nameUUIDFromBytes(uid.toByteArray()).toString()
    }

    /** Ajoute les événements d'un fichier .ics, sauf ceux déjà présents. Renvoie le nombre ajouté. */
    suspend fun import(events: List<ImportedEvent>, calendarUrl: String): Int {
        val known = knownUids(events)
        val new = events.filter { it.uid !in known }
        new.forEach { e ->
            CalObject.from(calendarUrl + fileName(e.uid) + ".ics", calendarUrl, null, e.ics, null, Pending.UPSERT)?.let { dao.upsert(it) }
        }
        if (new.isNotEmpty()) changedLocally()
        return new.size
    }

    suspend fun knownUids(events: List<ImportedEvent>): Set<String> =
        events.map { it.uid }.chunked(500).flatMap { dao.knownUids(it) }.toSet()

    /** Événements et tâches datées dont le titre contient [query], sans tenir compte des accents ni des majuscules. */
    suspend fun search(query: String): List<Occurrence> {
        val q = query.trim().folded()
        if (q.isEmpty()) return emptyList()
        val today = LocalDate.now()
        val cals = dao.calendars().filter { it.visible }.associateBy { it.url }
        val found = dao.titles().filter { q in it.summary.folded() }.map { it.href }.chunked(500).flatMap { dao.byHrefs(it) }
        val (next, past) = found.mapNotNull { o -> cals[o.calendarUrl]?.let { expander.closest(o, it, today) } }.partition { it.endDate >= today }
        // D'abord ce qui vient, puis le passé en commençant par le plus récent.
        return (next.sortedBy { it.start } + past.sortedByDescending { it.start }).take(200)
    }

    private suspend fun markDeleted(o: CalObject) {
        if (o.etag == null && o.baseIcs == null) dao.delete(o.href) else dao.upsert(o.copy(pending = Pending.DELETE))
        changedLocally()
    }

    /**
     * Annule une suppression, quelle que soit la portée : [before] est l'objet tel qu'il était. Si la
     * suppression est déjà partie, l'événement est renvoyé au serveur.
     */
    suspend fun undoDelete(before: CalObject) {
        val now = dao.get(before.href)
        dao.upsert(before.copy(etag = now?.etag, baseIcs = now?.baseIcs, pending = Pending.UPSERT))
        changedLocally()
    }

    /** Renvoie au serveur une modification qu'il a refusée. */
    suspend fun retryRefused(o: CalObject) { dao.upsert(o.copy(pending = Pending.retried(o.pending))); requestSync() }

    /** Abandonne une modification refusée : retour à la version du serveur. */
    suspend fun discardRefused(o: CalObject) {
        val server = o.baseIcs?.let { CalObject.from(o.href, o.calendarUrl, o.etag, it, it, Pending.NONE) }
        if (server != null) dao.upsert(server) else dao.delete(o.href)
        // L'objet a pu changer sur le serveur entre-temps : la prochaine synchro relit tout l'agenda.
        resetToken(o.calendarUrl)
        changedLocally()
    }

    /** Après chaque écriture locale : les rappels suivent tout de suite, même sans réseau. */
    private suspend fun changedLocally() {
        scheduleReminders()
        requestSync()
        UpcomingWidget.refresh(context)
    }

    suspend fun clearLocal() { dao.clearObjects(); dao.clearCalendars(); Reminders.replaceAll(context, emptyList()); UpcomingWidget.refresh(context) }

    // ------------------------------------------------------------ Synchronisation

    fun requestSync() = app.myown.core.android.util.SyncNow.request(context, AgendaSyncWorker::class.java, 30)

    fun schedulePeriodic() {
        val req = PeriodicWorkRequestBuilder<AgendaSyncWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** L'appli Tâches de ce téléphone vient d'envoyer des tâches : celles qui arrivent ne sont pas des nouveautés. */
    fun requestSyncAfterTasksApp() {
        flags.edit().putBoolean(OWN_TASKS, true).apply()
        requestSync()
    }

    /** Agendas de l'utilisateur où d'autres peuvent écrire (Nextcloud). Null si le serveur n'a pas répondu à la question. */
    private suspend fun sharedByMe(cal: CalDavClient): Set<String>? = try {
        val body = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:oc="${Ns.OC}"><d:prop><oc:invite/></d:prop></d:propfind>"""
        cal.dav.propfind(cal.calendarHome(), 1, body).responses
            .filter { r ->
                r.prop(Ns.OC, "invite")?.childElements(Ns.OC, "user").orEmpty()
                    .any { u -> u.childElements(Ns.OC, "access").any { it.childElements(Ns.OC, "read-write").isNotEmpty() } }
            }
            .map { cal.dav.resolve(it.href).toString() }.toSet()
    } catch (e: DavException) { if (e.code == 401) throw e else null }

    suspend fun sync(): Boolean = store.client()?.let { sync(it) } ?: false

    internal suspend fun sync(dav: DavClient): Boolean = mutex.withLock {
        val cal = CalDavClient(dav)
        _state.value = SyncState.Running
        val added = mutableListOf<CalObject>()
        val ownTasks = flags.getBoolean(OWN_TASKS, false)
        try {
            val remote = cal.listCalendars()
            val local = dao.calendars().associateBy { it.url }
            val sharedByMe = sharedByMe(cal)
            remote.forEachIndexed { i, r ->
                val l = local[r.url]
                // Par défaut, seules les tâches de la liste « Tâches » s'affichent dans l'agenda.
                val showTasks = l?.showTasks ?: (r.supportsTodos && isTaskListName(r.displayName))
                dao.upsertCalendar(CalendarEntity(r.url, r.displayName, r.color, r.writable, r.isShared, r.ownerDisplayName,
                    r.supportsEvents, r.supportsTodos, l?.syncToken, r.order ?: (100 + i), l?.visible ?: true, showTasks,
                    sharedByMe?.contains(r.url) ?: (l?.sharedByMe == true), l?.notifyAdditions ?: true))
            }
            (local.keys - remote.map { it.url }.toSet()).forEach { dao.deleteObjectsOf(it); dao.deleteCalendar(it) }
            // Des tâches partent vers Nextcloud : l'appli Tâches sera prévenue après la synchro.
            val sentTasks = dao.pending().any { it.isTodo }
            // Avant tout téléchargement : un événement déplacé d'un agenda à l'autre n'est pas un ajout.
            val known = dao.allUids().toSet()
            push(cal)
            val subscriptions = remote.filter { it.isSubscription }.map { it.url }.toSet()
            for (c in dao.calendars()) {
                // Une liste de tâches non affichée n'est pas téléchargée.
                if (!c.supportsEvents && !c.showTasks) continue
                // Abonnements : Nextcloud ne sait pas les synchroniser par différence, on compare les ETags.
                val res = if (c.url in subscriptions) cal.syncByEtags(c.url, dao.objectsOf(c.url).associate { it.href to it.etag })
                else cal.sync(c.url, c.syncToken)
                val pendingHrefs = dao.objectsOf(c.url).filter { it.pending != Pending.NONE }.map { it.href }.toSet()
                if (res.fullResync) {
                    val serverHrefs = res.changed.map { dav.resolve(it.href).toString() }.toSet()
                    dao.objectsOf(c.url).filter { it.pending == Pending.NONE && it.href !in serverHrefs }.forEach { dao.delete(it.href) }
                }
                val received = res.changed.mapNotNull { o ->
                    val href = dav.resolve(o.href).toString()
                    if (href in pendingHrefs || o.data == null) null else CalObject.from(href, c.url, o.etag, o.data!!, o.data, Pending.NONE)
                }
                dao.upsertAll(received)
                // Sans jeton, c'est la première lecture de cet agenda : rien n'y est nouveau.
                if (c.syncToken != null) added += received.filter { it.uid !in known && !(ownTasks && it.isTodo) }
                res.deletedHrefs.map { dav.resolve(it).toString() }.filter { it !in pendingHrefs }.forEach { dao.delete(it) }
                res.newToken?.let { dao.setSyncToken(c.url, it) }
            }
            scheduleReminders()
            UpcomingWidget.refresh(context)
            // Sert aux invitations ; un serveur qui ne le donne pas n'empêche pas la synchro.
            try { onAddresses(myAddresses(dav)) } catch (e: IOException) { if (e is DavException && e.code == 401) throw e }
            _state.value = SyncState.Idle
            // Après une synchro interrompue, ces tâches sont encore à venir : on le retient.
            if (ownTasks) flags.edit().remove(OWN_TASKS).apply()
            if (sentTasks) app.myown.core.android.util.SyncNudge.send(context, app.myown.core.android.util.SyncNudge.TACHES)
            return true
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = SyncState.Failed(describe(e))
            if (e is DavException && e.code == 401) throw e
            return false
        } finally {
            // Même si la synchro s'arrête en route : ce qui est enregistré ne sera plus « nouveau » la fois suivante.
            if (added.isNotEmpty()) withContext(NonCancellable) {
                SharedAdditions.show(context, SharedAdditions.select(added, dao.calendars(), expander, LocalDateTime.now(zone)))
            }
        }
    }

    /** Synchro complète d'un agenda dont on vient d'activer l'affichage des tâches. */
    suspend fun resetToken(url: String) {
        dao.calendars().firstOrNull { it.url == url }?.let { dao.upsertCalendar(it.copy(syncToken = null)) }
    }

    internal suspend fun push(cal: CalDavClient) {
        for (o in dao.pending()) {
            try {
                if (o.pending == Pending.DELETE) {
                    try { cal.delete(o.href, o.etag) } catch (e: DavException) { if (e.code == 412) cal.delete(o.href, null) else throw e }
                    // Suppression annulée pendant l'envoi : l'événement est à recréer.
                    val now = dao.get(o.href)
                    if (now == null || now.pending == Pending.DELETE) dao.delete(o.href)
                    else dao.upsert(now.copy(etag = null, baseIcs = null, pending = Pending.UPSERT))
                    continue
                }
                val etag = try {
                    cal.put(o.href, o.ics, o.etag)
                } catch (e: DavException) {
                    if (e.code != 412) throw e
                    val remote = cal.multiget(o.calendarUrl, listOf(cal.dav.resolve(o.href).encodedPath)).firstOrNull()
                    if (remote?.data == null) cal.put(o.href, o.ics, null)
                    else {
                        val merged = ICalMerge.merge(o.baseIcs ?: remote.data!!, o.ics, remote.data!!)
                        val e2 = cal.put(o.href, merged, remote.etag)
                        CalObject.from(o.href, o.calendarUrl, e2, merged, merged, Pending.NONE)?.let { dao.upsert(it) }
                        continue
                    }
                }
                val current = dao.get(o.href)
                if (current != null && current.ics == o.ics) dao.upsert(current.copy(etag = etag ?: current.etag, baseIcs = o.ics, pending = Pending.NONE))
            } catch (e: DavException) {
                if (e.code == 401) throw e
                // Refus définitif : on le garde et on le montre, sans toucher à une modification faite entre-temps.
                if (e.code in REFUSED) dao.get(o.href)?.takeIf { it.pending == o.pending && it.ics == o.ics }
                    ?.let { dao.upsert(it.copy(pending = Pending.refused(it.pending))) }
            }
        }
    }

    /** Rappels des 14 prochains jours (événements et tâches affichées). */
    suspend fun scheduleReminders() = remindersMutex.withLock {
        val now = LocalDate.now()
        val from = now.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = now.plusDays(15).atStartOfDay(zone).toInstant().toEpochMilli()
        val cals = dao.calendars().associateBy { it.url }
        val objects = dao.eventsInRange(from, to)
        val list = mutableListOf<Reminders.Reminder>()
        val occs = expander.expand(objects, cals, now, now.plusDays(15))
        for (occ in occs) {
            val o = objects.firstOrNull { it.href == occ.href } ?: continue
            val root = ICalParser.parse(o.ics)
            val comp = root.overrides("VEVENT").firstOrNull { it.recurrenceId?.localDateTime(zone) == occ.originalStart?.localDateTime(zone) } ?: root.master("VEVENT") ?: continue
            comp.alarms.forEachIndexed { i, a ->
                val base = if (a.relatedToEnd) occ.end else occ.start
                val at = a.absolute?.epochMillis(zone) ?: (if (occ.allDay) base.toLocalDate().atTime(9, 0) else base).plus(a.trigger).atZone(zone).toInstant().toEpochMilli()
                val whenText = if (occ.allDay) tr(R.string.all_day) else app.myown.core.android.util.Dates.time(occ.start.toLocalTime())
                list += Reminders.Reminder("${occ.key}#$i", at, occ.title, whenText + (occ.location?.let { " · $it" } ?: ""), occ.key)
            }
        }
        Reminders.replaceAll(context, list)
    }
}

private val ACCENTS = Regex("\\p{M}")

/** En minuscules et sans accents, pour comparer. */
internal fun String.folded(): String = java.text.Normalizer.normalize(lowercase(), java.text.Normalizer.Form.NFD).replace(ACCENTS, "")

/** « Tâches », « Taches », « Tasks »… : la liste dont les tâches s'affichent par défaut. */
fun isTaskListName(name: String): Boolean {
    val n = name.trim().folded()
    return n == "taches" || n == "tasks" || n == "todo" || n == "a faire"
}

class AgendaSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as AgendaApp
        return try { if (app.repository.sync()) Result.success() else Result.retry() } catch (e: DavException) { Result.failure() }
    }
}

