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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.minich.soundgrab.data.Track
import at.minich.soundgrab.ui.Cover
import at.minich.soundgrab.ui.EmptyHint
import at.minich.soundgrab.ui.MainViewModel
import at.minich.soundgrab.ui.Nav
import at.minich.soundgrab.ui.PlaylistTile
import at.minich.soundgrab.ui.Screen
import at.minich.soundgrab.ui.SectionTitle
import at.minich.soundgrab.ui.theme.C
import java.util.Calendar

@Composable
fun HomeScreen(vm: MainViewModel, nav: Nav) {
    val tracks by vm.tracks.collectAsState()
    val favs by vm.favorites.collectAsState()
    val recent by vm.recent.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val running = downloads.count { it.running }

    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when (hour) { in 5..10 -> "Guten Morgen"; in 11..17 -> "Hallo"; else -> "Guten Abend" }

    LazyColumn(
        Modifier.background(Brush.verticalGradient(0f to Color(0xFF1F3A2B), 0.35f to C.Bg)),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(Modifier.statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(greeting, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                IconButton({ nav.open(Screen.Downloads) }) {
                    BadgedBox(badge = { if (running > 0) Badge(containerColor = C.Green) { Text("$running", color = Color.Black) } }) {
                        Icon(Icons.Default.Download, "Downloads")
                    }
                }
                IconButton({ nav.open(Screen.Settings) }) { Icon(Icons.Default.Settings, "Einstellungen") }
            }
        }

        // Schnellzugriff-Kacheln (2 Spalten)
        val tiles = buildList<Pair<String, () -> Unit>> {
            add("Lieblingssongs" to { nav.open(Screen.Favorites) })
            add("Alle Songs" to { nav.open(Screen.AllSongs) })
            playlists.take(4).forEach { p -> add(p.name to { nav.open(Screen.Playlist(p.id)) }) }
        }
        val covers = buildList<String?> {
            add(null); add(tracks.firstOrNull()?.coverPath); playlists.take(4).forEach { add(it.cover) }
        }
        item {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tiles.indices.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { i ->
                            QuickTile(tiles[i].first, covers[i], isFav = i == 0, modifier = Modifier.weight(1f), onClick = tiles[i].second)
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                EmptyHint("Noch keine Musik",
                    "Tippe unten auf „Suchen“ und gib einen Songnamen ein – oder teile einen Link aus YouTube, SoundCloud & Co. direkt mit SoundGrab.")
            }
        }

        if (recent.isNotEmpty()) {
            item { SectionTitle("Zuletzt gespielt") }
            item { TrackCarousel(recent) { i -> vm.player.play(recent, i) } }
        }
        if (tracks.isNotEmpty()) {
            item { SectionTitle("Neu in deiner Bibliothek") }
            val newest = tracks.take(15)
            item { TrackCarousel(newest) { i -> vm.player.play(newest, i) } }
        }
        if (favs.isNotEmpty()) {
            item { SectionTitle("Deine Lieblingssongs") }
            item { TrackCarousel(favs.take(15)) { i -> vm.player.play(favs, i) } }
        }
        if (playlists.isNotEmpty()) {
            item { SectionTitle("Deine Playlists") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(playlists) { p -> PlaylistTile(p) { nav.open(Screen.Playlist(p.id)) } }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(name: String, cover: String?, isFav: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.08f)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isFav) FavCover(56.dp) else Cover(cover, 56.dp, corner = 0.dp)
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp))
    }
}

@Composable
fun FavCover(size: androidx.compose.ui.unit.Dp, corner: androidx.compose.ui.unit.Dp = 0.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(Color(0xFF0E7C3A), Color(0xFF8BE9B0)))),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.size(size * 0.4f)) }
}

@Composable
private fun TrackCarousel(list: List<Track>, onPlay: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(list.size) { i ->
            val t = list[i]
            Column(Modifier.width(140.dp).clickable { onPlay(i) }) {
                Cover(t.coverPath, 140.dp)
                Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp))
                Text(t.artist, color = C.Sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth())
}
