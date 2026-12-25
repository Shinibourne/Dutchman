package com.shinibourne.dutchman.backup

import com.squareup.moshi.JsonReader
import com.shinibourne.dutchman.data.backup.BackupCodec
import com.shinibourne.dutchman.data.backup.BackupDocument
import com.shinibourne.dutchman.data.backup.BackupFormat
import com.shinibourne.dutchman.data.backup.BackupParseResult
import com.shinibourne.dutchman.data.backup.RejectReason
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class BackupCodecTest {
    private fun stash(id: Int, at: Long, kind: LibraryKind = LibraryKind.MOVIE, poster: String? = "https://img/$id.jpg") =
        StashEntry(kind, id, "Title $id", poster, at)

    private fun history(id: Int, at: Long, kind: LibraryKind = LibraryKind.MOVIE, season: Int? = null, episode: Int? = null) =
        HistoryEntry(kind, id, "Title $id", "https://img/$id.jpg", season, episode, 60_000, 600_000, at)

    private fun document() = BackupDocument(
        exportedAt = 1_700_000_000_000,
        stash = listOf(stash(3, 300), stash(2, 200, LibraryKind.TV, poster = null), stash(1, 100, LibraryKind.ANIME)),
        history = listOf(history(5, 500, LibraryKind.TV, 2, 4), history(4, 400), history(6, 300, LibraryKind.ANIME, episode = 12)),
        resume = mapOf(
            "603" to ResumeEntry(95_000, 8_160_000, "a".repeat(40), 2),
            "1399:2:4" to ResumeEntry(30_000, -1, "b".repeat(40), null),
            "anilist:21:12" to ResumeEntry(12_000, 1_440_000, "c".repeat(40), 0)
        )
    )

    private fun decodeOk(raw: String): BackupDocument =
        (BackupCodec.decode(raw) as BackupParseResult.Ok).document

    private fun assertRejected(raw: String?, reason: RejectReason): BackupParseResult.Rejected {
        val result = BackupCodec.decode(raw)
        assertTrue("expected rejection, got $result", result is BackupParseResult.Rejected)
        result as BackupParseResult.Rejected
        assertEquals(reason, result.reason)
        assertTrue(result.message.isNotBlank())
        return result
    }

    // --- round trip ---

    @Test
    fun documentRoundTrips() {
        val doc = document()
        assertEquals(doc, decodeOk(BackupCodec.encode(doc)))
    }

    @Test
    fun emptyDocumentRoundTrips() {
        val doc = BackupDocument(0, emptyList(), emptyList(), emptyMap())
        assertEquals(doc, decodeOk(BackupCodec.encode(doc)))
    }

    @Test
    fun specialCharactersRoundTrip() {
        val doc = BackupDocument(
            1, listOf(stash(1, 1).copy(title = "Quote \" and unicode ☠ \\ title")), emptyList(),
            mapOf("key \"with\" quotes" to ResumeEntry(1, 2, "d".repeat(40), 1))
        )
        assertEquals(doc, decodeOk(BackupCodec.encode(doc)))
    }

    @Test
    fun encodedFileHasExactlyTheDocumentedShape() {
        val reader = JsonReader.of(Buffer().writeUtf8(BackupCodec.encode(document())))
        @Suppress("UNCHECKED_CAST")
        val root = reader.readJsonValue() as Map<String, Any?>
        // Nothing beyond these keys: no settings, no API keys, no debrid key.
        assertEquals(setOf("app", "format", "exportedAt", "stash", "history", "resume"), root.keys)
        assertEquals("dutchman", root["app"])
        assertEquals(1.0, root["format"])
        assertEquals(1_700_000_000_000.0, root["exportedAt"])
        @Suppress("UNCHECKED_CAST")
        val resume = root["resume"] as Map<String, Map<String, Any?>>
        assertEquals(setOf("positionMs", "durationMs", "infoHash", "fileIdx"), resume.getValue("603").keys)
        assertEquals(setOf("positionMs", "durationMs", "infoHash"), resume.getValue("1399:2:4").keys)
    }

    @Test
    fun encodeIsDeterministic() {
        assertEquals(BackupCodec.encode(document()), BackupCodec.encode(document()))
    }

    // --- tolerated input ---

    @Test
    fun missingListsReadAsEmpty() {
        val doc = decodeOk("""{"app":"dutchman","format":1}""")
        assertEquals(BackupDocument(0, emptyList(), emptyList(), emptyMap()), doc)
    }

    @Test
    fun keyOrderDoesNotMatter() {
        val doc = decodeOk("""{"resume":{"1":{"positionMs":5,"durationMs":9,"infoHash":"h","fileIdx":3}},"format":1,"stash":[],"app":"dutchman"}""")
        assertEquals(mapOf("1" to ResumeEntry(5, 9, "h", 3)), doc.resume)
    }

    @Test
    fun unknownFieldsAreIgnored() {
        val doc = decodeOk(
            """{"app":"dutchman","format":1,"extra":{"a":[1,2]},"stash":[{"kind":"MOVIE","id":1,"title":"T","addedAt":5,"x":1}],
               "resume":{"1":{"positionMs":5,"durationMs":9,"infoHash":"h","note":"n"}}}"""
        )
        assertEquals(listOf(StashEntry(LibraryKind.MOVIE, 1, "T", null, 5)), doc.stash)
        assertEquals(ResumeEntry(5, 9, "h", null), doc.resume["1"])
    }

    @Test
    fun invalidEntriesAreDroppedAndTheRestKept() {
        val doc = decodeOk(
            """{"app":"dutchman","format":1,
               "stash":[{"kind":"MOVIE","id":1,"title":"","addedAt":5},{"kind":"TV","id":2,"title":"Ok","addedAt":6},{"kind":"NEW","id":3,"title":"X","addedAt":7}],
               "resume":{"neg":{"positionMs":-1,"durationMs":9,"infoHash":"h"},"nohash":{"positionMs":1,"durationMs":9},"ok":{"positionMs":1,"durationMs":9,"infoHash":"h","fileIdx":-1}}}"""
        )
        assertEquals(listOf(StashEntry(LibraryKind.TV, 2, "Ok", null, 6)), doc.stash)
        assertEquals(mapOf("ok" to ResumeEntry(1, 9, "h", null)), doc.resume)
    }

    @Test
    fun resumeEntryTheResumeStoreCouldNotReadBackIsDropped() {
        val doc = decodeOk(
            """{"app":"dutchman","format":1,"resume":{"bad":{"positionMs":1,"durationMs":9,"infoHash":"a;b"},"ok":{"positionMs":1,"durationMs":9,"infoHash":"h"}}}"""
        )
        assertEquals(setOf("ok"), doc.resume.keys)
    }

    // --- rejection: malformed ---

    @Test
    fun emptyAndBlankInputAreMalformed() {
        assertRejected(null, RejectReason.MALFORMED)
        assertRejected("", RejectReason.MALFORMED)
        assertRejected("   \n", RejectReason.MALFORMED)
    }

    @Test
    fun brokenJsonIsMalformed() {
        assertRejected("not json", RejectReason.MALFORMED)
        assertRejected("""{"app":"dutchman","format":1,"stash":[""", RejectReason.MALFORMED)
        assertRejected("""{"app":"dutchman","format":1,"stash":[{"kind":"MOVIE"]}""", RejectReason.MALFORMED)
    }

    @Test
    fun truncatedRealBackupIsMalformed() {
        val encoded = BackupCodec.encode(document())
        assertRejected(encoded.dropLast(10), RejectReason.MALFORMED)
    }

    @Test
    fun topLevelThatIsNotAnObjectIsMalformed() {
        assertRejected("[]", RejectReason.MALFORMED)
        assertRejected("42", RejectReason.MALFORMED)
        assertRejected("\"dutchman\"", RejectReason.MALFORMED)
    }

    @Test
    fun trailingDataIsMalformed() {
        assertRejected(BackupCodec.encode(document()) + "{}", RejectReason.MALFORMED)
        assertRejected(BackupCodec.encode(document()) + "garbage", RejectReason.MALFORMED)
    }

    @Test
    fun wrongShapeOfAListIsMalformed() {
        assertRejected("""{"app":"dutchman","format":1,"stash":"nope"}""", RejectReason.MALFORMED)
        assertRejected("""{"app":"dutchman","format":1,"history":{}}""", RejectReason.MALFORMED)
        assertRejected("""{"app":"dutchman","format":1,"resume":[]}""", RejectReason.MALFORMED)
        assertRejected("""{"app":"dutchman","format":1,"resume":{"1":5}}""", RejectReason.MALFORMED)
    }

    @Test
    fun wrongValueTypeInAnEntryIsMalformed() {
        assertRejected("""{"app":"dutchman","format":1,"resume":{"1":{"positionMs":"abc","durationMs":9,"infoHash":"h"}}}""", RejectReason.MALFORMED)
    }

    @Test
    fun missingFormatIsMalformed() {
        assertRejected("""{"app":"dutchman"}""", RejectReason.MALFORMED)
    }

    // --- rejection: wrong app ---

    @Test
    fun otherAppIsRejected() {
        assertRejected("""{"app":"other","format":1,"stash":[],"history":[],"resume":{}}""", RejectReason.WRONG_APP)
        assertRejected("""{"app":"Dutchman","format":1}""", RejectReason.WRONG_APP)
    }

    @Test
    fun missingOrNonStringAppIsRejected() {
        assertRejected("""{"format":1,"stash":[]}""", RejectReason.WRONG_APP)
        assertRejected("""{}""", RejectReason.WRONG_APP)
        assertRejected("""{"app":5,"format":1}""", RejectReason.WRONG_APP)
        assertRejected("""{"app":null,"format":1}""", RejectReason.WRONG_APP)
    }

    @Test
    fun anotherAppsJsonIsRejectedAsWrongApp() {
        assertRejected("""{"version":1,"stash":[],"history":[]}""", RejectReason.WRONG_APP)
    }

    // --- rejection: unknown format ---

    @Test
    fun unknownFormatIsRejectedBeforeItsListsAreRead() {
        val result = assertRejected(
            """{"app":"dutchman","format":2,"stash":"a different shape","resume":[1,2]}""", RejectReason.UNSUPPORTED_FORMAT
        )
        assertTrue(result.message.contains("format 2"))
    }

    @Test
    fun otherFormatValuesAreUnsupported() {
        assertRejected("""{"app":"dutchman","format":0}""", RejectReason.UNSUPPORTED_FORMAT)
        assertRejected("""{"app":"dutchman","format":1.5}""", RejectReason.UNSUPPORTED_FORMAT)
        assertRejected("""{"app":"dutchman","format":"1"}""", RejectReason.UNSUPPORTED_FORMAT)
        assertRejected("""{"app":"dutchman","format":null}""", RejectReason.UNSUPPORTED_FORMAT)
    }

    // --- file name ---

    @Test
    fun defaultFileNameUsesTheLocalDay() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.DECEMBER, 9, 23, 30) }.timeInMillis
        assertEquals("dutchman-backup-2026-12-09.json", BackupFormat.defaultFileName(now, utc))
        assertEquals("dutchman-backup-2026-12-10.json", BackupFormat.defaultFileName(now, TimeZone.getTimeZone("GMT+02:00")))
    }
}
