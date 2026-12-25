package com.shinibourne.dutchman.cast

import com.shinibourne.dutchman.data.cast.DeviceDescription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceDescriptionTest {
    private val location = "http://192.168.1.50:3000/dd.xml"

    /** The shape of an LG webOS MediaRenderer description (name, model and UDN are made up). */
    private val lgXml = """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0" xmlns:lge="urn:schemas-lge-com:device-1-0">
 <specVersion><major>1</major><minor>0</minor></specVersion>
 <device>
  <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
  <friendlyName>[LG] webOS TV OLED55C1PUB</friendlyName>
  <manufacturer>LG Electronics.</manufacturer>
  <manufacturerURL>http://www.lge.com</manufacturerURL>
  <modelDescription>LG Digital Media Renderer</modelDescription>
  <modelName>LG Digital Media Renderer</modelName>
  <modelURL>http://www.lge.com</modelURL>
  <modelNumber>1.0</modelNumber>
  <serialNumber>0000001</serialNumber>
  <UDN>uuid:7f8b1a4c-0000-4000-8000-001122334455</UDN>
  <dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC>
  <serviceList>
   <service>
    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
    <serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>
    <SCPDURL>/RenderingControl/scpd.xml</SCPDURL>
    <controlURL>/RenderingControl/ctrl</controlURL>
    <eventSubURL>/RenderingControl/event</eventSubURL>
   </service>
   <service>
    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
    <serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>
    <SCPDURL>/AVTransport/scpd.xml</SCPDURL>
    <controlURL>/AVTransport/ctrl</controlURL>
    <eventSubURL>/AVTransport/event</eventSubURL>
   </service>
   <service>
    <serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType>
    <serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>
    <SCPDURL>/ConnectionManager/scpd.xml</SCPDURL>
    <controlURL>/ConnectionManager/ctrl</controlURL>
    <eventSubURL>/ConnectionManager/event</eventSubURL>
   </service>
  </serviceList>
 </device>
</root>"""

    @Test fun readsTheLgDevice() {
        val d = DeviceDescription.parse(lgXml, location)
        assertNotNull(d)
        assertEquals("[LG] webOS TV OLED55C1PUB", d!!.friendlyName)
        assertEquals("LG Electronics.", d.manufacturer)
        assertEquals("LG Digital Media Renderer", d.modelName)
        assertEquals("uuid:7f8b1a4c-0000-4000-8000-001122334455", d.udn)
        assertEquals(location, d.location)
    }

    @Test fun resolvesControlUrlsAgainstTheLocation() {
        val d = DeviceDescription.parse(lgXml, location)!!
        assertEquals("http://192.168.1.50:3000/AVTransport/ctrl", d.avTransportControlUrl)
        assertEquals("http://192.168.1.50:3000/RenderingControl/ctrl", d.renderingControlUrl)
    }

    @Test fun urlBaseWinsOverTheLocation() {
        val xml = lgXml.replace("<specVersion>", "<URLBase>http://192.168.1.50:7000/</URLBase><specVersion>")
        val d = DeviceDescription.parse(xml, location)!!
        assertEquals("http://192.168.1.50:7000/AVTransport/ctrl", d.avTransportControlUrl)
    }

    @Test fun relativePathsWithoutALeadingSlashResolveAgainstTheLocationFolder() {
        val xml = lgXml.replace("/AVTransport/ctrl", "avt/ctrl")
        val d = DeviceDescription.parse(xml, "http://192.168.1.50:3000/desc/dd.xml")!!
        assertEquals("http://192.168.1.50:3000/desc/avt/ctrl", d.avTransportControlUrl)
    }

    @Test fun absoluteControlUrlsStayAsTheyAre() {
        val xml = lgXml.replace("/AVTransport/ctrl", "http://192.168.1.50:9000/av")
        assertEquals("http://192.168.1.50:9000/av", DeviceDescription.parse(xml, location)!!.avTransportControlUrl)
    }

    @Test fun aDeviceWithoutRenderingControlStillCounts() {
        val xml = lgXml.replace("urn:schemas-upnp-org:service:RenderingControl:1", "urn:other:service:Thing:1")
        val d = DeviceDescription.parse(xml, location)!!
        assertNull(d.renderingControlUrl)
        assertNotNull(d.avTransportControlUrl)
    }

    @Test fun devicesWithoutAvTransportAreDropped() {
        val xml = lgXml.replace("urn:schemas-upnp-org:service:AVTransport:1", "urn:schemas-upnp-org:service:ContentDirectory:1")
        assertNull(DeviceDescription.parse(xml, location))
    }

    @Test fun unreadableXmlIsDropped() {
        assertNull(DeviceDescription.parse("", location))
        assertNull(DeviceDescription.parse("<root><device><friendlyName>x", location))
    }

    @Test fun missingFieldsFallBack() {
        val xml = """<root xmlns="urn:schemas-upnp-org:device-1-0"><device><serviceList><service>
            <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/c</controlURL>
            </service></serviceList></device></root>"""
        val d = DeviceDescription.parse(xml, location)!!
        assertEquals("TV", d.friendlyName)
        assertEquals("", d.manufacturer)
        assertEquals(location, d.udn) // no UDN: the location identifies it
    }

    @Test fun resolveRejectsNonHttp() {
        assertNull(DeviceDescription.resolve("http://h/x", "ftp://h/y"))
        assertEquals("http://h/y", DeviceDescription.resolve("http://h/x", "/y"))
    }
}
