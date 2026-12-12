package at.minich.soundgrab.download

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import at.minich.soundgrab.App
import at.minich.soundgrab.R
import at.minich.soundgrab.data.Track
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.util.UUID

object Jobs {
    const val TAG_DOWNLOAD = "download"
    const val TAG_IMPORT = "import"
    const val K_URL = "url"
    const val K_TITLE = "title"
    const val K_ARTIST = "artist"
    const val K_PLAYLIST = "playlistId"
    const val K_PROGRESS = "progress"
    const val K_LINE = "line"
    const val K_ERROR = "error"
    const val K_DONE = "done"
    const val K_URIS = "uris"

    /** Downloads laufen nacheinander (eine Warteschlange). */
    fun download(ctx: Context, url: String, title: String?, playlistId: Long = -1, artistHint: String? = null) {
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(K_URL to url, K_TITLE to (title ?: url), K_PLAYLIST to playlistId, K_ARTIST to artistHint))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(TAG_DOWNLOAD)
            .addTag("title:" + (title ?: url))
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("queue", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun import(ctx: Context, uris: List<Uri>, playlistId: Long = -1) {
        val req = OneTimeWorkRequestBuilder<ImportWorker>()
            .setInputData(workDataOf(K_URIS to uris.map { it.toString() }.toTypedArray(), K_PLAYLIST to playlistId,
                K_TITLE to "${uris.size} Datei(en) konvertieren"))
            .addTag(TAG_IMPORT)
            .addTag("title:${uris.size} Datei(en) konvertieren")
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("queue", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun analyze(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<AnalyzeWorker>().build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("analyze", ExistingWorkPolicy.KEEP, req)
    }

    fun notification(ctx: Context, title: String, text: String, progress: Int) =
        NotificationCompat.Builder(ctx, App.CH_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress.coerceIn(0, 100), progress < 0)
            .build()
}

/** Ermittelt Titel + Künstler aus Quell-Metadaten bzw. "Künstler - Titel"-Videotiteln. */
object TitleParser {
    private val noise = Regex(
        "(?i)\\s*[(\\[][^)\\]]*(official|video|audio|lyrics?|visuali[sz]er|hd|hq|4k|mv|clip|musikvideo)[^)\\]]*[)\\]]"
    )

    fun resolve(rawTitle: String, artistField: String?, uploader: String?, clean: Boolean, hint: String? = null): Pair<String, String> {
        val t = if (clean) rawTitle.replace(noise, "").trim() else rawTitle
        val up = uploader?.removeSuffix(" - Topic")?.removeSuffix("VEVO")?.removeSuffix("Official")?.trim()
        if (artistField != null) return t to artistField
        if (clean) {
            val parts = t.split(Regex("\\s+[-–—]\\s+"), limit = 2)
            if (parts.size == 2 && parts.all { it.isNotBlank() }) {
                val (a, b) = parts
                // Reihenfolge prüfen: steht der Uploader rechts ("Titel - Künstler")?
                val rightIsArtist = listOfNotNull(up, hint).any { similar(b, it) && !similar(a, it) }
                return if (rightIsArtist) a.trim() to b.trim() else b.trim() to a.trim()
            }
        }
        return t to (up ?: "Unbekannt")
    }

    private fun similar(a: String, b: String): Boolean {
        val x = SearchEngine.norm(a).replace(" ", ""); val y = SearchEngine.norm(b).replace(" ", "")
        return x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x))
    }
}

/** Lädt eine URL (Video, Song oder ganze Playlist) und konvertiert nach MP3. */
class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    private val app = ctx.applicationContext as App
    private val notifId = id.hashCode()

