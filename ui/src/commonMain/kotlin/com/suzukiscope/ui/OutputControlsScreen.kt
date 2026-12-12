package com.suzukiscope.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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

/**
 * A value-based output's range (e.g. a duty cycle or an angle): [min]/[max] are the documented
 * limits, [unit] is shown next to the slider, and [toOperate] builds the exact operate frame for a
 * chosen value. [requiresEngineRunning]/[holdMs]/[release]/[warning] mirror [OutputControl].
 */
data class RangedOutputControl(
    val label: String,
    val min: Int,
    val max: Int,
    val unit: String,
    val toOperate: (Int) -> String,
    val release: String,
    val requiresEngineRunning: Boolean,
    val holdMs: Long,
    val warning: String,
)

data class OutputControl(
    val label: String,
    val operate: String,
    val off: String?,
    val release: String,
    val requiresEngineRunning: Boolean,
    val holdMs: Long,
    val warning: String,
    /** The ECU refuses this output below this coolant temperature (injector cut: accepted at 82 C, refused up to 64 C). */
    val minCoolantC: Double? = null,
)

/**
 * The exact, fixed set of engine-ECU output tests this app offers. Do not add others here.
 * Byte patterns are decoded straight from SZ Viewer's own decompiled K14C output classes (not just
 * the earlier, partly-guessed byte table) — see reference/BODY_MODULE_FIELD_FINDINGS.md.
 */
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
        label = "Fix ignition advance",
        operate = "30 01 07 80 80 00 00",
        off = null,
        release = "30 01 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This holds ignition timing fixed, which can change how the engine runs while active. " +
            "SZ Viewer only ever sends this as a momentary trigger (no separate off command).",
    ),
    OutputControl(
        label = "Fuel pump",
        operate = "30 02 07 80 80 00 00",
        off = "30 02 07 80 00 00 00",
        release = "30 02 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This directly switches the fuel pump relay.",
    ),
    OutputControl(
        label = "Radiator fan A",
        operate = "30 07 07 E0 80 00 00",
        off = "30 07 07 E0 00 00 00",
        release = "30 07 00",
        requiresEngineRunning = false,
        holdMs = 3000L,
        warning = "This directly switches a radiator fan stage.",
    ),
    OutputControl(
        label = "Radiator fan B",
        operate = "30 07 07 80 80 00 00",
        off = "30 07 07 80 00 00 00",
        release = "30 07 00",
        requiresEngineRunning = false,
        holdMs = 3000L,
        warning = "This directly switches a radiator fan stage.",
    ),
    OutputControl(
        label = "OCV control (VVT oil control valve)",
        operate = "30 09 07 00 80 00 99",
        off = "30 09 07 00 80 00 00",
        release = "30 09 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This directly drives the OCV solenoid.",
    ),
    OutputControl(
        label = "High pressure fuel pump",
        operate = "30 0E 07 80 80 00 00",
        off = "30 0E 07 00 80 00 00",
        release = "30 0E 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This directly switches the high-pressure fuel pump.",
    ),
    OutputControl(
        label = "Air bypass valve",
        operate = "30 0D 07 80 80 00 00",
        off = "30 0D 07 80 00 00 00",
        release = "30 0D 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This directly drives the air bypass valve. Shares an id with the wastegate valve below.",
    ),
    OutputControl(
        label = "Disable injector #1",
        operate = "30 0B 07 80 80 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #1 on a running engine.",
        minCoolantC = 80.0,
    ),
    OutputControl(
        label = "Disable injector #2",
        operate = "30 0B 07 40 40 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #2 on a running engine.",
        minCoolantC = 80.0,
    ),
    OutputControl(
        label = "Disable injector #3",
        operate = "30 0B 07 20 20 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #3 on a running engine.",
        minCoolantC = 80.0,
    ),
    OutputControl(
        label = "Disable injector #4",
        operate = "30 0B 07 10 10 00 00",
        off = null,
        release = "30 0B 07 00 00 00 00",
        requiresEngineRunning = true,
        holdMs = 1000L,
        warning = "This briefly stops fuel to injector #4 on a running engine.",
        minCoolantC = 80.0,
    ),
)

/**
 * SZ Viewer scales a 0-100 UI percent to a 0-255 byte (`round(value / 100.0 * 255.0)`) for its
 * duty-cycle-style outputs (EVAP purge, wastegate); VVT instead scales against 90, not its own
 * 4-24 range. Both confirmed from the decompiled `bfv`/`hv4` classes, not guessed.
 */
private fun scaledByte(value: Int, divisor: Int): Int =
    kotlin.math.round(value.toDouble() / divisor * 255.0).toInt()

