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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.minich.soundgrab.download.SearchResult
import at.minich.soundgrab.download.Source
import at.minich.soundgrab.ui.Cover
import at.minich.soundgrab.ui.MainViewModel
import at.minich.soundgrab.ui.Nav
import at.minich.soundgrab.ui.PlaylistPicker
import at.minich.soundgrab.ui.Screen
import at.minich.soundgrab.ui.SectionTitle
import at.minich.soundgrab.ui.TrackMenu
import at.minich.soundgrab.ui.TrackMenuCtx
import at.minich.soundgrab.ui.TrackRow
import at.minich.soundgrab.ui.fmt
import at.minich.soundgrab.ui.theme.C

@Composable
fun SearchScreen(vm: MainViewModel, nav: Nav) {
    val s by vm.search.collectAsState()
    val pending by vm.pendingUrls.collectAsState()
    val player by vm.player.state.collectAsState()
    val downloads by vm.downloads.collectAsState()
    @Suppress("UNUSED_VARIABLE") val library by vm.tracks.collectAsState() // neu zeichnen, wenn sich die Bibliothek ändert
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf(s.query) }
    var menu by remember { mutableStateOf<TrackMenuCtx?>(null) }
    var toPlaylist by remember { mutableStateOf<SearchResult?>(null) }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Suchen", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                val running = downloads.count { it.running }
                if (running > 0) Row(
                    Modifier.clip(RoundedCornerShape(50)).background(C.Card).clickable { nav.open(Screen.Downloads) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = C.Green)
                    Text("  $running lädt", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        item {
            // Suchfeld (weiß, wie bei großen Streaming-Apps)
            Row(
                Modifier.padding(16.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(6.dp)).background(Color.White).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Search, null, tint = Color(0xFF121212))
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (text.isEmpty()) Text("Song, Künstler oder Link einfügen", color = Color(0xFF6A6A6A), fontSize = 15.sp)
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it; vm.setQuery(it) },
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFF121212), fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(Color(0xFF121212)),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.submit(text) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (text.isNotEmpty()) IconButton({ text = ""; vm.clearSearch() }) { Icon(Icons.Default.Close, "Leeren", tint = Color(0xFF121212)) }
                else IconButton({
                    clipboard.getText()?.text?.let { text = it; focus.clearFocus(); vm.submit(it) }
                }) { Icon(Icons.Default.ContentPaste, "Einfügen", tint = Color(0xFF121212)) }
            }
        }

        s.info?.let { item { Text(it, color = C.Sub, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) } }
        s.error?.let { item { Text(it, color = C.Error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) } }

        if (s.loading) item {
            Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = C.Green, modifier = Modifier.size(28.dp))
                Text("  Suche auf YouTube, YouTube Music & SoundCloud …", color = C.Sub)
            }
        }

        if (s.local.isNotEmpty()) {
            item { SectionTitle("In deiner Bibliothek") }
            items(s.local, key = { "l" + it.id }) { t ->
                TrackRow(t, player.currentId == t.id, onClick = { vm.player.play(s.local, s.local.indexOf(t)) },
                    onMore = { menu = TrackMenuCtx(t) })
            }
        }

        val best = s.results.firstOrNull()
        if (best != null) {
            item { SectionTitle("Beste Wahl") }
            item { BestCard(best, best.url in pending || vm.findInLibrary(best) != null, onDownload = { vm.download(best) }, onPlaylist = { toPlaylist = best }) }
            if (s.results.size > 1) {
                item { SectionTitle("Weitere Treffer") }
                items(s.results.drop(1), key = { it.url }) { r ->
                    ResultRow(r, r.url in pending || vm.findInLibrary(r) != null, onDownload = { vm.download(r) }, onPlaylist = { toPlaylist = r })
                }
            }
        }

        if (!s.loading && s.results.isEmpty() && s.local.isEmpty() && s.query.isBlank()) {
            item { BrowseCards() }
        }
    }

    menu?.let { TrackMenu(it, vm) { menu = null } }
    toPlaylist?.let { r ->
        PlaylistPicker(vm,
            onPick = { vm.download(r, it); toPlaylist = null },
            onNew = { name -> vm.createPlaylist(name); toPlaylist = null; vm.download(r) },
            onDismiss = { toPlaylist = null })
    }
}

