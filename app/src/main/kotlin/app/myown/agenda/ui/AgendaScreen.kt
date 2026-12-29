package app.myown.agenda.ui

import app.myown.core.android.util.Tr
import app.myown.core.android.util.tr
import app.myown.agenda.R
import androidx.compose.material3.FilterChip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.myown.agenda.data.Attendees
import app.myown.agenda.data.CalendarEntity
import android.content.ClipData
import android.content.Context
import androidx.core.content.FileProvider
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import app.myown.agenda.data.IcsFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.TabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.myown.agenda.ViewMode
import app.myown.agenda.data.AgendaRepository
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.OccKind
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Pending
import app.myown.agenda.data.Scope
import app.myown.agenda.data.isTaskListName
import app.myown.core.android.ui.CalendarPalette
import app.myown.core.android.ui.ColorDot
import app.myown.core.android.ui.DatePickerModal
import app.myown.core.android.ui.TimePickerModal
import app.myown.core.android.ui.parseColor
import app.myown.core.android.util.Dates
import app.myown.core.ical.ICalParser
import app.myown.core.ical.alarms
import app.myown.core.ical.description
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import app.myown.core.ical.recurrenceId
import app.myown.core.ical.rrule
import app.myown.core.text.RRuleText
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaScreen(vm: AgendaViewModel, onEdit: (href: String?, occKey: String?, start: LocalDateTime?) -> Unit, onDuplicate: (href: String, occKey: String) -> Unit, onSettings: () -> Unit, onSearch: () -> Unit) {
    val mode by vm.mode.collectAsState()
    val anchor by vm.anchor.collectAsState()
    val selected by vm.selectedDay.collectAsState()
    val byDay by vm.byDay.collectAsState()
    val range by vm.range.collectAsState()
    val calendars by vm.calendars.collectAsState()
    val sync by vm.syncState.collectAsState()
    val refused by vm.refused.collectAsState()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var modeMenu by remember { mutableStateOf(false) }
    val detail by vm.detail.collectAsState()
    var move by remember { mutableStateOf<Pair<Occurrence, LocalDateTime>?>(null) }
    var newTask by remember { mutableStateOf(false) }
    var newCalendar by remember { mutableStateOf<Boolean?>(null) }
    var editCalendar by remember { mutableStateOf<CalendarEntity?>(null) }
    var goTo by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        // collectLatest : une nouvelle suppression remplace tout de suite le message de la précédente.
        vm.deleted.collectLatest { o ->
            val r = snackbar.showSnackbar(tr(R.string.x_deleted, o.summary.ifBlank { tr(R.string.untitled) }), tr(R.string.undo), duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) vm.undoDelete(o)
        }
    }

    val title = when (mode) {
        ViewMode.MONTH -> Dates.monthTitle(anchor)
        ViewMode.SCHEDULE -> tr(R.string.schedule)
        ViewMode.DAY -> Dates.long(anchor)
        else -> {
            val s = if (mode == ViewMode.WEEK) anchor.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)) else anchor
            val e = s.plusDays(mode.days - 1L)
            if (s.month == e.month) Dates.monthTitle(s) else "${Dates.short(s)} – ${Dates.short(e)}".replaceFirstChar { it.uppercase() }
        }
    }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                Text(tr(R.string.calendar), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
                ViewMode.entries.forEach { m ->
                    NavigationDrawerItem(
                        label = { Text(m.label) }, selected = mode == m,
                        icon = { Icon(if (m == ViewMode.SCHEDULE) Icons.Outlined.ViewAgenda else Icons.Outlined.Event, null) },
                        onClick = { vm.setMode(m); scope.launch { drawer.close() } },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(tr(R.string.calendars), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 8.dp))
                calendars.filter { it.supportsEvents }.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { vm.setVisible(c.url, !c.visible) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(c.visible, { vm.setVisible(c.url, it) })
                        ColorDot(parseColor(c.color, MaterialTheme.colorScheme.primary))
                        Spacer(Modifier.width(12.dp))
                        Text(c.name, Modifier.weight(1f))
                        if (c.shared) Icon(Icons.Outlined.People, tr(R.string.shared), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (c.common) AdditionsToggle(c) { vm.setNotifyAdditions(c.url, it) }
                        if (c.writable) IconButton(onClick = { editCalendar = c; scope.launch { drawer.close() } }) {
                            Icon(Icons.Outlined.Edit, tr(R.string.edit_calendar_x, c.name), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text(tr(R.string.tasks_shown), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp))
                val todoLists = calendars.filter { it.supportsTodos }
                if (todoLists.isEmpty()) Text(tr(R.string.no_task_list), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
                todoLists.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { vm.setShowTasks(c.url, !c.showTasks) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(c.showTasks, { vm.setShowTasks(c.url, it) })
                        Icon(Icons.Outlined.TaskAlt, null, tint = parseColor(c.color, MaterialTheme.colorScheme.primary), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(c.name, Modifier.weight(1f))
                        // Un agenda qui a aussi des événements a déjà sa cloche plus haut.
                        if (c.common && !c.supportsEvents) AdditionsToggle(c) { vm.setNotifyAdditions(c.url, it) }
                    }
                }
                if (calendars.none { isTaskListName(it.name) && it.supportsTodos }) {
                    TextButton(onClick = { newCalendar = true; scope.launch { drawer.close() } }, modifier = Modifier.padding(start = 8.dp)) { Text(tr(R.string.create_the_tasks_list)) }
                }
                NavigationDrawerItem(label = { Text(tr(R.string.new_calendar)) }, icon = { Icon(Icons.Outlined.Add, null) }, selected = false,
                    onClick = { newCalendar = false; scope.launch { drawer.close() } }, modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding))
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                NavigationDrawerItem(label = { Text(tr(R.string.settings)) }, icon = { Icon(Icons.Outlined.Settings, null) }, selected = false,
                    onClick = { scope.launch { drawer.close() }; onSettings() }, modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding))
                Spacer(Modifier.height(16.dp))
            }
        }
    }) {
        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        // Toucher le titre : aller à une date ou à une plage.
                        title = {
                            Row(Modifier.clickable { goTo = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(title, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                Icon(Icons.Filled.ArrowDropDown, tr(R.string.go_to_a_date))
                            }
                        },
                        navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, tr(R.string.menu)) } },
                        actions = {
                            if (sync is AgendaRepository.SyncState.Failed) Icon(Icons.Outlined.CloudOff, tr(R.string.offline), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, tr(R.string.search)) }
                            IconButton(onClick = { vm.goToday() }) { Icon(Icons.Outlined.Today, tr(R.string.today)) }
                            Box {
                                TextButton(onClick = { modeMenu = true }) { Text(mode.label) }
                                DropdownMenu(modeMenu, { modeMenu = false }) {
                                    ViewMode.entries.forEach { m -> DropdownMenuItem(text = { Text(m.label) }, onClick = { vm.setMode(m); modeMenu = false }) }
                                }
                            }
                        },
                    )
                    if (sync is AgendaRepository.SyncState.Running && calendars.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                    refused.firstOrNull()?.let { o -> RefusedBanner(o, onRetry = { vm.retryRefused(o) }, onDiscard = { vm.discardRefused(o) }) }
                }
            },
            floatingActionButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (calendars.any { it.showTasks && it.writable && it.supportsTodos }) {
                        SmallFloatingActionButton(onClick = { newTask = true }) { Icon(Icons.Outlined.TaskAlt, tr(R.string.new_task)) }
                        Spacer(Modifier.height(12.dp))
                    }
                    FloatingActionButton(onClick = {
                        val day = if (mode == ViewMode.MONTH) selected else anchor
                        val t = if (day == LocalDate.now()) LocalTime.now().plusHours(1).withMinute(0) else LocalTime.of(9, 0)
                        onEdit(null, null, day.atTime(t))
                    }) { Icon(Icons.Filled.Add, tr(R.string.new_event)) }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { pad ->
            // Tirer vers le bas (sur la liste du jour, le planning ou les heures) relance une synchro.
            PullToRefreshBox(
                isRefreshing = sync is AgendaRepository.SyncState.Running && calendars.isNotEmpty(),
                onRefresh = { vm.refresh() },
                modifier = Modifier.padding(pad).fillMaxSize(),
            ) {
                val open: (Occurrence) -> Unit = { vm.detail.value = it }
                val toggle: (Occurrence) -> Unit = { vm.toggleTask(it.href) }
                when (mode) {
                    ViewMode.MONTH -> MonthView(anchor, selected, byDay,
                        onAnchor = { vm.anchor.value = it; if (YearMonth.from(selected) != YearMonth.from(it)) vm.selectedDay.value = if (YearMonth.from(it) == YearMonth.now()) LocalDate.now() else it },
                        onSelect = { vm.selectedDay.value = it }, onOpen = open, onToggleTask = toggle)
                    ViewMode.SCHEDULE -> ScheduleView(range.first, range.second, anchor, byDay, open, toggle)
                    else -> TimelineView(mode.days, anchor, byDay, onAnchor = { vm.anchor.value = it }, onOpen = open, onToggleTask = toggle,
                        onCreateAt = { onEdit(null, null, it) },
                        canMove = { o -> calendars.firstOrNull { it.url == o.calendarUrl }?.writable == true },
                        onMove = { o, start -> if (o.recurring) move = o to start else vm.move(o, start, Scope.ALL) })
                }
            }
        }
    }

    detail?.let { occ ->
        val close = { vm.detail.value = null }
        OccurrenceSheet(vm, occ, onDismiss = close, onEdit = { close(); onEdit(occ.href, occ.key, null) }, onDuplicate = { close(); onDuplicate(occ.href, occ.key) })
    }
    move?.let { (occ, start) ->
        ScopeDialog(tr(R.string.move), onDismiss = { move = null }) { s -> move = null; vm.move(occ, start, s) }
    }
    if (goTo) GoToDialog(
        initial = if (mode == ViewMode.MONTH) selected else anchor,
        onDismiss = { goTo = false },
        onDate = { vm.goTo(it); goTo = false },
        onRange = { a, b -> vm.goToRange(a, b); goTo = false },
    )
    if (newTask) NewTaskSheet(if (mode == ViewMode.MONTH) selected else anchor, onDismiss = { newTask = false }) { t, d, time, deadline -> vm.createTask(t, d, time, deadline) }
    newCalendar?.let { tasks ->
        CalendarDialog(if (tasks) tr(R.string.new_task_list) else tr(R.string.new_calendar), if (tasks) tr(R.string.tasks) else "", null, tr(R.string.create),
            onDismiss = { newCalendar = null }) { name, color -> vm.createCalendar(name, color, tasks) }
    }
    editCalendar?.let { c ->
        // Un agenda partagé appartient à quelqu'un d'autre : on ne propose pas de le supprimer.
        CalendarDialog(tr(R.string.edit_calendar), c.name, c.color, tr(R.string.save), onDelete = if (c.shared) null else ({ vm.deleteCalendar(c.url) }),
            onDismiss = { editCalendar = null }) { name, color -> vm.editCalendar(c.url, name, color) }
    }
}

