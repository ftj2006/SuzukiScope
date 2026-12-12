package com.suzukiscope.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The connection logs, a line at a time. A long drive logs over a megabyte, which froze the screen when it was drawn as
 * one piece of text, so the lines are put together off the main thread and only the ones in view are drawn.
 */
@Composable
fun ConnectionLogDialog(viewModel: DashboardViewModel, onShare: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val lines by produceState<List<String>?>(null, viewModel) {
        value = withContext(Dispatchers.Default) {
            viewModel.connectionLogsForExport().flatMap { log -> listOf("Connection ${log.id}") + log.contents.lines() + "" }
        }
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connection logs") },
        text = {
            val shown = lines
            when {
                shown == null -> Text("Loading\u2026")
                shown.isEmpty() -> Text("No connection logs recorded.")
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), state = list) {
                    items(shown) { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = {
            Row {
                lines?.takeIf { it.isNotEmpty() }?.let { shown ->
                    TextButton(onClick = { scope.launch { list.scrollToItem(shown.lastIndex) } }) { Text("To the end") }
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = onShare?.let { share -> { TextButton(onClick = share) { Text("Share") } } },
    )
}
