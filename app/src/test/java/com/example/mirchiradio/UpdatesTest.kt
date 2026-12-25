package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test fun versionOrder() {
        assertTrue(Updates.isNewer("2.0", "1.9"))
        assertTrue(Updates.isNewer("1.10", "1.9"))      // numeric, not text
        assertTrue(Updates.isNewer("v2.0", "1.9"))
        assertTrue(Updates.isNewer("2.0.1", "2.0"))
        assertFalse(Updates.isNewer("1.9", "1.9"))
        assertFalse(Updates.isNewer("2.0", "2.0.0"))
        assertFalse(Updates.isNewer("1.8", "1.9"))
        assertFalse(Updates.isNewer("beta", "1.9"))
        assertFalse(Updates.isNewer(null, "1.9"))
    }

    @Test fun readsGithubLatestRelease() {
        val json = """{"url":"https://api.github.com/repos/x/y/releases/1","html_url":"https://github.com/naren-bellala/Tamil-Radio-stations/releases/tag/2.0","id":1,"tag_name":"2.0","name":"Tamil Radio v2.0"}"""
        val r = Updates.parseRelease(json)!!
        assertEquals("2.0", r.version)
        assertEquals("https://github.com/naren-bellala/Tamil-Radio-stations/releases/tag/2.0", r.pageUrl)
        assertEquals("2.0", Updates.parseRelease("""{"tag_name": "v2.0"}""")!!.version)
        assertNull(Updates.parseRelease("""{"message":"Not Found"}"""))
    }

    @Test fun shareTextHasTheLink() {
        assertTrue(Updates.shareText(play = false).endsWith("https://is.gd/TamilRadio"))
        assertTrue(Updates.shareText(play = true).endsWith("?id=com.chennaivanoli.radio"))
    }
}
