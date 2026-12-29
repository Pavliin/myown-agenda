package app.myown.agenda.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.myown.agenda.R
import app.myown.agenda.data.Occurrence
import app.myown.core.android.ui.EmptyState
import app.myown.core.android.util.Dates
import app.myown.core.android.util.tr
import kotlinx.coroutines.delay

/** Recherche par titre dans ce qui est sur le téléphone, donc aussi hors ligne. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(search: suspend (String) -> List<Occurrence>, onOpen: (Occurrence) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Null : pas encore cherché, pour ne pas annoncer « aucun résultat » pendant la frappe.
    var results by remember { mutableStateOf<List<Occurrence>?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(query) {
        if (query.isBlank()) { results = null; return@LaunchedEffect }
        delay(150)
        results = search(query)
    }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr(R.string.back)) } },
            title = {
                // Ici et pas plus haut : la barre est composée après l'écran, le champ n'existerait pas encore.
                LaunchedEffect(Unit) { focus.requestFocus() }
                TextField(
                    query, { query = it }, placeholder = { Text(tr(R.string.search_hint)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus), textStyle = MaterialTheme.typography.bodyLarge,
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, tr(R.string.clear)) } },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                )
            },
        )
    }) { pad ->
        val list = results
        when {
            list == null -> {}
            list.isEmpty() -> EmptyState(Icons.Outlined.Search, tr(R.string.no_result), modifier = Modifier.padding(pad))
            else -> LazyColumn(Modifier.padding(pad).fillMaxSize().imePadding()) {
                items(list, key = { it.key }) { o ->
                    Column {
                        Text(Dates.long(o.startDate), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp))
                        OccRow(o, o.startDate, onOpen, onToggleTask = onOpen)
                    }
                }
            }
        }
    }
}
