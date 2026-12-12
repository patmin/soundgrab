package at.minich.soundgrab.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import at.minich.soundgrab.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlayerState(
    val connected: Boolean = false,
    val currentId: Long? = null,
    val title: String = "",
    val artist: String = "",
    val cover: String? = null,
    val isPlaying: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val queue: List<QueueItem> = emptyList(),
    val queueIndex: Int = -1,
    val hasNext: Boolean = false,
    val sleepAt: Long? = null,
)

data class QueueItem(val index: Int, val id: Long, val title: String, val artist: String, val cover: String?)

/** Verbindung UI <-> PlaybackService über MediaController. */
class PlayerConnection(private val ctx: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state
    private var controller: MediaController? = null
    private var ticker: Job? = null
    private var sleepJob: Job? = null

    fun connect() {
        if (controller != null) return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            val c = future.get()
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = refresh()
            })
            refresh()
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun release() {
        controller?.release(); controller = null
    }

    private fun refresh() {
        val c = controller ?: return
        val item = c.currentMediaItem
        val md = item?.mediaMetadata
        val queue = (0 until c.mediaItemCount).map { i ->
            val m = c.getMediaItemAt(i)
            QueueItem(i, m.mediaId.toLongOrNull() ?: -1, m.mediaMetadata.title?.toString() ?: "",
                m.mediaMetadata.artist?.toString() ?: "", m.mediaMetadata.extras?.getString(PlaybackService.EXTRA_COVER))
        }
        _state.value = _state.value.copy(
            connected = true,
            currentId = item?.mediaId?.toLongOrNull(),
            title = md?.title?.toString() ?: "",
            artist = md?.artist?.toString() ?: "",
            cover = md?.extras?.getString(PlaybackService.EXTRA_COVER),
            isPlaying = c.isPlaying,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            positionMs = c.currentPosition,
            durationMs = c.duration.coerceAtLeast(0),
            queue = queue,
            queueIndex = c.currentMediaItemIndex,
            hasNext = c.hasNextMediaItem(),
        )
        if (c.isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    controller?.let { _state.value = _state.value.copy(positionMs = it.currentPosition, durationMs = it.duration.coerceAtLeast(0)) }
                    delay(500)
                }
            }
        } else if (!c.isPlaying) ticker?.cancel()
    }

    // ---------------- Steuerung ----------------
    fun play(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean? = null) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        shuffle?.let { c.shuffleModeEnabled = it }
        val start = if (shuffle == true) tracks.indices.random() else startIndex.coerceIn(tracks.indices)
        c.setMediaItems(tracks.map { it.toMediaItem() }, start, 0)
        c.prepare()
        c.play()
    }

    fun playNext(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { play(listOf(track)); return }
        c.addMediaItem(c.currentMediaItemIndex + 1, track.toMediaItem())
    }

    fun addToQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { play(listOf(track)); return }
        c.addMediaItem(track.toMediaItem())
    }

    fun toggle() = controller?.let { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }
    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.let { if (it.currentPosition > 3000) it.seekTo(0) else it.seekToPreviousMediaItem() }
    fun seekTo(ms: Long) = controller?.seekTo(ms)
    fun skipTo(index: Int) = controller?.seekTo(index, 0)
    fun removeFromQueue(index: Int) = controller?.removeMediaItem(index)
    fun toggleShuffle() = controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = controller?.let {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Sleep-Timer: Wiedergabe nach x Minuten pausieren (0 = aus). */
    fun sleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) { _state.value = _state.value.copy(sleepAt = null); return }
        val at = System.currentTimeMillis() + minutes * 60_000L
        _state.value = _state.value.copy(sleepAt = at)
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            controller?.pause()
            _state.value = _state.value.copy(sleepAt = null)
        }
    }

    /** Aktualisiert die Metadaten (z. B. neue Lautheitsmessung) – greift ab dem nächsten Titel. */
    fun isCurrent(id: Long) = _state.value.currentId == id

    companion object {
        fun Track.toMediaItem(): MediaItem {
            val extras = Bundle().apply {
                putBoolean(PlaybackService.EXTRA_NORMALIZED, normalized)
                loudness?.let { putFloat(PlaybackService.EXTRA_LUFS, it) }
                truePeak?.let { putFloat(PlaybackService.EXTRA_PEAK, it) }
                coverPath?.let { putString(PlaybackService.EXTRA_COVER, it) }
            }
            val uri = Uri.parse(this.uri)
            return MediaItem.Builder()
                .setMediaId(id.toString())
                .setUri(uri)
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(artist)
                        .setAlbumTitle(album)
                        .setArtworkUri(coverPath?.let { Uri.fromFile(File(it)) })
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .setExtras(extras)
                        .build()
                )
                .build()
        }
    }
}