/** Cloche d'un agenda partagé : être prévenu, ou non, de ce que les autres y ajoutent. */
@Composable
fun AdditionsToggle(c: CalendarEntity, onChange: (Boolean) -> Unit) {
    IconToggleButton(c.notifyAdditions, onChange) {
        Icon(
            if (c.notifyAdditions) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
            tr(R.string.notify_additions_x, c.name), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Une modification refusée par le serveur : elle reste affichée tant que l'utilisateur n'a pas choisi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RefusedBanner(o: CalObject, onRetry: () -> Unit, onDiscard: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(start = 16.dp, top = 12.dp, end = 8.dp)) {
        Text(
            tr(if (o.pending == Pending.DELETE_REFUSED) R.string.deletion_refused_x else R.string.change_refused_x, o.summary.ifBlank { tr(R.string.untitled) }),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer,
        )
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDiscard) { Text(tr(R.string.back_to_the_server_version)) }
            TextButton(onClick = onRetry) { Text(tr(R.string.retry)) }
        }
    }
}

/** Détail d'une occurrence (événement ou tâche) avec ses actions. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OccurrenceSheet(vm: AgendaViewModel, occ: Occurrence, onDismiss: () -> Unit, onEdit: () -> Unit, onDuplicate: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val calendars by vm.calendars.collectAsState()
    val cal = calendars.firstOrNull { it.url == occ.calendarUrl }
    var obj by remember { mutableStateOf<CalObject?>(null) }
    var askScope by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<String?>(null) }
    val addresses by vm.addresses.collectAsState()
    LaunchedEffect(occ.href) { obj = vm.obj(occ.href) }
    val comp = remember(obj) {
        obj?.let { o ->
            val root = runCatching { ICalParser.parse(o.ics) }.getOrNull()
            root?.overrides("VEVENT")?.firstOrNull { it.recurrenceId?.localDateTime() == occ.originalStart?.localDateTime() }
                ?: root?.master(if (o.isTodo) "VTODO" else "VEVENT")
        }
    }
    val writable = cal?.writable != false
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 8.dp)) { ColorDot(occColor(occ), 14.dp) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(occ.title, style = MaterialTheme.typography.headlineSmall)
                    Text(whenText(occ), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            if (occ.kind == OccKind.DEADLINE) Info(Icons.Outlined.Flag, tr(R.string.to_do_before_this_date) + Dates.countdown(occ.startDate))
            comp?.rrule?.let { Info(Icons.Outlined.Repeat, RRuleText.describe(it, Tr.french)) }
            occ.location?.let { loc ->
                Info(Icons.Outlined.Place, loc) {
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(loc)))) } catch (_: ActivityNotFoundException) {}
                }
            }
            cal?.let { Info(Icons.Outlined.Event, it.name + (it.owner?.takeIf { _ -> it.shared }?.let { o -> tr(R.string.shared_by_x, o) } ?: "")) }
            comp?.alarms?.takeIf { it.isNotEmpty() }?.let { al -> Info(Icons.Outlined.Alarm, al.joinToString(", ") { describeAlarm(it.trigger) }) }
            comp?.let(Attendees::of)?.takeIf { it.isNotEmpty() }?.let { atts ->
                Info(Icons.Outlined.People, atts.joinToString("\n") { "${it.label} (${statusLabel(it.status)})" })
            }
            comp?.description?.takeIf { it.isNotBlank() }?.let { Info(Icons.AutoMirrored.Outlined.Notes, it) }
            if (writable && occ.kind == OccKind.EVENT) comp?.let { Attendees.invitation(it, addresses) }?.let { me ->
                Text(tr(R.string.your_answer), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ACCEPTED" to R.string.accept, "TENTATIVE" to R.string.maybe_answer, "DECLINED" to R.string.decline).forEach { (status, label) ->
                        FilterChip(me.status == status, { if (occ.recurring) answer = status else { vm.respond(occ, Scope.ALL, status); onDismiss() } }, { Text(tr(label)) })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (occ.kind == OccKind.EVENT && writable) {
                    FilledTonalButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr(R.string.edit)) }
                    OutlinedButton(onClick = onDuplicate) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr(R.string.duplicate))
                    }
                    OutlinedButton(onClick = { if (occ.recurring) askScope = true else { vm.delete(occ, Scope.ALL); onDismiss() } }) {
                        Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr(R.string.delete))
                    }
                }
                if (occ.kind == OccKind.EVENT) OutlinedButton(onClick = { obj?.let { o -> scope.launch { shareEvent(context, o) } } }) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr(R.string.share))
                }
                if (occ.kind != OccKind.EVENT) {
                    if (writable) FilledTonalButton(onClick = { vm.toggleTask(occ.href); onDismiss() }) {
                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (occ.completed) tr(R.string.reopen) else tr(R.string.complete))
                    }
                    // L'appli Tâches ouvre la même tâche (même objet CalDAV).
                    val open = remember { context.packageManager.getLaunchIntentForPackage("app.myown.taches") }
                    if (open != null) OutlinedButton(onClick = {
                        context.startActivity(Intent(open).putExtra("task", occ.href)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr(R.string.open_in_tasks)) }
                }
            }
        }
    }
    // Couper une série en deux est réservé à l'organisateur : on répond pour cette fois ou pour toutes.
    answer?.let { status ->
        ScopeDialog(tr(R.string.answer), listOf(Scope.THIS, Scope.ALL), onDismiss = { answer = null }) { s -> answer = null; vm.respond(occ, s, status); onDismiss() }
    }
    if (askScope) ScopeDialog(tr(R.string.delete), onDismiss = { askScope = false }) { s ->
        askScope = false
        vm.delete(occ, s); onDismiss()
    }
}

/** Ouvre le menu de partage d'Android avec l'événement en .ics. */
private suspend fun shareEvent(context: Context, o: CalObject) {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, IcsFile.fileName(o.summary)).apply { writeText(IcsFile.share(o.ics)) }
        FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/calendar").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, o.summary)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, null))
}

