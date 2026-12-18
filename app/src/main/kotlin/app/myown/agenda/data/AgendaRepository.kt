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
import app.myown.core.android.auth.AccountStore
import app.myown.core.android.auth.describe
import app.myown.core.android.util.Reminders
import app.myown.core.dav.CalDavClient
import app.myown.core.dav.DavException
import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.ICalMerge
import app.myown.core.ical.ICalParser
import app.myown.core.ical.ICalProperty
import app.myown.core.ical.alarms
import app.myown.core.ical.completeOccurrence
import app.myown.core.ical.dtStart
import app.myown.core.ical.due
import app.myown.core.ical.markCompleted
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import app.myown.core.ical.recurrenceId
import app.myown.core.ical.rrule
import app.myown.core.ical.summary
import app.myown.core.ical.touch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Portée d'une modification sur un événement récurrent. */
enum class Scope(private val labelRes: Int) {
    THIS(R.string.this_event), FOLLOWING(R.string.this_and_following_events), ALL(R.string.all_events);
    val label: String get() = tr(labelRes)
}

class AgendaRepository(private val context: Context, db: AgendaDb, private val store: AccountStore) {
    val dao = db.dao()
    private val mutex = Mutex()
    private val zone get() = ZoneId.systemDefault()

    sealed class SyncState {
        data object Idle : SyncState()
        data object Running : SyncState()
        data class Failed(val message: String) : SyncState()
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
        val cal = ICalParser.parse(existing.ics)
        val master = cal.master("VEVENT") ?: return
        val rid = occ?.originalStart
        when {
            rid == null || scope == Scope.ALL -> {
                edit(master)
                master.touch(bumpSequence = true)
            }
            scope == Scope.THIS -> {
                val ov = cal.overrides("VEVENT").firstOrNull { it.recurrenceId?.localDateTime(zone) == rid.localDateTime(zone) }
                    ?: master.deepCopy().also { c ->
                        listOf("RRULE", "RDATE", "EXDATE").forEach { c.remove(it) }
                        rid.writeTo(c, "RECURRENCE-ID")
                        cal.components += c
                    }
                edit(ov)
                ov.touch(bumpSequence = true)
            }
            else -> { // FOLLOWING : la série d'origine s'arrête avant, une nouvelle commence ici.
                if (master.dtStart?.localDateTime(zone) == rid.localDateTime(zone)) {
                    edit(master); master.touch(bumpSequence = true)
                } else {
                    val newSeries = master.deepCopy()
                    newSeries.set("UID", UUID.randomUUID().toString())
                    newSeries.remove("EXDATE"); newSeries.remove("RECURRENCE-ID")
                    newSeries.rrule = newSeries.rrule?.copy(count = null)
                    rid.writeTo(newSeries, "DTSTART")
                    edit(newSeries)
                    newSeries.touch()
                    endSeriesBefore(cal, master, rid)
                    val ncal = ICalFactory.newCalendar(newSeries)
                    cal.children("VTIMEZONE").forEach { ncal.components.add(0, it.deepCopy()) }
                    put(null, existing.calendarUrl, ncal.serialize())
                }
            }
        }
        if (existing.calendarUrl != calendarUrl && (rid == null || scope == Scope.ALL)) {
            // Déplacement vers un autre agenda : même UID, nouvel objet, ancien supprimé.
            markDeleted(existing)
            put(null, calendarUrl, cal.serialize(), existing.uid)
        } else {
            put(existing, existing.calendarUrl, cal.serialize())
        }
    }

    suspend fun deleteEvent(existing: CalObject, occ: Occurrence?, scope: Scope) {
        val rid = occ?.originalStart
        if (rid == null || scope == Scope.ALL) { markDeleted(existing); requestSync(); return }
        val cal = ICalParser.parse(existing.ics)
        val master = cal.master("VEVENT") ?: return
        if (scope == Scope.THIS) {
            cal.components.removeAll { it.name == "VEVENT" && it.recurrenceId?.localDateTime(zone) == rid.localDateTime(zone) }
            val p = ICalProperty("EXDATE", value = rid.format())
            when (rid) {
                is ICalDate.Day -> p.setParam("VALUE", "DATE")
                is ICalDate.Zoned -> if (!rid.utc) p.setParam("TZID", rid.dateTime.zone.id)
                else -> {}
            }
            master.properties += p
            master.touch(bumpSequence = true)
        } else {
            if (master.dtStart?.localDateTime(zone) == rid.localDateTime(zone)) { markDeleted(existing); requestSync(); return }
            endSeriesBefore(cal, master, rid)
        }
        put(existing, existing.calendarUrl, cal.serialize())
    }

    /** Termine une série juste avant [rid] (UNTIL) et retire les exceptions postérieures. */
    private fun endSeriesBefore(cal: ICalComponent, master: ICalComponent, rid: ICalDate) {
        val rule = master.rrule ?: return
        val until: ICalDate = if (rid.isAllDay) ICalDate.Day(rid.localDate(zone).minusDays(1))
        else ICalDate.Zoned(rid.toInstant(zone).minusSeconds(1).atZone(ZoneOffset.UTC), true)
        master.rrule = rule.copy(until = until, count = null)
        cal.components.removeAll { it.name == "VEVENT" && it.recurrenceId?.let { r -> r >= rid } == true }
        master.touch(bumpSequence = true)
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

    suspend fun setVisible(url: String, v: Boolean) = dao.setVisible(url, v)
    suspend fun setShowTasks(url: String, v: Boolean) = dao.setShowTasks(url, v)

    suspend fun createCalendar(name: String, color: String, tasks: Boolean): String? {
        val dav = store.client() ?: return null
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "agenda" } + "-" + UUID.randomUUID().toString().take(6)
        val url = CalDavClient(dav).createCalendar(slug, name, color, if (tasks) listOf("VTODO") else listOf("VEVENT"))
        sync()
        if (tasks) dao.setShowTasks(url, true)
        return url
    }