/** Value-based engine-ECU output tests (duty cycle / angle / stage), shown with a slider instead of a plain button. */
val RANGED_ENGINE_OUTPUT_CONTROLS: List<RangedOutputControl> = listOf(
    RangedOutputControl(
        label = "EVAP (purge) valve",
        min = 0,
        max = 100,
        unit = "%",
        toOperate = { pct -> "30 04 07 80 00 %02X 00".format(scaledByte(pct, 100)) },
        release = "30 04 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This directly drives the EVAP purge valve at the chosen duty cycle.",
    ),
    RangedOutputControl(
        label = "Wastegate valve duty",
        min = 10,
        max = 90,
        unit = "%",
        toOperate = { duty -> "30 0D 07 40 00 %02X 00".format(scaledByte(duty, 100)) },
        release = "30 0D 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This directly drives the wastegate actuator at the chosen duty cycle. Shares an id with the air bypass valve above.",
    ),
    RangedOutputControl(
        label = "VVT control angle",
        min = 4,
        max = 24,
        unit = "°CA",
        toOperate = { deg -> "30 09 07 80 00 %02X 00".format(scaledByte(deg, 90)) },
        release = "30 09 00",
        requiresEngineRunning = false,
        holdMs = 2000L,
        warning = "This directly commands camshaft timing to the chosen angle.",
    ),
    RangedOutputControl(
        label = "Radiator fan C stage",
        min = 0,
        max = 2,
        unit = "",
        toOperate = { stage -> "30 07 07 C0 %02X 00 00".format(listOf(0x00, 0x80, 0xC0)[stage]) },
        release = "30 07 00",
        requiresEngineRunning = false,
        holdMs = 3000L,
        warning = "This directly switches the radiator fan to the chosen stage (0 = off, 1-2 = speed).",
    ),
)

/** Plain-language reading of a raw adapter reply to an output-control command. */
internal fun interpretOutputReply(reply: String?): String {
    if (reply.isNullOrBlank()) return ""
    val normalised = reply.filter { !it.isWhitespace() }.uppercase()
    return when {
        normalised.startsWith("70") -> "Accepted"
        normalised.startsWith("7F3022") -> "Conditions not correct: the ECU refused it in the current state (injector cuts need a warm engine, about 80 \u00B0C coolant)"
        normalised.startsWith("7F30") -> "Rejected (code $reply)"
        else -> reply
    }
}

/** Section headings on the output screen, in order. */
internal val OUTPUT_GROUPS = listOf("Lamp", "Cooling", "Fuel", "Air and boost", "Ignition and cams", "Injectors", "Other")

