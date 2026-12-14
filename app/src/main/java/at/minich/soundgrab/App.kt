package at.minich.soundgrab

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import at.minich.soundgrab.data.AppDatabase
import at.minich.soundgrab.data.Prefs
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class App : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db by lazy { AppDatabase.get(this) }
    val prefs by lazy { Prefs(this) }

    /** Wird fertig, sobald yt-dlp + Python + ffmpeg entpackt sind. */
    val engineReady = CompletableDeferred<Boolean>()
    val engineStatus = MutableStateFlow("Engine wird vorbereitet …")

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannels()
        appScope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(this@App)
                FFmpeg.getInstance().init(this@App)
                engineStatus.value = "yt-dlp ${YoutubeDL.getInstance().version(this@App) ?: ""}"
                engineReady.complete(true)
                // Duplikat-Schlüssel + fehlende Cover/Infos für bestehende Titel nachtragen
                at.minich.soundgrab.download.Jobs.enrich(this@App)
                autoUpdate()
            } catch (e: Exception) {
                Log.e(TAG, "Init fehlgeschlagen", e)
                engineStatus.value = "Fehler beim Initialisieren: ${e.message}"
                engineReady.complete(false)
            }
        }
    }

    /** yt-dlp höchstens 1× pro Tag automatisch aktualisieren (Seiten ändern sich laufend). */
    private fun autoUpdate() {
        val sp = getSharedPreferences("engine", MODE_PRIVATE)
        val last = sp.getLong("lastUpdate", 0)
        if (System.currentTimeMillis() - last < 24 * 3600_000L) return
        try {
            YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel._STABLE)
            sp.edit().putLong("lastUpdate", System.currentTimeMillis()).apply()
            engineStatus.value = "yt-dlp ${YoutubeDL.getInstance().version(this) ?: ""}"
        } catch (e: Exception) {
            Log.w(TAG, "Auto-Update fehlgeschlagen", e)
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOAD, "Downloads", NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val TAG = "SoundGrab"
        const val CH_DOWNLOAD = "downloads"
        lateinit var instance: App
            private set
    }
}
