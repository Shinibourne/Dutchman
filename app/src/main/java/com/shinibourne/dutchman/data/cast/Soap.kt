package com.shinibourne.dutchman.data.cast

/** The outcome of one SOAP call. */
sealed interface SoapResult {
    /** [values] holds every leaf element of the response by local name (e.g. `RelTime`, `CurrentTransportState`). */
    data class Ok(val values: Map<String, String>) : SoapResult

    data class Fault(val code: Int?, val description: String?) : SoapResult

    /** Not XML, or XML with neither a fault nor any response values. */
    data object Unreadable : SoapResult
}

object Soap {
    const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:1"

    /** The `SOAPACTION` header value, quotes included. */
    fun actionHeader(serviceType: String, action: String): String = "\"$serviceType#$action\""

    /** A request body. Argument values are XML-escaped here, so pass raw text (an already built DIDL as well). */
    fun envelope(serviceType: String, action: String, args: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        sb.append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
        sb.append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
        sb.append("<u:").append(action).append(" xmlns:u=\"").append(serviceType).append("\">")
        for ((name, value) in args) {
            sb.append('<').append(name).append('>').append(Didl.escape(value)).append("</").append(name).append('>')
        }
        sb.append("</u:").append(action).append("></s:Body></s:Envelope>")
        return sb.toString()
    }

    /** Reads a success or fault body; used for HTTP 200 and for the HTTP 500 a fault comes with. */
    fun parse(body: String): SoapResult {
        val values = LinkedHashMap<String, String>()
        var fault = false
        val wellFormed = XmlSupport.walk(
            body,
            onStart = { name -> if (name == "Fault") fault = true },
            // `<u:PlayResponse/>` is a leaf too, but it is the response itself, not a value.
            onLeaf = { name, text -> if (!(name.endsWith("Response") && text.isEmpty())) values.putIfAbsent(name, text) }
        )
        if (fault) {
            return SoapResult.Fault(
                code = values["errorCode"]?.toIntOrNull(),
                description = values["errorDescription"] ?: values["faultstring"]
            )
        }
        if (!wellFormed && values.isEmpty()) return SoapResult.Unreadable
        // A response element with no children is a valid empty answer (Play, Pause, ...).
        return SoapResult.Ok(values)
    }
}
