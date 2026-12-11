package com.example.mirchiradio

import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DlnaTest {
    private val mirchi = Stations.all.first { it.id == "radio-mirchi" }
    private val suryan = Stations.all.first { it.id == "suryan-fm" }

    // Shaped like a Sonos One: a ZonePlayer root with an embedded MediaRenderer.
    private val sonosXml = """<?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <device>
            <deviceType>urn:schemas-upnp-org:device:ZonePlayer:1</deviceType>
            <friendlyName>192.168.1.20 - Sonos One - RINCON_ABC</friendlyName>
            <manufacturer>Sonos, Inc.</manufacturer>
            <roomName>Living Room</roomName>
            <serviceList><service><serviceType>urn:schemas-upnp-org:service:AlarmClock:1</serviceType>
              <controlURL>/AlarmClock/Control</controlURL></service></serviceList>
            <deviceList>
              <device><deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType><friendlyName>Media Server</friendlyName>
                <serviceList><service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                  <controlURL>/MediaServer/ContentDirectory/Control</controlURL></service></serviceList></device>
              <device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>Living Room - Sonos One Media Renderer</friendlyName>
                <serviceList>
                  <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/MediaRenderer/RenderingControl/Control</controlURL></service>
                  <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/MediaRenderer/AVTransport/Control</controlURL></service>
                </serviceList></device>
            </deviceList>
          </device>
        </root>"""

    // A plain DLNA speaker, with a URLBase and absolute-path control URLs.
    private val genericXml = """<?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <URLBase>http://192.168.1.30:49152/</URLBase>
          <device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>Kitchen Speaker</friendlyName><manufacturer>Denon</manufacturer>
            <serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
              <controlURL>upnp/control/avt</controlURL></service></serviceList></device>
        </root>"""

    @Test fun readsSonosDescription() {
        val r = Dlna.parseDescription(sonosXml, "http://192.168.1.20:1400/xml/device_description.xml")!!
        assertEquals("Living Room", r.name)
        assertTrue(r.isSonos)
        assertEquals("http://192.168.1.20:1400/MediaRenderer/AVTransport/Control", r.avTransportUrl)
        assertEquals("http://192.168.1.20:1400/MediaRenderer/RenderingControl/Control", r.renderingControlUrl)
    }

    @Test fun readsGenericDescription() {
        val r = Dlna.parseDescription(genericXml, "http://192.168.1.30:49152/desc.xml")!!
        assertEquals("Kitchen Speaker", r.name)
        assertEquals("http://192.168.1.30:49152/upnp/control/avt", r.avTransportUrl)
        assertNull(r.renderingControlUrl)
        assertTrue(!r.isSonos)
    }

    @Test fun skipsDevicesThatCantPlay() {
        val router = """<root><device><friendlyName>Router</friendlyName><serviceList><service>
            <serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>/x</controlURL>
            </service></serviceList></device></root>"""
        assertNull(Dlna.parseDescription(router, "http://192.168.1.1/desc.xml"))
    }

    @Test fun refusesXmlWithDoctype() {
        try {
            Dlna.parseDescription("""<!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/passwd">]><root>&x;</root>""", "http://h/")
            fail("should refuse")
        } catch (e: Exception) { /* expected */ }
    }

    @Test fun refusesEntitiesWithoutParserOptions() {
        // Android's parser can't be told to refuse these, so the check is ours.
        for (bad in listOf("<!doctype root><root/>", "<root><!ENTITY x \"y\"></root>")) {
            try { Dlna.parseDescription(bad, "http://h/"); fail(bad) } catch (e: IllegalArgumentException) { /* expected */ }
        }
    }

    @Test fun sonosDescriptionAddress() {
        assertEquals("http://192.168.1.20:1400/xml/device_description.xml", Dlna.sonosLocation("192.168.1.20"))
    }

    @Test fun readsSsdpLocation() {
        val reply = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLocation: http://192.168.1.20:1400/xml/device_description.xml\r\nST: x\r\n\r\n"
        assertEquals("http://192.168.1.20:1400/xml/device_description.xml", Dlna.locationOf(reply))
        assertNull(Dlna.locationOf("HTTP/1.1 200 OK\r\nST: x\r\n\r\n"))
        assertNull(Dlna.locationOf("HTTP/1.1 200 OK\r\nLOCATION: file:///etc\r\n\r\n"))
        assertTrue(Dlna.searchMessage("urn:x").startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(Dlna.searchMessage("urn:x").endsWith("ST: urn:x\r\n\r\n"))
    }

    @Test fun streamUrlsPerSpeaker() {
        val sonos = Dlna.Renderer("L", "Sonos, Inc.", "http://h/a", null, "http://h/d")
        val other = Dlna.Renderer("K", "Denon", "http://h/a", null, "http://h/d")
        assertEquals("http://radios.crabdance.com:8002/1", Dlna.streamUrlFor(other, mirchi))
        assertEquals("aac://http://radios.crabdance.com:8002/1", Dlna.streamUrlFor(sonos, mirchi))
        assertEquals("x-rincon-mp3radio://radios.crabdance.com:8002/2", Dlna.streamUrlFor(sonos, suryan))
    }

    @Test fun metadataIsEscapedAndNamesTheStation() {
        val m = Dlna.metadata(mirchi, "http://x/1?a=1&b=2", "https://img/logo.jpg")
        assertTrue(m.contains("<dc:title>Radio Mirchi 98.3</dc:title>"))
        assertTrue(m.contains("object.item.audioItem.audioBroadcast"))
        assertTrue(m.contains("http-get:*:audio/aac:*"))
        assertTrue(m.contains("http://x/1?a=1&amp;b=2"))
        assertTrue(Dlna.metadata(suryan, "u", null).contains("audio/mpeg"))
        assertEquals("a &lt;b&gt; &amp; &quot;c&quot;", Dlna.xml("a <b> & \"c\""))
    }

    @Test fun explainsErrors() {
        assertTrue(Dlna.explain("<UPnPError><errorCode>800</errorCode></UPnPError>").contains("group"))
        assertTrue(Dlna.explain("<errorCode>714</errorCode>").contains("can't play"))
        assertEquals("The speaker refused (error 999).", Dlna.explain("<errorCode>999</errorCode>"))
    }

    // ---- Against a fake speaker on this computer ----

    private lateinit var server: ServerSocket
    private val calls = mutableListOf<Pair<String, String>>()   // SOAPACTION to body
    private var failNext: String? = null
    private var base = ""

    /** A minimal HTTP server standing in for a speaker (one request per connection). */
    @Before fun startFakeSpeaker() {
        server = ServerSocket(0)
        base = "http://127.0.0.1:${server.localPort}"
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (e: Exception) { break }
                sock.use { s ->
                    val input = s.getInputStream().bufferedReader()
                    val method = input.readLine()?.substringBefore(' ') ?: return@use
                    val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }
                        .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
                    val len = headers["content-length"]?.toIntOrNull() ?: 0
                    val body = CharArray(len).also { var n = 0; while (n < len) n += input.read(it, n, len - n) }.concatToString()
                    val action = headers["soapaction"].orEmpty()
                    val (code, reply) = when {
                        method == "GET" -> 200 to sonosXml
                        failNext != null -> 500 to "<s:Envelope><s:Body><s:Fault><detail><UPnPError><errorCode>$failNext</errorCode></UPnPError></detail></s:Fault></s:Body></s:Envelope>"
                        action.endsWith("#GetVolume\"") -> 200 to "<s:Envelope><s:Body><u:GetVolumeResponse><CurrentVolume>23</CurrentVolume></u:GetVolumeResponse></s:Body></s:Envelope>"
                        action.endsWith("#GetTransportInfo\"") -> 200 to "<CurrentTransportState>PLAYING</CurrentTransportState>"
                        else -> 200 to "<s:Envelope><s:Body/></s:Envelope>"
                    }
                    if (method == "POST") synchronized(calls) { calls += action to body }
                    val bytes = reply.toByteArray()
                    val out = s.getOutputStream()
                    out.write("HTTP/1.1 $code X\r\nContent-Type: text/xml\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes)
                    out.flush()
                }
            }
        }
    }

    @After fun stopFakeSpeaker() = server.close()

    @Test fun playsStopsAndSetsVolumeOnASpeaker() {
        val r = Dlna.describe("$base/xml/device_description.xml")!!
        assertEquals("Living Room", r.name)
        assertEquals("$base/MediaRenderer/AVTransport/Control", r.avTransportUrl)

        Dlna.play(r, suryan, "https://example/logo.jpg")
        assertEquals(2, calls.size)
        val (setAction, setBody) = calls[0]
        assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"", setAction)
        assertTrue(setBody.contains("<CurrentURI>x-rincon-mp3radio://radios.crabdance.com:8002/2</CurrentURI>"))
        // The metadata travels as escaped text inside the SOAP body.
        assertTrue(setBody.contains("&lt;dc:title&gt;Suryan 93.5 FM&lt;/dc:title&gt;"))
        assertTrue(calls[1].first.endsWith("#Play\""))
        assertTrue(calls[1].second.contains("<Speed>1</Speed>"))

        assertEquals(23, Dlna.volume(r))
        Dlna.setVolume(r, 140)
        assertTrue(calls.last().second.contains("<DesiredVolume>100</DesiredVolume>"))
        assertEquals("PLAYING", Dlna.state(r))
        Dlna.stop(r)
        assertTrue(calls.last().first.endsWith("#Stop\""))
    }

    @Test fun speakerErrorsBecomeMessages() {
        val r = Dlna.describe("$base/d.xml")!!
        failNext = "800"
        try { Dlna.play(r, mirchi, null); fail() } catch (e: Dlna.Failure) { assertTrue(e.message!!.contains("group")) }
        val gone = r.copy(avTransportUrl = "http://127.0.0.1:1/MediaRenderer/AVTransport/Control")  // nothing listens there
        try { Dlna.stop(gone); fail() } catch (e: Dlna.Failure) { assertEquals("Couldn't reach the speaker.", e.message) }
    }
}
