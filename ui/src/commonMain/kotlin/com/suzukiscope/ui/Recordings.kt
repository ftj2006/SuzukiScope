package com.suzukiscope.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One saved recording or debug log. [id] is whatever the platform needs to find it again. */
data class Recording(val id: String, val name: String, val day: String, val kind: String, val sizeBytes: Long, val modifiedMs: Long)

/** The saved recordings on this device; the app supplies it so this screen stays platform-neutral. */
interface RecordingsStore {
    fun list(): List<Recording>
    /** The first lines of a recording, to tell files apart. */
    fun preview(id: String): String
    fun share(ids: List<String>)
    fun delete(ids: List<String>)
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%d KB".format(bytes / 1024)
    else -> "$bytes B"
}

/** Recordings grouped by day, newest first; tick several and share or delete them together. */
@Composable
fun RecordingsDialog(store: RecordingsStore, onDismiss: () -> Unit) {
    var items by remember { mutableStateOf(store.list().sortedByDescending { it.modifiedMs }) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var previewText by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val byDay = items.groupBy { it.day }

    previewText?.let { text ->
        AlertDialog(
            onDismissRequest = { previewText = null },
            title = { Text("Start of file") },
            text = { Text(text, style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { previewText = null }) { Text("OK") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${selected.size} file(s)?") },
            text = { Text("This removes them from the phone. It can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    store.delete(selected.toList())
                    items = store.list().sortedByDescending { it.modifiedMs }
                    selected = emptySet()
                    confirmDelete = false
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recordings") },
        text = {
            if (items.isEmpty()) {
                Text("Nothing recorded yet. Turn on the record dot beside a field and press record on the gauge screen.")
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    byDay.forEach { (day, files) ->
                        item(key = "day-$day") {
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(day, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                val ids = files.map { it.id }.toSet()
                                TextButton(onClick = { selected = if (selected.containsAll(ids)) selected - ids else selected + ids }) {
                                    Text(if (selected.containsAll(ids)) "Clear day" else "Select day")
                                }
                            }
                        }
                        items(files, key = { it.id }) { file ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (selected.isEmpty()) previewText = store.preview(file.id)
                                    else selected = if (file.id in selected) selected - file.id else selected + file.id
                                },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Checkbox(
                                    checked = file.id in selected,
                                    onCheckedChange = { selected = if (it) selected + file.id else selected - file.id },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                    Text("${file.kind} · ${formatSize(file.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = selected.isNotEmpty(), onClick = { confirmDelete = true }) { Text("Delete") }
                TextButton(enabled = selected.isNotEmpty(), onClick = { store.share(selected.toList()) }) {
                    Text(if (selected.isEmpty()) "Share" else "Share ${selected.size}")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