fun describeAlarm(d: java.time.Duration): String {
    val m = -d.toMinutes()
    return when {
        m == 0L -> tr(R.string.at_the_time)
        m < 0 -> tr(R.string.x_min_after, -m)
        m % 1440 == 0L -> if (m == 1440L) tr(R.string.the_day_before) else tr(R.string.x_days_before, m / 1440)
        m % 60 == 0L -> tr(R.string.x_h_before, m / 60)
        else -> tr(R.string.x_min_before, m)
    }
}

fun whenText(o: Occurrence): String = when {
    o.kind == OccKind.DEADLINE -> tr(R.string.due_2) + Dates.relativeDay(o.startDate).lowercase() + if (!o.allDay) tr(R.string.at) + Dates.time(o.start.toLocalTime()) else ""
    o.kind == OccKind.TASK -> Dates.long(o.startDate) + if (!o.allDay) " · " + Dates.time(o.start.toLocalTime()) else ""
    o.allDay && !o.multiDay -> Dates.long(o.startDate) + tr(R.string.all_day_3)
    o.allDay -> tr(R.string.from_x_to_x, Dates.short(o.startDate), Dates.short(o.endDate))
    o.multiDay -> tr(R.string.from_x_x_to_x_x, Dates.short(o.startDate), Dates.time(o.start.toLocalTime()), Dates.short(o.endDate), Dates.time(o.end.toLocalTime()))
    else -> Dates.long(o.startDate) + " · " + Dates.time(o.start.toLocalTime()) + " – " + Dates.time(o.end.toLocalTime())
}

