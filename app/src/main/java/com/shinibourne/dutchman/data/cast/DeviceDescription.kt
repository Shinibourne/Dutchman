package com.shinibourne.dutchman.data.cast

import java.net.URI

/** Reads a UPnP device description document. */
object DeviceDescription {
    private const val AV_TRANSPORT_PREFIX = "urn:schemas-upnp-org:service:AVTransport:"
    private const val RENDERING_CONTROL_PREFIX = "urn:schemas-upnp-org:service:RenderingControl:"

    /**
     * Returns the device, or null when the XML is unreadable or the device has no AVTransport.
     * Control URLs are resolved against `URLBase` when present, else against [location]. The first value of
     * each field wins, which is the root device's (embedded devices follow it).
     */
    fun parse(xml: String, location: String): CastDevice? {
        var friendlyName: String? = null
        var manufacturer: String? = null
        var modelName: String? = null
        var udn: String? = null
        var urlBase: String? = null
        var serviceType: String? = null
        var controlUrl: String? = null
        var avTransport: String? = null
        var renderingControl: String? = null
        var inService = false

        XmlSupport.walk(
            xml,
            onStart = { name ->
                if (name == "service") {
                    inService = true
                    serviceType = null
                    controlUrl = null
                }
            },
            onEnd = { name ->
                if (name == "service") {
                    val type = serviceType.orEmpty()
                    val url = controlUrl
                    if (url != null) {
                        if (avTransport == null && type.startsWith(AV_TRANSPORT_PREFIX, ignoreCase = true)) avTransport = url
                        if (renderingControl == null && type.startsWith(RENDERING_CONTROL_PREFIX, ignoreCase = true)) {
                            renderingControl = url
                        }
                    }
                    inService = false
                }
            },
            onLeaf = { name, text ->
                when (name) {
                    "friendlyName" -> if (friendlyName == null) friendlyName = text
                    "manufacturer" -> if (manufacturer == null) manufacturer = text
                    "modelName" -> if (modelName == null) modelName = text
                    "UDN" -> if (udn == null) udn = text
                    "URLBase" -> if (urlBase == null) urlBase = text
                    "serviceType" -> if (inService) serviceType = text
                    "controlURL" -> if (inService) controlUrl = text
                }
            }
        )

        val base = urlBase?.takeIf { it.isNotBlank() } ?: location
        val av = avTransport?.let { resolve(base, it) } ?: return null
        val rc = renderingControl?.let { resolve(base, it) }
        val id = udn?.takeIf { it.isNotBlank() } ?: location
        return CastDevice(
            udn = id,
            friendlyName = friendlyName?.takeIf { it.isNotBlank() } ?: "TV",
            manufacturer = manufacturer.orEmpty(),
            modelName = modelName.orEmpty(),
            location = location,
            avTransportControlUrl = av,
            renderingControlUrl = rc
        )
    }

    /** [path] against [base]; null when either isn't a valid URI or the result isn't http(s). */
    fun resolve(base: String, path: String): String? = try {
        val uri = URI(base.trim()).resolve(URI(path.trim().replace(" ", "%20")))
        uri.toString().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    } catch (_: Exception) {
        null
    }
}
