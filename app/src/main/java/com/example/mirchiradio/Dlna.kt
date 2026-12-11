package com.example.mirchiradio

import java.io.ByteArrayInputStream
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Plays a station on a DLNA / UPnP speaker on the home network (Sonos, Denon/HEOS,
 * Yamaha MusicCast, Bose, most smart TVs and AV receivers). The speaker fetches the
 * stream itself, so it keeps playing when the phone leaves or locks.
 *
 * No Android code here, so it can be tested on a computer. Blocking: call it off
 * the main thread.
 */
object Dlna {

    /** A speaker that can be told what to play (a UPnP MediaRenderer). */
    data class Renderer(
        val name: String,
        val manufacturer: String,
        val avTransportUrl: String,       // control URL of its AVTransport service
        val renderingControlUrl: String?, // control URL of its RenderingControl (volume)
        val location: String,             // its description URL (identifies it)
    ) {
        val isSonos get() = manufacturer.contains("sonos", ignoreCase = true)
    }

    class Failure(message: String) : Exception(message)

    // ---- Finding speakers (SSDP) ---------------------------------------------------

    private const val SSDP_HOST = "239.255.255.250"
    private const val SSDP_PORT = 1900
    /** What we ask for: speakers, and Sonos (which answers best to its own type). */
    val SEARCH_TARGETS = listOf(
        "urn:schemas-upnp-org:device:MediaRenderer:1",
        "urn:schemas-upnp-org:service:AVTransport:1",
        "urn:schemas-sonos-com:device:ZonePlayer:1",
        "urn:schemas-upnp-org:device:ZonePlayer:1",
    )

    fun searchMessage(target: String) =
        "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_HOST:$SSDP_PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n"

    /** The LOCATION header of an SSDP answer, or null. */
    fun locationOf(response: String): String? =
        response.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    /**
     * Asks the network for speakers for [millis] ms, calling [found] for each new one.
     * (On Android, hold a Wi-Fi multicast lock while this runs.)
     */
    fun discover(millis: Int, found: (Renderer) -> Unit) {
        val seen = mutableSetOf<String>()
        MulticastSocket(null).use { socket ->
            socket.reuseAddress = true
            socket.bind(null)
            socket.soTimeout = 400
            val group = InetAddress.getByName(SSDP_HOST)
            // Send on each local-network interface: left to itself, a phone may pick
            // the mobile-data one, where no speaker will hear it.
            val interfaces = localInterfaces().ifEmpty { listOf(null) }
            repeat(2) {   // UDP can drop a packet: ask twice
                for (nif in interfaces) {
                    try { if (nif != null) socket.networkInterface = nif } catch (e: Exception) { continue }
                    for (t in SEARCH_TARGETS) {
                        val msg = searchMessage(t).toByteArray()
                        try { socket.send(DatagramPacket(msg, msg.size, group, SSDP_PORT)) } catch (e: Exception) { /* next */ }
                    }
                }
            }
            val end = System.currentTimeMillis() + millis
            val buf = ByteArray(2048)
            while (System.currentTimeMillis() < end) {
                val packet = DatagramPacket(buf, buf.size)
                try { socket.receive(packet) } catch (e: SocketTimeoutException) { continue }
                val location = locationOf(String(packet.data, 0, packet.length)) ?: continue
                if (!seen.add(location)) continue
                Thread {
                    try { describe(location)?.let(found) } catch (e: Exception) { /* not a speaker we can use */ }
                }.start()
            }
        }
    }

    /** Up, multicast-capable interfaces with a home-network (private) IPv4 address. */
    private fun localInterfaces(): List<java.net.NetworkInterface> =
        try {
            java.net.NetworkInterface.getNetworkInterfaces().toList().filter { nif ->
                nif.isUp && !nif.isLoopback && nif.supportsMulticast() &&
                    nif.inetAddresses.toList().any { it is java.net.Inet4Address && it.isSiteLocalAddress }
            }
        } catch (e: Exception) {
            emptyList()
        }

    /** Where a Sonos speaker at [host] describes itself (they always use port 1400). */
    fun sonosLocation(host: String) = "http://$host:1400/xml/device_description.xml"

    // ---- What a speaker is (device description) -----------------------------------

    /** Fetches [location] and returns the speaker it describes, or null if it can't play. */
    fun describe(location: String): Renderer? = parseDescription(get(location), location)

