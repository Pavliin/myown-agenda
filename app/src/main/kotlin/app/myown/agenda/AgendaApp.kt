package app.myown.agenda

import app.myown.core.android.util.Tr
import app.myown.core.android.util.tr
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.myown.agenda.data.AgendaDb
import app.myown.agenda.data.AgendaRepository
import app.myown.agenda.data.SharedAdditions
import app.myown.core.android.auth.AccountStore
import app.myown.core.android.ui.UiPrefs
import app.myown.core.android.util.ReminderHost
import app.myown.core.android.util.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class AgendaApp : Application(), ReminderHost {
    val userAgent by lazy { "MyOwn Agenda/${BuildConfig.VERSION_NAME} (Android)" }
    val store by lazy { AccountStore(this, userAgent) }
    val uiPrefs by lazy { UiPrefs(this) }
    val prefs by lazy { AgendaPrefs(this) }
    val db by lazy { AgendaDb.create(this) }
    val repository by lazy { AgendaRepository(this, db, store, prefs::setAddresses) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        Tr.init(this)
        Reminders.ensureChannel(this, tr(R.string.event_reminders))
        SharedAdditions.ensureChannel(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { if (store.current.value != null) repository.requestSync() }
        })
        if (store.current.value != null) repository.schedulePeriodic()
    }

    override fun rescheduleReminders() { scope.launch { repository.scheduleReminders() } }
    override val notificationIcon: Int get() = R.drawable.ic_notification
    override fun launchIntent(context: Context, deepLink: String?): Intent = Launch.open(context, deepLink)
}

enum class ViewMode(private val labelRes: Int, val days: Int) {
    SCHEDULE(R.string.schedule, 0), DAY(R.string.day, 1), THREE_DAYS(R.string.n3_days, 3), WEEK(R.string.week, 7), MONTH(R.string.month, 0);
    val label: String get() = tr(labelRes)
}

class AgendaPrefs(context: Context) {
    private val p = context.getSharedPreferences("agenda", Context.MODE_PRIVATE)
    val viewMode = MutableStateFlow(runCatching { ViewMode.valueOf(p.getString("view", "")!!) }.getOrDefault(ViewMode.MONTH))
    val defaultCalendar = MutableStateFlow(p.getString("defaultCalendar", null))
    val defaultDuration = MutableStateFlow(p.getInt("duration", 60))
    val defaultReminder = MutableStateFlow(p.getInt("reminder", 15).takeIf { it >= 0 })

    /** Adresses e-mail de l'utilisateur, données par le serveur, pour reconnaître ses invitations. */
    val addresses = MutableStateFlow(p.getStringSet("addresses", null)?.toSet().orEmpty())

    fun setAddresses(a: Set<String>) { p.edit().putStringSet("addresses", a).apply(); addresses.value = a }
    fun setViewMode(m: ViewMode) { p.edit().putString("view", m.name).apply(); viewMode.value = m }
    fun setDefaultCalendar(u: String?) { p.edit().putString("defaultCalendar", u).apply(); defaultCalendar.value = u }
    fun setDefaultDuration(m: Int) { p.edit().putInt("duration", m).apply(); defaultDuration.value = m }
    fun setDefaultReminder(m: Int?) { p.edit().putInt("reminder", m ?: -1).apply(); defaultReminder.value = m }
}