@Composable
private fun Info(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun ScopeDialog(action: String, scopes: List<Scope> = Scope.entries, onDismiss: () -> Unit, onPick: (Scope) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.x_the_recurring_event, action)) },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.cancel)) } },
        text = {
            Column {
                scopes.forEach { s ->
                    Text(s.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable { onPick(s) }.padding(vertical = 14.dp))
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewTaskSheet(day: LocalDate, onDismiss: () -> Unit, onCreate: (String, LocalDate, LocalTime?, Boolean) -> Unit) {
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(day) }
    var time by remember { mutableStateOf<LocalTime?>(null) }
    var deadline by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding()) {
            Text(tr(R.string.new_task), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(title, { title = it }, placeholder = { Text(tr(R.string.title)) }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            Spacer(Modifier.height(12.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(!deadline, { deadline = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(tr(R.string.on_the_day)) }
                SegmentedButton(deadline, { deadline = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(tr(R.string.due_by)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                TextButton(onClick = { pick = "d" }) { Text(Dates.long(date)) }
                TextButton(onClick = { pick = "t" }) { Text(time?.let { Dates.time(it) } ?: tr(R.string.add_a_time)) }
            }
            Text(if (deadline) tr(R.string.visible_right_away_in_tasks_deadline_fla) else tr(R.string.to_do_on_that_day),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(tr(R.string.cancel)) }
                TextButton(enabled = title.isNotBlank(), onClick = { onCreate(title.trim(), date, time, deadline); onDismiss() }) { Text(tr(R.string.create)) }
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    when (pick) {
        "d" -> DatePickerModal(date, { pick = null }) { date = it }
        "t" -> TimePickerModal(time, { pick = null }) { time = it }
    }
}

/** Créer un agenda, ou changer le nom et la couleur d'un agenda existant ([onDelete] : et le supprimer). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarDialog(title: String, initialName: String, initialColor: String?, action: String, onDelete: (() -> Unit)? = null, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableStateOf(initialColor ?: CalendarPalette.first()) }
    var confirm by remember { mutableStateOf(false) }
    // La couleur actuelle vient peut-être d'une autre appli : on la garde proposée.
    val palette = remember { if (CalendarPalette.any { it.equals(color, true) }) CalendarPalette else listOf(color) + CalendarPalette }
    if (confirm) {
        DeleteCalendarDialog(initialName, onDismiss) { onDelete?.invoke(); onDismiss() }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), color); onDismiss() }) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.cancel)) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text(tr(R.string.name)) }, singleLine = true)
                FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    palette.forEachIndexed { i, c ->
                        IconButton(onClick = { color = c }, modifier = Modifier.size(40.dp).semantics { contentDescription = tr(R.string.colour_x, i + 1); selected = c == color }) {
                            ColorDot(parseColor(c, MaterialTheme.colorScheme.primary), if (c == color) 32.dp else 22.dp)
                        }
                    }
                }
                if (onDelete != null) TextButton(onClick = { confirm = true }, modifier = Modifier.padding(top = 8.dp)) { Text(tr(R.string.delete_the_calendar), color = MaterialTheme.colorScheme.error) }
            }
        },
    )
}

@Composable
fun DeleteCalendarDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.delete_calendar_x, name)) },
        text = { Text(tr(R.string.delete_calendar_warning)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.cancel)) } },
    )
}

/** « Aller à » : une date (calendrier ou saisie au clavier) ou une plage de dates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoToDialog(initial: LocalDate, onDismiss: () -> Unit, onDate: (LocalDate) -> Unit, onRange: (LocalDate, LocalDate) -> Unit) {
    fun LocalDate.millis() = toEpochDay() * 86_400_000L
    fun Long.date() = LocalDate.ofEpochDay(Math.floorDiv(this, 86_400_000L))
    var tab by rememberSaveable { mutableStateOf(0) }
    val single = rememberDatePickerState(initialSelectedDateMillis = initial.millis())
    val range = rememberDateRangePickerState(initialDisplayedMonthMillis = initial.millis())
    val ok = if (tab == 0) single.selectedDateMillis != null else range.selectedStartDateMillis != null
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                if (tab == 0) single.selectedDateMillis?.let { onDate(it.date()) }
                else range.selectedStartDateMillis?.let { a -> onRange(a.date(), (range.selectedEndDateMillis ?: a).date()) }
            }) { Text(tr(R.string.go)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.cancel)) } },
    ) {
        // Le contenu du dialogue est posé dans une Box : il faut notre propre colonne.
        Column {
            TabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text(tr(R.string.date)) })
                Tab(tab == 1, { tab = 1 }, text = { Text(tr(R.string.range)) })
            }
            if (tab == 0) DatePicker(single)
            else DateRangePicker(range, modifier = Modifier.weight(1f, fill = false))
        }
    }
}
