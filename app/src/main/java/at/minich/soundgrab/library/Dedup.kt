package at.minich.soundgrab.library

import android.content.Context
import android.net.Uri
import at.minich.soundgrab.data.MusicDao
import at.minich.soundgrab.data.Track
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.Normalizer
import kotlin.math.abs

/**
 * "Kein Song zwei mal": erkennt Duplikate über
 *  1. identische Datei (Kurz-Hash) und
 *  2. gleichen Song (normalisierter Künstler + Titel, Dauer ±8 s).
 */
object Dedup {

    private val noise = Regex(
        "(?i)[(\\[][^)\\]]*(official|video|audio|lyrics?|visuali[sz]er|hd|hq|4k|mv|clip|remaster(ed)?|explicit|clean|radio edit|single version|album version|original mix)[^)\\]]*[)\\]]"
    )
    /** "Titel - Remastered 2015", "Titel - Radio Edit", "Titel - Single Version" … */
    private val suffix = Regex("(?i)\\s+[-–]\\s+[^-–]*\\b(remaster(ed)?|radio edit|single version|album version|mono|stereo|original mix)\\b[^-–]*$")
    private val feat = Regex("(?i)\\s*[(\\[]?\\s*\\b(feat\\.?|ft\\.?|featuring|with)\\b.*$")

    private fun base(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace("&", " and ")
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    fun cleanTitle(t: String): String = base(t.replace(noise, "").replace(feat, "").replace(suffix, ""))

    /** Hauptkünstler: "A feat. B", "A, B", "A & B", "A x B" -> "a" */
    fun mainArtist(a: String): String {
        val first = a.replace(feat, "").split(Regex("(?i)\\s*(,|;|/|&|\\bx\\b|\\band\\b|\\bund\\b|\\bvs\\.?)\\s*")).firstOrNull() ?: a
        return base(first).removePrefix("the ").trim()
    }

    fun key(artist: String?, title: String): String =
        "${mainArtist(artist.orEmpty().takeUnless { it.equals("Unbekannt", true) } ?: "")}|${cleanTitle(title)}"

    /** Kurz-Hash: Größe + erste/letzte 64 KB (schnell, auch bei vielen Dateien). */
    fun fileHash(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { fis ->
                val ch = fis.channel
                val size = ch.size()
                val md = MessageDigest.getInstance("SHA-1")
                md.update(size.toString().toByteArray())
                val buf = java.nio.ByteBuffer.allocate(65536)
                ch.position(0); ch.read(buf); buf.flip(); md.update(buf)
                if (size > 131072) { buf.clear(); ch.position(size - 65536); ch.read(buf); buf.flip(); md.update(buf) }
                md.digest().joinToString("") { "%02x".format(it) }
            }
        }
    } catch (_: Exception) { null }

    /** Liefert den vorhandenen Titel, falls es den Song schon gibt. */
    suspend fun findExisting(dao: MusicDao, artist: String?, title: String, durationMs: Long, hash: String? = null): Track? {
        if (hash != null) dao.byHash(hash)?.let { return it }
        val k = key(artist, title)
        if (k.substringAfter('|').isBlank()) return null
        return dao.byDupKey(k).firstOrNull { sameLength(it.durationMs, durationMs) }
    }

    fun sameLength(a: Long, b: Long) = a <= 0 || b <= 0 || abs(a - b) <= 8_000

    /** Welche Version behalten? Mit Cover, normalisiert, eigene MP3, länger gehört. */
    fun quality(t: Track): Int =
        (if (t.coverPath != null) 4 else 0) + (if (t.normalized) 2 else 0) +
            (if (t.path?.contains("/Music/SoundGrab/") == true) 1 else 0) + (if (t.favorite) 8 else 0)

    /** Gruppiert die Bibliothek in Duplikat-Gruppen (nur Gruppen mit > 1 Titel). */
    fun groups(all: List<Track>): List<List<Track>> {
        val out = mutableListOf<List<Track>>()
        all.groupBy { it.fileHash ?: "k:" + (it.dupKey ?: key(it.artist, it.title)) }.values.forEach { g ->
            if (g.size > 1) out += g
        }
        // zusätzlich gleiche Songs mit unterschiedlichem Hash
        val used = out.flatten().map { it.id }.toHashSet()
        all.filter { it.id !in used }.groupBy { it.dupKey ?: key(it.artist, it.title) }.values.forEach { g ->
            if (g.size < 2) return@forEach
            val clusters = mutableListOf<MutableList<Track>>()
            for (t in g.sortedBy { it.durationMs }) {
                val c = clusters.lastOrNull()
                if (c != null && sameLength(c.last().durationMs, t.durationMs)) c += t else clusters += mutableListOf(t)
            }
            clusters.filter { it.size > 1 }.forEach { out += it }
        }
        return out
    }
}
