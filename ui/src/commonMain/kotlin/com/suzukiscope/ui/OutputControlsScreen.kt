package com.suzukiscope.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * One engine-ECU output test. [operate] asserts the output; [off] (MI lamp only) turns the lamp
 * back off before release; [release] always returns the output to ECU control. [holdMs] is how long
 * the output is held asserted. Byte strings are the exact operate/release frames for the engine ECU.
 */
/** MI (check-engine) lamp frames for the engine ECU, shared with the critical-threshold auto-flash in [DashboardViewModel]. */
object MiLampCommands {
    const val ON = "30 06 07 80 80 00 00"
    const val OFF = "30 06 07 80 00 00 00"
    const val RELEASE = "30 06 00"
}

data class OutputControl(
    val label: String,
    val operate: String,
    val off: String?,
    val release: String,
    val requiresEngineRunning: Boolean,
    val holdMs: Long,
    val warning: String,
)

/** The exact, fixed set of engine-ECU output tests this app offers. Do not add others here. */
val ENGINE_OUTPUT_CONTROLS: List<OutputControl> = listOf(
    OutputControl(
        label = "MI lamp (check-engine)",
        operate = MiLampCommands.ON,
        off = MiLampCommands.OFF,
        release = MiLampCommands.RELEASE,
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This briefly lights the check-engine lamp. It does not affect how the engine runs.",
    ),
    OutputControl(
        label = "Disable injector #1",
        operate = "30 0B 07 80 80 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #1 on a running engine.",
    ),
    OutputControl(
        label = "Disable injector #2",
        operate = "30 0B 07 40 40 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #2 on a running engine.",
    ),
    OutputControl(
        label = "Disable injector #3",
        operate = "30 0B 07 20 20 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #3 on a running engine.",
    ),
    OutputControl(
        label = "Disable injector #4",
        operate = "30 0B 07 10 10 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #4 on a running engine.",
    ),
)

/** Plain-language reading of a raw adapter reply to an output-control command. */
internal fun interpretOutputReply(reply: String?): String {
    if (reply.isNullOrBlank()) return ""
    val normalised = reply.filter { !it.isWhitespace() }.uppercase()
    return when {
        normalised.startsWith("70") -> "Accepted"
        normalised.startsWith("7F3022") -> "Conditions not correct (engine must be running)"
        normalised.startsWith("7F30") -> "Rejected (code $reply)"
        else -> reply
    }
}

/**
 * Engine-ECU output-test screen: one button per output. Engine-running-only outputs are greyed
 * (fail safe) unless [engineRunning] is true. Each tap confirms via a dialog before the momentary
 * command is sent; the raw reply and its reading are shown afterwards.
 */
@Composable
fun OutputControlsScreen(
    dtcViewModel: DtcViewModel,
    engineRunning: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val busy by dtcViewModel.outputBusy.collectAsState()
    val reply by dtcViewModel.outputReply.collectAsState()
    var pending by remember { mutableStateOf<OutputControl?>(null) }

    Column(modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Output Controls", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
        }
        Text(
            "Engine ECU output tests. Each command actuates a physical output; read the warnings before running one.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 6.dp),
        )

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (output in ENGINE_OUTPUT_CONTROLS) {
                val enabled = !busy && (!output.requiresEngineRunning || engineRunning)
                Button(
                    onClick = { pending = output },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(output.label)
                }
                if (output.requiresEngineRunning && !engineRunning) {
                    Text(
                        "Engine must be running",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        if (reply != null) {
            Text(
                "Last reply: $reply",
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                interpretOutputReply(reply),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }

    pending?.let { output ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(output.label) },
            text = { Text("${output.warning}\n\nContinue?") },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    dtcViewModel.launch {
                        runOutput(output.operate, output.off, output.release, output.holdMs)
                    }
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("Cancel") }
            },
        )
    }
}
