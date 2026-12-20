package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Test

class CastStreamTest {
    private val relay = "https://relay.example"
    private val mirchi = Stations.all.first { it.id == "radio-mirchi" }
    private val suryan = Stations.all.first { it.id == "suryan-fm" }

    @Test fun aacStationsAsMp4First() {
        assertEquals("$relay/1.mp4" to "audio/mp4", castStream(relay, mirchi, mp4 = true))
        // The fallback, for a speaker that won't take it.
        assertEquals("$relay/1" to "audio/aac", castStream(relay, mirchi, mp4 = false))
    }

    @Test fun mp3StationAsItIs() {
        assertEquals("$relay/2" to "audio/mpeg", castStream(relay, suryan, mp4 = true))
    }
}