    fun parseDescription(xml: String, location: String): Renderer? {
        // Speaker descriptions never need a DOCTYPE; refusing one rules out entity tricks.
        // (Checked here because Android's XML parser doesn't support the parser
        // option for it: setting that option throws on a phone, which hid every speaker.)
        if (xml.contains("<!DOCTYPE", ignoreCase = true) || xml.contains("<!ENTITY", ignoreCase = true)) {
            throw IllegalArgumentException("DOCTYPE not allowed")
        }
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
            .newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
        val root = doc.documentElement
        val base = root.child("URLBase")?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: location

        // The device (the root or an embedded one, as on Sonos) that has AVTransport.
        val devices = root.getElementsByTagName("device").let { list -> (0 until list.length).map { list.item(it) as Element } }
        fun serviceUrl(device: Element, type: String): String? {
            val list = device.child("serviceList") ?: return null
            return list.children("service")
                .firstOrNull { it.child("serviceType")?.textContent?.contains(type) == true }
                ?.child("controlURL")?.textContent?.trim()
                ?.let { URL(URL(base), it).toString() }
        }
        val renderer = devices.firstOrNull { serviceUrl(it, ":service:AVTransport:") != null } ?: return null
        val top = devices.firstOrNull() ?: renderer

        // Sonos names rooms ("Living Room"); others have a friendly name.
        val name = listOf(root.firstText("roomName"), top.child("friendlyName")?.textContent, renderer.child("friendlyName")?.textContent)
            .firstOrNull { !it.isNullOrBlank() }!!.trim()
        val manufacturer = (top.child("manufacturer") ?: renderer.child("manufacturer"))?.textContent?.trim().orEmpty()
        return Renderer(
            name = name,
            manufacturer = manufacturer,
            avTransportUrl = serviceUrl(renderer, ":service:AVTransport:")!!,
            renderingControlUrl = serviceUrl(renderer, ":service:RenderingControl:"),
            location = location,
        )
    }

    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }
    private fun Element.child(tag: String): Element? = children(tag).firstOrNull()
    private fun Element.firstText(tag: String): String? = getElementsByTagName(tag).item(0)?.textContent

    // ---- Telling it what to play (SOAP) -------------------------------------------

    /** The stream URL in the form [r] understands. */
    fun streamUrlFor(r: Renderer, station: Station): String {
        if (!r.isSonos) return station.streamUrl
        // Sonos treats a plain http URL as a file and gives up on an endless stream;
        // these prefixes tell it the URL is internet radio.
        val hostPath = station.streamUrl.removePrefix("http://")
        return if (StationFormat.of(station) == StationFormat.MP3) "x-rincon-mp3radio://$hostPath" else "aac://${station.streamUrl}"
    }

    /** DIDL-Lite metadata, so the speaker (and its app) shows the station's name. */
    fun metadata(station: Station, url: String, logoUrl: String?): String {
        val mime = StationFormat.of(station).mime
        return """<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """ +
            """xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"><item id="tamilradio-${xml(station.id)}" parentID="0" restricted="1">""" +
            "<dc:title>${xml(station.title)}</dc:title>" +
            "<upnp:class>object.item.audioItem.audioBroadcast</upnp:class>" +
            (logoUrl?.let { "<upnp:albumArtURI>${xml(it)}</upnp:albumArtURI>" } ?: "") +
            """<res protocolInfo="http-get:*:$mime:*">${xml(url)}</res></item></DIDL-Lite>"""
    }

    fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun envelope(service: String, action: String, args: List<Pair<String, String>>): String =
        """<?xml version="1.0" encoding="utf-8"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
            """<s:Body><u:$action xmlns:u="urn:schemas-upnp-org:service:$service:1">""" +
            args.joinToString("") { (k, v) -> "<$k>${xml(v)}</$k>" } +
            "</u:$action></s:Body></s:Envelope>"

    /** Plays [station] on [r]. Throws [Failure] with a message for the listener. */
    fun play(r: Renderer, station: Station, logoUrl: String?) {
        val url = streamUrlFor(r, station)
        soap(r.avTransportUrl, "AVTransport", "SetAVTransportURI", listOf(
            "InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to metadata(station, url, logoUrl),
        ))
        soap(r.avTransportUrl, "AVTransport", "Play", listOf("InstanceID" to "0", "Speed" to "1"))
    }

    fun stop(r: Renderer) {
        soap(r.avTransportUrl, "AVTransport", "Stop", listOf("InstanceID" to "0"))
    }

    /** Volume 0–100, or null if the speaker doesn't say. */
    fun volume(r: Renderer): Int? {
        val url = r.renderingControlUrl ?: return null
        val reply = soap(url, "RenderingControl", "GetVolume", listOf("InstanceID" to "0", "Channel" to "Master"))
        return Regex("<CurrentVolume>(\\d+)</CurrentVolume>").find(reply)?.groupValues?.get(1)?.toIntOrNull()
    }

    fun setVolume(r: Renderer, volume: Int) {
        val url = r.renderingControlUrl ?: return
        soap(url, "RenderingControl", "SetVolume", listOf(
            "InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to volume.coerceIn(0, 100).toString(),
        ))
    }

    /** "PLAYING", "STOPPED", "TRANSITIONING", ... or null. */
    fun state(r: Renderer): String? {
        val reply = soap(r.avTransportUrl, "AVTransport", "GetTransportInfo", listOf("InstanceID" to "0"))
        return Regex("<CurrentTransportState>([A-Z_]+)</CurrentTransportState>").find(reply)?.groupValues?.get(1)
    }

    fun soap(url: String, service: String, action: String, args: List<Pair<String, String>>): String {
        val body = envelope(service, action, args).toByteArray(Charsets.UTF_8)
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 8000
            doOutput = true
            setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            setRequestProperty("SOAPACTION", "\"urn:schemas-upnp-org:service:$service:1#$action\"")
        }
        try {
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val reply = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) throw Failure(explain(reply))
            return reply
        } catch (e: Failure) {
            throw e
        } catch (e: Exception) {
            throw Failure("Couldn't reach the speaker.")
        } finally {
            c.disconnect()
        }
    }

    /** A UPnP error reply, in words. */
    fun explain(reply: String): String {
        val code = Regex("<errorCode>(\\d+)</errorCode>").find(reply)?.groupValues?.get(1)
        return when (code) {
            // Sonos: a grouped speaker that isn't the group's main one.
            "800" -> "This speaker is in a group. Choose the group's main speaker, or ungroup it in its app."
            "714", "716" -> "The speaker can't play this station's stream."
            "701", "402" -> "The speaker refused. Try again."
            null -> "The speaker refused."
            else -> "The speaker refused (error $code)."
        }
    }

    private fun get(url: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 4000; readTimeout = 4000 }
        try { return c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }
}

/** The audio format of a station's stream. */
enum class StationFormat(val mime: String) {
    AAC("audio/aac"), MP3("audio/mpeg");

    companion object {
        /** Suryan (channel 2) sends MP3; the others AAC. */
        fun of(s: Station): StationFormat = if (s.id == "suryan-fm") MP3 else AAC
    }
}
