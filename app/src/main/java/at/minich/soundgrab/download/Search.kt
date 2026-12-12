package at.minich.soundgrab.download

import android.util.Log
import at.minich.soundgrab.App
import at.minich.soundgrab.data.Prefs
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.UUID
import kotlin.math.log10
import kotlin.math.min

enum class Source(val label: String) { YOUTUBE("YouTube"), YTMUSIC("YouTube Music"), SOUNDCLOUD("SoundCloud") }

data class SearchResult(
    val title: String,
    val artist: String,
    val url: String,
    val durationSec: Int?,
    val thumbnail: String?,
    val source: Source,
    val views: Long? = null,
    /** z. B. "Song" / "Video" bei YouTube Music */
    val kind: String? = null,
    val score: Double = 0.0,
)

/**
 * Sucht parallel auf YouTube, YouTube Music und SoundCloud und sortiert nach
 * "das ist wahrscheinlich der richtige Song" (Original-Studioversion).
 */
object SearchEngine {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0 Safari/537.36"

    suspend fun search(query: String, s: Prefs.Settings, perSource: Int = 10): List<SearchResult> = coroutineScope {
        App.instance.engineReady.await()
        val jobs = buildList {
            if (s.searchYtMusic) add(async(Dispatchers.IO) { safe { ytMusic(query) } })
            if (s.searchYoutube) add(async(Dispatchers.IO) { safe { ytdlpSearch("ytsearch$perSource:$query", Source.YOUTUBE) } })
            if (s.searchSoundcloud) add(async(Dispatchers.IO) { safe { ytdlpSearch("scsearch$perSource:$query", Source.SOUNDCLOUD) } })
        }
        // Langsame Quellen nicht abwarten: nach 45 s zählt, was da ist
        val all = jobs.map { kotlinx.coroutines.withTimeoutOrNull(45_000) { it.await() } ?: emptyList<SearchResult>().also { _ -> it.cancel() } }.flatten()
        rank(query, all)
    }

    private inline fun safe(block: () -> List<SearchResult>): List<SearchResult> = try {
        block()
    } catch (e: Exception) {
        Log.w(App.TAG, "Suche fehlgeschlagen", e); emptyList()
    }

    // ---------------- yt-dlp (YouTube / SoundCloud) ----------------
    private fun ytdlpSearch(q: String, source: Source): List<SearchResult> {
        val req = YoutubeDLRequest(q).apply {
            addOption("--flat-playlist")
            addOption("-J")
            addOption("--no-warnings")
            addOption("--socket-timeout", "15")
        }
        val resp = YoutubeDL.getInstance().execute(req, "search-" + UUID.randomUUID())
        val entries = JSONObject(resp.out).optJSONArray("entries") ?: return emptyList()
        val out = mutableListOf<SearchResult>()
        for (i in 0 until entries.length()) {
            val e = entries.getJSONObject(i)
            val title = e.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val url = e.optString("webpage_url").takeIf { it.startsWith("http") }
                ?: e.optString("url").takeIf { it.startsWith("http") } ?: continue
            val artist = when (source) {
                Source.SOUNDCLOUD -> e.optString("uploader")
                else -> e.optString("channel").ifBlank { e.optString("uploader") }
            }.let { if (it == "null") "" else it }
            out += SearchResult(
                title = title,
                artist = artist,
                url = url,
                durationSec = e.optDouble("duration").takeIf { !it.isNaN() }?.toInt(),
                thumbnail = bestThumb(e.optJSONArray("thumbnails"), source),
                source = source,
                views = e.optLong("view_count", -1).takeIf { it >= 0 },
            )
        }
        return out
    }

    private fun bestThumb(arr: JSONArray?, source: Source): String? {
        if (arr == null || arr.length() == 0) return null
        val url = arr.getJSONObject(arr.length() - 1).optString("url")
        return if (source == Source.SOUNDCLOUD) url.replace(Regex("-(mini|tiny|small|badge|t67x67|large)\\."), "-t500x500.") else url
    }

    // ---------------- YouTube Music (InnerTube) ----------------
    private fun ytMusic(q: String): List<SearchResult> {
        val body = JSONObject()
            .put("context", JSONObject().put("client", JSONObject()
                .put("clientName", "WEB_REMIX")
                .put("clientVersion", "1.20251201.01.00")
                .put("hl", "en").put("gl", "AT")))
            .put("query", q)
        val c = URL("https://music.youtube.com/youtubei/v1/search?prettyPrint=false").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Origin", "https://music.youtube.com")
        c.setRequestProperty("User-Agent", UA)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val json = JSONObject(c.inputStream.bufferedReader().readText())

        val renderers = mutableListOf<JSONObject>()
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    o.optJSONObject("musicResponsiveListItemRenderer")?.let { renderers += it; return }
                    o.keys().forEach { walk(o.opt(it)) }
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(json)

        val out = mutableListOf<SearchResult>()
        for (r in renderers) {
            val cols = r.optJSONArray("flexColumns") ?: continue
            val titleRuns = cols.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs") ?: continue
            val first = titleRuns.optJSONObject(0) ?: continue
            val videoId = first.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")
                ?: r.optJSONObject("playlistItemData")?.optString("videoId")
                ?: continue
            if (videoId.isBlank()) continue
            val sub = cols.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")
            val parts = mutableListOf<String>()
            if (sub != null) for (i in 0 until sub.length()) {
                val t = sub.getJSONObject(i).optString("text").trim()
                if (t.isNotEmpty() && t != "•" && t != "&") parts += t
            }
            val kind = parts.firstOrNull()
            if (kind != null && kind !in listOf("Song", "Video")) continue // Episoden, Profile usw. weg
            val dur = parts.lastOrNull { it.matches(Regex("\\d+:\\d{2}(:\\d{2})?")) }?.let { parseDur(it) }
            val artist = parts.getOrNull(1) ?: ""
            val thumbs = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            val thumb = thumbs?.let { it.getJSONObject(it.length() - 1).optString("url") }
                ?.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")
            out += SearchResult(
                title = first.optString("text"),
                artist = artist,
                url = "https://music.youtube.com/watch?v=$videoId",
                durationSec = dur,
                thumbnail = thumb,
                source = Source.YTMUSIC,
                kind = kind,
            )
        }
        return out
    }

