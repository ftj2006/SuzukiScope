package com.suzukiscope.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.layout.SavedLayouts

private enum class LayoutDialog { NEW, RENAME, RESET, DELETE, HELP }

/** Configure's layout line: which layout is being edited, and New, Rename, Reset to default and Delete. */
@Composable
internal fun LayoutPickerRow(viewModel: DashboardViewModel) {
    val saved by viewModel.savedLayouts.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<LayoutDialog?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp)) {
        Text("Layout", style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { menuOpen = true }) {
                Text(saved.active, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose a layout")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                LayoutItems(saved) { menuOpen = false; viewModel.selectLayout(it) }
                HorizontalDivider()
                DropdownMenuItem(text = { Text("New layout") }, onClick = { menuOpen = false; dialog = LayoutDialog.NEW })
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; dialog = LayoutDialog.RENAME })
                DropdownMenuItem(text = { Text("Reset to default") }, onClick = { menuOpen = false; dialog = LayoutDialog.RESET })
                DropdownMenuItem(
                    text = { Text("Delete") },
                    enabled = saved.layouts.size > 1,
                    onClick = { menuOpen = false; dialog = LayoutDialog.DELETE },
                )
            }
        }
        InfoButton("How layouts work") { dialog = LayoutDialog.HELP }
    }
    val close = { dialog = null }
    when (dialog) {
        LayoutDialog.NEW -> LayoutNameDialog("New layout", "", "Create", saved, except = null, close) { viewModel.addLayout(it) }
        LayoutDialog.RENAME ->
            LayoutNameDialog("Rename layout", saved.active, "Rename", saved, except = saved.active, close) { viewModel.renameLayout(it) }
        LayoutDialog.RESET -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Reset \"${saved.active}\" to the default layout?") },
            text = {
                Text(
                    "This replaces this layout's rows and Parked gauges with the default ones. " +
                        "Your other layouts, limits, scales and short names are kept.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    close()
                    viewModel.resetToDefaultLayout(com.suzukiscope.core.field.FieldCatalogLoader.loadFullCatalog())
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
        LayoutDialog.DELETE -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Delete \"${saved.active}\"?") },
            text = { Text("Its rows and gauge choices are lost. Your other layouts, limits and scales are kept.") },
            confirmButton = { TextButton(onClick = { close(); viewModel.deleteLayout() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
        LayoutDialog.HELP -> InfoPopup(
            "How layouts work",
            "A layout is a set of rows and the gauges in them, such as one for daily driving and one for the track. " +
                "The phone and Android Auto both show the chosen one.\n\n" +
                "Changes you make below are saved to the chosen layout as you go. A new layout starts as a copy of it.\n\n" +
                "Limits, scales, short names and which fields are recorded are shared by every layout.",
            close,
        )
        null -> Unit
    }
}

/** The dashboard's quick switch; shown only when there is something to switch to. */
@Composable
internal fun LayoutSwitchButton(viewModel: DashboardViewModel) {
    val saved by viewModel.savedLayouts.collectAsState()
    if (saved.layouts.size < 2) return
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Outlined.Dashboard, contentDescription = "Layout: ${saved.active}. Tap to switch")
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            LayoutItems(saved) { menuOpen = false; viewModel.selectLayout(it) }
        }
    }
}

@Composable
private fun LayoutItems(saved: SavedLayouts, onPick: (String) -> Unit) {
    saved.names.forEach { name ->
        DropdownMenuItem(
            text = { Text(name) },
            trailingIcon = if (name != saved.active) null else {
                { Icon(Icons.Filled.Check, contentDescription = "In use") }
            },
            onClick = { onPick(name) },
        )
    }
}

@Composable
private fun LayoutNameDialog(
    title: String,
    initial: String,
    action: String,
    saved: SavedLayouts,
    except: String?,
    onDismiss: () -> Unit,
    onName: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val valid = saved.validName(name, except)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(SavedLayouts.MAX_NAME) },
                singleLine = true,
                label = { Text("Name") },
                isError = name.isNotBlank() && valid == null,
                supportingText = if (name.isNotBlank() && valid == null) {
                    { Text("There is already a layout with that name") }
                } else null,
            )
        },
        confirmButton = { TextButton(enabled = valid != null, onClick = { onDismiss(); valid?.let(onName) }) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
