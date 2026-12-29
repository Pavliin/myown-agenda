package app.myown.agenda.ui

import app.myown.core.android.util.tr
import app.myown.agenda.R
import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.myown.agenda.AgendaApp
import app.myown.agenda.BuildConfig
import app.myown.core.android.auth.LoginScreen
import app.myown.core.android.ui.MyOwnTheme
import app.myown.core.android.ui.SectionHeader
import app.myown.core.android.ui.SettingsScreen
import kotlinx.coroutines.launch
import java.time.LocalDateTime

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as AgendaApp
        // Autorisation des notifications demandée une fois connecté, pas par-dessus l'écran de connexion.
        val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
        setContent {
            MyOwnTheme(app.uiPrefs) {
                val account by app.store.current.collectAsState()
                if (account == null) {
                    LoginScreen(tr(R.string.calendar), Icons.Outlined.Event, app.store, app.userAgent, otherServers = "CalDAV")
                } else {
                    LaunchedEffect(account) { if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS); app.repository.requestSync(); app.repository.schedulePeriodic() }
                    AppNav(app)
                }
            }
        }
    }
}

private fun enc(s: String) = Uri.encode(s)

@Composable
private fun AppNav(app: AgendaApp) {
    val nav = rememberNavController()
    val vm: AgendaViewModel = viewModel(factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AgendaViewModel(app) as T
    })
    val scope = rememberCoroutineScope()
    NavHost(nav, startDestination = "main") {
        composable("main") {
            AgendaScreen(
                vm,
                onEdit = { href, occ, start ->
                    nav.navigate("edit?href=${href?.let(::enc) ?: ""}&occ=${occ?.let(::enc) ?: ""}&start=${start?.toString() ?: ""}")
                },
                onDuplicate = { href, occ ->
                    nav.navigate("edit?href=${enc(href)}&occ=${enc(occ)}&duplicate=true")
                },
                onSettings = { nav.navigate("settings") },
            )
        }
        composable(
            "edit?href={href}&occ={occ}&start={start}&duplicate={duplicate}",
            arguments = listOf("href", "occ", "start", "duplicate").map { n -> navArgument(n) { type = NavType.StringType; nullable = true; defaultValue = null } },
        ) { e ->
            EventEditScreen(
                vm,
                e.arguments?.getString("href")?.ifEmpty { null },
                e.arguments?.getString("occ")?.ifEmpty { null },
                e.arguments?.getString("start")?.ifEmpty { null }?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
                duplicate = e.arguments?.getString("duplicate") == "true",
                onClose = { nav.popBackStack() },
            )
        }
        composable("settings") {
            SettingsScreen(
                app.store, app.uiPrefs, BuildConfig.VERSION_NAME,
                onBack = { nav.popBackStack() },
                onLogout = { scope.launch { app.repository.clearLocal(); app.store.clear() } },
            ) { AgendaSettings(app, vm) }
        }
    }
}

@Composable
private fun AgendaSettings(app: AgendaApp, vm: AgendaViewModel) {
    val calendars by vm.calendars.collectAsState()
    val defaultCal by app.prefs.defaultCalendar.collectAsState()
    val duration by app.prefs.defaultDuration.collectAsState()
    val reminder by app.prefs.defaultReminder.collectAsState()
    var menu by remember { mutableStateOf<String?>(null) }
    SectionHeader(tr(R.string.calendar))
    Box {
        ListItem(
            headlineContent = { Text(tr(R.string.default_calendar)) },
            supportingContent = { Text(calendars.firstOrNull { it.url == defaultCal }?.name ?: tr(R.string.automatic)) },
            modifier = Modifier.clickable { menu = "cal" },
        )
        DropdownMenu(menu == "cal", { menu = null }) {
            DropdownMenuItem(text = { Text(tr(R.string.automatic)) }, onClick = { app.prefs.setDefaultCalendar(null); menu = null })
            calendars.filter { it.writable && it.supportsEvents }.forEach { c ->
                DropdownMenuItem(text = { Text(c.name) }, onClick = { app.prefs.setDefaultCalendar(c.url); menu = null })
            }
        }
    }
    Box {
        ListItem(headlineContent = { Text(tr(R.string.default_duration)) }, supportingContent = { Text(if (duration < 60) "$duration minutes" else "${duration / 60} h" + if (duration % 60 != 0) " ${duration % 60}" else "") },
            modifier = Modifier.clickable { menu = "dur" })
        DropdownMenu(menu == "dur", { menu = null }) {
            listOf(15, 30, 45, 60, 90, 120).forEach { m -> DropdownMenuItem(text = { Text(tr(R.string.x_minutes, m)) }, onClick = { app.prefs.setDefaultDuration(m); menu = null }) }
        }
    }
    Box {
        ListItem(headlineContent = { Text(tr(R.string.default_reminder)) }, supportingContent = { Text(reminder?.let { alarmLabel(it, false) } ?: tr(R.string.none)) },
            modifier = Modifier.clickable { menu = "rem" })
        DropdownMenu(menu == "rem", { menu = null }) {
            DropdownMenuItem(text = { Text(tr(R.string.none)) }, onClick = { app.prefs.setDefaultReminder(null); menu = null })
            listOf(0, 5, 10, 15, 30, 60).forEach { m -> DropdownMenuItem(text = { Text(alarmLabel(m, false)) }, onClick = { app.prefs.setDefaultReminder(m); menu = null }) }
        }
    }
}
