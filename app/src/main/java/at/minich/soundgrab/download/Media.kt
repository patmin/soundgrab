package at.minich.soundgrab.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlin.concurrent.thread

/** Direkter Aufruf des mitgelieferten ffmpeg-Binaries (für Import + Lautheitsanalyse). */
object FFmpegRunner {

    data class Result(val exitCode: Int, val log: String)

    fun run(ctx: Context, args: List<String>, stdin: InputStream? = null): Result {
        val packages = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val pb = ProcessBuilder(listOf(bin.absolutePath) + args)
        pb.environment()["LD_LIBRARY_PATH"] =
            "${packages.absolutePath}/python/usr/lib:${packages.absolutePath}/ffmpeg/usr/lib"
        pb.redirectErrorStream(true)
        val p = pb.start()
        val feeder = if (stdin != null) thread {
            try {
                p.outputStream.use { out -> stdin.use { it.copyTo(out) } }
            } catch (_: Exception) { /* ffmpeg hat evtl. früher beendet */ }
        } else {
            p.outputStream.close(); null
        }
        val log = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        feeder?.join(2000)
        return Result(code, log)
    }

    data class Loudness(val lufs: Float, val truePeak: Float)

    /** Misst integrierte Lautheit (EBU R128) über loudnorm im Analyse-Modus. */
    fun measure(ctx: Context, input: InputStream): Loudness? {
        val r = run(
            ctx,
            listOf("-hide_banner", "-nostats", "-i", "pipe:0", "-vn",
                "-af", "loudnorm=I=-14:TP=-1.5:LRA=11:print_format=json", "-f", "null", "-"),
            input
        )
        val i = Regex("\"input_i\"\\s*:\\s*\"(-?[0-9.]+|-inf)\"").find(r.log)?.groupValues?.get(1)
        val tp = Regex("\"input_tp\"\\s*:\\s*\"(-?[0-9.]+|-inf)\"").find(r.log)?.groupValues?.get(1)
        val lufs = i?.toFloatOrNull() ?: return null
        return Loudness(lufs, tp?.toFloatOrNull() ?: 0f)
    }

    /**
     * Beliebige Audio-/Videodatei -> MP3 (optional normalisiert).
     * Bei reinen Audiodateien bleibt ein eingebettetes Cover erhalten.
     */
    fun toMp3(ctx: Context, input: File, output: File, isAudio: Boolean, normalize: Boolean, lufs: Int, quality: String): Result {
        val args = mutableListOf("-hide_banner", "-nostats", "-y", "-i", input.absolutePath, "-map", "0:a:0")
        if (isAudio) args += listOf("-map", "0:v?", "-c:v", "copy", "-disposition:v", "attached_pic") else args += "-vn"
        args += listOf("-map_metadata", "0")
        if (normalize) args += listOf("-af", "loudnorm=I=$lufs:TP=-1.5:LRA=11")
        args += listOf("-ar", "44100", "-c:a", "libmp3lame")
        args += if (quality == "0") listOf("-q:a", "0") else listOf("-b:a", quality.lowercase())
        args += listOf("-id3v2_version", "3", output.absolutePath)
        return run(ctx, args)
    }

    /** Titel/Künstler-Tags setzen, ohne neu zu encodieren. */
    fun retag(ctx: Context, input: File, output: File, title: String, artist: String): Result = run(
        ctx, listOf("-hide_banner", "-nostats", "-y", "-i", input.absolutePath, "-map", "0", "-c", "copy",
            "-id3v2_version", "3", "-metadata", "title=$title", "-metadata", "artist=$artist", output.absolutePath)
    )

    /** Bereits vorhandene MP3 nachträglich normalisieren (Neu-Encodierung). */
    fun normalizeMp3(ctx: Context, input: File, output: File, lufs: Int, quality: String): Result =
        toMp3(ctx, input, output, isAudio = true, normalize = true, lufs = lufs, quality = quality)
}

/** Speichert MP3s öffentlich unter Musik/SoundGrab und liest Metadaten/Cover. */
object MediaSaver {

    data class Saved(val uri: Uri, val path: String?)

    fun saveMp3(ctx: Context, file: File, displayName: String, title: String, artist: String): Saved {
        val cr = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, safeName(displayName) + ".mp3")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/SoundGrab")
            put(MediaStore.Audio.Media.TITLE, title)
            put(MediaStore.Audio.Media.ARTIST, artist)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = cr.insert(collection, values) ?: error("MediaStore-Eintrag konnte nicht angelegt werden")
        try {
            cr.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            cr.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            cr.delete(uri, null, null)
            throw e
        }
        var path: String? = null
        cr.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use {
            if (it.moveToFirst()) path = it.getString(0)
        }
        return Saved(uri, path)
    }

    /** Ersetzt den Inhalt einer bestehenden MediaStore-Datei (z. B. nach Normalisierung). */
    fun overwrite(ctx: Context, uri: Uri, file: File) {
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    data class Meta(val title: String?, val artist: String?, val album: String?, val durationMs: Long, val coverPath: String?)

    fun readMeta(ctx: Context, file: File? = null, uri: Uri? = null): Meta {
        val r = MediaMetadataRetriever()
        try {
            if (file != null) r.setDataSource(file.absolutePath) else r.setDataSource(ctx, uri)
            val pic = r.embeddedPicture
            val cover = pic?.let { saveCover(ctx, it) }
            return Meta(
                title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                coverPath = cover,
            )
        } catch (_: Exception) {
            return Meta(null, null, null, 0, null)
        } finally {
            r.release()
        }
    }

    private fun saveCover(ctx: Context, bytes: ByteArray): String {
        val dir = File(ctx.filesDir, "covers").apply { mkdirs() }
        val f = File(dir, UUID.randomUUID().toString() + ".jpg")
        f.writeBytes(bytes)
        return f.absolutePath
    }

    fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(150).ifBlank { "track" }
}
