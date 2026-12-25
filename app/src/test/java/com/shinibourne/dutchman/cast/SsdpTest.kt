package com.shinibourne.dutchman.cast

import com.shinibourne.dutchman.data.cast.Ssdp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdpTest {
    private val lgResponse = "HTTP/1.1 200 OK\r\n" +
        "CACHE-CONTROL: max-age=1800\r\n" +
        "DATE: Sat, 19 Dec 2026 20:00:00 GMT\r\n" +
        "EXT:\r\n" +
        "LOCATION: http://192.168.1.50:3000/dd.xml\r\n" +
        "SERVER: Linux/4.4.84 UPnP/1.0 LGE-DLNA/1.0\r\n" +
        "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
        "USN: uuid:7f8b1a4c-0000-4000-8000-001122334455::urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
        "\r\n"

    @Test fun searchRequestHasTheRequiredHeaders() {
        val request = Ssdp.searchRequest()
        assertTrue(request.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(request.contains("HOST: 239.255.255.250:1900\r\n"))
        assertTrue(request.contains("MAN: \"ssdp:discover\"\r\n"))
        assertTrue(request.contains("MX: 2\r\n"))
        assertTrue(request.contains("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n"))
        assertTrue(request.endsWith("\r\n\r\n"))
    }

    @Test fun parsesAnLgAnswer() {
        val r = Ssdp.parse(lgResponse)
        assertNotNull(r)
        assertEquals("http://192.168.1.50:3000/dd.xml", r!!.location)
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", r.st)
        assertTrue(r.usn!!.startsWith("uuid:7f8b1a4c"))
    }

    @Test fun headerNamesAreCaseInsensitive() {
        val r = Ssdp.parse("HTTP/1.1 200 OK\r\nLocation: http://10.0.0.2:8080/desc.xml\r\nSt: x\r\n\r\n")
        assertEquals("http://10.0.0.2:8080/desc.xml", r?.location)
    }

    @Test fun acceptsBareNewlines() {
        assertEquals("http://10.0.0.2/d.xml", Ssdp.parse("HTTP/1.1 200 OK\nLOCATION: http://10.0.0.2/d.xml\n\n")?.location)
    }

    @Test fun ignoresNotifyAndSearchPackets() {
        assertNull(Ssdp.parse("NOTIFY * HTTP/1.1\r\nLOCATION: http://10.0.0.2/d.xml\r\nNTS: ssdp:alive\r\n\r\n"))
        assertNull(Ssdp.parse(Ssdp.searchRequest()))
    }

    @Test fun rejectsAnswersWithoutAUsableLocation() {
        assertNull(Ssdp.parse("HTTP/1.1 200 OK\r\nST: x\r\n\r\n"))
        assertNull(Ssdp.parse("HTTP/1.1 200 OK\r\nLOCATION: ftp://10.0.0.2/d.xml\r\n\r\n"))
        assertNull(Ssdp.parse("HTTP/1.1 500 Error\r\nLOCATION: http://10.0.0.2/d.xml\r\n\r\n"))
        assertNull(Ssdp.parse(""))
        assertNull(Ssdp.parse("garbage"))
    }
}
