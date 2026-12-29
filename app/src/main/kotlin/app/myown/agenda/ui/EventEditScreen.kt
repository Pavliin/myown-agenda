package app.myown.agenda.ui

import app.myown.core.android.util.tr
import app.myown.agenda.R
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.People
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.myown.agenda.data.Attendee
import app.myown.agenda.data.Attendees
import app.myown.core.ical.ICalParser
import app.myown.core.ical.master
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myown.agenda.data.CalObject
import app.myown.agenda.data.Occurrence
import app.myown.agenda.data.Scope
import app.myown.core.android.ui.ColorDot
import app.myown.core.android.ui.DatePickerModal
import app.myown.core.android.ui.RecurrenceDialog
import app.myown.core.android.ui.TimePickerModal
import app.myown.core.android.ui.describeRule
import app.myown.core.android.ui.parseColor
import app.myown.core.android.util.Dates
import app.myown.core.ical.Alarm
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val ALARM_CHOICES = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 2880)

/**
 * Édition ou création d'un événement. [occKey] désigne l'occurrence ouverte d'une série.
 * [duplicate] : [href] sert de modèle, sans sa récurrence ; un nouvel événement est créé à l'enregistrement.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditScreen(vm: AgendaViewModel, href: String?, occKey: String?, initialStart: LocalDateTime?, duplicate: Boolean = false, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val calendars by vm.calendars.collectAsState()
    val writable = calendars.filter { it.writable && it.supportsEvents }
    var existing by remember { mutableStateOf<CalObject?>(null) }
    var occ by remember { mutableStateOf<Occurrence?>(null) }
    var draft by remember {
        val s = initialStart ?: LocalDate.now().atTime(LocalTime.now().plusHours(1).withMinute(0))
        mutableStateOf(EventDraft(start = s, end = s.plusMinutes(vm.app.prefs.defaultDuration.value.toLong()), calendarUrl = vm.defaultCalendar(),
            alarms = listOfNotNull(vm.app.prefs.defaultReminder.value)))
    }
    val addresses by vm.addresses.collectAsState()
    var canInvite by remember { mutableStateOf(true) }
    var original by remember { mutableStateOf<EventDraft?>(null) }
    var loaded by remember { mutableStateOf(href == null) }
    var pick by remember { mutableStateOf<String?>(null) }
    var askScope by remember { mutableStateOf(false) }
    var calMenu by remember { mutableStateOf(false) }
    var alarmMenu by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(href) {
        if (href == null) { focus.requestFocus(); return@LaunchedEffect }
        val o = vm.obj(href) ?: run { onClose(); return@LaunchedEffect }
        val found = vm.occurrences.value.firstOrNull { it.key == occKey }
        draft = EventDraft.from(o, found, duplicate, zone) ?: return@LaunchedEffect
        original = draft
        // Copie : ni objet ni occurrence d'origine, l'enregistrement crée donc un nouvel événement.
        if (!duplicate) {
            existing = o; occ = found
            canInvite = Attendees.canInvite(ICalParser.parse(o.ics).master("VEVENT"), addresses)
        }
        loaded = true
    }

    fun save(sc: Scope) {
        val d = draft
        val url = d.calendarUrl ?: return
        scope.launch {
            val o = occ
            vm.repo.saveEvent(existing, url, o, sc) { c -> d.applyTo(c, original.takeIf { existing != null }, o, sc, zone, tr(R.string.untitled), addresses.firstOrNull(), vm.app.store.current.value?.displayName) }
            onClose()
        }
    }

    fun trySave() {
        val o = occ
        if (existing != null && draft == original) { onClose(); return }
        if (existing != null && o?.originalStart != null) askScope = true else save(Scope.ALL)
    }

    BackHandler {
        when {
            draft == original -> onClose()
            // Une copie n'est créée que par « Enregistrer », jamais par le retour.
            duplicate -> confirmDiscard = true
            draft.title.isNotBlank() -> trySave()
            else -> onClose()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (duplicate) tr(R.string.duplicate) else if (href == null) tr(R.string.new_event) else tr(R.string.edit)) },
            navigationIcon = { IconButton(onClick = { if (draft != original && href != null) confirmDiscard = true else onClose() }) { Icon(Icons.Filled.Close, tr(R.string.close)) } },
            actions = { TextButton(enabled = loaded && draft.calendarUrl != null, onClick = { trySave() }) { Text(tr(R.string.save)) } },
        )
    }) { pad ->
        if (!loaded) return@Scaffold
        Column(Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
            TextField(
                draft.title, { draft = draft.copy(title = it) }, placeholder = { Text(tr(R.string.title), fontSize = 22.sp) },
                textStyle = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth().padding(start = 40.dp).focusRequester(focus),
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().clickable { draft = draft.copy(allDay = !draft.allDay) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Schedule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(24.dp))
                Text(tr(R.string.all_day), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(draft.allDay, { draft = draft.copy(allDay = it) })
            }
            DateTimeRow(draft.start, draft.allDay, onDate = { pick = "sd" }, onTime = { pick = "st" })
            DateTimeRow(draft.end, draft.allDay, onDate = { pick = "ed" }, onTime = { pick = "et" })
            HorizontalDivider()
            Line(Icons.Outlined.Repeat, describeRule(draft.rule)) { pick = "rr" }
            HorizontalDivider()
            Box {
                val cal = calendars.firstOrNull { it.url == draft.calendarUrl }
                Row(Modifier.fillMaxWidth().clickable(enabled = existing == null || occ?.originalStart == null) { calMenu = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) { ColorDot(parseColor(cal?.color, MaterialTheme.colorScheme.primary), 14.dp) }
                    Spacer(Modifier.width(24.dp))
                    Text(cal?.name ?: tr(R.string.choose_a_calendar), style = MaterialTheme.typography.bodyLarge)
                }
                DropdownMenu(calMenu, { calMenu = false }) {
                    writable.forEach { c ->
                        DropdownMenuItem(text = { Text(c.name) }, leadingIcon = { ColorDot(parseColor(c.color, MaterialTheme.colorScheme.primary)) },
                            onClick = { draft = draft.copy(calendarUrl = c.url); calMenu = false })
                    }
                }
            }
            HorizontalDivider()
            Field(Icons.Outlined.Place, draft.location, tr(R.string.location)) { draft = draft.copy(location = it) }
            HorizontalDivider()
            draft.alarms.sorted().forEach { m ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Alarm, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(24.dp))
                    Text(alarmLabel(m, draft.allDay), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    IconButton(onClick = { draft = draft.copy(alarms = draft.alarms - m) }) { Icon(Icons.Filled.Close, tr(R.string.remove)) }
                }
            }
            draft.otherAlarms.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Alarm, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(24.dp))
                    Text(otherAlarmLabel(a, zone), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    IconButton(onClick = { draft = draft.copy(otherAlarms = draft.otherAlarms - a) }) { Icon(Icons.Filled.Close, tr(R.string.remove)) }
                }
            }
            Box {
                Line(Icons.Outlined.Alarm, tr(R.string.add_a_reminder), muted = true, showIcon = draft.alarms.isEmpty() && draft.otherAlarms.isEmpty()) { alarmMenu = true }
                DropdownMenu(alarmMenu, { alarmMenu = false }) {
                    ALARM_CHOICES.filter { it !in draft.alarms }.forEach { m ->
                        DropdownMenuItem(text = { Text(alarmLabel(m, draft.allDay)) }, onClick = { draft = draft.copy(alarms = draft.alarms + m); alarmMenu = false })
                    }
                }
            }
            HorizontalDivider()
            AttendeesField(draft.attendees, enabled = canInvite && addresses.isNotEmpty(), mine = addresses) { draft = draft.copy(attendees = it) }
            Field(Icons.AutoMirrored.Outlined.Notes, draft.notes, tr(R.string.description), singleLine = false) { draft = draft.copy(notes = it) }
            Spacer(Modifier.padding(48.dp))
        }
    }

    fun shift(newStart: LocalDateTime) {
        draft = draft.movedTo(newStart, moveFixedAlarms = duplicate, zone)
    }
    when (pick) {
        "sd" -> DatePickerModal(draft.start.toLocalDate(), { pick = null }) { shift(it.atTime(draft.start.toLocalTime())) }
        "st" -> TimePickerModal(draft.start.toLocalTime(), { pick = null }) { shift(draft.start.toLocalDate().atTime(it)) }
        "ed" -> DatePickerModal(draft.end.toLocalDate(), { pick = null }) { d ->
            val e = d.atTime(draft.end.toLocalTime())
            draft = draft.copy(end = if (e < draft.start) draft.start.plusHours(1) else e)
        }
        "et" -> TimePickerModal(draft.end.toLocalTime(), { pick = null }) { t ->
            var e = draft.end.toLocalDate().atTime(t)
            if (e <= draft.start) e = if (draft.start.toLocalDate() == draft.end.toLocalDate()) e.plusDays(1).takeIf { t < draft.start.toLocalTime() } ?: draft.start.plusMinutes(30) else e
            draft = draft.copy(end = e)
        }
        "rr" -> RecurrenceDialog(draft.rule, draft.start.toLocalDate(), { pick = null }) { draft = draft.copy(rule = it); pick = null }
    }
    // Une nouvelle récurrence n'a pas de sens pour une seule occurrence.
    if (askScope) ScopeDialog(tr(R.string.edit), if (draft.rule == original?.rule) Scope.entries else Scope.entries - Scope.THIS, onDismiss = { askScope = false }) { askScope = false; save(it) }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text(tr(R.string.discard_changes)) },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; onClose() }) { Text(tr(R.string.discard)) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(tr(R.string.keep_editing)) } },
    )
}

/** Invités : adresses à ajouter ou à retirer. Rien ne s'affiche si l'on ne peut inviter personne et qu'il n'y a pas d'invité. */
@Composable
internal fun AttendeesField(attendees: List<Attendee>, enabled: Boolean, mine: Set<String>, onChange: (List<Attendee>) -> Unit) {
    if (!enabled && attendees.isEmpty()) return
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun add() {
        val email = input.trim().lowercase()
        error = when {
            email.isEmpty() -> null
            !Attendees.isValidEmail(email) -> tr(R.string.invalid_email)
            email in mine || attendees.any { it.email == email } -> tr(R.string.already_invited)
            else -> { onChange(attendees + Attendee(email)); input = ""; null }
        }
    }
    attendees.forEach { a ->
        Row(Modifier.fillMaxWidth().padding(start = 64.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(a.label, style = MaterialTheme.typography.bodyLarge)
                Text(statusLabel(a.status), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (enabled) IconButton(onClick = { onChange(attendees - a) }) { Icon(Icons.Filled.Close, tr(R.string.remove_x, a.label)) }
        }
    }
    if (enabled) Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.People, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        TextField(input, { input = it; error = null }, placeholder = { Text(tr(R.string.invite_by_email)) }, singleLine = true, isError = error != null,
            supportingText = error?.let { { Text(it) } }, modifier = Modifier.weight(1f),
            trailingIcon = { if (input.isNotBlank()) IconButton(onClick = ::add) { Icon(Icons.Filled.Add, tr(R.string.add)) } },
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, errorContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }))
    }
    HorizontalDivider()
}

