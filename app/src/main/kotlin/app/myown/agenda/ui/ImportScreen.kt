package app.myown.agenda.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.myown.agenda.R
import app.myown.agenda.data.CalendarEntity
import app.myown.agenda.data.IcsFile
import app.myown.agenda.data.ImportedEvent
import app.myown.core.android.ui.ColorDot
import app.myown.core.android.ui.EmptyState
import app.myown.core.android.ui.parseColor
import app.myown.core.android.util.tr
import app.myown.core.android.util.trn
import app.myown.core.ical.ICalParser
import app.myown.core.ical.dtStart
import app.myown.core.ical.master
import app.myown.core.ical.rrule
import app.myown.core.android.util.Dates
import app.myown.core.android.util.Tr
import app.myown.core.text.RRuleText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Contenu d'un fichier .ics reçu : ce qu'il y a dedans, et ce qui est déjà dans l'agenda. */
class ImportPreview(val events: List<ImportedEvent>, val known: Set<String>) {
    val new get() = events.filter { it.uid !in known }
}

/** Lit un fichier donné par une autre appli. Null si on ne peut pas le lire ou si ce n'est pas un .ics. */
suspend fun readIcs(context: Context, uri: Uri): List<ImportedEvent>? = withContext(Dispatchers.IO) {
    try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > IcsFile.MAX_BYTES) return@withContext null
            }
            out.toByteArray()
        } ?: return@withContext null
        IcsFile.read(bytes.toString(Charsets.UTF_8))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null // Fichier disparu, accès refusé, contenu invalide : même message pour l'utilisateur.
    }
}

/** Aperçu d'un fichier .ics avant de l'ajouter à un agenda. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(load: suspend () -> ImportPreview?, calendars: List<CalendarEntity>, initialCalendar: String?, onImport: (List<ImportedEvent>, String) -> Unit, onClose: () -> Unit) {
    var loaded by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { preview = load(); loaded = true }
    val writable = calendars.filter { it.writable && it.supportsEvents }
    val target = writable.firstOrNull { it.url == (chosen ?: initialCalendar) } ?: writable.firstOrNull()
    val p = preview
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(tr(R.string.import_events)) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr(R.string.close)) } },
            actions = {
                TextButton(enabled = p != null && p.new.isNotEmpty() && target != null, onClick = { if (p != null && target != null) onImport(p.new, target.url) }) { Text(tr(R.string.add)) }
            },
        )
    }) { pad ->
        when {
            !loaded -> {}
            p == null -> EmptyState(Icons.Outlined.ErrorOutline, tr(R.string.import_unreadable), modifier = Modifier.padding(pad))
            p.events.isEmpty() -> EmptyState(Icons.Outlined.ErrorOutline, tr(R.string.import_empty), modifier = Modifier.padding(pad))
            else -> Column(Modifier.padding(pad).fillMaxSize()) {
                Box {
                    Row(Modifier.fillMaxWidth().clickable(enabled = writable.isNotEmpty()) { menu = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(parseColor(target?.color, MaterialTheme.colorScheme.primary), 14.dp)
                        Spacer(Modifier.width(24.dp))
                        Text(target?.name ?: tr(R.string.no_writable_calendar), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (writable.size > 1) Icon(Icons.Filled.ArrowDropDown, tr(R.string.choose_a_calendar))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        writable.forEach { c ->
                            DropdownMenuItem(text = { Text(c.name) }, leadingIcon = { ColorDot(parseColor(c.color, MaterialTheme.colorScheme.primary)) }, onClick = { chosen = c.url; menu = false })
                        }
                    }
                }
                HorizontalDivider()
                Text(
                    if (p.new.isEmpty()) tr(R.string.import_all_known) else trn(R.plurals.import_count, p.new.size, p.new.size),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp),
                )
                LazyColumn(Modifier.fillMaxSize()) {
                    items(p.events, key = { it.uid }) { e ->
                        val known = e.uid in p.known
                        ListItem(
                            headlineContent = { Text(e.title.ifBlank { tr(R.string.untitled) }) },
                            supportingContent = { Text((if (known) tr(R.string.already_there) + " · " else "") + remember(e) { importedWhen(e) }) },
                        )
                    }
                }
            }
        }
    }
}

private fun importedWhen(e: ImportedEvent): String {
    val c = ICalParser.parse(e.ics).master("VEVENT")
    val start = c?.dtStart ?: return ""
    val at = start.localDateTime()
    return Dates.long(at.toLocalDate()) + (if (start.isAllDay) "" else " · " + Dates.time(at.toLocalTime())) + (c.rrule?.let { " · " + RRuleText.describe(it, Tr.french) } ?: "")
}
