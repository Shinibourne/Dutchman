package com.shinibourne.dutchman.logs

import com.shinibourne.dutchman.data.logs.LogRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LogRedactorTest {
    private fun clean(line: String) = LogRedactor.redact(line, listOf("SECRETKEY123"))

    @Test fun keysTokensHeadersAndLinksAreRemoved() {
        val lines = listOf(
            "key SECRETKEY123 used",
            "Authorization: Bearer abcdefgh12345678",
            "sent Bearer abcdefgh12345678",
            "?token=abcdefgh12345678&x=1",
            "apikey=abcdefgh12345678",
            "api_key=abcdefgh12345678",
            "{\"api_key\":\"abcdefgh12345678\"}",
            "x-api-key: abcdefgh12345678",
            "GET /stream/abcdefgh12345678 HTTP/1.1",
            "open http://127.0.0.1:8080/stream/abcdefgh12345678",
            "<-- 200 https://user:abcdefgh12345678@host.example/p/abcdefgh12345678?q=1",
            "{\"url\":\"https:\\/\\/host.example\\/abcdefgh12345678\"}",
            "route player/http%3A%2F%2F127.0.0.1%2Fstream%2Fabcdefgh12345678"
        )
        for (line in lines) {
            val out = clean(line)
            assertFalse(out, "abcdefgh12345678" in out || "SECRETKEY123" in out)
        }
    }

    @Test fun linksKeepSchemeAndHost() {
        assertEquals("GET https://host.example (12ms)", clean("GET https://host.example:443/a/b?c=d (12ms)"))
    }

    @Test fun normalLinesAreUntouched() {
        for (line in listOf(
            "12-23 11:09:00.000 100 101 I TvSources: total=12 packs=1 top3=[1080p/40/false]",
            "Discovery done: 2 device(s)",
            "Buffering 40% • 12 peers, token bucket refilled"
        )) assertEquals(line, clean(line))
    }

    @Test fun hidesTheMobileCountryAndNetwork() {
        assertEquals("{1.0 [redacted] [en_US] sw360dp}", LogRedactor.redact("{1.0 374mcc130mnc [en_US] sw360dp}"))
    }
}
