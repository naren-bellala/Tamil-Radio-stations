package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingTest {
    private val station = "Radio Mirchi 98.3"

    @Test fun emptyTitleMeansNoSong() {
        assertNull(NowPlaying.parse("", station))
        assertNull(NowPlaying.parse("  ", station))
        assertNull(NowPlaying.parse(null, station))
        assertNull(NowPlaying.parse("''", station))
    }

    @Test fun stationNameOrMarkersMeanNoSong() {
        assertNull(NowPlaying.parse("radio mirchi 98.3", station))
        assertNull(NowPlaying.parse("Advertisement", station))
        assertNull(NowPlaying.parse("-", station))
    }

    @Test fun artistDashTitle() {
        assertEquals(Song("Anirudh Ravichander", "Hukum"), NowPlaying.parse("Anirudh Ravichander - Hukum", station))
        // Only the first " - " splits; the rest stays in the title.
        assertEquals(Song("A.R. Rahman", "Roja - Kadhal Rojave"), NowPlaying.parse("A.R. Rahman - Roja - Kadhal Rojave", station))
    }

    @Test fun titleOnly() {
        assertEquals(Song(null, "Vaathi Coming"), NowPlaying.parse("Vaathi Coming", station))
        assertEquals(Song(null, "Vaathi Coming"), NowPlaying.parse("Vaathi Coming - ", station))
    }

    @Test fun searchUrlIsEncoded() {
        assertEquals(
            "https://itunes.apple.com/search?entity=song&limit=1&country=IN&term=Anirudh+Hukum",
            NowPlaying.searchUrl(Song("Anirudh", "Hukum"))
        )
    }

    @Test fun artworkFromItunesJson() {
        val json = """{"resultCount":1,"results":[{"trackName":"Hukum","artworkUrl100":"https:\/\/is1-ssl.mzstatic.com\/image\/thumb\/x\/197189422959.jpg\/100x100bb.jpg"}]}"""
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/x/197189422959.jpg/600x600bb.jpg", NowPlaying.artworkUrlFrom(json))
        assertNull(NowPlaying.artworkUrlFrom("""{"resultCount":0,"results":[]}"""))
    }

    @Test fun voiceQueryPicksStation() {
        assertEquals(1, Stations.indexForQuery("play suryan fm"))
        assertEquals(0, Stations.indexForQuery("Radio Mirchi"))
        assertEquals(0, Stations.indexForQuery("mirchi"))
        assertEquals(2, Stations.indexForQuery("play radio city"))
        assertEquals(3, Stations.indexForQuery("big fm"))
        assertEquals(4, Stations.indexForQuery("hello fm"))
        assertNull(Stations.indexForQuery("radio fm"))
        assertNull(Stations.indexForQuery("aahaa fm"))
        assertNull(Stations.indexForQuery(""))
    }
}