    private fun parseDur(s: String): Int = s.split(":").fold(0) { acc, p -> acc * 60 + (p.toIntOrNull() ?: 0) }

    // ---------------- Ranking ----------------
    private val badWords = listOf(
        "live", "cover", "remix", "karaoke", "instrumental", "nightcore", "slowed", "reverb", "sped", "speed up",
        "8d", "bass boosted", "loop", "hour", "hours", "extended", "acoustic", "reaction", "tutorial", "lesson",
        "piano", "guitar", "drum", "mashup", "bootleg", "edit", "concert", "rehearsal", "snippet", "preview",
        "teaser", "parody", "fan made", "fanmade", "lyrics video", "1 hour", "10 hours", "with lyrics", "unplugged",
    )

    private val badRegex = badWords.map { it to Regex("\\b${Regex.escape(it)}\\b") }

    fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9äöüß ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    fun rank(query: String, results: List<SearchResult>): List<SearchResult> {
        val q = norm(query)
        val qTokens = q.split(" ").filter { it.length > 1 }.toSet()
        val seen = HashSet<String>()
        return results.mapNotNull { r ->
            val id = Regex("v=([\\w-]{11})").find(r.url)?.groupValues?.get(1) ?: r.url
            if (!seen.add(id)) return@mapNotNull null
            val title = norm(r.title)
            val artist = norm(r.artist.removeSuffix(" - Topic"))
            val hay = "$title $artist"
            var score = 0.0

            // Wie viele Suchbegriffe kommen in Titel/Künstler vor?
            val hayTokens = hay.split(" ").toSet()
            if (qTokens.isNotEmpty()) score += 50.0 * qTokens.count { it in hayTokens || hay.contains(it) && it.length > 3 } / qTokens.size
            if (artist.isNotEmpty() && qTokens.any { artist.contains(it) }) score += 10
            // Unerwünschte Varianten abwerten (außer sie stehen in der Suche)
            var bad = 0
            for ((w, rx) in badRegex) if (rx.containsMatchIn(hay) && !rx.containsMatchIn(q)) bad++
            score -= min(bad, 3) * 22.0
            // Dauer: Previews (30 s) und Mixe/Loops abwerten
            r.durationSec?.let { d ->
                when {
                    d < 60 -> score -= 45
                    d in 120..420 -> score += 10
                    d > 900 -> score -= 40
                    d > 600 -> score -= 20
                }
            }
            // Quelle: Studio-Versionen bevorzugen
            when {
                r.source == Source.YTMUSIC && r.kind == "Song" -> score += 25
                r.source == Source.YTMUSIC -> score += 8
            }
            if (r.artist.endsWith(" - Topic")) score += 20
            if (r.artist.contains("VEVO", ignoreCase = true)) score += 8
            if (title.contains("official audio")) score += 10 else if (title.contains("official")) score += 5
            r.views?.let { score += min(15.0, log10(it + 1.0) * 2) }
            r.copy(score = score)
        }.sortedByDescending { it.score }
    }

    // ---------------- Links von Diensten ohne Download (Spotify, Deezer, Apple Music) ----------------
    private val metaOnlyHosts = listOf("open.spotify.com", "spotify.link", "deezer.com", "deezer.page.link", "music.apple.com", "tidal.com", "music.amazon")

    fun isMetaOnlyLink(url: String) = metaOnlyHosts.any { url.contains(it) }

    /** Liest "Künstler – Titel" aus den OpenGraph-Tags der Seite, um danach zu suchen. */
    suspend fun queryFromLink(url: String): String? = withContext(Dispatchers.IO) {
        try {
            var u = url
            repeat(5) {
                val c = URL(u).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", UA)
                c.setRequestProperty("Accept-Language", "de,en")
                c.connectTimeout = 10_000; c.readTimeout = 15_000
                if (c.responseCode in 300..399) {
                    u = URL(URL(u), c.getHeaderField("Location")).toString(); return@repeat
                }
                val html = c.inputStream.bufferedReader().readText()
                fun og(p: String) = Regex("<meta[^>]+property=\"og:$p\"[^>]+content=\"([^\"]*)\"").find(html)?.groupValues?.get(1)
                    ?.let { android.text.Html.fromHtml(it, 0).toString() }
                val title = og("title") ?: return@withContext null
                val desc = og("description") ?: ""
                val artist = when {
                    u.contains("spotify") -> desc.split("·").firstOrNull()?.trim()
                    u.contains("apple") -> Regex("(?:by|von) (.+?)(?: on| auf|$)").find(title)?.groupValues?.get(1)
                    else -> desc.split("·", "-", "|").firstOrNull()?.trim()
                }.orEmpty()
                val cleanTitle = title
                    .replace(Regex("\\s*[-–|]\\s*(Spotify|Apple Music|Deezer|TIDAL).*$", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("\\s+(by|von) .+$", RegexOption.IGNORE_CASE), "")
                    .trim()
                return@withContext listOf(artist, cleanTitle).filter { it.isNotBlank() && it.length < 120 }.joinToString(" ")
            }
            null
        } catch (e: Exception) {
            Log.w(App.TAG, "Link konnte nicht aufgelöst werden", e); null
        }
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
}
