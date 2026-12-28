package com.shinibourne.dutchman.data.cast

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/** Shared XmlPullParser helpers. Namespaces are ignored: elements are matched by local name. */
internal object XmlSupport {
    fun newParser(xml: String): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        return factory.newPullParser().also { it.setInput(StringReader(xml)) }
    }

    /** `u:Foo` -> `Foo`. */
    fun localName(parser: XmlPullParser): String = parser.name.substringAfter(':')

    /**
     * Calls [onLeaf] with `(localName, text)` for every element that has no child elements, in document order,
     * and [onStart] for every start tag. Returns false (instead of throwing) when the XML is malformed.
     */
    inline fun walk(
        xml: String,
        onStart: (String) -> Unit = {},
        onEnd: (String) -> Unit = {},
        onLeaf: (String, String) -> Unit
    ): Boolean {
        return try {
            val p = newParser(xml)
            val texts = ArrayList<StringBuilder>()
            val hasChild = ArrayList<Boolean>()
            var event = p.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        if (hasChild.isNotEmpty()) hasChild[hasChild.size - 1] = true
                        texts.add(StringBuilder())
                        hasChild.add(false)
                        onStart(localName(p))
                    }
                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                        if (texts.isNotEmpty()) texts[texts.size - 1].append(p.text)
                    }
                    XmlPullParser.END_TAG -> {
                        val text = texts.removeAt(texts.size - 1).toString()
                        val child = hasChild.removeAt(hasChild.size - 1)
                        val name = localName(p)
                        if (!child) onLeaf(name, text.trim())
                        onEnd(name)
                    }
                }
                event = p.next()
            }
            true
        } catch (_: org.xmlpull.v1.XmlPullParserException) {
            false
        } catch (_: java.io.IOException) {
            false
        }
    }
}