    override suspend fun doWork(): Result {
        val url = inputData.getString(Jobs.K_URL) ?: return Result.success()
        val label = inputData.getString(Jobs.K_TITLE) ?: url
        val playlistId = inputData.getLong(Jobs.K_PLAYLIST, -1)
        val settings = app.prefs.state.value

        setForeground(fg(label, "Vorbereiten …", -1))
        if (!app.engineReady.await()) return fail("Download-Engine konnte nicht gestartet werden")

        val jobDir = File(app.cacheDir, "dl/$id").apply { deleteRecursively(); mkdirs() }
        val listFile = File(jobDir, "_done.txt")
        val processId = id.toString()
        currentCoroutineContext().job.invokeOnCompletion { if (it != null) YoutubeDL.getInstance().destroyProcessById(processId) }

        try {
            var normalizedByYtdlp = settings.normalizeOnConvert
            var resp = runYtdlp(url, jobDir, listFile, processId, label, withLoudnorm = settings.normalizeOnConvert)
            // Quelle war schon MP3 -> yt-dlp kopiert nur, Filter geht dann nicht. Ohne Filter neu, danach selbst normalisieren.
            if (listFile.readLinesSafe().isEmpty() && settings.normalizeOnConvert &&
                (resp.second.contains("streamcopy", true) || resp.second.contains("Filtering", true))
            ) {
                jobDir.listFiles()?.forEach { if (it != listFile) it.deleteRecursively() }
                normalizedByYtdlp = false
                resp = runYtdlp(url, jobDir, listFile, processId, label, withLoudnorm = false)
            }

            val lines = listFile.readLinesSafe()
            if (lines.isEmpty()) return fail(cleanError(resp.second))

            var count = 0
            for ((i, line) in lines.withIndex()) {
                val f = line.split('\t')
                var file = File(f.getOrNull(0) ?: continue)
                if (!file.exists()) continue
                setProgress(workDataOf(Jobs.K_PROGRESS to 100f, Jobs.K_LINE to "Speichern ${i + 1}/${lines.size}"))

                var normalized = normalizedByYtdlp
                if (settings.normalizeOnConvert && !normalizedByYtdlp) {
                    val out = File(jobDir, "norm_${i}.mp3")
                    if (FFmpegRunner.normalizeMp3(app, file, out, settings.targetLufs, settings.mp3Quality).exitCode == 0) {
                        file = out; normalized = true
                    }
                }

                fun field(n: Int) = f.getOrNull(n)?.trim()?.takeIf { it.isNotBlank() && it != "NA" }
                val (title, artist) = TitleParser.resolve(
                    rawTitle = field(1) ?: file.nameWithoutExtension,
                    artistField = field(2),
                    uploader = field(3),
                    clean = settings.cleanTitles,
                    hint = inputData.getString(Jobs.K_ARTIST),
                )
                val sourcePlaylist = field(4)
                val webUrl = field(5)
                // Saubere Tags in die MP3 schreiben (nur Remux, kein Qualitätsverlust)
                File(jobDir, "tag_$i.mp3").let { tagged ->
                    if (FFmpegRunner.retag(app, file, tagged, title, artist).exitCode == 0 && tagged.length() > 0) {
                        file.delete(); file = tagged
                    }
                }

                val meta = MediaSaver.readMeta(app, file = file)
                val saved = MediaSaver.saveMp3(app, file, "$artist - $title", title, artist)
                val trackId = app.db.dao().insert(
                    Track(
                        title = title, artist = artist, album = meta.album,
                        durationMs = meta.durationMs, uri = saved.uri.toString(), path = saved.path,
                        coverPath = meta.coverPath, sourceUrl = webUrl, normalized = normalized,
                    )
                )
                if (trackId > 0) {
                    count++
                    if (playlistId > 0) app.db.dao().addToPlaylist(playlistId, trackId)
                    if (sourcePlaylist != null && settings.importSourcePlaylists && lines.size > 1) {
                        val pid = app.db.dao().playlistByName(sourcePlaylist)?.id
                            ?: app.db.dao().insertPlaylist(at.minich.soundgrab.data.Playlist(name = sourcePlaylist))
                        app.db.dao().addToPlaylist(pid, trackId)
                    }
                }
                file.delete()
            }
            if (!settings.normalizeOnConvert) Jobs.analyze(app)
            return Result.success(workDataOf(Jobs.K_DONE to count, Jobs.K_TITLE to label))
        } catch (e: YoutubeDL.CanceledException) {
            return fail("Abgebrochen")
        } catch (e: Exception) {
            Log.e(App.TAG, "Download fehlgeschlagen", e)
            return fail(cleanError(e.message ?: e.toString()))
        } finally {
            jobDir.deleteRecursively()
        }
    }

