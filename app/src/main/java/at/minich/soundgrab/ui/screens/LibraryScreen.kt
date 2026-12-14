package at.minich.soundgrab.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import at.minich.soundgrab.ui.MainViewModel
import at.minich.soundgrab.ui.MenuItem
import at.minich.soundgrab.ui.Nav
import at.minich.soundgrab.ui.PlaylistLine
import at.minich.soundgrab.ui.Screen
import at.minich.soundgrab.ui.TextDialog
import at.minich.soundgrab.ui.TrackMenu
import at.minich.soundgrab.ui.TrackMenuCtx
import at.minich.soundgrab.ui.TrackRow
import at.minich.soundgrab.ui.theme.C

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: MainViewModel, nav: Nav) {
    val playlists by vm.playlists.collectAsState()
    val tracks by vm.tracks.collectAsState()
    val favs by vm.favorites.collectAsState()
    val player by vm.player.state.collectAsState()
    var filter by remember { mutableStateOf(0) } // 0 = Playlists, 1 = Songs
    var sort by remember { mutableStateOf(0) }   // 0 = neu, 1 = Titel, 2 = Künstler
    var addSheet by remember { mutableStateOf(false) }
    var newPlaylist by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<TrackMenuCtx?>(null) }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.convertFiles(it) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val mediaPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) pendingAction?.invoke() else vm.toast.tryEmit("Ohne Berechtigung kann ich keine Musik finden")
        pendingAction = null
    }
    fun withMediaPermission(action: () -> Unit) {
        pendingAction = action
        mediaPerms.launch(
            if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
            else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        )
    }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { vm.importTree(it) } }

    val sorted = remember(tracks, sort) {
        when (sort) {
            1 -> tracks.sortedBy { it.title.lowercase() }
            2 -> tracks.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            else -> tracks
        }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(C.Green), contentAlignment = Alignment.Center) {
                    Text("P", color = Color.Black, style = MaterialTheme.typography.titleMedium)
                }
                Text("Deine Bibliothek", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).padding(start = 12.dp))
                IconButton({ addSheet = true }) { Icon(Icons.Default.Add, "Hinzufügen") }
                IconButton({ nav.open(Screen.Settings) }) { Icon(Icons.Default.Settings, "Einstellungen") }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip("Playlists", filter == 0) { filter = 0 } }
                item { Chip("Songs", filter == 1) { filter = 1 } }
                if (filter == 1) {
                    item { Chip("Neueste", sort == 0) { sort = 0 } }
                    item { Chip("A–Z", sort == 1) { sort = 1 } }
                    item { Chip("Künstler", sort == 2) { sort = 2 } }
                }
            }
        }

        if (filter == 0) {
            item {
                Row(Modifier.fillMaxWidth().clickable { nav.open(Screen.Favorites) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FavCover(64.dp, 4.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("Lieblingssongs", style = MaterialTheme.typography.bodyLarge)
                        Text("Playlist • ${favs.size} Songs", color = C.Sub, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PlaylistLine(tracks.firstOrNull()?.coverPath, "Alle Songs", "Playlist • ${tracks.size} Songs", size = 64.dp) {
                        nav.open(Screen.AllSongs)
                    }
                }
            }
            items(playlists, key = { it.id }) { p ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PlaylistLine(p.cover, p.name, "Playlist • ${p.count} Songs", size = 64.dp) { nav.open(Screen.Playlist(p.id)) }
                }
            }
            item {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PlaylistLine(null, "Playlist erstellen", "", icon = Icons.Default.Add, size = 64.dp) { newPlaylist = true }
                }
            }
        } else {
            items(sorted, key = { it.id }) { t ->
                TrackRow(t, player.currentId == t.id, onClick = { vm.player.play(sorted, sorted.indexOf(t)) },
                    onMore = { menu = TrackMenuCtx(t) })
            }
        }
    }

    if (addSheet) ModalBottomSheet(onDismissRequest = { addSheet = false }, containerColor = C.Card) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            MenuItem(Icons.Default.LibraryAdd, "Playlist erstellen") { addSheet = false; newPlaylist = true }
            Text("Importieren – doppelte Songs werden automatisch übersprungen", color = C.Sub,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            MenuItem(Icons.Default.Download, "Downloads-Ordner durchsuchen") {
                addSheet = false; withMediaPermission { vm.importDownloads() }
            }
            MenuItem(Icons.Default.Folder, "Ordner auswählen (inkl. Unterordner)") {
                addSheet = false; pickTree.launch(null)
            }
            MenuItem(Icons.Default.FileOpen, "Einzelne Dateien auswählen") {
                addSheet = false; pickFiles.launch(arrayOf("audio/*", "video/*"))
            }
            MenuItem(Icons.Default.PhoneAndroid, "Alle Musik vom Gerät übernehmen") {
                addSheet = false; withMediaPermission { vm.importDeviceMusic() }
            }
        }
    }
    if (newPlaylist) TextDialog("Neue Playlist", "Name", "", onDone = { vm.createPlaylist(it); newPlaylist = false }) { newPlaylist = false }
    menu?.let { TrackMenu(it, vm) { menu = null } }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (selected) Color.Black else Color.White,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) C.Green else C.CardHi)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
