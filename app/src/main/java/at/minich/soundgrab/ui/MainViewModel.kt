package at.minich.soundgrab.ui

import android.app.Application
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import at.minich.soundgrab.App
import at.minich.soundgrab.data.Playlist
import at.minich.soundgrab.data.PlaylistInfo
import at.minich.soundgrab.data.Prefs
import at.minich.soundgrab.data.Track
import at.minich.soundgrab.download.Jobs
import at.minich.soundgrab.download.MediaSaver
import at.minich.soundgrab.download.SearchEngine
import at.minich.soundgrab.download.SearchResult
import at.minich.soundgrab.player.PlayerConnection
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SearchUi(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    val local: List<Track> = emptyList(),
    val info: String? = null,
    val error: String? = null,
)

data class DownloadUi(
    val id: java.util.UUID,
    val title: String,
    val state: WorkInfo.State,
    val progress: Float,
    val line: String,
    val error: String?,
    val done: Int,
) {
    val running get() = state == WorkInfo.State.RUNNING || state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val a = app as App
    private val dao = a.db.dao()
    private val wm = WorkManager.getInstance(app)

    val player = PlayerConnection(app).also { it.connect() }
    val settings: StateFlow<Prefs.Settings> = a.prefs.state
    val engineStatus = a.engineStatus

    val tracks = dao.tracks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val favorites = dao.favorites().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recent = dao.recentlyPlayed().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val playlists: StateFlow<List<PlaylistInfo>> = dao.playlists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun playlist(id: Long) = dao.playlist(id)
    fun playlistTracks(id: Long) = dao.playlistTracks(id)

    /** Kurze Hinweise (Snackbar) */
    val toast = MutableSharedFlow<String>(extraBufferCapacity = 8)

    // ---------------- Downloads ----------------
    val downloads: StateFlow<List<DownloadUi>> = combine(
        wm.getWorkInfosByTagFlow(Jobs.TAG_DOWNLOAD),
        wm.getWorkInfosByTagFlow(Jobs.TAG_IMPORT),
    ) { d, i -> (d + i) }
        .map { list ->
            list.map { w ->
                val data = if (w.state.isFinished) w.outputData else w.progress
                DownloadUi(
                    id = w.id,
                    title = w.tags.firstOrNull { it.startsWith("title:") }?.removePrefix("title:") ?: "Download",
                    state = w.state,
                    progress = data.getFloat(Jobs.K_PROGRESS, 0f),
                    line = data.getString(Jobs.K_LINE) ?: "",
                    error = w.outputData.getString(Jobs.K_ERROR),
                    done = w.outputData.getInt(Jobs.K_DONE, 0),
                )
            }.sortedWith(compareBy<DownloadUi> { !it.running }.thenBy { it.state != WorkInfo.State.RUNNING })
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** URL -> Status, damit Suchergebnisse den Fortschritt zeigen */
    val pendingUrls = MutableStateFlow<Set<String>>(emptySet())

    fun download(url: String, title: String? = null, playlistId: Long = -1, artistHint: String? = null) {
        Jobs.download(a, url, title, playlistId, artistHint)
        pendingUrls.value = pendingUrls.value + url
        toast.tryEmit("Zur Warteschlange hinzugefügt")
    }

    fun download(r: SearchResult, playlistId: Long = -1) =
        download(r.url, "${r.artist.removeSuffix(" - Topic")} – ${r.title}", playlistId, r.artist.removeSuffix(" - Topic"))

    fun cancelDownload(id: java.util.UUID) = wm.cancelWorkById(id)
    fun clearFinished() = wm.pruneWork()

    // ---------------- Suche ----------------
    private val _search = MutableStateFlow(SearchUi())
    val search: StateFlow<SearchUi> = _search
    private var searchJob: Job? = null

    fun setQuery(q: String) {
        _search.value = _search.value.copy(query = q, local = localMatches(q))
    }

    private fun localMatches(q: String): List<Track> {
        if (q.isBlank() || q.startsWith("http")) return emptyList()
        val n = SearchEngine.norm(q)
        return tracks.value.filter { SearchEngine.norm("${it.title} ${it.artist}").contains(n) }.take(5)
    }

    /** Eingabe auswerten: Link -> direkt laden, Spotify & Co -> auflösen + suchen, sonst Suche. */
    fun submit(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val url = Regex("https?://\\S+").find(text)?.value
        if (url != null && !SearchEngine.isMetaOnlyLink(url)) {
            download(url)
            _search.value = SearchUi(info = "Link wird geladen: $url")
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _search.value = _search.value.copy(query = text, loading = true, error = null, info = null, results = emptyList())
            val query = if (url != null) {
                _search.value = _search.value.copy(info = "Link wird erkannt …")
                SearchEngine.queryFromLink(url) ?: run {
                    _search.value = _search.value.copy(loading = false, error = "Konnte den Song aus dem Link nicht erkennen.")
                    return@launch
                }
            } else text
            try {
                val res = SearchEngine.search(query, settings.value)
                _search.value = _search.value.copy(
                    query = query, loading = false, results = res, local = localMatches(query),
                    info = if (url != null) "Gefunden über: $query" else null,
                    error = if (res.isEmpty()) "Keine Treffer – Internet prüfen oder anders formulieren." else null,
                )
            } catch (e: Exception) {
                _search.value = _search.value.copy(loading = false, error = e.message)
            }
        }
    }

    fun clearSearch() { searchJob?.cancel(); _search.value = SearchUi() }

    // ---------------- Playlists ----------------
    fun createPlaylist(name: String, addTrack: Long? = null) = viewModelScope.launch {
        val id = dao.insertPlaylist(Playlist(name = name.trim().ifBlank { "Neue Playlist" }))
        addTrack?.let { dao.addToPlaylist(id, it) }
        toast.tryEmit("Playlist „$name“ erstellt")
    }

    fun renamePlaylist(id: Long, name: String) = viewModelScope.launch { dao.renamePlaylist(id, name) }
    fun deletePlaylist(id: Long) = viewModelScope.launch { dao.deletePlaylist(id) }
    fun addToPlaylist(pid: Long, tid: Long) = viewModelScope.launch {
        dao.addToPlaylist(pid, tid); toast.tryEmit("Zur Playlist hinzugefügt")
    }
    fun removeFromPlaylist(pid: Long, tid: Long) = viewModelScope.launch { dao.removeFromPlaylist(pid, tid) }
    fun moveInPlaylist(pid: Long, ids: List<Long>, from: Int, to: Int) = viewModelScope.launch {
        if (to !in ids.indices) return@launch
        val m = ids.toMutableList(); m.add(to, m.removeAt(from)); dao.reorder(pid, m)
    }

    // ---------------- Titel ----------------
    fun toggleFavorite(t: Track) = viewModelScope.launch { dao.setFavorite(t.id, !t.favorite) }
    fun toggleFavorite(id: Long) = viewModelScope.launch { dao.track(id)?.let { dao.setFavorite(id, !it.favorite) } }

    fun renameTrack(t: Track, title: String, artist: String) = viewModelScope.launch {
        dao.update(t.copy(title = title.trim(), artist = artist.trim()))
    }

    /** Entfernt den Titel aus der App; [deleteFile] löscht auch die MP3. */
    fun deleteTrack(t: Track, deleteFile: Boolean) = viewModelScope.launch {
        if (deleteFile) withContext(Dispatchers.IO) {
            try { a.contentResolver.delete(Uri.parse(t.uri), null, null) } catch (e: Exception) {
                Log.w(App.TAG, "Datei nicht löschbar", e)
                toast.tryEmit("Datei konnte nicht gelöscht werden – nur aus der Bibliothek entfernt")
            }
            t.coverPath?.let { File(it).delete() }
        }
        dao.deleteTrack(t.id)
    }

    /** Vorhandene Musik vom Gerät in die Bibliothek übernehmen (ohne Kopie). */
    fun importDeviceMusic() = viewModelScope.launch(Dispatchers.IO) {
        val known = dao.allUris().toHashSet()
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val proj = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA)
        var added = 0
        a.contentResolver.query(collection, proj, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { c ->
            while (c.moveToNext()) {
                val uri = ContentUris.withAppendedId(collection, c.getLong(0))
                if (uri.toString() in known) continue
                val dur = c.getLong(4)
                if (dur in 1..29_999) continue // Klingeltöne etc.
                val meta = MediaSaver.readMeta(a, uri = uri)
                val id = dao.insert(Track(
                    title = c.getString(1) ?: "Unbekannt",
                    artist = c.getString(2)?.takeIf { it != "<unknown>" } ?: "Unbekannt",
                    album = c.getString(3), durationMs = dur, uri = uri.toString(), path = c.getString(5),
                    coverPath = meta.coverPath,
                ))
                if (id > 0) added++
            }
        }
        toast.tryEmit(if (added > 0) "$added Titel übernommen – Lautheit wird im Hintergrund gemessen" else "Keine neuen Titel gefunden")
        if (added > 0) Jobs.analyze(a)
    }

    fun convertFiles(uris: List<Uri>, playlistId: Long = -1) {
        if (uris.isEmpty()) return
        Jobs.import(a, uris, playlistId)
        toast.tryEmit("${uris.size} Datei(en) werden konvertiert")
    }

    // ---------------- Einstellungen ----------------
    fun updateSettings(block: (Prefs.Settings) -> Prefs.Settings) = a.prefs.update(block)

    val updating = MutableStateFlow(false)
    fun updateEngine() = viewModelScope.launch(Dispatchers.IO) {
        updating.value = true
        try {
            a.engineReady.await()
            val r = YoutubeDL.getInstance().updateYoutubeDL(a, YoutubeDL.UpdateChannel._STABLE)
            a.engineStatus.value = "yt-dlp ${YoutubeDL.getInstance().version(a) ?: ""}"
            toast.tryEmit(if (r == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE) "yt-dlp ist aktuell" else "yt-dlp aktualisiert")
        } catch (e: Exception) {
            toast.tryEmit("Update fehlgeschlagen: ${e.message}")
        } finally { updating.value = false }
    }

    fun analyzeAll() { Jobs.analyze(a); toast.tryEmit("Lautheitsanalyse gestartet") }

    override fun onCleared() { player.release() }
}
