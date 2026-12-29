package app.myown.agenda.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import app.myown.core.ical.ICalParser
import app.myown.core.ical.Recurrence
import app.myown.core.ical.dtStart
import app.myown.core.ical.due
import app.myown.core.ical.eventDuration
import app.myown.core.ical.isRecurring
import app.myown.core.ical.overrides
import app.myown.core.ical.master
import app.myown.core.ical.summary
import kotlinx.coroutines.flow.Flow
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Un agenda CalDAV. [showTasks] : ses tâches (VTODO) sont affichées dans l'agenda.
 * [shared] : quelqu'un le partage avec moi ; [sharedByMe] : c'est le mien, et d'autres peuvent y écrire.
 * [notifyAdditions] : prévenir de ce que les autres y ajoutent.
 */
@Entity(tableName = "calendars")
data class CalendarEntity(
    @PrimaryKey val url: String,
    val name: String,
    val color: String?,
    val writable: Boolean,
    val shared: Boolean,
    val owner: String?,
    val supportsEvents: Boolean,
    val supportsTodos: Boolean,
    val syncToken: String?,
    val position: Int,
    val visible: Boolean = true,
    val showTasks: Boolean = false,
    @ColumnInfo(defaultValue = "0") val sharedByMe: Boolean = false,
    @ColumnInfo(defaultValue = "1") val notifyAdditions: Boolean = true,
) {
    /** D'autres personnes peuvent y ajouter quelque chose. */
    val common: Boolean get() = shared || sharedByMe
}

/**
 * État d'envoi d'un objet. Les deux derniers : le serveur a refusé la modification (ou la
 * suppression) ; on ne la renvoie plus toute seule, l'utilisateur choisit de réessayer ou d'abandonner.
 */
object Pending {
    const val NONE = 0; const val UPSERT = 1; const val DELETE = 2
    const val UPSERT_REFUSED = 3; const val DELETE_REFUSED = 4

    fun refused(pending: Int) = if (pending == DELETE) DELETE_REFUSED else UPSERT_REFUSED
    fun retried(pending: Int) = if (pending == DELETE_REFUSED) DELETE else UPSERT
}

/**
 * Un objet CalDAV (événement, éventuellement récurrent avec ses exceptions, ou tâche).
 * [firstStart] / [lastEnd] bornent toutes ses occurrences, pour ne lire que ce qui touche la
 * période affichée.
 */
