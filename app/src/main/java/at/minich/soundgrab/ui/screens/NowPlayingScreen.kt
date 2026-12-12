package at.minich.soundgrab.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import at.minich.soundgrab.ui.Cover
import at.minich.soundgrab.ui.MainViewModel
import at.minich.soundgrab.ui.fmt
import at.minich.soundgrab.ui.rememberCoverColor
import at.minich.soundgrab.ui.theme.C

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(vm: MainViewModel, onClose: () -> Unit) {
    val st by vm.player.state.collectAsState()
    val tracks by vm.tracks.collectAsState()
    val fav = tracks.firstOrNull { it.id == st.currentId }?.favorite == true
    val color = rememberCoverColor(st.cover, Color(0xFF3A3A3A))
    var seeking by remember { mutableStateOf<Float?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to color, 0.75f to Color(0xFF121212)))
            .clickable(enabled = false) {}
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "Schließen", modifier = Modifier.size(32.dp)) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("WIRD GESPIELT", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                st.sleepAt?.let {
                    Text("Sleep-Timer: ${((it - System.currentTimeMillis()) / 60000 + 1)} Min.", style = MaterialTheme.typography.labelMedium, color = C.Green)
                }
            }
            IconButton({ showSleep = true }) { Icon(Icons.Default.Bedtime, "Sleep-Timer", tint = if (st.sleepAt != null) C.Green else Color.White) }
        }

        Spacer(Modifier.weight(1f))
        Cover(st.cover, null, Modifier.fillMaxWidth().aspectRatio(1f).shadow(24.dp), corner = 8.dp, iconSize = 96.dp)
        Spacer(Modifier.weight(1f))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(st.title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(st.artist, style = MaterialTheme.typography.bodyLarge, color = C.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton({ st.currentId?.let { vm.toggleFavorite(it) } }) {
                Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorit",
                    tint = if (fav) C.Green else Color.White, modifier = Modifier.size(28.dp))
            }
        }

        val dur = st.durationMs.coerceAtLeast(1)
        Slider(
            value = seeking ?: (st.positionMs.toFloat() / dur).coerceIn(0f, 1f),
            onValueChange = { seeking = it },
            onValueChangeFinished = { seeking?.let { vm.player.seekTo((it * dur).toLong()) }; seeking = null },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
            modifier = Modifier.padding(top = 8.dp),
        )
        Row {
            Text(fmt(((seeking ?: -1f) * dur).toLong().takeIf { seeking != null } ?: st.positionMs), color = C.Sub, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            Text(fmt(st.durationMs), color = C.Sub, style = MaterialTheme.typography.bodySmall)
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.player.toggleShuffle() }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Shuffle, "Zufall", tint = if (st.shuffle) C.Green else Color.White)
                    if (st.shuffle) Box(Modifier.size(4.dp).clip(CircleShape).background(C.Green))
                }
            }
            IconButton({ vm.player.previous() }, Modifier.size(56.dp)) { Icon(Icons.Default.SkipPrevious, "Zurück", modifier = Modifier.size(40.dp)) }
            Box(Modifier.size(68.dp).clip(CircleShape).background(Color.White).clickable { vm.player.toggle() }, contentAlignment = Alignment.Center) {
                Icon(if (st.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause", tint = Color.Black, modifier = Modifier.size(38.dp))
            }
            IconButton({ vm.player.next() }, Modifier.size(56.dp)) { Icon(Icons.Default.SkipNext, "Weiter", modifier = Modifier.size(40.dp)) }
            IconButton({ vm.player.cycleRepeat() }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (st.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Wiederholen",
                        tint = if (st.repeatMode != Player.REPEAT_MODE_OFF) C.Green else Color.White)
                    if (st.repeatMode != Player.REPEAT_MODE_OFF) Box(Modifier.size(4.dp).clip(CircleShape).background(C.Green))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Spacer(Modifier.weight(1f))
            IconButton({ showQueue = true }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Warteschlange") }
        }
    }

    if (showQueue) ModalBottomSheet(onDismissRequest = { showQueue = false }, containerColor = C.Card) {
        Text("Warteschlange", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        LazyColumn(Modifier.heightIn(max = 520.dp).navigationBarsPadding()) {
            items(st.queue, key = { "${it.index}-${it.id}" }) { q ->
                Row(Modifier.fillMaxWidth().clickable { vm.player.skipTo(q.index) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Cover(q.cover, 44.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(q.title, color = if (q.index == st.queueIndex) C.Green else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(q.artist, color = C.Sub, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                    if (q.index != st.queueIndex) IconButton({ vm.player.removeFromQueue(q.index) }) { Icon(Icons.Default.Close, "Entfernen", tint = C.Sub) }
                }
            }
        }
    }

    if (showSleep) AlertDialog(
        onDismissRequest = { showSleep = false }, containerColor = C.Card,
        title = { Text("Sleep-Timer") },
        text = {
            Column {
                listOf(5, 15, 30, 45, 60, 90).forEach { m ->
                    Text("$m Minuten", style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { vm.player.sleepTimer(m); showSleep = false }.padding(vertical = 12.dp))
                }
                if (st.sleepAt != null) Text("Timer ausschalten", color = C.Error, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clickable { vm.player.sleepTimer(0); showSleep = false }.padding(vertical = 12.dp))
            }
        },
        confirmButton = { TextButton({ showSleep = false }) { Text("Schließen") } },
    )
    Spacer(Modifier.height(0.dp))
}
