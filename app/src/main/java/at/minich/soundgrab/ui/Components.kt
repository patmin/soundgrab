package at.minich.soundgrab.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import at.minich.soundgrab.data.PlaylistInfo
import at.minich.soundgrab.data.Track
import at.minich.soundgrab.ui.theme.C
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Cover aus Datei oder URL, mit Platzhalter. */
@Composable
fun Cover(model: Any?, size: Dp?, modifier: Modifier = Modifier, corner: Dp = 4.dp, iconSize: Dp = 24.dp) {
    val m = (if (size != null) modifier.size(size) else modifier).clip(RoundedCornerShape(corner))
    val data = when (model) {
        is String -> if (model.startsWith("http")) model else File(model)
        else -> model
    }
    if (data == null) {
        Box(m.background(Brush.linearGradient(listOf(Color(0xFF3A3A3A), Color(0xFF282828)))), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MusicNote, null, tint = C.Muted, modifier = Modifier.size(iconSize))
        }
    } else {
        AsyncImage(model = data, contentDescription = null, contentScale = ContentScale.Crop, modifier = m.background(C.Card))
    }
}

/** Dominante (dunkle) Farbe eines Covers – für die Verläufe wie bei großen Streaming-Apps. */
@Composable
fun rememberCoverColor(path: String?, fallback: Color = Color(0xFF404040)): Color {
    var color by remember(path) { mutableStateOf(fallback) }
    LaunchedEffect(path) {
        if (path == null || path.startsWith("http")) { color = fallback; return@LaunchedEffect }
        color = withContext(Dispatchers.Default) {
            try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                val bmp = BitmapFactory.decodeFile(path, opts) ?: return@withContext fallback
                val p = Palette.from(bmp).generate()
                val rgb = p.getDarkVibrantColor(p.getDominantColor(p.getMutedColor(0xFF404040.toInt())))
                Color(rgb)
            } catch (_: Exception) { fallback }
        }
    }
    return color
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp))
}

@Composable
fun TrackRow(
    t: Track,
    playing: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    index: Int? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Text("$index", color = if (playing) C.Green else C.Sub, modifier = Modifier.width(28.dp), style = MaterialTheme.typography.bodyMedium)
        }
        Cover(t.coverPath, 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) C.Green else C.Text,
                style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.favorite) Icon(Icons.Default.Favorite, null, tint = C.Green, modifier = Modifier.size(12.dp).padding(end = 2.dp))
                Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = C.Sub, style = MaterialTheme.typography.bodySmall)
            }
        }
        IconButton(onClick = onMore) { Icon(Icons.Default.MoreVert, "Mehr", tint = C.Sub) }
    }
}

@Composable
fun GreenPlayButton(size: Dp = 56.dp, playing: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(C.Green).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            "Abspielen", tint = Color.Black, modifier = Modifier.size(size * 0.55f))
    }
}

data class TrackMenuCtx(val track: Track, val playlistId: Long? = null, val index: Int = -1, val ids: List<Long> = emptyList())

