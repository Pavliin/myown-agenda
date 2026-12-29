package app.myown.agenda.ui

import app.myown.core.android.util.tr
import app.myown.core.android.util.trn
import app.myown.agenda.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.myown.agenda.AgendaApp
import app.myown.agenda.ViewMode
import app.myown.agenda.data.AgendaRepository
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.ImportedEvent
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Pending
import app.myown.agenda.data.Scope
import app.myown.core.android.auth.describe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

class AgendaViewModel(val app: AgendaApp) : ViewModel() {
    val repo: AgendaRepository = app.repository
    private val zone = ZoneId.systemDefault()
    val mode = app.prefs.viewMode
    val anchor = MutableStateFlow(LocalDate.now())
    val selectedDay = MutableStateFlow(LocalDate.now())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val syncState: StateFlow<AgendaRepository.SyncState> = repo.state

    val calendars: StateFlow<List<CalendarEntity>> = repo.calendars.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Modifications refusées par le serveur, à réessayer ou à abandonner. */
    val refused: StateFlow<List<CalObject>> = repo.dao.observeRefused().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun retryRefused(o: CalObject) = viewModelScope.launch { repo.retryRefused(o) }
    fun discardRefused(o: CalObject) = viewModelScope.launch { repo.discardRefused(o) }

    /** Période chargée pour la vue courante (un peu plus large pour glisser sans attente). */
    fun window(mode: ViewMode, anchor: LocalDate): Pair<LocalDate, LocalDate> = when (mode) {
        ViewMode.MONTH -> {
            val first = anchor.withDayOfMonth(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            first.minusWeeks(1) to first.plusWeeks(7)
        }
        ViewMode.SCHEDULE -> anchor.minusDays(7) to anchor.plusDays(120)
        else -> {
            val start = if (mode == ViewMode.WEEK) anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else anchor
            start.minusDays(mode.days.toLong()) to start.plusDays(mode.days * 2L)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun occurrencesFor(range: Flow<Pair<LocalDate, LocalDate>>): Flow<List<Occurrence>> = range.flatMapLatest { (from, to) ->
        val f = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val t = to.atStartOfDay(zone).toInstant().toEpochMilli()
        combine(repo.dao.observeRange(f, t), repo.calendars) { objs, cals ->
            repo.expander.expand(objs, cals.associateBy { it.url }, from, to).sortedWith(compareBy({ it.start }, { !it.allDay }, { it.end }))
        }.flowOn(Dispatchers.Default)
    }

    val range: StateFlow<Pair<LocalDate, LocalDate>> = combine(mode, anchor) { m, a -> window(m, a) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, window(mode.value, anchor.value))

    val occurrences: StateFlow<List<Occurrence>> = occurrencesFor(range).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Occurrences par jour (une occurrence sur plusieurs jours apparaît chaque jour). */
    val byDay: StateFlow<Map<LocalDate, List<Occurrence>>> = occurrences.map { list ->
        val m = HashMap<LocalDate, MutableList<Occurrence>>()
        for (o in list) {
            var d = o.leadFrom ?: o.startDate
            val last = o.endDate
            var guard = 0
            while (d <= last && guard++ < 62) { m.getOrPut(d) { mutableListOf() } += o; d = d.plusDays(1) }
        }
        m
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun setMode(m: ViewMode) {
        if (mode.value == ViewMode.MONTH && m != ViewMode.MONTH) anchor.value = selectedDay.value
        if (m == ViewMode.MONTH) selectedDay.value = anchor.value
        app.prefs.setViewMode(m)
    }
    fun goToday() { anchor.value = LocalDate.now(); selectedDay.value = LocalDate.now() }
    fun goTo(date: LocalDate) { anchor.value = date; selectedDay.value = date }

    /** Une plage choisie : on prend la vue qui la montre en entier, puis on s'y place. */
    fun goToRange(start: LocalDate, end: LocalDate) {
        val days = end.toEpochDay() - start.toEpochDay() + 1
        val sameWeek = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) == end.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val m = when {
            days <= 1 -> ViewMode.DAY
            days <= 7 && sameWeek -> ViewMode.WEEK
            days <= 3 -> ViewMode.THREE_DAYS
            start.month == end.month && start.year == end.year -> ViewMode.MONTH
            else -> ViewMode.SCHEDULE
        }
        setMode(m)
        goTo(start)
    }

    // ------------------------------------------------------------ Détail, ouverture directe, annulation

    /** Occurrence dont le détail est ouvert. */
    val detail = MutableStateFlow<Occurrence?>(null)

    /** Suppressions qu'on peut encore annuler : l'objet tel qu'il était avant. */
    val deleted = MutableSharedFlow<CalObject>(extraBufferCapacity = 4)

    fun show(o: Occurrence) { goTo(o.startDate); detail.value = o }

    /** Ouvre l'occurrence d'un rappel ou du widget, ou dit qu'elle n'existe plus. */
    fun open(key: String) = viewModelScope.launch {
        // L'adresse d'une tâche est la clé entière ; celle d'un événement s'arrête avant la date.
        val o = repo.dao.get(key) ?: repo.dao.get(key.substringBeforeLast('@'))
        val cal = o?.let { obj -> repo.dao.calendars().firstOrNull { it.url == obj.calendarUrl } }
        val occ = if (o == null || cal == null || o.pending == Pending.DELETE) null else repo.expander.find(o, cal, key)
        if (occ != null) show(occ) else messages.emit(tr(R.string.event_no_longer_exists))
    }

    fun delete(occ: Occurrence, scope: Scope) = viewModelScope.launch {
        val before = repo.dao.get(occ.href) ?: return@launch
        repo.deleteEvent(before, occ, scope)
        deleted.emit(before)
    }

    fun undoDelete(before: CalObject) = viewModelScope.launch { repo.undoDelete(before) }

    /** Déplace un événement glissé dans la grille, en gardant sa durée. */
    fun move(occ: Occurrence, start: LocalDateTime, scope: Scope) = viewModelScope.launch {
        val o = repo.dao.get(occ.href) ?: return@launch
        val original = EventDraft.from(o, occ, duplicate = false, zone) ?: return@launch
        val moved = original.movedTo(start, moveFixedAlarms = false, zone)
        repo.saveEvent(o, o.calendarUrl, occ, scope) { moved.applyTo(it, original, occ, scope, zone, tr(R.string.untitled)) }
    }

    // ------------------------------------------------------------ Invitations

    val addresses = app.prefs.addresses

    fun respond(occ: Occurrence, scope: Scope, status: String) = viewModelScope.launch {
        repo.dao.get(occ.href)?.let { repo.respond(it, occ.takeIf { scope == Scope.THIS }, addresses.value, status) }
    }

    fun editCalendar(url: String, name: String, color: String) = viewModelScope.launch {
        try { repo.editCalendar(url, name, color) } catch (e: IOException) { messages.emit(describe(e)) }
    }

    fun deleteCalendar(url: String) = viewModelScope.launch {
        try {
            repo.deleteCalendar(url)
            if (app.prefs.defaultCalendar.value == url) app.prefs.setDefaultCalendar(null)
        } catch (e: IOException) { messages.emit(describe(e)) }
    }

    fun import(events: List<ImportedEvent>, calendarUrl: String) = viewModelScope.launch {
        val n = repo.import(events, calendarUrl)
        messages.emit(trn(R.plurals.import_done, n, n))
    }

    fun refresh() = viewModelScope.launch { repo.sync() }

    suspend fun obj(href: String): CalObject? = repo.dao.get(href)

    fun toggleTask(href: String) = viewModelScope.launch { repo.dao.get(href)?.let { repo.toggleTask(it) } }

    fun createTask(title: String, day: LocalDate, time: java.time.LocalTime?, deadline: Boolean) = viewModelScope.launch {
        val list = taskList() ?: run { messages.tryEmit(tr(R.string.no_tasks_list_create_it_in_the_settings)); return@launch }
        repo.createTask(list, title, day, time, deadline)
    }

    /** Liste où l'agenda crée les tâches : la première liste affichée dans l'agenda. */
    fun taskList(): String? = calendars.value.firstOrNull { it.showTasks && it.writable && it.supportsTodos }?.url

    fun setVisible(url: String, v: Boolean) = viewModelScope.launch { repo.setVisible(url, v) }

    fun setNotifyAdditions(url: String, v: Boolean) = viewModelScope.launch { repo.setNotifyAdditions(url, v) }

    fun setShowTasks(url: String, v: Boolean) = viewModelScope.launch {
        repo.setShowTasks(url, v)
        if (v) { repo.resetToken(url); repo.sync() }
    }

    fun createCalendar(name: String, color: String, tasks: Boolean) = viewModelScope.launch {
        try { repo.createCalendar(name, color, tasks) } catch (e: Exception) { messages.tryEmit(describe(e)) }
    }

    fun defaultCalendar(): String? {
        val w = calendars.value.filter { it.writable && it.supportsEvents }
        app.prefs.defaultCalendar.value?.let { u -> if (w.any { it.url == u }) return u }
        return w.firstOrNull { it.visible }?.url ?: w.firstOrNull()?.url
    }
}
