package com.shinibourne.dutchman.cast

import com.shinibourne.dutchman.data.cast.Didl
import com.shinibourne.dutchman.data.cast.Soap
import com.shinibourne.dutchman.data.cast.SoapResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class DidlTest {
    private val features = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
    private val url = "http://192.168.1.20:41234/stream/0123456789abcdef0123456789abcdef"

    @Test fun escapesTheFiveXmlCharacters() {
        assertEquals("a&amp;b&lt;c&gt;d&quot;e&apos;f", Didl.escape("a&b<c>d\"e'f"))
        assertEquals("plain text", Didl.escape("plain text"))
        // Already-escaped text is escaped again: the caller passes raw text.
        assertEquals("&amp;amp;", Didl.escape("&amp;"))
    }

    @Test fun protocolInfoIsHttpGetWithTheDlnaFeatures() {
        assertEquals("http-get:*:video/x-matroska:$features", Didl.protocolInfo("video/x-matroska", features))
    }

    @Test fun buildsTheItemTheTvNeeds() {
        val didl = Didl.build("Movie", url, "video/mp4", features)
        assertTrue(didl.startsWith("<DIDL-Lite "))
        assertTrue(didl.contains("<dc:title>Movie</dc:title>"))
        assertTrue(didl.contains("<upnp:class>object.item.videoItem</upnp:class>"))
        assertTrue(didl.contains("<res protocolInfo=\"http-get:*:video/mp4:$features\">$url</res>"))
        assertTrue(didl.endsWith("</item></DIDL-Lite>"))
    }

    @Test fun titlesWithSpecialCharactersStayWellFormed() {
        val title = "Tom & Jerry <1> \"Q\" it's"
        val didl = Didl.build(title, url, "video/mp4", features)
        assertTrue(didl.contains("<dc:title>Tom &amp; Jerry &lt;1&gt; &quot;Q&quot; it&apos;s</dc:title>"))
        assertFalse(didl.contains("Tom & Jerry"))
        // A real XML parser reads the title back unchanged.
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(didl.byteInputStream())
        assertEquals(title, doc.getElementsByTagName("dc:title").item(0).textContent)
        assertEquals(url, doc.getElementsByTagName("res").item(0).textContent)
    }

    @Test fun urlsWithAmpersandsAreEscaped() {
        val didl = Didl.build("T", "http://h/x?a=1&b=2", "video/mp4", features)
        assertTrue(didl.contains(">http://h/x?a=1&amp;b=2</res>"))
    }

    @Test fun metadataTravelsEscapedInsideTheSoapBody() {
        val didl = Didl.build("Show · S1 · E2 & more", url, "video/mp4", features)
        val body = Soap.envelope(
            Soap.AV_TRANSPORT, "SetAVTransportURI",
            listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to didl)
        )
        assertTrue(body.contains("<CurrentURIMetaData>&lt;DIDL-Lite "))
        assertFalse(body.contains("<DIDL-Lite"))
        // Reading the envelope back gives the original document.
        val parsed = Soap.parse(body) as SoapResult.Ok
        assertEquals(didl, parsed.values["CurrentURIMetaData"])
        assertEquals(url, parsed.values["CurrentURI"])
    }
}
