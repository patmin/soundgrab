package at.minich.soundgrab.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import at.minich.soundgrab.ui.EmptyHint
import at.minich.soundgrab.ui.MainViewModel
import at.minich.soundgrab.ui.Nav
import at.minich.soundgrab.ui.theme.C

@Composable
fun DownloadsScreen(vm: MainViewModel, nav: Nav) {
    val list by vm.downloads.collectAsState()
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                Text("Downloads", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                if (list.any { !it.running }) TextButton({ vm.clearFinished() }) { Text("Fertige leeren", color = C.Sub) }
            }
        }
        if (list.isEmpty()) item { EmptyHint("Keine Downloads", "Suche einen Song oder teile einen Link mit der App.") }
        items(list, key = { it.id }) { d ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    d.state == WorkInfo.State.RUNNING -> CircularProgressIndicator(Modifier.size(24.dp), color = C.Green, strokeWidth = 2.5.dp)
                    d.running -> Icon(Icons.Default.Schedule, null, tint = C.Sub)
                    d.error != null || d.state == WorkInfo.State.CANCELLED || d.state == WorkInfo.State.FAILED ->
                        Icon(Icons.Default.ErrorOutline, null, tint = C.Error)
                    else -> Icon(Icons.Default.CheckCircle, null, tint = C.Green)
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    val sub = when {
                        d.state == WorkInfo.State.RUNNING -> d.line.ifBlank { "Läuft …" }
                        d.running -> "Wartet"
                        d.state == WorkInfo.State.CANCELLED -> "Abgebrochen"
                        d.error != null -> d.error + if (d.done > 0) " (${d.done} OK)" else ""
                        else -> if (d.done == 1) "Fertig" else "Fertig – ${d.done} Songs"
                    }
                    Text(sub, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = if (d.error != null && !d.running) C.Error else C.Sub)
                    if (d.state == WorkInfo.State.RUNNING) {
                        Spacer(Modifier.size(6.dp))
                        LinearProgressIndicator(progress = { (d.progress / 100f).coerceIn(0f, 1f) }, color = C.Green,
                            trackColor = C.CardHi, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
                    }
                }
                if (d.running) IconButton({ vm.cancelDownload(d.id) }) { Icon(Icons.Default.Close, "Abbrechen", tint = C.Sub) }
            }
        }
    }
}
