package com.suzukiscope.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.changelog.ChangelogEntry

/**
 * Releases as headed bullet lists, newest first, for the update prompt's "What's new" and the full
 * changelog in Settings. [installedCode] marks the version on this phone and anything newer.
 */
@Composable
fun ChangelogList(entries: List<ChangelogEntry>, installedCode: Int? = null, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        entries.forEachIndexed { index, entry ->
            val tag = when {
                installedCode == null -> ""
                entry.versionCode == installedCode -> "  · installed"
                entry.versionCode > installedCode -> "  · new"
                else -> ""
            }
            Text(
                "${entry.versionName} (${entry.versionCode})$tag",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(top = if (index == 0) 0.dp else 12.dp, bottom = 2.dp),
            )
            entry.bullets.forEach { bullet ->
                Row(Modifier.padding(start = 4.dp, top = 2.dp)) {
                    Text("•  ", style = MaterialTheme.typography.bodySmall)
                    Text(bullet, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