fun statusLabel(status: String): String = when (status) {
    "ACCEPTED" -> tr(R.string.accepted); "DECLINED" -> tr(R.string.declined); "TENTATIVE" -> tr(R.string.maybe); else -> tr(R.string.pending)
}

fun alarmLabel(m: Int, allDay: Boolean): String = when {
    allDay && m == 0 -> tr(R.string.on_the_day_at_9_00)
    allDay && m == 1440 -> tr(R.string.the_day_before_at_9_00)
    m == 0 -> tr(R.string.at_start)
    m < 60 -> tr(R.string.x_minutes_before, m)
    m % 1440 == 0 -> tr(R.string.x_days_before, m / 1440)
    else -> tr(R.string.x_h_before, m / 60)
}

/** Rappel à date fixe, ou calé sur la fin : affiché et supprimable, mais pas proposé à l'ajout. */
private fun otherAlarmLabel(a: Alarm, zone: ZoneId): String {
    a.absolute?.localDateTime(zone)?.let { return tr(R.string.reminder_on_x_at_y, Dates.long(it.toLocalDate()), Dates.time(it.toLocalTime())) }
    val m = a.trigger.toMinutes()
    return when {
        m == 0L -> tr(R.string.at_the_end)
        m < 0 -> tr(R.string.x_min_before_the_end, -m)
        else -> tr(R.string.x_min_after_the_end, m)
    }
}

@Composable
private fun DateTimeRow(dt: LocalDateTime, allDay: Boolean, onDate: () -> Unit, onTime: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 64.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onDate, modifier = Modifier.weight(1f)) {
            Text(Dates.long(dt.toLocalDate()), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth())
        }
        if (!allDay) TextButton(onClick = onTime) { Text(Dates.time(dt.toLocalTime()), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun Line(icon: ImageVector, text: String, enabled: Boolean = true, muted: Boolean = false, showIcon: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(24.dp)) { if (showIcon) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.width(24.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge,
            color = if (muted || !enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Field(icon: ImageVector, value: String, placeholder: String, singleLine: Boolean = true, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = if (singleLine) 0.dp else 16.dp))
        Spacer(Modifier.width(8.dp))
        TextField(value, onChange, placeholder = { Text(placeholder) }, singleLine = singleLine, minLines = if (singleLine) 1 else 3,
            modifier = Modifier.fillMaxWidth(),
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
    }
}

