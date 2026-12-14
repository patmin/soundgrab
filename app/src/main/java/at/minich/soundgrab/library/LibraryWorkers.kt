package at.minich.soundgrab.library

import android.content.ContentUris
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import at.minich.soundgrab.App
import at.minich.soundgrab.data.Track
import at.minich.soundgrab.download.FFmpegRunner
import at.minich.soundgrab.download.Jobs
import at.minich.soundgrab.download.MediaSaver
import kotlinx.coroutines.delay
import java.io.File

/**
 * Importiert Musik in die Bibliothek – ohne Duplikate.
 * Modi: einzelne Dateien, ganzer Ordner (inkl. Unterordner), Downloads-Ordner, gesamte Gerätemusik.
 * MP3s werden direkt übernommen, alles andere (m4a, flac, wav, Videos …) wird zu MP3 konvertiert.
 */
class ImportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    private val app = ctx.applicationContext as App
    private val dao get() = app.db.dao()

    data class Cand(val uri: Uri, val name: String, val mime: String, val size: Long)

    override suspend fun doWork(): Result {
        val mode = inputData.getString(K_MODE) ?: MODE_FILES
        val playlistId = inputData.getLong(Jobs.K_PLAYLIST, -1)
        val s = app.prefs.state.value
        fg("Import", "Dateien werden gesucht …", -1)
        app.engineReady.await()

        val cands = try {
            when (mode) {
                MODE_TREE -> walkTree(Uri.parse(inputData.getString(K_TREE)))
                MODE_DOWNLOADS -> mediaStore(downloadsOnly = true)
                MODE_DEVICE -> mediaStore(downloadsOnly = false)
                else -> (inputData.getStringArray(Jobs.K_URIS) ?: emptyArray()).map { Uri.parse(it) }.map { describe(it) }
            }
        } catch (e: Exception) {
            Log.e(App.TAG, "Import: Suche fehlgeschlagen", e)
            return Result.success(workDataOf(Jobs.K_ERROR to "Ordner konnte nicht gelesen werden: ${e.message}"))
        }

        var added = 0; var dup = 0
        val errors = mutableListOf<String>()
        val dir = File(app.cacheDir, "import/$id").apply { mkdirs() }
        try {
            for ((i, c) in cands.withIndex()) {
                if (isStopped) break
                val pct = i * 100f / cands.size.coerceAtLeast(1)
                setProgress(workDataOf(Jobs.K_PROGRESS to pct, Jobs.K_LINE to "${i + 1}/${cands.size}: ${c.name}"))
                if (i % 5 == 0) fg("Import ${i + 1}/${cands.size}", c.name, pct.toInt())
                try {
                    when (importOne(c, dir, playlistId, s.normalizeOnConvert, s.targetLufs, s.mp3Quality)) {
                        Outcome.ADDED -> added++
                        Outcome.DUPLICATE -> dup++
                        Outcome.SKIPPED -> {}
                    }
                } catch (e: Exception) {
                    Log.w(App.TAG, "Import fehlgeschlagen: ${c.name}", e)
                    errors += c.name
                }
            }
        } finally {
            dir.deleteRecursively()
        }
        if (added > 0) { Jobs.analyze(app); Jobs.enrich(app) }

        val msg = buildString {
            append("$added neu")
            if (dup > 0) append(", $dup Duplikate übersprungen")
            if (cands.isEmpty()) append(" – keine Musikdateien gefunden")
        }
        val data = Data.Builder().putInt(Jobs.K_DONE, added).putString(Jobs.K_LINE, msg)
        if (errors.isNotEmpty()) data.putString(Jobs.K_ERROR, "$msg · Fehler bei: " + errors.take(5).joinToString() +
            if (errors.size > 5) " (+${errors.size - 5})" else "")
        return Result.success(data.build())
    }

    enum class Outcome { ADDED, DUPLICATE, SKIPPED }

    private suspend fun importOne(c: Cand, dir: File, playlistId: Long, normalize: Boolean, lufs: Int, quality: String): Outcome {
        if (c.size in 1 until 100_000) return Outcome.SKIPPED // Töne/Schnipsel
        val hash = Dedup.fileHash(app, c.uri)
        if (hash != null) dao.byHash(hash)?.let { addTo(playlistId, it.id); return Outcome.DUPLICATE }

        val meta = MediaSaver.readMeta(app, uri = c.uri)
        if (meta.durationMs in 1 until 30_000) { meta.coverPath?.let { File(it).delete() }; return Outcome.SKIPPED }
        val base = c.name.substringBeforeLast('.')
            .replace(Regex("^\\d{1,3}[ ._-]+"), "") // Tracknummer
            .replace('_', ' ').trim()
        val split = base.split(Regex("\\s+[-–]\\s+"), limit = 2)
        val title = meta.title?.takeIf { it.isNotBlank() } ?: if (split.size == 2) split[1] else base
        val artist = meta.artist?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: if (split.size == 2) split[0] else "Unbekannt"

        Dedup.findExisting(dao, artist, title, meta.durationMs)?.let {
            meta.coverPath?.let { p -> File(p).delete() }
            addTo(playlistId, it.id)
            return Outcome.DUPLICATE
        }

        val isMp3 = c.mime == "audio/mpeg" || c.name.endsWith(".mp3", true)
        val track = if (isMp3) {
            // MP3 bleibt, wo sie ist – Lautheit wird gemessen und bei der Wiedergabe ausgeglichen
            Track(title = title, artist = artist, album = meta.album, durationMs = meta.durationMs, uri = c.uri.toString(),
                coverPath = meta.coverPath, fileHash = hash, dupKey = Dedup.key(artist, title))
        } else {
            val input = File(dir, "in_${c.name.hashCode()}")
            app.contentResolver.openInputStream(c.uri)?.use { inp -> input.outputStream().use { inp.copyTo(it) } }
            val out = File(dir, "out.mp3")
            val r = FFmpegRunner.toMp3(app, input, out, c.mime.startsWith("audio"), normalize, lufs, quality)
            input.delete()
            if (r.exitCode != 0 || !out.exists()) { Log.w(App.TAG, r.log.takeLast(1500)); error("Konvertierung fehlgeschlagen") }
            val saved = MediaSaver.saveMp3(app, out, "$artist - $title", title, artist)
            val m2 = MediaSaver.readMeta(app, file = out)
            out.delete()
            meta.coverPath?.takeIf { m2.coverPath != null }?.let { File(it).delete() }
            Track(title = title, artist = artist, album = meta.album, durationMs = m2.durationMs.takeIf { it > 0 } ?: meta.durationMs,
                uri = saved.uri.toString(), path = saved.path, coverPath = m2.coverPath ?: meta.coverPath,
                normalized = normalize, fileHash = hash, dupKey = Dedup.key(artist, title))
        }
        val id = dao.insert(track)
        if (id <= 0) return Outcome.DUPLICATE
        addTo(playlistId, id)
        return Outcome.ADDED
    }

    private suspend fun addTo(playlistId: Long, trackId: Long) { if (playlistId > 0) dao.addToPlaylist(playlistId, trackId) }

    // ---------------- Quellen ----------------
    private val mediaExt = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "wma", "aiff", "aif", "alac",
        "mp4", "m4v", "mkv", "webm", "mov", "3gp", "avi")

    private fun isMedia(name: String, mime: String) =
        mime.startsWith("audio/") || mime.startsWith("video/") || name.substringAfterLast('.', "").lowercase() in mediaExt

    private fun describe(uri: Uri): Cand {
        var name = uri.lastPathSegment ?: "Datei"; var size = -1L
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) { name = it.getString(0) ?: name; size = it.getLong(1) }
        }
        return Cand(uri, name, app.contentResolver.getType(uri) ?: "", size)
    }

    /** Ordner rekursiv durchsuchen (Storage Access Framework). */
    private fun walkTree(tree: Uri): List<Cand> {
        val out = mutableListOf<Cand>()
        val stack = ArrayDeque<String>().apply { add(DocumentsContract.getTreeDocumentId(tree)) }
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
        )
        while (stack.isNotEmpty()) {
            val parent = stack.removeLast()
            app.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent), cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0); val name = c.getString(1) ?: continue; val mime = c.getString(2) ?: ""
                    if (name.startsWith(".")) continue
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) stack.add(docId)
                    else if (isMedia(name, mime)) out += Cand(DocumentsContract.buildDocumentUriUsingTree(tree, docId), name, mime, c.getLong(3))
                }
            }
        }
        return out
    }

    /** Downloads-Ordner bzw. alle Musik am Gerät über MediaStore. */
    private fun mediaStore(downloadsOnly: Boolean): List<Cand> {
        val out = mutableListOf<Cand>()
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val cols = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.MEDIA_TYPE)
        val (sel, args) = if (downloadsOnly) {
            "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)" to
                arrayOf("Download/%", MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString(), MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
        } else {
            "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? AND ${MediaStore.Audio.Media.IS_MUSIC} != 0 AND " +
                "(${MediaStore.Files.FileColumns.RELATIVE_PATH} IS NULL OR ${MediaStore.Files.FileColumns.RELATIVE_PATH} NOT LIKE ?)" to
                arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString(), "Music/SoundGrab/%")
        }
        app.contentResolver.query(files, cols, sel, args, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val type = c.getInt(4)
                val base = if (type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                out += Cand(ContentUris.withAppendedId(base, id), c.getString(1) ?: "Datei", c.getString(2) ?: "", c.getLong(3))
            }
        }
        return out
    }

    private suspend fun fg(title: String, text: String, progress: Int) = try {
        setForeground(ForegroundInfo(id.hashCode(), Jobs.notification(app, title, text, progress), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
    } catch (_: Exception) { }

    companion object {
        const val K_MODE = "mode"
        const val K_TREE = "tree"
        const val MODE_FILES = "files"
        const val MODE_TREE = "tree"
        const val MODE_DOWNLOADS = "downloads"
        const val MODE_DEVICE = "device"
    }
}

/**
 * Ergänzt Cover + Infos aus Deezer / iTunes / MusicBrainz und führt dabei entdeckte Duplikate zusammen.
 * Bei eigenen MP3s (Musik/SoundGrab) werden Cover und Tags auch in die Datei geschrieben.
 */
class EnrichWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private val app = ctx.applicationContext as App
    private val dao get() = app.db.dao()

    override suspend fun doWork(): Result {
        // Duplikat-Schlüssel nachtragen (auch ohne Online-Suche)
        for (t in dao.allTracks()) {
            val k = Dedup.key(t.artist, t.title)
            if (t.dupKey != k) dao.update(t.copy(dupKey = k))
        }
        val s = app.prefs.state.value
        if (!s.onlineMeta) return Result.success()
        app.engineReady.await()

        for (t0 in dao.tracksNeedingMeta()) {
            if (isStopped) break
            val t = dao.track(t0.id) ?: continue
            var upd = t.copy(metaChecked = true)
            try {
                val m = MetaLookup.lookup(t.artist, t.title, t.durationMs)
                if (m != null) {
                    val unknownArtist = t.artist.isBlank() || t.artist.equals("Unbekannt", true)
                    upd = upd.copy(
                        artist = if (unknownArtist) m.artist else t.artist,
                        title = if (unknownArtist) m.title else t.title,
                        album = t.album?.takeIf { it.isNotBlank() } ?: m.album,
                        year = t.year ?: m.year,
                        genre = t.genre ?: m.genre,
                    )
                    // Cover: fehlt es, oder ist es nur ein Video-Thumbnail eines Downloads -> offizielles Album-Cover
                    val wantCover = t.coverPath == null || (s.officialCovers && t.sourceUrl != null)
                    if (wantCover && m.coverUrl != null) {
                        MetaLookup.downloadCover(app, m.coverUrl)?.let { newCover ->
                            t.coverPath?.let { File(it).delete() }
                            upd = upd.copy(coverPath = newCover)
                        }
                    }
                    upd = upd.copy(dupKey = Dedup.key(upd.artist, upd.title))
                    if (upd.path?.contains("/Music/SoundGrab/") == true && upd != t.copy(metaChecked = true)) writeTags(upd)
                }
            } catch (e: Exception) {
                Log.w(App.TAG, "Metadaten für ${t.title} fehlgeschlagen", e)
            }
            dao.update(upd)
            // Durch korrigierte Infos entdeckte Duplikate zusammenführen
            val other = dao.byDupKey(upd.dupKey ?: "").firstOrNull { it.id != upd.id && Dedup.sameLength(it.durationMs, upd.durationMs) }
            if (other != null) {
                val (keep, drop) = if (Dedup.quality(upd) >= Dedup.quality(other)) upd to other else other to upd
                dao.mergeInto(drop, dao.track(keep.id) ?: keep)
            }
            delay(250) // höflich zu den öffentlichen APIs
        }
        return Result.success()
    }

    /** Cover + Album/Jahr/Genre in die eigene MP3 schreiben (Remux, kein Qualitätsverlust). */
    private fun writeTags(t: Track) {
        val dir = File(app.cacheDir, "tag").apply { mkdirs() }
        val inF = File(dir, "in.mp3"); val outF = File(dir, "out.mp3")
        try {
            app.contentResolver.openInputStream(Uri.parse(t.uri))?.use { i -> inF.outputStream().use { i.copyTo(it) } } ?: return
            val args = mutableListOf("-hide_banner", "-nostats", "-y", "-i", inF.absolutePath)
            val cover = t.coverPath?.let { File(it) }?.takeIf { it.exists() }
            if (cover != null) args += listOf("-i", cover.absolutePath, "-map", "0:a", "-map", "1:v", "-c:v", "mjpeg",
                "-disposition:v", "attached_pic", "-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)")
            else args += listOf("-map", "0")
            args += listOf("-c:a", "copy", "-id3v2_version", "3",
                "-metadata", "title=${t.title}", "-metadata", "artist=${t.artist}")
            t.album?.let { args += listOf("-metadata", "album=$it") }
            t.year?.let { args += listOf("-metadata", "date=$it") }
            t.genre?.let { args += listOf("-metadata", "genre=$it") }
            args += outF.absolutePath
            if (FFmpegRunner.run(app, args).exitCode == 0 && outF.length() > 0) MediaSaver.overwrite(app, Uri.parse(t.uri), outF)
        } catch (e: Exception) {
            Log.w(App.TAG, "Tags schreiben fehlgeschlagen", e)
        } finally {
            inF.delete(); outF.delete()
        }
    }
}
