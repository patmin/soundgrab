package at.minich.soundgrab.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "track", indices = [Index(value = ["uri"], unique = true), Index("dupKey"), Index("fileHash")])
data class Track(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0,
    /** content:// URI (MediaStore) der MP3 */
    val uri: String,
    /** Dateisystempfad (falls bekannt) – für ffmpeg-Analyse */
    val path: String? = null,
    val coverPath: String? = null,
    val sourceUrl: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val favorite: Boolean = false,
    /** true = beim Konvertieren bereits auf Ziel-Lautheit normalisiert */
    val normalized: Boolean = false,
    /** Gemessene integrierte Lautheit (LUFS), null = noch nicht analysiert */
    val loudness: Float? = null,
    /** Gemessener True-Peak (dBTP) */
    val truePeak: Float? = null,
    val playCount: Int = 0,
    val lastPlayed: Long = 0,
    /** Normalisierter Schlüssel "künstler|titel" zur Duplikat-Erkennung */
    val dupKey: String? = null,
    /** Kurz-Hash der Datei (Größe + Anfang + Ende) – erkennt identische Dateien */
    val fileHash: String? = null,
    val year: Int? = null,
    val genre: String? = null,
    /** Online-Datenbanken (Deezer/iTunes/MusicBrainz) bereits abgefragt */
    val metaChecked: Boolean = false,
)

@Entity(tableName = "playlist")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_track",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(Playlist::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Track::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("trackId")],
)
data class PlaylistTrack(
    val playlistId: Long,
    val trackId: Long,
    val position: Int,
)

data class PlaylistInfo(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "count") val count: Int,
    @ColumnInfo(name = "cover") val cover: String?,
)

@Dao
interface MusicDao {
    @Query("SELECT * FROM track ORDER BY addedAt DESC")
    fun tracks(): Flow<List<Track>>

    @Query("SELECT * FROM track WHERE favorite = 1 ORDER BY title COLLATE NOCASE")
    fun favorites(): Flow<List<Track>>

    @Query("SELECT * FROM track WHERE lastPlayed > 0 ORDER BY lastPlayed DESC LIMIT 20")
    fun recentlyPlayed(): Flow<List<Track>>

    @Query("SELECT * FROM track WHERE id = :id")
    suspend fun track(id: Long): Track?

    @Query("SELECT * FROM track WHERE id IN (:ids)")
    suspend fun tracksByIds(ids: List<Long>): List<Track>

    @Query("SELECT uri FROM track")
    suspend fun allUris(): List<String>

    @Query("SELECT * FROM track")
    suspend fun allTracks(): List<Track>

    @Query("SELECT * FROM track WHERE dupKey = :key")
    suspend fun byDupKey(key: String): List<Track>

    @Query("SELECT * FROM track WHERE fileHash = :hash LIMIT 1")
    suspend fun byHash(hash: String): Track?

    @Query("SELECT * FROM track WHERE metaChecked = 0")
    suspend fun tracksNeedingMeta(): List<Track>

    @Query("UPDATE track SET metaChecked = 0 WHERE id = :id")
    suspend fun resetMetaChecked(id: Long)

    @Query("UPDATE track SET metaChecked = 0")
    suspend fun resetMetaChecked()

    @Query("UPDATE OR IGNORE playlist_track SET trackId = :keep WHERE trackId = :drop")
    suspend fun movePlaylistRefs(drop: Long, keep: Long)

    /** Duplikat [drop] in [keep] zusammenführen (Playlists, Favorit, Wiedergaben) und entfernen. */
    @Transaction
    suspend fun mergeInto(drop: Track, keep: Track) {
        movePlaylistRefs(drop.id, keep.id)
        update(keep.copy(
            favorite = keep.favorite || drop.favorite,
            playCount = keep.playCount + drop.playCount,
            lastPlayed = maxOf(keep.lastPlayed, drop.lastPlayed),
        ))
        deleteTrack(drop.id)
    }

    @Query("SELECT * FROM track WHERE normalized = 0 AND loudness IS NULL")
    suspend fun tracksNeedingAnalysis(): List<Track>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(track: Track): Long

    @Update
    suspend fun update(track: Track)

    @Query("DELETE FROM track WHERE id = :id")
    suspend fun deleteTrack(id: Long)

    @Query("UPDATE track SET favorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: Long, fav: Boolean)

    @Query("UPDATE track SET loudness = :lufs, truePeak = :peak WHERE id = :id")
    suspend fun setLoudness(id: Long, lufs: Float, peak: Float)

    @Query("UPDATE track SET playCount = playCount + 1, lastPlayed = :ts WHERE id = :id")
    suspend fun markPlayed(id: Long, ts: Long = System.currentTimeMillis())

    // ---------- Playlists ----------
    @Query(
        """
        SELECT p.id, p.name, COUNT(pt.trackId) AS count,
          (SELECT t.coverPath FROM playlist_track pt2 JOIN track t ON t.id = pt2.trackId
           WHERE pt2.playlistId = p.id AND t.coverPath IS NOT NULL ORDER BY pt2.position LIMIT 1) AS cover
        FROM playlist p LEFT JOIN playlist_track pt ON pt.playlistId = p.id
        GROUP BY p.id ORDER BY p.name COLLATE NOCASE
        """
    )
    fun playlists(): Flow<List<PlaylistInfo>>

    @Query("SELECT * FROM playlist WHERE id = :id")
    fun playlist(id: Long): Flow<Playlist?>

    @Query("SELECT * FROM playlist WHERE name = :name LIMIT 1")
    suspend fun playlistByName(name: String): Playlist?

    @Query(
        """SELECT t.* FROM track t JOIN playlist_track pt ON t.id = pt.trackId
           WHERE pt.playlistId = :pid ORDER BY pt.position"""
    )
    fun playlistTracks(pid: Long): Flow<List<Track>>

    @Query("SELECT trackId FROM playlist_track WHERE playlistId = :pid ORDER BY position")
    suspend fun playlistTrackIds(pid: Long): List<Long>

    @Insert
    suspend fun insertPlaylist(p: Playlist): Long

    @Query("UPDATE playlist SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlist WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_track WHERE playlistId = :pid")
    suspend fun maxPosition(pid: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrack(pt: PlaylistTrack): Long

    @Query("DELETE FROM playlist_track WHERE playlistId = :pid AND trackId = :tid")
    suspend fun removeFromPlaylist(pid: Long, tid: Long)

    @Query("DELETE FROM playlist_track WHERE playlistId = :pid")
    suspend fun clearPlaylist(pid: Long)

    @Transaction
    suspend fun addToPlaylist(pid: Long, tid: Long) {
        insertPlaylistTrack(PlaylistTrack(pid, tid, maxPosition(pid) + 1))
    }

    @Transaction
    suspend fun reorder(pid: Long, orderedIds: List<Long>) {
        clearPlaylist(pid)
        orderedIds.forEachIndexed { i, tid -> insertPlaylistTrack(PlaylistTrack(pid, tid, i)) }
    }
}

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE track ADD COLUMN dupKey TEXT")
        db.execSQL("ALTER TABLE track ADD COLUMN fileHash TEXT")
        db.execSQL("ALTER TABLE track ADD COLUMN year INTEGER")
        db.execSQL("ALTER TABLE track ADD COLUMN genre TEXT")
        db.execSQL("ALTER TABLE track ADD COLUMN metaChecked INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_track_dupKey ON track(dupKey)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_track_fileHash ON track(fileHash)")
    }
}

@Database(entities = [Track::class, Playlist::class, PlaylistTrack::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): MusicDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(ctx: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, "soundgrab.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { instance = it }
        }
    }
}