    private suspend fun put(existing: CalObject?, calendarUrl: String, ics: String, uid: String? = null) {
        val parsedUid = uid ?: ICalParser.parse(ics).components.firstOrNull { it.name == "VEVENT" || it.name == "VTODO" }?.value("UID")
        val href = existing?.href ?: (calendarUrl + parsedUid + ".ics")
        val o = CalObject.from(href, calendarUrl, existing?.etag, ics, existing?.baseIcs, Pending.UPSERT) ?: return
        dao.upsert(o)
        requestSync()
    }

    private suspend fun markDeleted(o: CalObject) {
        if (o.etag == null && o.baseIcs == null) dao.delete(o.href) else dao.upsert(o.copy(pending = Pending.DELETE))
    }

    suspend fun restore(o: CalObject) { dao.upsert(o.copy(pending = Pending.UPSERT)); requestSync() }

    suspend fun clearLocal() { dao.clearObjects(); dao.clearCalendars(); Reminders.replaceAll(context, emptyList()) }

    // ------------------------------------------------------------ Synchronisation

    fun requestSync() = app.myown.core.android.util.SyncNow.request(context, AgendaSyncWorker::class.java, 30)

    fun schedulePeriodic() {
        val req = PeriodicWorkRequestBuilder<AgendaSyncWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    suspend fun sync(): Boolean = mutex.withLock {
        val dav = store.client() ?: return false
        val cal = CalDavClient(dav)
        _state.value = SyncState.Running
        try {
            val remote = cal.listCalendars()
            val local = dao.calendars().associateBy { it.url }
            val firstSync = local.isEmpty()
            remote.forEachIndexed { i, r ->
                val l = local[r.url]
                // Par défaut, seules les tâches de la liste « Tâches » s'affichent dans l'agenda.
                val showTasks = l?.showTasks ?: (r.supportsTodos && isTaskListName(r.displayName))
                dao.upsertCalendar(CalendarEntity(r.url, r.displayName, r.color, r.writable, r.isShared, r.ownerDisplayName,
                    r.supportsEvents, r.supportsTodos, l?.syncToken, r.order ?: (100 + i), l?.visible ?: true, showTasks))
            }
            (local.keys - remote.map { it.url }.toSet()).forEach { dao.deleteObjectsOf(it); dao.deleteCalendar(it) }
            // Des tâches partent vers Nextcloud : l'appli Tâches sera prévenue après la synchro.
            val sentTasks = dao.pending().any { it.isTodo }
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
                dao.upsertAll(res.changed.mapNotNull { o ->
                    val href = dav.resolve(o.href).toString()
                    if (href in pendingHrefs || o.data == null) null else CalObject.from(href, c.url, o.etag, o.data!!, o.data, Pending.NONE)
                })
                res.deletedHrefs.map { dav.resolve(it).toString() }.filter { it !in pendingHrefs }.forEach { dao.delete(it) }
                dao.upsertCalendar(c.copy(syncToken = res.newToken ?: c.syncToken))
            }
            scheduleReminders()
            _state.value = SyncState.Idle
            if (sentTasks) app.myown.core.android.util.SyncNudge.send(context, app.myown.core.android.util.SyncNudge.TACHES)
            return true
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = SyncState.Failed(describe(e))
            if (e is DavException && e.code == 401) throw e
            return false
        }
    }

    /** Synchro complète d'un agenda dont on vient d'activer l'affichage des tâches. */
    suspend fun resetToken(url: String) {
        dao.calendars().firstOrNull { it.url == url }?.let { dao.upsertCalendar(it.copy(syncToken = null)) }
    }

    private suspend fun push(cal: CalDavClient) {
        for (o in dao.pending()) {
            try {
                if (o.pending == Pending.DELETE) {
                    try { cal.delete(o.href, o.etag) } catch (e: DavException) { if (e.code == 412) cal.delete(o.href, null) else throw e }
                    dao.delete(o.href)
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
                if (e.code == 403 || e.code == 404) dao.upsert(o.copy(pending = Pending.NONE))
            }
        }
    }

    /** Rappels des 14 prochains jours (événements et tâches affichées). */
    suspend fun scheduleReminders() {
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
                list += Reminders.Reminder("${occ.key}#$i", at, occ.title, whenText + (occ.location?.let { " · $it" } ?: ""), occ.href)
            }
        }
        Reminders.replaceAll(context, list)
    }
}

/** « Tâches », « Taches », « Tasks »… : la liste dont les tâches s'affichent par défaut. */
fun isTaskListName(name: String): Boolean {
    val n = java.text.Normalizer.normalize(name.trim().lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
    return n == "taches" || n == "tasks" || n == "todo" || n == "a faire"
}

class AgendaSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as AgendaApp
        return try { if (app.repository.sync()) Result.success() else Result.retry() } catch (e: DavException) { Result.failure() }
    }
}

