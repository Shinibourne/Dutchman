package com.shinibourne.dutchman.data.cast

/** DIDL-Lite metadata for SetAVTransportURI. */
object Didl {
    /** Escapes `& < > " '` for XML text and attribute values. */
    fun escape(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (c in text) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** `protocolInfo` of the `<res>`; the same DLNA features the stream server sends as headers. */
    fun protocolInfo(mime: String, features: String): String = "http-get:*:$mime:$features"

    /** The (unescaped) DIDL-Lite document. SOAP escapes it once more as the text of `CurrentURIMetaData`. */
    fun build(title: String, url: String, mime: String, features: String): String =
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${escape(title)}</dc:title>" +
            "<upnp:class>object.item.videoItem</upnp:class>" +
            "<res protocolInfo=\"${escape(protocolInfo(mime, features))}\">${escape(url)}</res>" +
            "</item></DIDL-Lite>"
}
