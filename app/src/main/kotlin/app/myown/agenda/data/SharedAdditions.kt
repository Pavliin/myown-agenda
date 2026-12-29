package app.myown.agenda.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import app.myown.agenda.R
import app.myown.core.android.util.Dates
import app.myown.core.android.util.Reminders
import app.myown.core.android.util.tr
import app.myown.core.android.util.trn
import java.time.LocalDate
import java.time.LocalDateTime

/** « Nouveau dans Famille » : ce que les autres ajoutent dans un agenda partagé, pour information. */
object SharedAdditions {
    const val CHANNEL = "ajouts"
    private const val MAX_LINES = 6

    data class Addition(val occurrence: Occurrence, val calendar: String)

    fun ensureChannel(context: Context) = context.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, tr(R.string.shared_additions), NotificationManager.IMPORTANCE_DEFAULT))

    /**
     * Parmi les objets reçus pour la première fois, ceux à annoncer, du plus proche au plus lointain :
     * agenda partagé, affiché, cloche active, et une date encore à venir.
     */
    fun select(added: List<CalObject>, calendars: List<CalendarEntity>, expander: InstanceExpander, now: LocalDateTime): List<Addition> {
        val cals = calendars.filter { it.common && it.notifyAdditions && it.visible }.associateBy { it.url }
        return added.mapNotNull { o ->
            val cal = cals[o.calendarUrl]?.takeIf { it.showTasks || !o.isTodo } ?: return@mapNotNull null
            // L'occurrence du jour peut être finie alors que la série continue.
            val occ = listOf(now.toLocalDate(), now.toLocalDate().plusDays(1)).firstNotNullOfOrNull { day ->
                expander.closest(o, cal, day)?.takeIf { it.end > now }
            }
            occ?.takeIf { !it.completed && !it.cancelled }?.let { Addition(it, cal.name) }
        }.sortedBy { it.occurrence.start }
    }

    fun title(list: List<Addition>): String {
        val calendar = list.map { it.calendar }.distinct().singleOrNull()
        return when {
            calendar == null -> trn(R.plurals.new_in_shared_calendars, list.size, list.size)
            list.size == 1 -> tr(R.string.new_in_x, calendar)
            else -> trn(R.plurals.new_in_calendar, list.size, list.size, calendar)
        }
    }

    fun text(list: List<Addition>, today: LocalDate): String {
        val several = list.map { it.calendar }.distinct().size > 1
        // Une ligne « et 1 autre » prendrait la place de cet autre.
        val shown = if (list.size <= MAX_LINES) list else list.take(MAX_LINES - 1)
        val lines = shown.map { (o, calendar) ->
            val day = Dates.short(o.startDate, today)
            val date = if (o.allDay) day else "$day ${Dates.time(o.start.toLocalTime())}"
            "${o.title.ifBlank { tr(R.string.untitled) }}, $date" + if (several) " ($calendar)" else ""
        }
        return (lines + listOfNotNull((list.size - shown.size).takeIf { it > 0 }?.let { trn(R.plurals.and_n_more, it, it) })).joinToString("\n")
    }

    /** Une seule notification par synchro. La toucher ouvre l'événement, ou le plus proche s'il y en a plusieurs. */
    fun show(context: Context, list: List<Addition>) {
        val key = list.firstOrNull()?.occurrence?.key ?: return
        Reminders.show(context, "ajout:$key", title(list), text(list, LocalDate.now()), key, CHANNEL)
    }
}
