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
import at.minich.soundgrab.library.Dedup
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

    fun download(r: SearchResult, playlistId: Long = -1) {
        val existing = findInLibrary(r)
        if (existing != null) {
            if (playlistId > 0) addToPlaylist(playlistId, existing.id)
            else toast.tryEmit("„${existing.title}“ ist schon in deiner Bibliothek")
            return
        }
        download(r.url, "${r.artist.removeSuffix(" - Topic")} – ${r.title}", playlistId, r.artist.removeSuffix(" - Topic"))
    }

    /** Ist das Suchergebnis schon in der Bibliothek? (Künstler+Titel, auch "Künstler - Titel"-Videotitel) */
    fun findInLibrary(r: SearchResult): Track? {
        val dur = (r.durationSec ?: 0) * 1000L
        val artist = r.artist.removeSuffix(" - Topic")
        val keys = buildList {
            add(Dedup.key(artist, r.title))
            val parts = r.title.split(Regex("\\s+[-–]\\s+"), limit = 2)
            if (parts.size == 2) { add(Dedup.key(parts[0], parts[1])); add(Dedup.key(parts[1], parts[0])) }
        }.toSet()
        return tracks.value.firstOrNull { t ->
            (t.dupKey ?: Dedup.key(t.artist, t.title)) in keys && Dedup.sameLength(t.durationMs, dur)
        }
    }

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
            try {
                val u = Uri.parse(t.uri)
                if (android.provider.DocumentsContract.isDocumentUri(a, u)) android.provider.DocumentsContract.deleteDocument(a.contentResolver, u)
                else a.contentResolver.delete(u, null, null)
            } catch (e: Exception) {
                Log.w(App.TAG, "Datei nicht löschbar", e)
                toast.tryEmit("Datei konnte nicht gelöscht werden – nur aus der Bibliothek entfernt")
            }
            t.coverPath?.let { File(it).delete() }
        }
        dao.deleteTrack(t.id)
    }

    /** Vorhandene Musik vom Gerät in die Bibliothek übernehmen (ohne Kopie, ohne Duplikate). */
    fun importDeviceMusic() { Jobs.importDevice(a); toast.tryEmit("Gerätemusik wird übernommen …") }

    /** Downloads-Ordner nach Musik und Videos durchsuchen (Videos werden zu MP3). */
    fun importDownloads() { Jobs.importDownloads(a); toast.tryEmit("Downloads-Ordner wird durchsucht …") }

    /** Beliebigen Ordner (inkl. Unterordner) importieren. */
    fun importTree(tree: Uri) {
        try {
            a.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) { Log.w(App.TAG, "Keine dauerhafte Berechtigung", e) }
        val name = android.provider.DocumentsContract.getTreeDocumentId(tree).substringAfterLast(':').substringAfterLast('/').ifBlank { "Ordner" }
        Jobs.importTree(a, tree, name)
        toast.tryEmit("Ordner „$name“ wird importiert …")
    }

    /** Cover & Infos für einen Titel (oder alle) neu aus den Online-Datenbanken holen. */
    fun refreshMeta(t: Track? = null) = viewModelScope.launch {
        if (t != null) dao.resetMetaChecked(t.id) else dao.resetMetaChecked()
        Jobs.enrich(a)
        toast.tryEmit(if (t != null) "Suche Cover & Infos …" else "Cover & Infos werden für alle Titel gesucht")
    }

    /** Anzahl doppelter Titel in der Bibliothek. */
    suspend fun countDuplicates(): Int = withContext(Dispatchers.Default) {
        Dedup.groups(dao.allTracks()).sumOf { it.size - 1 }
    }

    /** Duplikate zusammenführen: beste Version bleibt, Playlists/Favoriten werden übernommen. Dateien bleiben unangetastet. */
    fun removeDuplicates() = viewModelScope.launch {
        var removed = 0
        for (g in Dedup.groups(dao.allTracks())) {
            val keep = g.maxBy { Dedup.quality(it) }
            g.filter { it.id != keep.id }.forEach { dao.mergeInto(it, dao.track(keep.id) ?: keep); removed++ }
        }
        toast.tryEmit(if (removed > 0) "$removed Duplikate zusammengeführt" else "Keine Duplikate gefunden")
    }

    fun convertFiles(uris: List<Uri>, playlistId: Long = -1) {
        if (uris.isEmpty()) return
        Jobs.import(a, uris, playlistId)
        toast.tryEmit("${uris.size} Datei(en) werden importiert")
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
