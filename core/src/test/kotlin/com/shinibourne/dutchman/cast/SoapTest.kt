package com.shinibourne.dutchman.cast

import com.shinibourne.dutchman.data.cast.CastError
import com.shinibourne.dutchman.data.cast.CastText
import com.shinibourne.dutchman.data.cast.CastTransportState
import com.shinibourne.dutchman.data.cast.Soap
import com.shinibourne.dutchman.data.cast.SoapResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoapTest {
    private val positionResponse = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
 <s:Body>
  <u:GetPositionInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
   <Track>1</Track>
   <TrackDuration>01:42:10</TrackDuration>
   <TrackMetaData>&lt;DIDL-Lite&gt;&lt;/DIDL-Lite&gt;</TrackMetaData>
   <TrackURI>http://192.168.1.20:41234/stream/x</TrackURI>
   <RelTime>00:05:31</RelTime>
   <AbsTime>NOT_IMPLEMENTED</AbsTime>
   <RelCount>2147483647</RelCount>
  </u:GetPositionInfoResponse>
 </s:Body>
</s:Envelope>"""

    private val fault = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
 <s:Body>
  <s:Fault>
   <faultcode>s:Client</faultcode>
   <faultstring>UPnPError</faultstring>
   <detail>
    <UPnPError xmlns="urn:schemas-upnp-org:control-1-0">
     <errorCode>718</errorCode>
     <errorDescription>Invalid InstanceID</errorDescription>
    </UPnPError>
   </detail>
  </s:Fault>
 </s:Body>
</s:Envelope>"""

    @Test fun parsesAPositionResponse() {
        val r = Soap.parse(positionResponse) as SoapResult.Ok
        assertEquals("00:05:31", r.values["RelTime"])
        assertEquals("01:42:10", r.values["TrackDuration"])
        assertEquals("NOT_IMPLEMENTED", r.values["AbsTime"])
        assertEquals("<DIDL-Lite></DIDL-Lite>", r.values["TrackMetaData"])
    }

    @Test fun parsesATransportResponseWithAnyPrefix() {
        val xml = """<a:Envelope xmlns:a="http://schemas.xmlsoap.org/soap/envelope/"><a:Body>
            <x:GetTransportInfoResponse xmlns:x="urn:schemas-upnp-org:service:AVTransport:1">
            <CurrentTransportState>PAUSED_PLAYBACK</CurrentTransportState>
            <CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed>
            </x:GetTransportInfoResponse></a:Body></a:Envelope>"""
        val r = Soap.parse(xml) as SoapResult.Ok
        assertEquals(CastTransportState.PAUSED, CastTransportState.fromUpnp(r.values["CurrentTransportState"]))
    }

    @Test fun anEmptyResponseElementIsSuccess() {
        val xml = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
            <u:PlayResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"/></s:Body></s:Envelope>"""
        val r = Soap.parse(xml)
        assertTrue(r is SoapResult.Ok)
        assertTrue((r as SoapResult.Ok).values.isEmpty())
    }

    @Test fun parsesAFaultWithTheUpnpCodeAndDescription() {
        val r = Soap.parse(fault) as SoapResult.Fault
        assertEquals(718, r.code)
        assertEquals("Invalid InstanceID", r.description)
    }

    @Test fun aFaultWithoutUpnpDetailKeepsTheFaultString() {
        val xml = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault>
            <faultcode>s:Server</faultcode><faultstring>Internal error</faultstring></s:Fault></s:Body></s:Envelope>"""
        val r = Soap.parse(xml) as SoapResult.Fault
        assertNull(r.code)
        assertEquals("Internal error", r.description)
    }

    @Test fun nonXmlIsNeverASuccessWithValues() {
        val r = Soap.parse("<html><body>Bad gateway")
        assertTrue(r is SoapResult.Unreadable || (r is SoapResult.Ok && r.values.isEmpty()) || r is SoapResult.Fault)
    }

    @Test fun actionHeaderIsQuoted() {
        assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#Play\"", Soap.actionHeader(Soap.AV_TRANSPORT, "Play"))
        assertEquals(
            "\"urn:schemas-upnp-org:service:RenderingControl:1#SetVolume\"",
            Soap.actionHeader(Soap.RENDERING_CONTROL, "SetVolume")
        )
    }

    @Test fun envelopeNamesTheActionAndEscapesArguments() {
        val body = Soap.envelope(Soap.RENDERING_CONTROL, "SetVolume", listOf("InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to "35"))
        assertTrue(body.startsWith("<?xml version=\"1.0\" encoding=\"utf-8\"?>"))
        assertTrue(body.contains("<u:SetVolume xmlns:u=\"urn:schemas-upnp-org:service:RenderingControl:1\">"))
        assertTrue(body.contains("<DesiredVolume>35</DesiredVolume>"))
        assertTrue(body.endsWith("</u:SetVolume></s:Body></s:Envelope>"))
        val tricky = Soap.envelope(Soap.AV_TRANSPORT, "Seek", listOf("Target" to "a<b&c"))
        assertTrue(tricky.contains("<Target>a&lt;b&amp;c</Target>"))
    }

    @Test fun transportStatesMapFromUpnp() {
        assertEquals(CastTransportState.PLAYING, CastTransportState.fromUpnp("PLAYING"))
        assertEquals(CastTransportState.PAUSED, CastTransportState.fromUpnp("PAUSED_PLAYBACK"))
        assertEquals(CastTransportState.BUFFERING, CastTransportState.fromUpnp("TRANSITIONING"))
        assertEquals(CastTransportState.STOPPED, CastTransportState.fromUpnp("STOPPED"))
        assertEquals(CastTransportState.NO_MEDIA, CastTransportState.fromUpnp("NO_MEDIA_PRESENT"))
        assertEquals(CastTransportState.PLAYING, CastTransportState.fromUpnp(" playing "))
        assertEquals(CastTransportState.UNKNOWN, CastTransportState.fromUpnp("SOMETHING_NEW"))
        assertEquals(CastTransportState.UNKNOWN, CastTransportState.fromUpnp(null))
    }

    @Test fun castErrorMessageCarriesTheUpnpCode() {
        val e = CastError(718, "Invalid InstanceID", 500)
        assertTrue(e.message!!.contains("718"))
        assertTrue(e.message!!.contains("Invalid InstanceID"))
        assertTrue(e.message!!.contains("500"))
    }

    @Test fun titles() {
        assertEquals("Heat", CastText.title("Heat", "Heat.1995.1080p", null, null))
        assertEquals("Show · S1 · E2", CastText.title("Show", "x", 1, 2))
        assertEquals("Anime · E5", CastText.title("Anime", null, null, 5))
        assertEquals("Source name", CastText.title(null, "Source name", null, null))
        assertEquals("Video", CastText.title(" ", null, null, null))
    }
}
