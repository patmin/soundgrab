package at.minich.soundgrab.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import at.minich.soundgrab.App
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.pow

/**
 * Lautstärke-Normalisierung bei der Wiedergabe (ReplayGain-Prinzip):
 * multipliziert PCM-Samples mit einem Gain-Faktor, mit Clipping-Schutz.
 */
@OptIn(UnstableApi::class)
class GainProcessor : BaseAudioProcessor() {
    @Volatile var gain: Float = 1f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining).order(ByteOrder.nativeOrder())
        val g = gain
        val inBuf = inputBuffer.order(ByteOrder.nativeOrder())
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            while (inBuf.remaining() >= 2) {
                val v = (inBuf.short * g).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.putShort(v.toShort())
            }
        } else {
            while (inBuf.remaining() >= 4) out.putFloat((inBuf.float * g).coerceIn(-1f, 1f))
        }
        out.flip()
    }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val gainProcessor = GainProcessor()
    private val app get() = application as App

    override fun onCreate() {
        super.onCreate()
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<AudioProcessor>(gainProcessor))
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true) // Kopfhörer ab -> Pause
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                applyGain(mediaItem)
                val id = mediaItem?.mediaId?.toLongOrNull() ?: return
                app.appScope.launch { app.db.dao().markPlayed(id) }
            }
        })

        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                // URIs kommen über requestMetadata, weil localConfiguration nicht übertragen wird
                override fun onAddMediaItems(
                    mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() }.toMutableList()
                )
            })
            .build()

        // Einstellung live übernehmen
        app.appScope.launch {
            app.prefs.state.collect { Handler(mainLooper).post { applyGain(player.currentMediaItem) } }
        }
    }

    private fun applyGain(item: MediaItem?) {
        val s = app.prefs.state.value
        val extras = item?.mediaMetadata?.extras
        if (!s.normalizePlayback || extras == null || extras.getBoolean(EXTRA_NORMALIZED) || !extras.containsKey(EXTRA_LUFS)) {
            gainProcessor.gain = 1f; return
        }
        val lufs = extras.getFloat(EXTRA_LUFS)
        val peak = extras.getFloat(EXTRA_PEAK)
        // Ziel-Lautheit erreichen, aber True-Peak nicht über -1 dBTP heben
        val gainDb = min(s.targetLufs - lufs, -1f - peak).coerceIn(-20f, 12f)
        gainProcessor.gain = 10f.pow(gainDb / 20f)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_LUFS = "lufs"
        const val EXTRA_PEAK = "peak"
        const val EXTRA_NORMALIZED = "normalized"
        const val EXTRA_COVER = "cover"
    }
}
