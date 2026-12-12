package at.minich.soundgrab.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.minich.soundgrab.ui.screens.DownloadsScreen
import at.minich.soundgrab.ui.screens.HomeScreen
import at.minich.soundgrab.ui.screens.LibraryScreen
import at.minich.soundgrab.ui.screens.NowPlayingScreen
import at.minich.soundgrab.ui.screens.CollectionScreen
import at.minich.soundgrab.ui.screens.SearchScreen
import at.minich.soundgrab.ui.screens.SettingsScreen
import at.minich.soundgrab.ui.theme.C
import at.minich.soundgrab.ui.theme.SoundGrabTheme
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data class Playlist(val id: Long) : Screen
    data object Favorites : Screen
    data object AllSongs : Screen
    data object Downloads : Screen
    data object Settings : Screen
}

class Nav {
    var tab by mutableStateOf<Screen>(Screen.Home)
    val stack = mutableStateListOf<Screen>()
    var nowPlaying by mutableStateOf(false)
    val current: Screen get() = stack.lastOrNull() ?: tab
    fun open(s: Screen) { stack.add(s) }
    fun back(): Boolean = when {
        nowPlaying -> { nowPlaying = false; true }
        stack.isNotEmpty() -> { stack.removeAt(stack.lastIndex); true }
        tab != Screen.Home -> { tab = Screen.Home; true }
        else -> false
    }
    fun switchTab(t: Screen) { stack.clear(); tab = t }
}

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()
    private val sharedText = MutableStateFlow<String?>(null)

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        handleIntent(intent)
        setContent { SoundGrabTheme { AppRoot(vm, sharedText) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            sharedText.value = intent.getStringExtra(Intent.EXTRA_TEXT)
        }
    }
}

@Composable
fun AppRoot(vm: MainViewModel, sharedText: MutableStateFlow<String?>) {
    val nav = remember { Nav() }
    val snack = remember { SnackbarHostState() }
    val shared by sharedText.collectAsState()

    LaunchedEffect(Unit) { vm.toast.collect { snack.showSnackbar(it) } }
    LaunchedEffect(shared) {
        shared?.let {
            nav.switchTab(Screen.Search)
            vm.submit(it)
            sharedText.value = null
        }
    }
    BackHandler(enabled = nav.nowPlaying || nav.stack.isNotEmpty() || nav.tab != Screen.Home) { nav.back() }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Scaffold(
            containerColor = C.Bg,
            snackbarHost = { SnackbarHost(snack) },
            bottomBar = {
                Column(
                    Modifier.background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f), Color.Black))
                    )
                ) {
                    MiniPlayer(vm) { nav.nowPlaying = true }
                    BottomBar(nav)
                }
            },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
                when (val s = nav.current) {
                    Screen.Home -> HomeScreen(vm, nav)
                    Screen.Search -> SearchScreen(vm, nav)
                    Screen.Library -> LibraryScreen(vm, nav)
                    is Screen.Playlist -> CollectionScreen(vm, nav, s)
                    Screen.Favorites -> CollectionScreen(vm, nav, s)
                    Screen.AllSongs -> CollectionScreen(vm, nav, s)
                    Screen.Downloads -> DownloadsScreen(vm, nav)
                    Screen.Settings -> SettingsScreen(vm, nav)
                }
            }
        }
        AnimatedVisibility(
            visible = nav.nowPlaying,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) { NowPlayingScreen(vm) { nav.nowPlaying = false } }
    }
}

@Composable
private fun BottomBar(nav: Nav) {
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = Color.White, selectedTextColor = Color.White,
        unselectedIconColor = C.Muted, unselectedTextColor = C.Muted, indicatorColor = Color.Transparent,
    )
    NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
        NavigationBarItem(nav.tab == Screen.Home, { nav.switchTab(Screen.Home) },
            icon = { Icon(if (nav.tab == Screen.Home) Icons.Filled.Home else Icons.Outlined.Home, null) },
            label = { Text("Start") }, colors = colors)
        NavigationBarItem(nav.tab == Screen.Search, { nav.switchTab(Screen.Search) },
            icon = { Icon(Icons.Default.Search, null) }, label = { Text("Suchen") }, colors = colors)
        NavigationBarItem(nav.tab == Screen.Library, { nav.switchTab(Screen.Library) },
            icon = { Icon(if (nav.tab == Screen.Library) Icons.Filled.LibraryMusic else Icons.Outlined.LibraryMusic, null) },
            label = { Text("Bibliothek") }, colors = colors)
    }
}

@Composable
private fun MiniPlayer(vm: MainViewModel, onOpen: () -> Unit) {
    val st by vm.player.state.collectAsState()
    val tracks by vm.tracks.collectAsState()
    if (st.currentId == null) return
    val fav = tracks.firstOrNull { it.id == st.currentId }?.favorite == true
    val base = rememberCoverColor(st.cover)
    val bg = lerp(base, Color.Black, 0.35f)
    Column(
        Modifier.padding(horizontal = 8.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(bg).clickable(onClick = onOpen)
    ) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(st.cover, 40.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(st.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(st.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = C.Sub, style = MaterialTheme.typography.bodySmall)
            }
            IconButton({ st.currentId?.let { vm.toggleFavorite(it) } }) {
                Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorit", tint = if (fav) C.Green else Color.White)
            }
            IconButton({ vm.player.toggle() }) {
                Icon(if (st.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause", tint = Color.White, modifier = Modifier.size(30.dp))
            }
        }
        LinearProgressIndicator(
            progress = { if (st.durationMs > 0) st.positionMs.toFloat() / st.durationMs else 0f },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(2.dp),
            color = Color.White, trackColor = Color.White.copy(alpha = 0.25f), drawStopIndicator = {},
        )
    }
}
