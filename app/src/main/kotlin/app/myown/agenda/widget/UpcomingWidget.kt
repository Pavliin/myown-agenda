package app.myown.agenda.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.myown.agenda.AgendaApp
import app.myown.agenda.Launch
import app.myown.agenda.R
import app.myown.agenda.data.OccKind
import app.myown.agenda.data.Occurrence
import app.myown.core.android.ui.parseColor
import app.myown.core.android.util.Dates
import app.myown.core.android.util.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Une ligne du widget : un titre de jour ([occ] null) ou un élément de ce jour. */
data class WidgetRow(val day: LocalDate, val occ: Occurrence?)

/** Jours affichés par le widget, aujourd'hui compris. */
internal const val WIDGET_DAYS = 14L

/**
 * Contenu du widget : ce qui reste à venir, jour par jour. Un événement commencé reste affiché
 * jusqu'à sa fin, sous « aujourd'hui » ; une échéance n'apparaît que le jour même.
 */
internal fun widgetRows(occurrences: List<Occurrence>, now: LocalDateTime): List<WidgetRow> {
    val today = now.toLocalDate()
    val last = today.plusDays(WIDGET_DAYS)
    return occurrences
        .filter { o -> !o.completed && !o.cancelled && o.startDate < last && if (o.kind == OccKind.EVENT) o.end > now else o.startDate >= today }
        .groupBy { maxOf(it.startDate, today) }.toSortedMap()
        .flatMap { (day, list) -> listOf(WidgetRow(day, null)) + list.sortedWith(compareBy({ !it.allDay }, { it.start }, { it.title })).map { WidgetRow(day, it) } }
        .take(60)
}

/** Widget « À venir » : prochains événements et tâches, avec les couleurs des agendas affichés. */
class UpcomingWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val rows = rows(context.applicationContext as AgendaApp)
        val initial = rows.first()
        provideContent {
            val current by rows.collectAsState(initial)
            GlanceTheme { UpcomingContent(current) }
        }
    }

    /** Suit la base locale et les demandes de [refresh] : une session déjà ouverte se met à jour aussi. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun rows(app: AgendaApp): Flow<List<WidgetRow>> = tick.flatMapLatest {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()
        val to = today.plusDays(WIDGET_DAYS)
        combine(
            app.repository.dao.observeRange(today.atStartOfDay(zone).toInstant().toEpochMilli(), to.atStartOfDay(zone).toInstant().toEpochMilli()),
            app.repository.calendars,
        ) { objects, calendars -> widgetRows(app.repository.expander.expand(objects, calendars.associateBy { it.url }, today, to), LocalDateTime.now()) }
    }.flowOn(Dispatchers.Default)

    companion object {
        private val tick = MutableStateFlow(0)

        /** Après une modification, une synchro ou un changement de jour. Sans effet s'il n'y a pas de widget. */
        suspend fun refresh(context: Context) {
            tick.value++
            try {
                UpcomingWidget().updateAll(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Un widget en échec ne doit jamais empêcher un enregistrement ou une synchro.
            }
        }
    }
}

@Composable
internal fun UpcomingContent(rows: List<WidgetRow>) {
    val context = LocalContext.current
    Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(GlanceTheme.colors.widgetBackground).cornerRadius(16.dp).padding(start = 12.dp, top = 4.dp, end = 4.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr(R.string.widget_upcoming), maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.defaultWeight().padding(vertical = 12.dp).clickable(actionStartActivity(Launch.intent(context, Launch.TODAY))),
            )
            Box(GlanceModifier.size(48.dp).clickable(actionStartActivity(Launch.intent(context, Launch.NEW_EVENT))), contentAlignment = Alignment.Center) {
                Image(ImageProvider(R.drawable.ic_add), tr(R.string.new_event), GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary))
            }
        }
        if (rows.isEmpty()) Text(tr(R.string.nothing_planned), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp))
        else LazyColumn(GlanceModifier.fillMaxSize()) {
            items(rows) { r -> if (r.occ == null) DayTitle(r.day) else OccurrenceRow(context, r.day, r.occ) }
        }
    }
}

@Composable
private fun DayTitle(day: LocalDate) {
    val relative = Dates.relativeDay(day)
    val short = Dates.short(day)
    Text(
        if (relative == short) short else "$relative · $short",
        style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun OccurrenceRow(context: Context, day: LocalDate, o: Occurrence) {
    val time = when {
        o.allDay -> tr(R.string.all_day_2)
        o.startDate < day -> tr(R.string.cont)
        else -> Dates.time(o.start.toLocalTime())
    }
    val title = (if (o.kind == OccKind.DEADLINE) tr(R.string.due) else "") + o.title
    Row(
        GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(actionStartActivity(Launch.open(context, o.key))).semantics { contentDescription = "$title, $time" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(GlanceModifier.width(4.dp).height(32.dp).cornerRadius(2.dp).background(ColorProvider(parseColor(o.color, Color(0xFF3F51B5))))) {}
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(title, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, textDecoration = TextDecoration.None))
            Text(time + (o.location?.let { " · $it" } ?: ""), maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
        }
    }
}

class UpcomingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = UpcomingWidget()

    override fun onUpdate(context: Context, appWidgetManager: android.appwidget.AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetDayWorker.schedule(context)
    }
}

/** Met le widget à jour au changement de jour, puis se reprogramme tant qu'un widget est posé. */
class WidgetDayWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        UpcomingWidget.refresh(applicationContext)
        if (GlanceAppWidgetManager(applicationContext).getGlanceIds(UpcomingWidget::class.java).isNotEmpty()) schedule(applicationContext)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            val wait = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).plusSeconds(30)
            WorkManager.getInstance(context).enqueueUniqueWork("widget-day", ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<WidgetDayWorker>().setInitialDelay(wait.toMillis(), TimeUnit.MILLISECONDS).build())
        }
    }
}
