package com.shinibourne.dutchman.data.cast

/** One answer to an M-SEARCH. */
data class SsdpResponse(val location: String, val st: String?, val usn: String?)

object Ssdp {
    const val ADDRESS = "239.255.255.250"
    const val PORT = 1900
    const val SEARCH_TARGET = "urn:schemas-upnp-org:device:MediaRenderer:1"

    fun searchRequest(): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $ADDRESS:$PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: $SEARCH_TARGET\r\n" +
            "\r\n"

    /** Null unless this is a `200 OK` answer with an http(s) LOCATION. Header names are case-insensitive. */
    fun parse(packet: String): SsdpResponse? {
        val lines = packet.split("\r\n", "\n")
        val status = lines.firstOrNull()?.trim() ?: return null
        val statusParts = status.split(' ', limit = 3)
        if (statusParts.size < 2 || !statusParts[0].startsWith("HTTP/", ignoreCase = true) || statusParts[1] != "200") {
            return null
        }
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers.putIfAbsent(line.substring(0, idx).trim().lowercase(), line.substring(idx + 1).trim())
        }
        val location = headers["location"]?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: return null
        return SsdpResponse(location, headers["st"], headers["usn"])
    }
}
