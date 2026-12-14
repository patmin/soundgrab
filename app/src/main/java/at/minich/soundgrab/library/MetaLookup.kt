package at.minich.soundgrab.library

import android.content.Context
import android.util.Log
import at.minich.soundgrab.App
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

/**
 * Sucht Cover und Infos (Album, Jahr, Genre, korrekte Schreibweise) in öffentlichen Datenbanken:
 * Deezer → iTunes → MusicBrainz + Cover Art Archive. Kein API-Schlüssel nötig.
 */
object MetaLookup {

    private const val UA = "SoundGrab/1.0 (Android music app)"

    data class Match(
        val title: String,
        val artist: String,
        val album: String?,
        val year: Int?,
        val genre: String?,
        val coverUrl: String?,
        val durationMs: Long?,
        val score: Double,
        val source: String,
    )

    fun lookup(artist: String?, title: String, durationMs: Long): Match? {
        val a = artist?.takeUnless { it.isBlank() || it.equals("Unbekannt", true) }
        val candidates = mutableListOf<Match>()
        runCatching { candidates += deezer(a, title) }.onFailure { Log.w(App.TAG, "Deezer", it) }
        var best = pick(candidates, a, title, durationMs)
        if (best == null || best.coverUrl == null) {
            runCatching { candidates += itunes(a, title) }.onFailure { Log.w(App.TAG, "iTunes", it) }
            best = pick(candidates, a, title, durationMs)
        }
        if (best == null) {
            runCatching { candidates += musicBrainz(a, title) }.onFailure { Log.w(App.TAG, "MusicBrainz", it) }
            best = pick(candidates, a, title, durationMs)
        }
        // Genre/Jahr fehlen bei Deezer-Suchtreffern – ggf. von iTunes ergänzen
        val b = best
        if (b != null && (b.year == null || b.genre == null) && candidates.none { it.source == "iTunes" }) {
            runCatching {
                pick(itunes(b.artist, b.title), b.artist, b.title, durationMs)?.let {
                    best = b.copy(year = b.year ?: it.year, genre = b.genre ?: it.genre)
                }
            }
        }
        return best
    }

    /** Bester Treffer, nur wenn Titel/Künstler/Dauer wirklich passen. */
    private fun pick(list: List<Match>, artist: String?, title: String, durationMs: Long): Match? {
        val qTitle = Dedup.cleanTitle(title)
        val qArtist = artist?.let { Dedup.mainArtist(it) }
        return list.map { m ->
            val ts = sim(qTitle, Dedup.cleanTitle(m.title))
            val asim = qArtist?.let { sim(it, Dedup.mainArtist(m.artist)) }
            val dd = if (durationMs > 0 && m.durationMs != null && m.durationMs > 0) abs(durationMs - m.durationMs) else null
            var score = ts * 60 + (asim ?: 0.0) * 30
            if (dd != null) score += when { dd <= 3000 -> 15.0; dd <= 8000 -> 5.0; dd > 20000 -> -40.0; else -> -10.0 }
            if (m.coverUrl != null) score += 3
            val ok = ts >= 0.7 && (asim == null || asim >= 0.5) && (asim != null || (dd != null && dd <= 3000 && ts >= 0.85))
            m.copy(score = if (ok) score else -1.0)
        }.filter { it.score > 0 }.maxByOrNull { it.score }
    }

    /** Token-Ähnlichkeit 0..1 */
    private fun sim(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val x = a.split(" ").filter { it.isNotBlank() }.toSet()
        val y = b.split(" ").filter { it.isNotBlank() }.toSet()
        val inter = x.intersect(y).size.toDouble()
        val jac = inter / (x.union(y).size)
        val contain = inter / max(1, minOf(x.size, y.size))
        return max(jac, contain * 0.9)
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json")
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun deezer(artist: String?, title: String): List<Match> {
        val q = listOfNotNull(artist, Dedup.cleanTitle(title)).joinToString(" ")
        val arr = JSONObject(get("https://api.deezer.com/search?limit=8&q=${enc(q)}")).optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val t = arr.getJSONObject(i)
            val album = t.optJSONObject("album")
            Match(
                title = t.optString("title"),
                artist = t.optJSONObject("artist")?.optString("name").orEmpty(),
                album = album?.optString("title"),
                year = null, genre = null,
                coverUrl = album?.optString("cover_xl")?.takeIf { it.startsWith("http") },
                durationMs = t.optLong("duration") * 1000,
                score = 0.0, source = "Deezer",
            )
        }
    }

    private fun itunes(artist: String?, title: String): List<Match> {
        val q = listOfNotNull(artist, Dedup.cleanTitle(title)).joinToString(" ")
        val arr = JSONObject(get("https://itunes.apple.com/search?entity=song&limit=8&term=${enc(q)}")).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val t = arr.getJSONObject(i)
            Match(
                title = t.optString("trackName"),
                artist = t.optString("artistName"),
                album = t.optString("collectionName").takeIf { it.isNotBlank() },
                year = t.optString("releaseDate").take(4).toIntOrNull(),
                genre = t.optString("primaryGenreName").takeIf { it.isNotBlank() },
                coverUrl = t.optString("artworkUrl100").takeIf { it.startsWith("http") }?.replace("100x100bb", "1000x1000bb"),
                durationMs = t.optLong("trackTimeMillis"),
                score = 0.0, source = "iTunes",
            )
        }
    }

    private fun musicBrainz(artist: String?, title: String): List<Match> {
        val q = buildString {
            append("recording:\"").append(Dedup.cleanTitle(title).replace("\"", "")).append('"')
            if (artist != null) append(" AND artist:\"").append(artist.replace("\"", "")).append('"')
        }
        Thread.sleep(1100) // MusicBrainz erlaubt 1 Anfrage/Sekunde
        val arr = JSONObject(get("https://musicbrainz.org/ws/2/recording?limit=5&fmt=json&query=${enc(q)}"))
            .optJSONArray("recordings") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val r = arr.getJSONObject(i)
            val rel = r.optJSONArray("releases")?.optJSONObject(0)
            val rg = rel?.optJSONObject("release-group")?.optString("id")
            Match(
                title = r.optString("title"),
                artist = r.optJSONArray("artist-credit")?.optJSONObject(0)?.optString("name").orEmpty(),
                album = rel?.optString("title"),
                year = (rel?.optString("date") ?: r.optString("first-release-date")).take(4).toIntOrNull(),
                genre = null,
                coverUrl = rg?.let { "https://coverartarchive.org/release-group/$it/front-500" },
                durationMs = r.optLong("length").takeIf { it > 0 },
                score = 0.0, source = "MusicBrainz",
            )
        }
    }

    /** Lädt das Cover herunter (null, wenn nicht vorhanden). */
    fun downloadCover(ctx: Context, url: String): String? = try {
        var u = url
        var bytes: ByteArray? = null
        repeat(4) {
            if (bytes != null) return@repeat
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", UA)
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            when (c.responseCode) {
                in 300..399 -> u = URL(URL(u), c.getHeaderField("Location")).toString()
                200 -> bytes = c.inputStream.use { it.readBytes() }
                else -> return null
            }
        }
        bytes?.takeIf { it.size > 1000 }?.let { b ->
            val dir = File(ctx.filesDir, "covers").apply { mkdirs() }
            File(dir, UUID.randomUUID().toString() + ".jpg").also { it.writeBytes(b) }.absolutePath
        }
    } catch (e: Exception) {
        Log.w(App.TAG, "Cover-Download fehlgeschlagen", e); null
    }
}
