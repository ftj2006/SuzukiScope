package com.suzukiscope.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.session.currentTimeMillis
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The clock gauge's text, in the phone's 12 or 24 hour format. */
object ClockText {
    /** Set by the app from the phone's own setting. */
    @Volatile var is24Hour: () -> Boolean = { true }

    /** "14:32" and null, or "2:32" and "PM". */
    fun parts(
        timeMs: Long = currentTimeMillis(),
        hours24: Boolean = is24Hour(),
        zone: TimeZone = TimeZone.getDefault(),
    ): Pair<String, String?> {
        fun format(pattern: String) = SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }.format(Date(timeMs))
        return if (hours24) format("HH:mm") to null else format("h:mm") to format("a")
    }

    /** One line, for text rows: "14:32" or "2:32 PM". */
    fun line(): String = parts().let { (time, half) -> if (half == null) time else "$time $half" }
}

/** The current [ClockText.parts], recomposing only when the minute changes. */
@Composable
internal fun clockParts(): Pair<String, String?> {
    val parts by produceState(ClockText.parts()) {
        while (true) {
            value = ClockText.parts()
            kotlinx.coroutines.delay(1_000)
        }
    }
    return parts
}

/** A digital clock the size of a gauge. */
@Composable
internal fun ClockGauge(modifier: Modifier = Modifier) {
    val (time, half) = clockParts()
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            // Sized from the tile, not the phone's font scale, so five characters always fit.
            val size = with(LocalDensity.current) { (maxWidth * 0.32f).toSp() }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    time,
                    style = TextStyle(fontSize = size, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                half?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Text("Clock", style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