/** Which heading an output sits under. */
internal fun outputGroup(label: String): String = when {
    label.startsWith("MI lamp") -> "Lamp"
    label.startsWith("Radiator fan") -> "Cooling"
    label.startsWith("Fuel pump") || label.startsWith("High pressure fuel") || label.startsWith("EVAP") -> "Fuel"
    label.startsWith("Air bypass") || label.startsWith("Wastegate") -> "Air and boost"
    label.startsWith("Fix ignition") || label.startsWith("OCV") || label.startsWith("VVT") -> "Ignition and cams"
    label.startsWith("Disable injector") -> "Injectors"
    else -> "Other"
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
    /** Live coolant temperature, for outputs the ECU only accepts when warm. */
    coolantC: Double? = null,
    /** Live engine speed, shown at the top so an output's effect can be watched. */
    rpm: Double? = null,
    /** False with no adapter (or on test data): nothing can be sent, so every output is greyed. */
    connected: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val busy by dtcViewModel.outputBusy.collectAsState()
    val balance by dtcViewModel.balance.collectAsState()
    var confirmBalance by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    if (confirmBalance) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmBalance = false },
            title = { Text("Run the power-balance test?") },
            text = {
                Text(
                    "Parked, handbrake on, engine warm and idling. Each injector is cut in turn for about a second " +
                        "(two rounds, about 30 seconds) while rpm is measured; the engine will stumble briefly each time. " +
                        "Every cut is released straight after, and the test stops if the car moves.\n\nContinue?",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmBalance = false
                    dtcViewModel.launch { runPowerBalance() }
                }) { Text("Run test") }
            },
            dismissButton = { TextButton(onClick = { confirmBalance = false }) { Text("Cancel") } },
        )
    }
    val reply by dtcViewModel.outputReply.collectAsState()
    var pending by remember { mutableStateOf<OutputControl?>(null) }
    var pendingRanged by remember { mutableStateOf<Pair<RangedOutputControl, Int>?>(null) }
    val sliderValues = remember {
        androidx.compose.runtime.mutableStateMapOf<String, Float>().apply {
            RANGED_ENGINE_OUTPUT_CONTROLS.forEach { put(it.label, ((it.min + it.max) / 2).toFloat()) }
        }
    }

    Column(modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Output tests", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
            InfoButton("About Output tests") { infoOpen = true }
        }
        if (infoOpen) {
            InfoPopup(
                "Output tests",
                "Each test sends the engine ECU a command that switches a real part for a moment, then gives control back. " +
                    "Read the warning before running one.\n\n" +
                    "The injector tests need the engine running and warm. Live data pauses while a test runs.",
            ) { infoOpen = false }
        }
        if (!connected) {
            Text(
                "Connect to the car to run these",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        // Live engine state, so the effect of an output (an injector cut's rpm dip) can be watched here.
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        ) {
            Text(
                "RPM ${rpm?.let { "%.0f".format(it) } ?: "\u2013"}   \u00B7   Coolant ${coolantC?.let { "%.0f \u00B0C".format(it) } ?: "\u2013"}",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (group in OUTPUT_GROUPS) {
                val buttons = ENGINE_OUTPUT_CONTROLS.filter { outputGroup(it.label) == group }
                val sliders = RANGED_ENGINE_OUTPUT_CONTROLS.filter { outputGroup(it.label) == group }
                if (buttons.isEmpty() && sliders.isEmpty()) continue
                Text(group, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                if (group == "Injectors") {
                    val warm = coolantC != null && coolantC >= INJECTOR_MIN_COOLANT_C
                    PowerBalanceCard(
                        state = balance,
                        canRun = connected && !busy && engineRunning && warm,
                        blockedReason = when {
                            !connected -> null
                            !engineRunning -> "Engine must be running"
                            !warm -> "Engine must be warm: coolant about ${INJECTOR_MIN_COOLANT_C.toInt()} \u00B0C (now ${coolantC?.toInt()?.toString() ?: "unknown"} \u00B0C)"
                            else -> null
                        },
                        onRun = { confirmBalance = true },
                        onStop = { dtcViewModel.stopPowerBalance() },
                    )
                }
                for (output in buttons) {
                    val warmEnough = output.minCoolantC == null || (coolantC != null && coolantC >= output.minCoolantC)
                    val enabled = connected && !busy && (!output.requiresEngineRunning || engineRunning) && warmEnough
                    Button(
                        onClick = { pending = output },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(output.label)
                    }
                    if (!connected) {
                        // Said once at the top.
                    } else if (output.requiresEngineRunning && !engineRunning) {
                        Text(
                            "Engine must be running",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (!warmEnough) {
                        Text(
                            "Engine must be warm: coolant about ${output.minCoolantC!!.toInt()} \u00B0C (now ${coolantC?.toInt()?.toString() ?: "unknown"} \u00B0C)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                for (ranged in sliders) {
                    val value = sliderValues[ranged.label] ?: ranged.min.toFloat()
                    val enabled = connected && !busy && (!ranged.requiresEngineRunning || engineRunning)
                    Column(Modifier.fillMaxWidth()) {
                        Text("${ranged.label}: ${value.toInt()}${ranged.unit}", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = value,
                            onValueChange = { sliderValues[ranged.label] = it },
                            valueRange = ranged.min.toFloat()..ranged.max.toFloat(),
                            steps = (ranged.max - ranged.min - 1).coerceAtLeast(0),
                            enabled = enabled,
                        )
                        OutlinedButton(
                            onClick = { pendingRanged = ranged to value.toInt() },
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Apply") }
                        if (connected && ranged.requiresEngineRunning && !engineRunning) {
                            Text(
                                "Engine must be running",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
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

    pendingRanged?.let { (ranged, value) ->
        AlertDialog(
            onDismissRequest = { pendingRanged = null },
            title = { Text("${ranged.label}: $value${ranged.unit}") },
            text = { Text("${ranged.warning}\n\nContinue?") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRanged = null
                    dtcViewModel.launch {
                        runOutput(ranged.toOperate(value), null, ranged.release, ranged.holdMs)
                    }
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRanged = null }) { Text("Cancel") }
            },
        )
    }
}

/** Injector cuts (and so the power-balance test) are refused below about this coolant temperature. */
internal const val INJECTOR_MIN_COOLANT_C = 80.0

/** Power-balance test: run/stop, progress, and each cylinder's mean rpm dip as a bar. */
@Composable
private fun PowerBalanceCard(
    state: DtcViewModel.BalanceState,
    canRun: Boolean,
    blockedReason: String?,
    onRun: () -> Unit,
    onStop: () -> Unit,
) {
    androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Power balance", style = MaterialTheme.typography.titleSmall)
            Text(
                "Cuts each injector briefly and measures how far rpm falls. A cylinder that adds less power drops rpm less.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
            )
            if (state.running) {
                OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("Stop") }
            } else {
                Button(onClick = onRun, enabled = canRun, modifier = Modifier.fillMaxWidth()) { Text("Run power-balance test") }
                if (blockedReason != null) {
                    Text(blockedReason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            state.status?.let { Text(it, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp)) }
            val means = com.suzukiscope.core.session.PowerBalance.meanDips(state.cuts)
            if (means.isNotEmpty()) {
                val largest = means.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
                for ((cylinder, dip) in means) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text("#$cylinder", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp))
                        androidx.compose.foundation.layout.Box(
                            Modifier.weight(1f).height(14.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
                        ) {
                            androidx.compose.foundation.layout.Box(
                                Modifier.fillMaxWidth((dip / largest).toFloat().coerceIn(0.02f, 1f)).height(14.dp)
                                    .background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
                            )
                        }
                        Text("%.0f rpm".format(dip), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), modifier = Modifier.padding(start = 8.dp))
                    }
                }
                if (!state.running && means.size == 4) {
                    val weak = com.suzukiscope.core.session.PowerBalance.weakCylinders(means)
                    Text(
                        if (weak.isEmpty()) "Balanced: no cylinder stands out."
                        else "Cylinder ${weak.joinToString(" and ") { "#$it" }} dropped much less than the others: check its injector, coil, plug and compression. Run the test again to confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