@Composable
private fun BestCard(r: SearchResult, queued: Boolean, onDownload: () -> Unit, onPlaylist: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(C.Surface)
            .clickable(onClick = onDownload).padding(16.dp)
    ) {
        Cover(r.thumbnail, 96.dp, corner = 6.dp)
        Spacer(Modifier.height(14.dp))
        Text(r.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            SourceBadge(r.source)
            Text("  ${r.artist.removeSuffix(" - Topic")}" + (r.durationSec?.let { " • " + fmt(it * 1000L) } ?: ""),
                color = C.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("+ Playlist", color = C.Sub, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onPlaylist)
                    .background(C.Card).padding(horizontal = 14.dp, vertical = 8.dp))
            Spacer(Modifier.weight(1f))
            DownloadButton(queued, big = true, onClick = onDownload)
        }
    }
}

@Composable
private fun ResultRow(r: SearchResult, queued: Boolean, onDownload: () -> Unit, onPlaylist: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onDownload).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(r.thumbnail, 52.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge(r.source)
                Text("  " + r.artist.removeSuffix(" - Topic") + (r.durationSec?.let { " • " + fmt(it * 1000L) } ?: ""),
                    color = C.Sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onPlaylist) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Zur Playlist", tint = C.Sub) }
        DownloadButton(queued, big = false, onClick = onDownload)
    }
}

@Composable
private fun DownloadButton(queued: Boolean, big: Boolean, onClick: () -> Unit) {
    val size = if (big) 48.dp else 36.dp
    Box(
        Modifier.size(size).clip(CircleShape).background(if (queued) Color.Transparent else if (big) C.Green else Color.Transparent)
            .clickable(enabled = !queued, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (queued) Icons.Default.CheckCircle else Icons.Default.Download, "Laden",
            tint = if (queued) C.Green else if (big) Color.Black else Color.White,
            modifier = Modifier.size(if (big) 26.dp else 24.dp),
        )
    }
}

@Composable
fun SourceBadge(s: Source) {
    val color = when (s) {
        Source.YOUTUBE -> Color(0xFFFF4E45)
        Source.YTMUSIC -> Color(0xFFFF8A80)
        Source.SOUNDCLOUD -> Color(0xFFFF7A1A)
    }
    Text(
        s.label, color = Color.Black, style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
        modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(color).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
private fun BrowseCards() {
    val cards = listOf(
        Triple("Song suchen", "Einfach Titel + Künstler eingeben. Die App sucht überall und wählt das Original.", Color(0xFF8D67AB)),
        Triple("Link teilen", "In YouTube, SoundCloud & Co. auf „Teilen“ → SoundGrab. Oder Link oben einfügen.", Color(0xFFE8115B)),
        Triple("Playlists", "Playlist-Links laden alle Songs und legen die Playlist automatisch an.", Color(0xFF1E3264)),
        Triple("Spotify & Co", "Spotify-, Deezer- oder Apple-Music-Links werden erkannt und passend gesucht.", Color(0xFF148A08)),
        Triple("1000+ Seiten", "Bandcamp, Mixcloud, Vimeo, TikTok, Instagram, Facebook, X, Dailymotion …", Color(0xFFBA5D07)),
        Triple("Immer MP3", "Alles wird zu MP3 konvertiert und auf gleiche Lautstärke gebracht.", Color(0xFF27856A)),
    )
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("So geht's", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
        cards.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                row.forEach { (t, d, c) ->
                    Column(
                        Modifier.weight(1f).height(118.dp).clip(RoundedCornerShape(8.dp))
                            .background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.7f)))).padding(12.dp)
                    ) {
                        Text(t, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(d, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }
        Spacer(Modifier.width(1.dp))
    }
}