/** Kontextmenü eines Titels (Bottom Sheet wie bei Streaming-Apps). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenu(ctx: TrackMenuCtx, vm: MainViewModel, onDismiss: () -> Unit) {
    val t = ctx.track
    var pickPlaylist by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.Card) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(t.coverPath, 52.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, color = C.Sub, maxLines = 1)
                    val info = listOfNotNull(t.album, t.year?.toString(), t.genre).joinToString(" · ")
                    if (info.isNotBlank()) Text(info, color = C.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = C.CardHi, modifier = Modifier.padding(vertical = 6.dp))
            MenuItem(if (t.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                if (t.favorite) "Aus Lieblingssongs entfernen" else "Zu Lieblingssongs hinzufügen",
                tint = if (t.favorite) C.Green else C.Sub) { vm.toggleFavorite(t); onDismiss() }
            MenuItem(Icons.AutoMirrored.Filled.PlaylistAdd, "Zur Playlist hinzufügen") { pickPlaylist = true }
            MenuItem(Icons.Default.SkipNext, "Als Nächstes spielen") { vm.player.playNext(t); onDismiss() }
            MenuItem(Icons.AutoMirrored.Filled.QueueMusic, "Zur Warteschlange hinzufügen") { vm.player.addToQueue(t); onDismiss() }
            if (ctx.playlistId != null) {
                if (ctx.index > 0) MenuItem(Icons.Default.ArrowUpward, "Nach oben") {
                    vm.moveInPlaylist(ctx.playlistId, ctx.ids, ctx.index, ctx.index - 1); onDismiss()
                }
                if (ctx.index in 0 until ctx.ids.lastIndex) MenuItem(Icons.Default.ArrowDownward, "Nach unten") {
                    vm.moveInPlaylist(ctx.playlistId, ctx.ids, ctx.index, ctx.index + 1); onDismiss()
                }
                MenuItem(Icons.Default.RemoveCircleOutline, "Aus dieser Playlist entfernen") {
                    vm.removeFromPlaylist(ctx.playlistId, t.id); onDismiss()
                }
            }
            MenuItem(Icons.Default.Edit, "Titel/Künstler bearbeiten") { edit = true }
            MenuItem(Icons.Default.ImageSearch, "Cover & Infos online suchen") { vm.refreshMeta(t); onDismiss() }
            MenuItem(Icons.Default.Delete, "Löschen", tint = C.Error) { confirmDelete = true }
        }
    }

    if (pickPlaylist) PlaylistPicker(vm, onPick = { vm.addToPlaylist(it, t.id); onDismiss() },
        onNew = { vm.createPlaylist(it, t.id); onDismiss() }, onDismiss = { pickPlaylist = false })

    if (edit) {
        var title by remember { mutableStateOf(t.title) }
        var artist by remember { mutableStateOf(t.artist) }
        AlertDialog(
            onDismissRequest = { edit = false },
            containerColor = C.Card,
            title = { Text("Bearbeiten") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Titel") }, singleLine = true)
                    OutlinedTextField(artist, { artist = it }, label = { Text("Künstler") }, singleLine = true)
                }
            },
            confirmButton = { TextButton({ vm.renameTrack(t, title, artist); onDismiss() }) { Text("Speichern") } },
            dismissButton = { TextButton({ edit = false }) { Text("Abbrechen") } },
        )
    }

    if (confirmDelete) {
        var alsoFile by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = C.Card,
            title = { Text("„${t.title}“ löschen?") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { alsoFile = !alsoFile }) {
                    Checkbox(alsoFile, { alsoFile = it })
                    Text("Auch die MP3-Datei vom Gerät löschen")
                }
            },
            confirmButton = { TextButton({ vm.deleteTrack(t, alsoFile); onDismiss() }) { Text("Löschen", color = C.Error) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
fun MenuItem(icon: ImageVector, text: String, tint: Color = C.Sub, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(18.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun PlaylistPicker(vm: MainViewModel, onPick: (Long) -> Unit, onNew: (String) -> Unit, onDismiss: () -> Unit) {
    val lists = vm.playlists.value
    var newName by remember { mutableStateOf<String?>(null) }
    if (newName != null) {
        TextDialog("Neue Playlist", "Name", "", onDone = { onNew(it); onDismiss() }, onDismiss = { newName = null })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text("Zur Playlist hinzufügen") },
        text = {
            LazyColumn {
                item {
                    PlaylistLine(null, "Neue Playlist", "", icon = Icons.Default.Add) { newName = "" }
                }
                items(lists) { p -> PlaylistLine(p.cover, p.name, "${p.count} Songs") { onPick(p.id) } }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Schließen") } },
    )
}

@Composable
fun PlaylistLine(cover: String?, name: String, sub: String, icon: ImageVector? = null, size: Dp = 48.dp, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Box(Modifier.size(size).clip(RoundedCornerShape(4.dp)).background(C.CardHi), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.Sub)
        } else Cover(cover, size)
        Column(Modifier.padding(start = 12.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, color = C.Sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TextDialog(title: String, label: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton({ if (text.isNotBlank()) onDone(text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
fun PlaylistTile(p: PlaylistInfo, onClick: () -> Unit) {
    Column(Modifier.width(150.dp).clickable(onClick = onClick)) {
        Cover(p.cover, 150.dp)
        Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp))
        Text("${p.count} Songs", color = C.Sub, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun EmptyHint(title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(text, color = C.Sub, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun FullBox(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(C.Bg)) { content() }
