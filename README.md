# SoundGrab

Android-App (Kotlin, Jetpack Compose, dunkles Design im Stil großer Streaming-Apps):
Musik/Musikvideos von 1000+ Seiten laden → immer MP3 → Playlists → abspielen.

## Features
- **Suche** parallel auf YouTube Music, YouTube und SoundCloud, mit Ranking „Beste Wahl“
  (Studio-/Original-Version bevorzugt; Live, Cover, Remix, Nightcore, Slowed, Loops, 30-s-Previews werden abgewertet)
- **Links** aller yt-dlp-Seiten (SoundCloud, Bandcamp, Mixcloud, Vimeo, TikTok, Instagram, Facebook, X …),
  inkl. Playlists (werden als App-Playlist übernommen). Teilen aus anderen Apps → SoundGrab.
- **Spotify-/Deezer-/Apple-Music-Links**: Song wird erkannt und per Suche geladen
- **Immer MP3** (320 kbit/s, V0 oder 192), Cover quadratisch eingebettet, Tags aufgeräumt
- **Lautstärke-Normalisierung**: beim Konvertieren (EBU R128 loudnorm, Ziel −14 LUFS einstellbar)
  und bei der Wiedergabe für Titel vom Gerät (Lautheit wird gemessen, Gain beim Abspielen)
- **Import**: Downloads-Ordner durchsuchen, beliebigen Ordner (inkl. Unterordner) wählen, einzelne Dateien
  oder alle Gerätemusik. MP3s werden übernommen, alles andere (m4a, flac, wav, Videos …) wird zu MP3 konvertiert.
- **Kein Song zwei mal**: Duplikate werden bei Import *und* Download erkannt (identische Datei per Hash
  oder gleicher Künstler+Titel bei ähnlicher Dauer). „Duplikate suchen“ führt bestehende zusammen.
- **Cover & Infos** (Album, Jahr, Genre, Schreibweise) aus Deezer, iTunes und MusicBrainz/Cover Art Archive –
  offizielle Album-Cover statt Video-Thumbnails; bei eigenen MP3s auch in die Datei geschrieben
- **Player**: Hintergrund-Wiedergabe, Benachrichtigung/Lockscreen, Zufall, Wiederholen (alle/einen),
  Warteschlange, Als Nächstes spielen, Sleep-Timer, Lieblingssongs, Kopfhörer-ab → Pause
- **Playlists**: erstellen, umbenennen, löschen, sortieren, Songs hinzufügen/entfernen
- yt-dlp aktualisiert sich täglich selbst (Button in den Einstellungen)

Dateien landen unter `Musik/SoundGrab`.

## Build
```
./gradlew assembleRelease
```
APKs: `app/build/outputs/apk/release/` (arm64-v8a für praktisch alle aktuellen Handys, universal = alle ABIs).
Signiert mit `keystore/soundgrab.jks` (Passwort `soundgrab`) – für eigene Nutzung; Keystore aufheben, sonst gehen Updates nicht.

## Technik
yt-dlp + Python + ffmpeg + QuickJS über `io.github.junkfood02.youtubedl-android` 0.18.1,
Media3 1.11.1 (ExoPlayer + MediaSession), Room 2.8.5, WorkManager 2.12.0, Compose BOM 2026.12.00, AGP 9.5.3, Kotlin 2.5.0.