    /** @return (exitCode, stdout+stderr) */
    private suspend fun runYtdlp(
        url: String, dir: File, listFile: File, processId: String, label: String, withLoudnorm: Boolean,
    ): Pair<Int, String> {
        val s = app.prefs.state.value
        val req = YoutubeDLRequest(url).apply {
            addOption("-f", "bestaudio/best")
            addOption("-x")
            addOption("--audio-format", "mp3")
            addOption("--audio-quality", s.mp3Quality)
            addOption("-o", "${dir.absolutePath}/%(title).100B [%(id)s].%(ext)s")
            addOption("--yes-playlist")
            addOption("--ignore-errors")
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--embed-metadata")
            if (s.cleanTitles) {
                addCommands(listOf("--replace-in-metadata", "title,track",
                    "(?i)\\s*[(\\[][^)\\]]*(official|video|audio|lyrics?|visuali[sz]er|hd|4k|mv|clip|musikvideo)[^)\\]]*[)\\]]", ""))
                addCommands(listOf("--replace-in-metadata", "uploader,channel", " - Topic$", ""))
            }
            if (s.embedCover) {
                addOption("--embed-thumbnail")
                addOption("--convert-thumbnails", "jpg")
                addCommands(listOf("--ppa", "ThumbnailsConvertor+FFmpeg_o:-c:v mjpeg -vf crop=\"'if(gt(ih,iw),iw,ih)':'if(gt(iw,ih),ih,iw)'\""))
            }
            if (withLoudnorm) {
                addCommands(listOf("--ppa", "ExtractAudio:-af loudnorm=I=${s.targetLufs}:TP=-1.5:LRA=11 -ar 44100"))
            }
            addCommands(listOf("--print-to-file",
                "after_move:%(filepath)s\t%(track,title)s\t%(artist,creator|)s\t%(uploader,channel|)s\t%(playlist_title|)s\t%(webpage_url)s",
                listFile.absolutePath))
        }
        var lastNotif = 0L
        return runInterruptible(Dispatchers.IO) {
            try {
                val r = YoutubeDL.getInstance().execute(req, processId) { progress, _, line ->
                    setProgressAsync(workDataOf(Jobs.K_PROGRESS to progress, Jobs.K_LINE to line))
                    val now = System.currentTimeMillis()
                    if (now - lastNotif > 1000) {
                        lastNotif = now
                        setForegroundAsync(fg(label, line.take(80), progress.toInt()))
                    }
                }
                r.exitCode to (r.out + "\n" + r.err)
            } catch (e: com.yausername.youtubedl_android.YoutubeDLException) {
                // Bei --ignore-errors kann der Exit-Code != 0 sein, obwohl Dateien fertig sind
                1 to (e.message ?: "")
            }
        }
    }

    private fun File.readLinesSafe() = if (exists()) readLines().filter { it.isNotBlank() } else emptyList()

    private fun cleanError(msg: String): String {
        val err = msg.lines().lastOrNull { it.contains("ERROR") } ?: msg.lines().lastOrNull { it.isNotBlank() } ?: msg
        return err.replace(Regex("^.*?ERROR:\\s*"), "").take(300)
    }

    private fun fail(msg: String) = Result.success(workDataOf(Jobs.K_ERROR to msg))

    private fun fg(title: String, text: String, progress: Int) = ForegroundInfo(
        notifId, Jobs.notification(app, title, text, progress), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    )
}

