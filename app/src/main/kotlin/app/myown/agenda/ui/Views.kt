package app.myown.agenda.ui

import app.myown.core.android.util.Tr
import app.myown.core.android.util.tr
import app.myown.agenda.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.myown.core.android.util.trn
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myown.agenda.data.OccKind
import app.myown.agenda.data.Occurrence
import app.myown.core.android.ui.parseColor
import app.myown.core.android.util.Dates
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

@Composable
fun occColor(o: Occurrence): Color = parseColor(o.color, MaterialTheme.colorScheme.primary)

/** Une taille qui suit celle du texte du téléphone, pour que rien ne soit coupé à 200 %. */
@Composable
internal fun scaled(size: Dp): Dp = size * LocalDensity.current.fontScale.coerceIn(1f, 2f)

/** Ce que le lecteur d'écran annonce pour un jour du mois : la date, puis ce qu'il contient. */
internal fun dayDescription(day: LocalDate, items: List<Occurrence>): String {
    // Une échéance n'est annoncée que le jour même : les barres d'approche ne sont pas des événements.
    val titles = items.filter { !(it.kind == OccKind.DEADLINE && it.startDate != day) }.map { it.title }
    return Dates.long(day) + (if (day == LocalDate.now()) ", " + tr(R.string.today) else "") + ", " +
        if (titles.isEmpty()) tr(R.string.nothing_planned) else trn(R.plurals.item_count, titles.size, titles.size) + " : " + titles.joinToString(", ")
}

/** Même chose pour un élément des vues jour et semaine : son titre et quand il a lieu. */
internal fun occurrenceDescription(o: Occurrence): String = listOfNotNull(o.title, whenText(o), o.location, tr(R.string.recurring).takeIf { o.recurring }).joinToString(", ")

/** Couleur de texte lisible sur une couleur d'agenda. */
fun onColor(c: Color): Color = if (c.luminance() > 0.5f) Color(0xFF1B1B1F) else Color.White

/**
 * Proposition pour les échéances : le jour J, une pastille pleine avec un drapeau ; les jours
 * d'avant, une barre fine dont l'opacité croît vers l'échéance (7 jours max, ou depuis le début
 * d'une période). On voit l'échéance arriver sans confondre avec un événement de ce jour-là.
 */
fun leadAlpha(o: Occurrence, day: LocalDate): Float {
    val from = o.leadFrom ?: return 1f
    val total = ChronoUnit.DAYS.between(from, o.startDate).coerceAtLeast(1)
    val k = ChronoUnit.DAYS.between(from, day).toFloat() / total
    return 0.15f + 0.65f * k.coerceIn(0f, 1f)
}

// ------------------------------------------------------------------ Mois

