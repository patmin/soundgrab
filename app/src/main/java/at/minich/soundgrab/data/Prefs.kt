package at.minich.soundgrab.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Einfache Einstellungen (SharedPreferences + StateFlow für die UI). */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state

    data class Settings(
        /** Beim Konvertieren auf Ziel-Lautheit normalisieren (EBU R128 / loudnorm) */
        val normalizeOnConvert: Boolean = true,
        /** Bei der Wiedergabe Gain für nicht normalisierte Titel anwenden */
        val normalizePlayback: Boolean = true,
        /** Ziel-Lautheit in LUFS (-14 = Streaming-Standard) */
        val targetLufs: Int = -14,
        /** "320K", "0" (VBR V0) oder "192K" */
        val mp3Quality: String = "320K",
        val embedCover: Boolean = true,
        /** "Künstler - Titel" aus Videotiteln erkennen, "(Official Video)" & Co entfernen */
        val cleanTitles: Boolean = true,
        /** Bei Playlist-Links gleich eine App-Playlist anlegen */
        val importSourcePlaylists: Boolean = true,
        /** Suchquellen */
        val searchYoutube: Boolean = true,
        val searchYtMusic: Boolean = true,
        val searchSoundcloud: Boolean = true,
        /** Cover + Infos aus Deezer / iTunes / MusicBrainz ergänzen */
        val onlineMeta: Boolean = true,
        /** Bei Downloads das offizielle Album-Cover statt Video-Thumbnail verwenden */
        val officialCovers: Boolean = true,
    )

    private fun read() = Settings(
        normalizeOnConvert = sp.getBoolean("normalizeOnConvert", true),
        normalizePlayback = sp.getBoolean("normalizePlayback", true),
        targetLufs = sp.getInt("targetLufs", -14),
        mp3Quality = sp.getString("mp3Quality", "320K") ?: "320K",
        embedCover = sp.getBoolean("embedCover", true),
        cleanTitles = sp.getBoolean("cleanTitles", true),
        importSourcePlaylists = sp.getBoolean("importSourcePlaylists", true),
        searchYoutube = sp.getBoolean("searchYoutube", true),
        searchYtMusic = sp.getBoolean("searchYtMusic", true),
        searchSoundcloud = sp.getBoolean("searchSoundcloud", true),
        onlineMeta = sp.getBoolean("onlineMeta", true),
        officialCovers = sp.getBoolean("officialCovers", true),
    )

    fun update(block: (Settings) -> Settings) {
        val s = block(_state.value)
        sp.edit()
            .putBoolean("normalizeOnConvert", s.normalizeOnConvert)
            .putBoolean("normalizePlayback", s.normalizePlayback)
            .putInt("targetLufs", s.targetLufs)
            .putString("mp3Quality", s.mp3Quality)
            .putBoolean("embedCover", s.embedCover)
            .putBoolean("cleanTitles", s.cleanTitles)
            .putBoolean("importSourcePlaylists", s.importSourcePlaylists)
            .putBoolean("searchYoutube", s.searchYoutube)
            .putBoolean("searchYtMusic", s.searchYtMusic)
            .putBoolean("searchSoundcloud", s.searchSoundcloud)
            .putBoolean("onlineMeta", s.onlineMeta)
            .putBoolean("officialCovers", s.officialCovers)
            .apply()
        _state.value = s
    }
}