/** Lokale Audio-/Videodateien (vom Handy) nach MP3 konvertieren + normalisieren. */
class ImportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private val app = ctx.applicationContext as App

    override suspend fun doWork(): Result {
        val uris = inputData.getStringArray(Jobs.K_URIS)?.map { Uri.parse(it) } ?: return Result.success()
        val playlistId = inputData.getLong(Jobs.K_PLAYLIST, -1)
        val s = app.prefs.state.value
        setForeground(ForegroundInfo(id.hashCode(), Jobs.notification(app, "Konvertieren", "Vorbereiten …", -1),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        if (!app.engineReady.await()) return Result.success(workDataOf(Jobs.K_ERROR to "ffmpeg nicht verfügbar"))
        val dir = File(app.cacheDir, "import/$id").apply { mkdirs() }
        var ok = 0
        val errors = mutableListOf<String>()
        try {
            for ((i, uri) in uris.withIndex()) {
                val name = queryName(uri) ?: "Datei ${i + 1}"
                setProgress(workDataOf(Jobs.K_PROGRESS to i * 100f / uris.size, Jobs.K_LINE to "Konvertiere $name"))
                setForeground(ForegroundInfo(id.hashCode(), Jobs.notification(app, "Konvertieren ${i + 1}/${uris.size}", name, i * 100 / uris.size),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
                val input = File(dir, "in_${UUID.randomUUID()}")
                app.contentResolver.openInputStream(uri)?.use { inp -> input.outputStream().use { inp.copyTo(it) } }
                val mime = app.contentResolver.getType(uri) ?: ""
                val out = File(dir, "out_$i.mp3")
                val r = FFmpegRunner.toMp3(app, input, out, mime.startsWith("audio"), s.normalizeOnConvert, s.targetLufs, s.mp3Quality)
                input.delete()
                if (r.exitCode != 0 || !out.exists()) {
                    errors += name; Log.w(App.TAG, r.log.takeLast(2000)); continue
                }
                val meta = MediaSaver.readMeta(app, file = out)
                val base = name.substringBeforeLast('.')
                val (guessArtist, guessTitle) = base.split(" - ", limit = 2).let {
                    if (it.size == 2) it[0].trim() to it[1].trim() else null to base
                }
                val title = meta.title?.takeIf { it.isNotBlank() } ?: guessTitle
                val artist = meta.artist?.takeIf { it.isNotBlank() } ?: guessArtist ?: "Unbekannt"
                val saved = MediaSaver.saveMp3(app, out, "$artist - $title", title, artist)
                val tid = app.db.dao().insert(Track(
                    title = title, artist = artist, album = meta.album, durationMs = meta.durationMs,
                    uri = saved.uri.toString(), path = saved.path, coverPath = meta.coverPath, normalized = s.normalizeOnConvert,
                ))
                if (tid > 0) { ok++; if (playlistId > 0) app.db.dao().addToPlaylist(playlistId, tid) }
                out.delete()
            }
        } finally {
            dir.deleteRecursively()
        }
        if (!s.normalizeOnConvert) Jobs.analyze(app)
        val data = Data.Builder().putInt(Jobs.K_DONE, ok).putString(Jobs.K_TITLE, inputData.getString(Jobs.K_TITLE))
        if (errors.isNotEmpty()) data.putString(Jobs.K_ERROR, "Fehlgeschlagen: " + errors.joinToString())
        return Result.success(data.build())
    }

    private fun queryName(uri: Uri): String? =
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
}

/** Misst die Lautheit nicht normalisierter Titel (z. B. vom Gerät übernommen) für die Wiedergabe-Normalisierung. */
class AnalyzeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private val app = ctx.applicationContext as App

    override suspend fun doWork(): Result {
        if (!app.engineReady.await()) return Result.success()
        for (t in app.db.dao().tracksNeedingAnalysis()) {
            if (isStopped) break
            try {
                val stream = app.contentResolver.openInputStream(Uri.parse(t.uri)) ?: continue
                val l = FFmpegRunner.measure(app, stream) ?: continue
                app.db.dao().setLoudness(t.id, l.lufs, l.truePeak)
            } catch (e: Exception) {
                Log.w(App.TAG, "Analyse fehlgeschlagen: ${t.title}", e)
            }
        }
        return Result.success()
    }
}