private const val MONTH_PAGES = 1200
private const val MONTH_START = MONTH_PAGES / 2

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MonthView(
    anchor: LocalDate,
    selected: LocalDate,
    byDay: Map<LocalDate, List<Occurrence>>,
    onAnchor: (LocalDate) -> Unit,
    onSelect: (LocalDate) -> Unit,
    onOpen: (Occurrence) -> Unit,
    onToggleTask: (Occurrence) -> Unit,
) {
    val base = remember { YearMonth.now() }
    val pager = rememberPagerState(initialPage = MONTH_START + ChronoUnit.MONTHS.between(base, YearMonth.from(anchor)).toInt()) { MONTH_PAGES }
    LaunchedEffect(anchor) {
        val target = MONTH_START + ChronoUnit.MONTHS.between(base, YearMonth.from(anchor)).toInt()
        if (pager.currentPage != target) pager.scrollToPage(target)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { p ->
            val ym = base.plusMonths((p - MONTH_START).toLong())
            if (YearMonth.from(anchor) != ym) onAnchor(ym.atDay(1))
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            DayOfWeek.entries.forEach { d ->
                Text(Dates.weekdayInitial(d).uppercase(), Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        // Défilement vertical vide : il transmet le geste « tirer vers le bas » à la synchro (PullToRefreshBox).
        HorizontalPager(pager, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).height(380.dp), beyondViewportPageCount = 1) { page ->
            val ym = base.plusMonths((page - MONTH_START).toLong())
            MonthGrid(ym, selected, byDay, onSelect)
        }
        HorizontalDivider()
        DayList(selected, byDay[selected].orEmpty(), onOpen, onToggleTask, Modifier.weight(1f))
    }
}

@Composable
private fun MonthGrid(ym: YearMonth, selected: LocalDate, byDay: Map<LocalDate, List<Occurrence>>, onSelect: (LocalDate) -> Unit) {
    val first = ym.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weeks = ((ChronoUnit.DAYS.between(first, ym.atEndOfMonth()) / 7) + 1).toInt()
    val today = LocalDate.now()
    Column(Modifier.fillMaxSize().padding(horizontal = 2.dp)) {
        for (w in 0 until weeks) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                for (i in 0 until 7) {
                    val day = first.plusDays((w * 7 + i).toLong())
                    val inMonth = YearMonth.from(day) == ym
                    val items = byDay[day].orEmpty()
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                            .background(if (day == selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f) else Color.Transparent)
                            .clickable { onSelect(day) }
                            .clearAndSetSemantics { contentDescription = dayDescription(day, items); this.selected = day == selected; role = Role.Button }
                            .padding(1.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.padding(top = 2.dp).size(scaled(22.dp)).clip(CircleShape)
                                .background(if (day == today) MaterialTheme.colorScheme.primary else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                day.dayOfMonth.toString(), fontSize = 12.sp,
                                fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
                                color = when {
                                    day == today -> MaterialTheme.colorScheme.onPrimary
                                    !inMonth -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        val shown = items.filter { !(it.kind == OccKind.DEADLINE && day != it.startDate) }.take(3)
                        shown.forEach { o -> MonthChip(o, day) }
                        val leads = items.filter { it.kind == OccKind.DEADLINE && day != it.startDate && !it.completed }
                        val hidden = items.size - shown.size - leads.size
                        if (hidden > 0) Text("+$hidden", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        leads.take(2).forEach { o ->
                            val c = occColor(o)
                            Box(Modifier.fillMaxWidth().padding(vertical = 1.dp).height(3.dp).background(
                                Brush.horizontalGradient(listOf(c.copy(alpha = leadAlpha(o, day) - 0.1f), c.copy(alpha = leadAlpha(o, day.plusDays(1)).coerceAtMost(1f)))),
                                RoundedCornerShape(2.dp),
                            ))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthChip(o: Occurrence, day: LocalDate) {
    val c = occColor(o)
    val filled = o.kind == OccKind.EVENT && (o.allDay || o.multiDay)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(RoundedCornerShape(3.dp))
            .background(if (filled) c else if (o.kind == OccKind.DEADLINE) c.copy(alpha = 0.25f) else Color.Transparent)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (o.kind) {
            OccKind.DEADLINE -> Icon(Icons.Outlined.Flag, null, Modifier.size(9.dp), tint = c)
            OccKind.TASK -> Icon(if (o.completed) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null, Modifier.size(9.dp), tint = c)
            OccKind.EVENT -> if (!filled) Box(Modifier.size(5.dp).background(c, CircleShape))
        }
        Spacer(Modifier.width(2.dp))
        Text(
            o.title, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1, overflow = TextOverflow.Clip,
            color = if (filled) onColor(c) else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (o.completed) TextDecoration.LineThrough else null,
        )
    }
}

// ------------------------------------------------------------------ Liste d'un jour / Planning

@Composable
fun DayList(day: LocalDate, items: List<Occurrence>, onOpen: (Occurrence) -> Unit, onToggleTask: (Occurrence) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Text(Dates.long(day), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
        }
        val (deadlinesSoon, rest) = items.partition { it.kind == OccKind.DEADLINE && it.startDate != day }
        if (rest.isEmpty() && deadlinesSoon.isEmpty()) item {
            Text(tr(R.string.nothing_planned), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        items(rest, key = { "r" + it.key }) { OccRow(it, day, onOpen, onToggleTask) }
        if (deadlinesSoon.isNotEmpty()) {
            item { Text(tr(R.string.upcoming_deadlines), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 12.dp)) }
            items(deadlinesSoon.filter { !it.completed }, key = { "d" + it.key }) { OccRow(it, day, onOpen, onToggleTask) }
        }
    }
}

@Composable
fun OccRow(o: Occurrence, day: LocalDate, onOpen: (Occurrence) -> Unit, onToggleTask: (Occurrence) -> Unit) {
    val c = occColor(o)
    Row(Modifier.fillMaxWidth().clickable { onOpen(o) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(scaled(if (Tr.is24Hour) 56.dp else 72.dp))) {
            when {
                o.kind == OccKind.DEADLINE && o.startDate != day -> Text(Dates.countdown(o.startDate, day), style = MaterialTheme.typography.labelMedium, color = c)
                o.allDay || o.kind != OccKind.EVENT && o.allDay -> Text(tr(R.string.all_day_2), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                o.multiDay && o.startDate != day -> Text(tr(R.string.cont), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    Text(Dates.time(o.start.toLocalTime()), style = MaterialTheme.typography.labelLarge)
                    if (o.kind == OccKind.EVENT && !o.multiDay) Text(Dates.time(o.end.toLocalTime()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        when (o.kind) {
            OccKind.EVENT -> Box(Modifier.width(4.dp).height(36.dp).background(c, RoundedCornerShape(2.dp)))
            else -> Icon(
                if (o.completed) Icons.Filled.CheckCircle else if (o.kind == OccKind.DEADLINE) Icons.Outlined.Flag else Icons.Outlined.RadioButtonUnchecked,
                if (o.completed) tr(R.string.done) else tr(R.string.to_do),
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Checkbox) { onToggleTask(o) }.padding(8.dp), tint = c,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                (if (o.kind == OccKind.DEADLINE) tr(R.string.due) else "") + o.title,
                style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (o.completed || o.cancelled) TextDecoration.LineThrough else null,
                color = if (o.completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (o.recurring) Icon(Icons.Outlined.Repeat, tr(R.string.recurring), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                o.location?.let {
                    Icon(Icons.Outlined.Place, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (o.kind == OccKind.DEADLINE && o.startDate != day) Text(tr(R.string.before) + Dates.short(o.startDate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Planning : liste continue des jours à venir qui ont quelque chose (aujourd'hui toujours affiché). */
@Composable
fun ScheduleView(from: LocalDate, to: LocalDate, focus: LocalDate, byDay: Map<LocalDate, List<Occurrence>>, onOpen: (Occurrence) -> Unit, onToggleTask: (Occurrence) -> Unit) {
    val today = LocalDate.now()
    val days = remember(byDay, from, to, focus) {
        generateSequence(from) { it.plusDays(1) }.takeWhile { it < to }.filter { d ->
            d == today || d == focus || byDay[d].orEmpty().any { !(it.kind == OccKind.DEADLINE && it.startDate != d) }
        }.toList()
    }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = days.indexOf(focus).coerceAtLeast(0))
    // « Aller à » : on se replace sur le jour demandé.
    LaunchedEffect(focus) { days.indexOf(focus).takeIf { it >= 0 }?.let { state.scrollToItem(it) } }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 96.dp)) {
        days.forEach { d ->
            item(key = d.toString()) {
                val items = byDay[d].orEmpty()
                val main = items.filter { !(it.kind == OccKind.DEADLINE && it.startDate != d) }
                // Les échéances proches ne s'affichent qu'à la date du jour, en rappel.
                val soon = if (d == today) items.filter { it.kind == OccKind.DEADLINE && it.startDate != d && !it.completed } else emptyList()
                Column {
                    Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
                        Text(Dates.relativeDay(d, today), style = MaterialTheme.typography.titleSmall,
                            color = if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                        if (d.toEpochDay() - today.toEpochDay() in -1..2) {
                            Spacer(Modifier.width(8.dp))
                            Text(Dates.short(d, today), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (main.isEmpty() && soon.isEmpty()) Text(tr(R.string.nothing_planned), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
                    main.forEach { OccRow(it, d, onOpen, onToggleTask) }
                    if (soon.isNotEmpty()) {
                        Text(tr(R.string.upcoming_deadlines), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                        soon.forEach { OccRow(it, d, onOpen, onToggleTask) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Jour / 3 jours / Semaine

private const val PAGES = 4000
private const val START = PAGES / 2
private val HOUR = 56.dp

/** Heure pleine dans la marge : « 13:00 », ou « 1 PM » au format 12 h (les minutes ne tiendraient pas). */
internal fun hourLabel(hour: Int, h24: Boolean, locale: Locale): String =
    LocalTime.of(hour, 0).format(DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h a", locale))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimelineView(
    days: Int,
    anchor: LocalDate,
    byDay: Map<LocalDate, List<Occurrence>>,
    onAnchor: (LocalDate) -> Unit,
    onOpen: (Occurrence) -> Unit,
    onToggleTask: (Occurrence) -> Unit,
    onCreateAt: (LocalDateTime) -> Unit,
    canMove: (Occurrence) -> Boolean = { false },
    onMove: (Occurrence, LocalDateTime) -> Unit = { _, _ -> },
) {
    val base = remember(days) { if (days == 7) LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else LocalDate.now() }
    fun pageOf(d: LocalDate): Int {
        val start = if (days == 7) d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else d
        return START + Math.floorDiv(ChronoUnit.DAYS.between(base, start), days.toLong()).toInt()
    }
    val pager = rememberPagerState(initialPage = pageOf(anchor)) { PAGES }
    LaunchedEffect(anchor, days) { val t = pageOf(anchor); if (pager.currentPage != t) pager.scrollToPage(t) }
    LaunchedEffect(pager, days) {
        snapshotFlow { pager.settledPage }.collect { p ->
            val start = base.plusDays((p - START).toLong() * days)
            if (pageOf(anchor) != p) onAnchor(start)
        }
    }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // Suit la taille de texte du téléphone, pour ne jamais couper une heure.
    val hourColumn = scaled(44.dp)
    LaunchedEffect(Unit) { scroll.scrollTo(with(density) { (HOUR * 7.5f).roundToPx() }) }
    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
        val start = base.plusDays((page - START).toLong() * days)
        val dates = (0 until days).map { start.plusDays(it.toLong()) }
        Column(Modifier.fillMaxSize()) {
            // En-tête + ligne « journée entière » (événements sur la journée, tâches, échéances).
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(hourColumn))
                dates.forEach { d ->
                    val isToday = d == LocalDate.now()
                    Column(Modifier.weight(1f).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Dates.weekdayShort(d.dayOfWeek), style = MaterialTheme.typography.labelSmall,
                            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(Modifier.size(scaled(30.dp)).clip(CircleShape).background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent), contentAlignment = Alignment.Center) {
                            Text(d.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium,
                                color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.width(hourColumn))
                dates.forEach { d ->
                    Column(Modifier.weight(1f).padding(horizontal = 1.dp)) {
                        byDay[d].orEmpty().filter { it.allDay || it.multiDay || it.kind != OccKind.EVENT }.forEach { o ->
                            AllDayChip(o, d, days, onOpen, onToggleTask)
                        }
                    }
                }
            }
            HorizontalDivider()
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Row(Modifier.fillMaxWidth().height(HOUR * 24)) {
                    Column(Modifier.width(hourColumn)) {
                        for (h in 0 until 24) Box(Modifier.height(HOUR).fillMaxWidth()) {
                            if (h > 0) Text(hourLabel(h, Tr.is24Hour, Dates.locale), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                                modifier = Modifier.offset(x = 6.dp, y = (-7).dp))
                        }
                    }
                    // Colonne d'où part un glissement : au-dessus des autres, pour que l'événement reste visible.
                    var dragged by remember { mutableStateOf<LocalDate?>(null) }
                    dates.forEachIndexed { i, d ->
                        DayColumn(d, byDay[d].orEmpty().filter { it.kind == OccKind.EVENT && !it.allDay && !it.multiDay }, onOpen, onCreateAt,
                            canMove, dayShifts = -i..(days - 1 - i), onDragging = { dragged = if (it) d else null }, onMove,
                            Modifier.weight(1f).zIndex(if (dragged == d) 1f else 0f))
                    }
                }
            }
        }
    }
}

@Composable
private fun AllDayChip(o: Occurrence, day: LocalDate, days: Int, onOpen: (Occurrence) -> Unit, onToggleTask: (Occurrence) -> Unit) {
    val c = occColor(o)
    val lead = o.kind == OccKind.DEADLINE && day != o.startDate
    if (lead) {
        if (o.completed) return
        Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).clickable { onOpen(o) }.semantics { contentDescription = occurrenceDescription(o) }
            .background(Brush.horizontalGradient(listOf(c.copy(alpha = leadAlpha(o, day) - 0.1f), c.copy(alpha = leadAlpha(o, day.plusDays(1)).coerceAtMost(1f))))))
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(RoundedCornerShape(4.dp))
            .background(if (o.kind == OccKind.EVENT) c else Color.Transparent)
            .then(if (o.kind != OccKind.EVENT) Modifier.border(1.dp, c, RoundedCornerShape(4.dp)) else Modifier)
            .clickable { if (o.kind == OccKind.EVENT) onOpen(o) else onOpen(o) }.padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (o.kind != OccKind.EVENT) {
            Icon(
                if (o.completed) Icons.Filled.CheckCircle else if (o.kind == OccKind.DEADLINE) Icons.Outlined.Flag else Icons.Outlined.RadioButtonUnchecked,
                if (o.completed) tr(R.string.done) else tr(R.string.to_do), Modifier.size(14.dp).clickable { onToggleTask(o) }, tint = c,
            )
            Spacer(Modifier.width(3.dp))
        }
        Text(o.title, fontSize = if (days > 3) 10.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (o.kind == OccKind.EVENT) onColor(c) else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (o.completed) TextDecoration.LineThrough else null)
    }
}

/** Colonne horaire d'un jour : événements placés à l'heure, côte à côte quand ils se chevauchent. */
@Composable
private fun DayColumn(
    day: LocalDate, events: List<Occurrence>, onOpen: (Occurrence) -> Unit, onCreateAt: (LocalDateTime) -> Unit,
    canMove: (Occurrence) -> Boolean, dayShifts: IntRange, onDragging: (Boolean) -> Unit, onMove: (Occurrence, LocalDateTime) -> Unit, modifier: Modifier,
) {
    val laid = remember(events) { layoutColumns(events) }
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = LocalTime.now() } }
    BoxWithConstraints(modifier.fillMaxHeight().border(0.25.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))) {
        val w = maxWidth
        Column(Modifier.fillMaxSize()) {
            for (h in 0 until 24) Box(Modifier.height(HOUR).fillMaxWidth().clickable { onCreateAt(day.atTime(h, 0)) }
                .semantics { contentDescription = tr(R.string.create_on_x_at_y, Dates.long(day), Dates.time(LocalTime.of(h, 0))) }) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
        for ((o, col, cols) in laid) {
            val startMin = if (o.startDate < day) 0 else o.start.hour * 60 + o.start.minute
            val endMin = if (o.endDate > day) 24 * 60 else (o.end.hour * 60 + o.end.minute).coerceAtLeast(startMin + 20)
            val c = occColor(o)
            val top: Dp = HOUR * (startMin / 60f)
            val height: Dp = (HOUR * ((endMin - startMin) / 60f)).coerceAtLeast(20.dp)
            // Appui long puis glisser : l'événement se cale par quarts d'heure et par jours pendant le geste.
            var target by remember(o.key) { mutableStateOf<LocalDateTime?>(null) }
            val density = LocalDensity.current
            val haptic = LocalHapticFeedback.current
            val movable = canMove(o)
            val drag = if (!movable) Modifier else Modifier.pointerInput(o.key, w, dayShifts) {
                var dx = 0f; var dy = 0f
                fun end() { target = null; onDragging(false) }
                detectDragGesturesAfterLongPress(
                    onDragStart = { dx = 0f; dy = 0f; target = o.start; onDragging(true); haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                    onDragCancel = ::end,
                    onDragEnd = { val t = target; end(); if (t != null && t != o.start) onMove(o, t) },
                ) { change, amount ->
                    change.consume()
                    dx += amount.x; dy += amount.y
                    target = draggedStart(o.start, dy / HOUR.toPx(), dx / w.toPx(), dayShifts)
                }
            }
            val shift = target?.let { t ->
                IntOffset(with(density) { (w * ChronoUnit.DAYS.between(o.startDate, t.toLocalDate()).toInt()).roundToPx() },
                    with(density) { (HOUR * (ChronoUnit.MINUTES.between(o.start.toLocalTime(), t.toLocalTime()) / 60f)).roundToPx() })
            }
            Column(
                Modifier.zIndex(if (shift != null) 1f else 0f).offset { shift ?: IntOffset.Zero }.offset(x = w / cols * col, y = top).width(w / cols - 1.dp).height(height)
                    .then(if (shift != null) Modifier.shadow(6.dp, RoundedCornerShape(4.dp)) else Modifier)
                    .clip(RoundedCornerShape(4.dp)).background(c).clickable { onOpen(o) }.clearAndSetSemantics { contentDescription = occurrenceDescription(o) }.then(drag).padding(horizontal = 3.dp, vertical = 1.dp),
            ) {
                Text(o.title, fontSize = 11.sp, lineHeight = 13.sp, color = onColor(c), fontWeight = FontWeight.Medium, maxLines = if (height > 40.dp) 2 else 1, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (o.cancelled) TextDecoration.LineThrough else null)
                if (shift != null) Text(Dates.time(target!!.toLocalTime()), fontSize = 11.sp, lineHeight = 13.sp, color = onColor(c), fontWeight = FontWeight.Bold, maxLines = 1)
                else if (height > 44.dp) Text(Dates.time(o.start.toLocalTime()) + (o.location?.let { " · $it" } ?: ""), fontSize = 10.sp, lineHeight = 12.sp, color = onColor(c).copy(alpha = 0.85f), maxLines = 1)
            }
        }
        if (day == LocalDate.now()) {
            val y = HOUR * ((now.hour * 60 + now.minute) / 60f)
            Box(Modifier.offset(y = y - 1.dp).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.error))
            Box(Modifier.offset(x = (-4).dp, y = y - 5.dp).size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
        }
    }
}

/**
 * Début d'un événement glissé de [hours] heures et [days] colonnes : calé au quart d'heure, dans la
 * même journée et dans les jours affichés ([dayShifts]).
 */
internal fun draggedStart(start: LocalDateTime, hours: Float, days: Float, dayShifts: IntRange): LocalDateTime {
    val minutes = start.hour * 60 + start.minute
    // Moins d'un demi-quart d'heure : l'heure n'est pas touchée, même si elle ne tombe pas sur un quart.
    val moved = if (abs(hours * 60) < 7.5f) minutes else (((minutes + hours * 60) / 15).roundToInt() * 15).coerceIn(0, 23 * 60 + 45)
    return start.toLocalDate().plusDays(days.roundToInt().coerceIn(dayShifts).toLong()).atTime(moved / 60, moved % 60)
}

/** Répartit les événements qui se chevauchent en colonnes (algorithme glouton par grappes). */
fun layoutColumns(events: List<Occurrence>): List<Triple<Occurrence, Int, Int>> {
    val sorted = events.sortedWith(compareBy({ it.start }, { -ChronoUnit.MINUTES.between(it.start, it.end) }))
    val out = mutableListOf<Triple<Occurrence, Int, Int>>()
    var cluster = mutableListOf<Pair<Occurrence, Int>>()
    var clusterEnd: LocalDateTime? = null
    val colEnds = mutableListOf<LocalDateTime>()
    fun flush() {
        val n = (cluster.maxOfOrNull { it.second } ?: -1) + 1
        cluster.forEach { (o, c) -> out += Triple(o, c, n) }
        cluster = mutableListOf(); colEnds.clear(); clusterEnd = null
    }
    for (e in sorted) {
        val end = if (e.end > e.start) e.end else e.start.plusMinutes(20)
        if (clusterEnd != null && e.start >= clusterEnd) flush()
        var col = colEnds.indexOfFirst { it <= e.start }
        if (col < 0) { col = colEnds.size; colEnds += end } else colEnds[col] = end
        cluster += e to col
        clusterEnd = if (clusterEnd == null || end > clusterEnd) end else clusterEnd
    }
    flush()
    return out
}
