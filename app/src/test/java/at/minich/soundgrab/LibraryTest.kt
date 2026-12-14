package at.minich.soundgrab

import at.minich.soundgrab.library.Dedup
import at.minich.soundgrab.library.MetaLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {

    @Test fun gleicheSongsGleicherSchluessel() {
        val k = Dedup.key("Avicii", "Levels")
        assertEquals(k, Dedup.key("AVICII", "Levels (Radio Edit)"))
        assertEquals(k, Dedup.key("Avicii", "Levels [Official Video]"))
        assertEquals(k, Dedup.key("Avicii feat. Etta James", "Levels"))
        assertEquals(Dedup.key("Daft Punk", "Get Lucky"), Dedup.key("Daft Punk, Pharrell Williams", "Get Lucky (feat. Pharrell Williams & Nile Rodgers)"))
        assertEquals(Dedup.key("The Beatles", "Hey Jude"), Dedup.key("Beatles", "Hey Jude - Remastered 2015"))
        assertEquals(Dedup.key("Beyoncé", "Halo"), Dedup.key("Beyonce", "Halo"))
        println(k)
    }

    @Test fun verschiedeneVersionenBleibenGetrennt() {
        assertNotEquals(Dedup.key("Avicii", "Levels"), Dedup.key("Avicii", "Levels (Skrillex Remix)"))
        assertNotEquals(Dedup.key("Avicii", "Levels"), Dedup.key("Avicii", "Wake Me Up"))
        assertNotEquals(Dedup.key("Nirvana", "Smells Like Teen Spirit"), Dedup.key("Nirvana", "Smells Like Teen Spirit (Live)"))
        assertTrue(Dedup.sameLength(200_000, 205_000))
        assertTrue(!Dedup.sameLength(200_000, 340_000))
    }

    @Test fun onlineInfosUndCover() {
        val m = MetaLookup.lookup("Avicii", "Levels", 199_000)
        assertNotNull(m); println(m)
        assertEquals("Avicii", m!!.artist)
        assertNotNull(m.coverUrl)

        val g = MetaLookup.lookup("Daft Punk", "Get Lucky (Official Video)", 248_000)
        assertNotNull(g); println(g)

        // nur Dateiname ohne Künstler, aber Dauer passt
        val f = MetaLookup.lookup(null, "Bohemian Rhapsody", 354_000)
        println(f)

        // Unsinn darf nichts Falsches liefern
        assertNull(MetaLookup.lookup("Xqzzv Blorp", "Nonexistent Song Qwertz", 180_000))
    }
}
