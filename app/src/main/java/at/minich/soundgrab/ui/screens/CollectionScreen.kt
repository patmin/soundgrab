package at.minich.soundgrab.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.minich.soundgrab.data.Track
import at.minich.soundgrab.download.SearchEngine
import at.minich.soundgrab.ui.Cover
import at.minich.soundgrab.ui.EmptyHint
import at.minich.soundgrab.ui.GreenPlayButton
import at.minich.soundgrab.ui.MainViewModel
import at.minich.soundgrab.ui.MenuItem
import at.minich.soundgrab.ui.Nav
import at.minich.soundgrab.ui.Screen
import at.minich.soundgrab.ui.TextDialog
import at.minich.soundgrab.ui.TrackMenu
import at.minich.soundgrab.ui.TrackMenuCtx
import at.minich.soundgrab.ui.TrackRow
import at.minich.soundgrab.ui.rememberCoverColor
import at.minich.soundgrab.ui.theme.C
import kotlinx.coroutines.flow.flowOf

/** Detailansicht für Playlist, Lieblingssongs oder alle Songs. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(vm: MainViewModel, nav: Nav, screen: Screen) {
    val playlistId = (screen as? Screen.Playlist)?.id
    val tracksFlow = remember(screen) {
        when (screen) {
            is Screen.Playlist -> vm.playlistTracks(screen.id)
            Screen.Favorites -> vm.favorites
            else -> vm.tracks
        }
    }
    val tracks by tracksFlow.collectAsState(initial = emptyList())
    val pl by remember(playlistId) { playlistId?.let { vm.playlist(it) } ?: flowOf(null) }.collectAsState(initial = null)
    val player by vm.player.state.collectAsState()
    val name = when (screen) {
        is Screen.Playlist -> pl?.name ?: ""
        Screen.Favorites -> "Lieblingssongs"
        else -> "Alle Songs"
    }
    val cover = tracks.firstOrNull { it.coverPath != null }?.coverPath
    val color = rememberCoverColor(cover, if (screen == Screen.Favorites) Color(0xFF0E7C3A) else Color(0xFF3A3A3A))

    var menu by remember { mutableStateOf<TrackMenuCtx?>(null) }
    var plMenu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addSongs by remember { mutableStateOf(false) }

    val playingThis = player.isPlaying && tracks.any { it.id == player.currentId }
    val totalMs = tracks.sumOf { it.durationMs }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(color, C.Bg)))) {
                Row(Modifier.statusBarsPadding().padding(4.dp)) {
                    IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                    Spacer(Modifier.weight(1f))
                    if (playlistId != null) IconButton({ plMenu = true }) { Icon(Icons.Default.MoreVert, "Mehr") }
                }
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    if (screen == Screen.Favorites) FavCover(220.dp, 4.dp) else Cover(cover, 220.dp, iconSize = 72.dp)
                }
                Text(name, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Text("${tracks.size} Songs • ${totalMs / 60000} Min.", color = C.Sub, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (playlistId != null) IconButton({ addSongs = true }) { Icon(Icons.Default.Add, "Songs hinzufügen", tint = C.Sub) }
                    Spacer(Modifier.weight(1f))
                    IconButton({ vm.player.play(tracks, shuffle = true) }) {
                        Icon(Icons.Default.Shuffle, "Zufallswiedergabe", tint = if (player.shuffle) C.Green else C.Sub, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.size(8.dp))
                    GreenPlayButton(playing = playingThis) {
                        if (playingThis) vm.player.toggle() else vm.player.play(tracks, 0, shuffle = false)
                    }
                }
            }
        }
        if (tracks.isEmpty()) item {
            EmptyHint("Hier ist noch nichts", if (playlistId != null) "Tippe auf + oder lade Songs über die Suche direkt in diese Playlist." else "")
        }
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
            TrackRow(t, player.currentId == t.id, onClick = { vm.player.play(tracks, i, shuffle = false) },
                onMore = { menu = TrackMenuCtx(t, playlistId, i, tracks.map { it.id }) })
        }
    }

    menu?.let { TrackMenu(it, vm) { menu = null } }

    if (plMenu && playlistId != null) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { plMenu = false }, containerColor = C.Card) {
            Column(Modifier.padding(bottom = 32.dp)) {
                MenuItem(Icons.Default.Add, "Songs hinzufügen") { plMenu = false; addSongs = true }
                MenuItem(Icons.Default.Edit, "Umbenennen") { plMenu = false; rename = true }
                MenuItem(Icons.Default.Delete, "Playlist löschen", tint = C.Error) { plMenu = false; confirmDelete = true }
            }
        }
    }
    if (rename && playlistId != null) TextDialog("Umbenennen", "Name", name, onDone = { vm.renamePlaylist(playlistId, it); rename = false }) { rename = false }
    if (confirmDelete && playlistId != null) AlertDialog(
        onDismissRequest = { confirmDelete = false }, containerColor = C.Card,
        title = { Text("„$name“ löschen?") },
        text = { Text("Die Songs bleiben in deiner Bibliothek.") },
        confirmButton = { TextButton({ vm.deletePlaylist(playlistId); confirmDelete = false; nav.back() }) { Text("Löschen", color = C.Error) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Abbrechen") } },
    )
    if (addSongs && playlistId != null) AddSongsDialog(vm, tracks.map { it.id }.toSet(),
        onDone = { ids -> ids.forEach { vm.addToPlaylist(playlistId, it) }; addSongs = false }) { addSongs = false }
}

@Composable
private fun AddSongsDialog(vm: MainViewModel, existing: Set<Long>, onDone: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    val all by vm.tracks.collectAsState()
    var filter by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<Long>() }
    val list = remember(all, filter) {
        val n = SearchEngine.norm(filter)
        all.filter { it.id !in existing && (n.isEmpty() || SearchEngine.norm("${it.title} ${it.artist}").contains(n)) }
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Card,
        title = { Text("Songs hinzufügen") },
        text = {
            Column {
                OutlinedTextField(filter, { filter = it }, placeholder = { Text("Filtern …") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(list, key = { _, t -> t.id }) { _, t -> SelectRow(t, t.id in selected) { if (t.id in selected) selected.remove(t.id) else selected.add(t.id) } }
                }
            }
        },
        confirmButton = { TextButton({ onDone(selected.toList()) }) { Text("Hinzufügen (${selected.size})") } },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun SelectRow(t: Track, checked: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Cover(t.coverPath, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.artist, color = C.Sub, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Checkbox(checked, { onToggle() })
    }
}