@Entity(tableName = "objects", indices = [Index("calendarUrl"), Index("firstStart"), Index("lastEnd")])
data class CalObject(
    @PrimaryKey val href: String,
    val calendarUrl: String,
    val uid: String,
    val etag: String?,
    val ics: String,
    val baseIcs: String?,
    val isTodo: Boolean,
    val summary: String,
    val firstStart: Long,
    val lastEnd: Long,
    val pending: Int,
) {
    companion object {
        fun from(href: String, calendarUrl: String, etag: String?, ics: String, baseIcs: String?, pending: Int, zone: ZoneId = ZoneId.systemDefault()): CalObject? {
            val cal = runCatching { ICalParser.parse(ics) }.getOrNull() ?: return null
            val ev = cal.master("VEVENT")
            if (ev != null) {
                val start = ev.dtStart ?: return null
                val dur = ev.eventDuration(zone)
                val first = start.epochMillis(zone)
                var last = start.localDateTime(zone).plus(dur).atZone(zone).toInstant().toEpochMilli()
                if (ev.isRecurring) {
                    val r = Recurrence.of(ev)
                    val rule = r?.rule
                    last = if (rule != null && rule.count == null && rule.until == null) Long.MAX_VALUE
                    else r?.between(LocalDateTime.of(1900, 1, 1, 0, 0), LocalDateTime.of(2200, 1, 1, 0, 0), 100_000)
                        ?.lastOrNull()?.let { it.localDateTime(zone).plus(dur).atZone(zone).toInstant().toEpochMilli() } ?: last
                }
                // Les exceptions déplacées peuvent sortir de la plage de la série.
                for (o in cal.overrides("VEVENT")) {
                    val s = o.dtStart ?: continue
                    last = maxOf(last, s.localDateTime(zone).plus(o.eventDuration(zone)).atZone(zone).toInstant().toEpochMilli())
                }
                return CalObject(href, calendarUrl, ev.value("UID") ?: href, etag, ics, baseIcs, false, ev.summary ?: "", first, last, pending)
            }
            val todo = cal.master("VTODO") ?: return null
            val d = todo.dtStart ?: todo.due
            val first = d?.epochMillis(zone) ?: Long.MAX_VALUE
            val end = (todo.due ?: todo.dtStart)?.let { it.localDate(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() } ?: Long.MIN_VALUE
            // Une échéance s'affiche aussi les jours qui la précèdent (barre d'approche) : on élargit la plage.
            val lead = todo.due?.let { it.localDate(zone).minusDays(LEAD_DAYS.toLong()).atStartOfDay(zone).toInstant().toEpochMilli() } ?: first
            return CalObject(href, calendarUrl, todo.value("UID") ?: href, etag, ics, baseIcs, true, todo.summary ?: "", minOf(first, lead), end, pending)
        }

        /** Nombre de jours d'approche dessinés avant une échéance. */
        const val LEAD_DAYS = 7
    }
}

data class ObjectTitle(val href: String, val summary: String)

@Dao
interface AgendaDao {
    @Query("SELECT * FROM calendars ORDER BY position, name")
    fun observeCalendars(): Flow<List<CalendarEntity>>

    @Query("SELECT * FROM calendars")
    suspend fun calendars(): List<CalendarEntity>

    @Upsert suspend fun upsertCalendar(c: CalendarEntity)

    @Query("DELETE FROM calendars WHERE url = :url")
    suspend fun deleteCalendar(url: String)

    @Query("UPDATE calendars SET visible = :v WHERE url = :url")
    suspend fun setVisible(url: String, v: Boolean)

    @Query("UPDATE calendars SET showTasks = :v WHERE url = :url")
    suspend fun setShowTasks(url: String, v: Boolean)

    @Query("UPDATE calendars SET notifyAdditions = :v WHERE url = :url")
    suspend fun setNotifyAdditions(url: String, v: Boolean)

    @Query("UPDATE calendars SET syncToken = :token WHERE url = :url")
    suspend fun setSyncToken(url: String, token: String?)

    @Query("SELECT * FROM objects WHERE pending != 2 AND firstStart < :to AND lastEnd >= :from")
    fun observeRange(from: Long, to: Long): Flow<List<CalObject>>

    @Query("SELECT * FROM objects WHERE pending != 2 AND isTodo = 0 AND firstStart < :to AND lastEnd >= :from")
    suspend fun eventsInRange(from: Long, to: Long): List<CalObject>

    /** Titres seuls : la recherche compare sans les accents, ce que SQLite ne sait pas faire. */
    @Query("SELECT href, summary FROM objects WHERE pending != 2")
    suspend fun titles(): List<ObjectTitle>

    @Query("SELECT * FROM objects WHERE href IN (:hrefs)")
    suspend fun byHrefs(hrefs: List<String>): List<CalObject>

    @Query("SELECT uid FROM objects WHERE pending != 2 AND uid IN (:uids)")
    suspend fun knownUids(uids: List<String>): List<String>

    /** Tout ce que le téléphone connaît, suppressions en attente comprises. */
    @Query("SELECT uid FROM objects")
    suspend fun allUids(): List<String>

    @Query("SELECT * FROM objects WHERE href = :href")
    suspend fun get(href: String): CalObject?

    /** À envoyer au serveur. */
    @Query("SELECT * FROM objects WHERE pending IN (1, 2)")
    suspend fun pending(): List<CalObject>

    /** Refusés par le serveur, en attente d'une décision. */
    @Query("SELECT * FROM objects WHERE pending > 2 ORDER BY summary")
    fun observeRefused(): Flow<List<CalObject>>

    @Query("SELECT * FROM objects WHERE calendarUrl = :url")
    suspend fun objectsOf(url: String): List<CalObject>

    @Upsert suspend fun upsert(o: CalObject)

    @Upsert suspend fun upsertAll(o: List<CalObject>)

    @Query("DELETE FROM objects WHERE href = :href")
    suspend fun delete(href: String)

    @Query("DELETE FROM objects WHERE calendarUrl = :url")
    suspend fun deleteObjectsOf(url: String)

    @Query("DELETE FROM objects") suspend fun clearObjects()
    @Query("DELETE FROM calendars") suspend fun clearCalendars()
}

@Database(entities = [CalendarEntity::class, CalObject::class], version = 2, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2)])
abstract class AgendaDb : RoomDatabase() {
    abstract fun dao(): AgendaDao

    companion object {
        fun create(context: Context) = Room.databaseBuilder(context, AgendaDb::class.java, "agenda.db").build()
    }
}
