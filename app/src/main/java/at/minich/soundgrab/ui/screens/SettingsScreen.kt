package at.minich.soundgrab.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import at.minich.soundgrab.ui.MainViewModel
import at.minich.soundgrab.ui.Nav
import at.minich.soundgrab.ui.theme.C

@Composable
fun SettingsScreen(vm: MainViewModel, nav: Nav) {
    val s by vm.settings.collectAsState()
    val engine by vm.engineStatus.collectAsState()
    val updating by vm.updating.collectAsState()

    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                Text("Einstellungen", style = MaterialTheme.typography.headlineMedium)
            }
        }

        item { Header("Lautstärke-Normalisierung") }
        item {
            Toggle("Beim Konvertieren normalisieren", "Alle neuen MP3s werden auf die Ziel-Lautheit gebracht (EBU R128).",
                s.normalizeOnConvert) { v -> vm.updateSettings { it.copy(normalizeOnConvert = v) } }
        }
        item {
            Toggle("Bei der Wiedergabe angleichen", "Für Titel vom Gerät: Lautheit wird gemessen und beim Abspielen ausgeglichen – Dateien bleiben unverändert.",
                s.normalizePlayback) { v -> vm.updateSettings { it.copy(normalizePlayback = v) } }
        }
        item {
            Choice("Ziel-Lautheit", listOf(-11 to "Laut (-11)", -14 to "Standard (-14)", -16 to "Leiser (-16)", -18 to "Ruhig (-18)"),
                s.targetLufs) { v -> vm.updateSettings { it.copy(targetLufs = v) } }
        }
        item { Action("Lautheit aller Titel jetzt messen") { vm.analyzeAll() } }

        item { Header("MP3") }
        item {
            Choice("Qualität", listOf("320K" to "320 kbit/s", "0" to "VBR V0 (~245)", "192K" to "192 kbit/s"), s.mp3Quality) { v ->
                vm.updateSettings { it.copy(mp3Quality = v) }
            }
        }
        item { Toggle("Cover einbetten", "Quadratisches Albumcover in die MP3 schreiben.", s.embedCover) { v -> vm.updateSettings { it.copy(embedCover = v) } } }
        item {
            Toggle("Titel aufräumen", "„(Official Video)“ & Co entfernen und „Künstler - Titel“ erkennen.", s.cleanTitles) { v ->
                vm.updateSettings { it.copy(cleanTitles = v) }
            }
        }
        item {
            Toggle("Quell-Playlists übernehmen", "Bei Playlist-Links automatisch eine gleichnamige Playlist anlegen.", s.importSourcePlaylists) { v ->
                vm.updateSettings { it.copy(importSourcePlaylists = v) }
            }
        }

        item { Header("Bibliothek & Infos") }
        item {
            Toggle("Cover & Infos online ergänzen", "Album, Jahr, Genre und Cover aus Deezer, iTunes und MusicBrainz – für Downloads und Importe.",
                s.onlineMeta) { v -> vm.updateSettings { it.copy(onlineMeta = v) } }
        }
        item {
            Toggle("Offizielle Album-Cover bevorzugen", "Bei Downloads das echte Albumcover statt des Video-Vorschaubilds verwenden.",
                s.officialCovers) { v -> vm.updateSettings { it.copy(officialCovers = v) } }
        }
        item { Action("Cover & Infos für alle Titel neu suchen") { vm.refreshMeta() } }
        item {
            var dupCount by remember { mutableStateOf<Int?>(null) }
            val scope = rememberCoroutineScope()
            Action("Duplikate suchen") { scope.launch { dupCount = vm.countDuplicates() } }
            dupCount?.let { n ->
                AlertDialog(
                    onDismissRequest = { dupCount = null }, containerColor = C.Card,
                    title = { Text(if (n == 0) "Keine Duplikate" else "$n doppelte Titel gefunden") },
                    text = {
                        Text(if (n == 0) "Jeder Song ist nur einmal in deiner Bibliothek."
                        else "Die beste Version bleibt (mit Cover, normalisiert, Favorit). Playlists und Favoriten werden übernommen. Dateien auf dem Handy bleiben unangetastet.")
                    },
                    confirmButton = {
                        if (n > 0) TextButton({ vm.removeDuplicates(); dupCount = null }) { Text("Zusammenführen", color = C.Green) }
                        else TextButton({ dupCount = null }) { Text("OK") }
                    },
                    dismissButton = { if (n > 0) TextButton({ dupCount = null }) { Text("Abbrechen") } },
                )
            }
        }

        item { Header("Suche") }
        item { Toggle("YouTube Music", null, s.searchYtMusic) { v -> vm.updateSettings { it.copy(searchYtMusic = v) } } }
        item { Toggle("YouTube", null, s.searchYoutube) { v -> vm.updateSettings { it.copy(searchYoutube = v) } } }
        item { Toggle("SoundCloud", null, s.searchSoundcloud) { v -> vm.updateSettings { it.copy(searchSoundcloud = v) } } }

        item { Header("Download-Engine") }
        item {
            Row(Modifier.fillMaxWidth().clickable(enabled = !updating) { vm.updateEngine() }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("yt-dlp aktualisieren", style = MaterialTheme.typography.bodyLarge)
                    Text("$engine · wird automatisch täglich geprüft. Hilft, wenn Downloads plötzlich nicht mehr gehen.",
                        color = C.Sub, style = MaterialTheme.typography.bodySmall)
                }
                if (updating) CircularProgressIndicator(Modifier.size(22.dp), color = C.Green, strokeWidth = 2.dp)
            }
        }
        item {
            Text("Gespeichert wird unter Musik/SoundGrab. Bitte nur Inhalte laden, für die du die Rechte hast.",
                color = C.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun Header(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, color = C.Green,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp))

@Composable
private fun Toggle(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            sub?.let { Text(it, color = C.Sub, style = MaterialTheme.typography.bodySmall) }
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.Green, checkedThumbColor = Color.White))
    }
}

@Composable
private fun <T> Choice(title: String, options: List<Pair<T, String>>, value: T, onChange: (T) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, label) -> item { Chip(label, v == value) { onChange(v) } } }
        }
    }
}

@Composable
private fun Action(title: String, onClick: () -> Unit) {
    Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp))
}
