package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ProjectPicker(state: WorkbenchState) {
    val choices = state.catalog.projects
    val selected = state.defaults.project
    fun choose(id: String?) {
        state.panel = null
        if (id != selected) state.defaults = ChatDefaults(project = id)
    }
    var query by remember { mutableStateOf("") }
    if (choices.size > 6) FilterField(query, { query = it }, stringResource(Res.string.nav_search))
    LazyColumn(Modifier.heightIn(max = 360.dp)) {
        if (query.isBlank()) item { OptionRow(stringResource(Res.string.default_project), null, selected == null) { choose(null) } }
        items(choices.filter { it.name.contains(query, true) || it.id.contains(query, true) }, key = { it.id }) {
            OptionRow(it.name, it.description, it.id == selected) { choose(it.id) }
        }
        if (choices.isEmpty()) item { Note(stringResource(Res.string.no_projects)) }
    }
}

@Composable
internal fun OptionRow(title: String, detail: String?, selected: Boolean = false, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowAction(onClick = click).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (selected) ControlIcon(ChatControl.Check)
    }
}
