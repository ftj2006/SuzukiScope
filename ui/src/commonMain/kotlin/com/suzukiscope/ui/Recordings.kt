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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

/** The kind of file, from the start of its name: "suzukiscope-connection-log-..." is a "Connection log". */
private fun recordingKind(name: String): String {
    val start = Regex("-(?:[A-Z0-9]{6}-)?(?:\\d{8}-\\d{6}|\\d{13})").find(name)?.range?.first ?: name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val words = name.take(start).removePrefix("suzukiscope-").replace('-', ' ')
    return if (words == "raw") "Raw replies" else words.replaceFirstChar { it.uppercase() }
}

/**
 * What a recording is called in the list: its kind and time ("Run 10:03:05"), from the time in its file name or, without
 * one, when it was saved. The file name itself starts the same for every recording, so a phone's width never shows the
 * part that differs.
 */
internal fun recordingTitle(recording: Recording): String {
    val time = Regex("-\\d{8}-(\\d{2})(\\d{2})(\\d{2})").find(recording.name)?.destructured?.let { (h, m, s) -> "$h:$m:$s" }
        ?: com.suzukiscope.core.session.formatDateTime(recording.modifiedMs).substringAfter(' ')
    return "${recordingKind(recording.name)} $time"
}

/** The second line: the car it came from and its size. */
internal fun recordingDetails(recording: Recording, carName: (tag: String) -> String): String {
    val folder = com.suzukiscope.core.session.carFolderName(recording.name)
    return (if (folder == com.suzukiscope.core.session.NO_VIN_FOLDER) "Car not known" else carName(folder)) + " \u00B7 " + formatSize(recording.sizeBytes)
}

/** Recordings grouped by day, newest first; tick several and share or delete them together. */
@Composable
fun RecordingsDialog(store: RecordingsStore, carName: (tag: String) -> String = { it }, onDismiss: () -> Unit) {
    var items by remember { mutableStateOf(store.list().sortedByDescending { it.modifiedMs }) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var previewed by remember { mutableStateOf<Recording?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val byDay = items.groupBy { it.day }

    previewed?.let { file ->
        AlertDialog(
            onDismissRequest = { previewed = null },
            title = { Text(recordingTitle(file)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(file.name, style = MaterialTheme.typography.labelMedium)
                    Text("Start of the file:", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
                    Text(remember(file.id) { store.preview(file.id) }, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { previewed = null }) { Text("OK") } },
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
                                    if (selected.isEmpty()) previewed = file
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
                                    Text(recordingTitle(file), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                    Text(recordingDetails(file, carName), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
