package com.shinibourne.dutchman.debrid

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.debrid.DebridException
import com.shinibourne.dutchman.data.debrid.TorBoxProvider
import com.shinibourne.dutchman.data.debrid.TorBoxResponses
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TorBoxTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("torbox/$name.json")!!.readText()

    private fun data(name: String) = TorBoxResponses.data(200, fixture(name))

    /** A client that answers from fixtures, chosen by the last path segment; records the paths asked. */
    private fun client(paths: MutableList<String>, answer: (String) -> String) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val path = chain.request().url.pathSegments.last()
            paths.add(path)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(fixture(answer(path)).toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    @Test fun parsesCheckCached() {
        assertEquals(2, TorBoxResponses.cached(data("checkcached"))[hash]?.size)
        assertTrue(TorBoxResponses.cached(data("checkcached_empty")).isEmpty())
        assertTrue(TorBoxResponses.cached(null).isEmpty())
    }

    @Test fun parsesCreateMyListAndLink() {
        assertEquals(42L, TorBoxResponses.createdId(data("create_ok")))
        assertTrue(TorBoxResponses.torrents(data("mylist_ready")).single().ready)
        assertFalse(TorBoxResponses.torrents(data("mylist_notready")).single().ready)
        assertEquals("https://cdn.example/file?sig=abc", TorBoxResponses.link(data("requestdl")))
    }

    @Test fun errorEnvelopes() {
        val auth = assertThrows(DebridException::class.java) { data("error_bad_token") }
        assertEquals("Check your TorBox key", auth.message)
        val limit = assertThrows(DebridException::class.java) { data("error_limit") }
        assertEquals("You have too many active downloads.", limit.message)
        val duplicate = assertThrows(DebridException::class.java) { data("create_duplicate") }
        assertEquals("DUPLICATE_ITEM", duplicate.code)
        assertEquals("HTTP_502", assertThrows(DebridException::class.java) { TorBoxResponses.data(502, "<html>") }.code)
    }

    @Test fun duplicateIsFoundInMyListAndNextEpisodeReusesTheTorrent() = runBlocking {
        val paths = mutableListOf<String>()
        val provider = TorBoxProvider("key", client(paths) { path ->
            when (path) {
                "createtorrent" -> "create_duplicate"
                "mylist" -> "mylist_ready"
                else -> "requestdl"
            }
        }, sleep = {})
        val option = TorrentOption(hash, null, "1080p", null, 1, "x", null, emptyList(), "")
        assertEquals(0, provider.resolve(option, EpisodeTarget(1, 1, isTv = true)).fileId)
        paths.clear()
        assertEquals(1, provider.resolve(option, EpisodeTarget(2, 1, isTv = true)).fileId)
        assertEquals(listOf("mylist", "requestdl"), paths)
    }
}
