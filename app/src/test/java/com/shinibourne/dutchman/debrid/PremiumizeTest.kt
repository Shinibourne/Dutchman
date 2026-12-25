package com.shinibourne.dutchman.debrid

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.debrid.DebridException
import com.shinibourne.dutchman.data.debrid.DebridFiles
import com.shinibourne.dutchman.data.debrid.DebridPrefs
import com.shinibourne.dutchman.data.debrid.DebridService
import com.shinibourne.dutchman.data.debrid.PremiumizeProvider
import com.shinibourne.dutchman.data.debrid.PremiumizeResponses
import com.shinibourne.dutchman.data.debrid.RetryPolicy
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PremiumizeTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val option = TorrentOption(hash, null, "1080p", null, 1, "x", null, emptyList(), "")

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("premiumize/$name.json")!!.readText()

    private fun body(name: String) = PremiumizeResponses.body(200, fixture(name))

    private fun client(requests: MutableList<Request>, answer: (Request) -> String) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            requests.add(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer(chain.request()).toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    private fun episode(number: Int) = EpisodeTarget(number, 1, isTv = true)

    @Test fun parsesAccount() {
        val account = PremiumizeResponses.account(body("account_info"), nowMs = 1_790_000_000_000)
        assertEquals("Connected · Premium · until 2027-01-15 · 42% of fair use used", account.summary)
        val free = PremiumizeResponses.account(mapOf("premium_until" to null))
        assertEquals("Connected · Free", free.summary)
    }

    @Test fun parsesCacheCheckInOrder() {
        assertEquals(listOf("a"), PremiumizeResponses.cached(body("cache_check"), listOf("a", "b")))
    }

    @Test fun parsesContentWithoutTranscodedLinks() {
        val items = PremiumizeResponses.content(body("directdl_pack"))
        assertEquals(4, items.size)
        assertEquals(2_345_678_901L, items[1].size)
        assertEquals("https://cdn.example/e02", items[1].link)
    }

    @Test fun cacheCheckSendsBatchesOfOneHundred() = runBlocking {
        val requests = mutableListOf<Request>()
        val provider = PremiumizeProvider("key", client(requests) { fixture("cache_check") }, sleep = {})
        val hashes = (0 until 250).map { "%040x".format(it) }
        val found = provider.checkCached(hashes)
        assertEquals(listOf(100, 100, 50), requests.map { (it.body as FormBody).size })
        assertEquals("items[]", (requests[0].body as FormBody).name(0))
        assertEquals("Bearer key", requests[0].header("Authorization"))
        // The fixture answers "first cached" for every batch.
        assertEquals(setOf(hashes[0], hashes[100], hashes[200]), found.keys)
        assertEquals(DebridFiles.UNLISTED, found[hashes[0]])
        assertTrue(DebridFiles.offers(found.getValue(hashes[0]), null, episode(9)))
        assertTrue(!DebridFiles.offers(emptyList(), null, null))
    }

    @Test fun picksFromContentAndKeepsTheListingForTheNextEpisode() = runBlocking {
        var now = 0L
        val requests = mutableListOf<Request>()
        val provider = PremiumizeProvider(
            "key", client(requests) { fixture("directdl_pack") }, sleep = {}, nowMs = { now }
        )
        val first = provider.resolve(option, episode(1))
        assertEquals("https://cdn.example/e01", first.url)
        assertEquals("Show.S01E01.1080p.mkv", first.fileName)
        assertEquals("https://cdn.example/e02", provider.resolve(option, episode(2)).url)
        assertEquals(1, requests.size)

        // An expired link and an old listing both ask again.
        assertEquals(first.url, provider.refresh(first).url)
        assertEquals(2, requests.size)
        now = 31 * 60_000L
        provider.resolve(option, episode(2))
        assertEquals(3, requests.size)
    }

    @Test fun missingEpisodeFails() {
        val provider = PremiumizeProvider("key", client(mutableListOf()) { fixture("directdl_pack") }, sleep = {})
        val error = assertThrows(DebridException::class.java) {
            runBlocking { provider.resolve(option, episode(7)) }
        }
        assertEquals("NO_FILE", error.code)
    }

    @Test fun errorEnvelopes() {
        for (name in listOf("error_auth", "error_not_logged_in")) {
            val auth = assertThrows(DebridException::class.java) { body(name) }
            assertEquals("Check your Premiumize key", auth.message)
            assertNull(RetryPolicy.delayMs(auth.httpStatus, auth.code, 0))
        }
        val limit = assertThrows(DebridException::class.java) { body("error_limit") }
        assertEquals("Fair use limit reached.", limit.message)
        assertNull(RetryPolicy.delayMs(limit.httpStatus, limit.code, 0))
        val rate = assertThrows(DebridException::class.java) { body("error_rate_limit") }
        assertEquals(429, rate.httpStatus)
        assertEquals(10_000L, RetryPolicy.delayMs(rate.httpStatus, rate.code, 0))
        val server = assertThrows(DebridException::class.java) { PremiumizeResponses.body(502, "<html>") }
        assertEquals(2_000L, RetryPolicy.delayMs(server.httpStatus, server.code, 0))
    }

    @Test fun keysAreStoredPerProvider() {
        val prefs = mutablePreferencesOf(stringPreferencesKey("debrid_key") to "old-torbox")
        // A key saved before there was a choice is TorBox's.
        assertEquals(DebridService.TORBOX, DebridPrefs.read(prefs).service)
        assertEquals("old-torbox", DebridPrefs.read(prefs).key)

        DebridPrefs.select(prefs, DebridService.PREMIUMIZE)
        assertNull(DebridPrefs.read(prefs).key)
        DebridPrefs.saveKey(prefs, DebridService.PREMIUMIZE, "pm")
        assertEquals("pm", DebridPrefs.read(prefs).key)

        DebridPrefs.select(prefs, DebridService.TORBOX)
        assertEquals("old-torbox", DebridPrefs.read(prefs).key)
        DebridPrefs.removeKey(prefs, DebridService.TORBOX)
        assertNull(DebridPrefs.read(prefs).key)
        DebridPrefs.select(prefs, DebridService.PREMIUMIZE)
        assertEquals("pm", DebridPrefs.read(prefs).key)
    }
}
