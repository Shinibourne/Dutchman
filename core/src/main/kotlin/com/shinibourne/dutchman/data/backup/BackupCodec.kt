package com.shinibourne.dutchman.data.backup

import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryCodec
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry
import okio.Buffer

/**
 * `{ "app": "dutchman", "format": 1, "exportedAt": <ms>, "stash": [...], "history": [...], "resume": { "<key>": {...} } }`
 *
 * Pure Kotlin (Moshi's streaming reader/writer). The stash and history lists use [LibraryCodec]. [decode] never
 * throws: anything wrong with the file comes back as [BackupParseResult.Rejected], and a single invalid entry inside
 * a list is dropped, as in the library itself.
 */
object BackupCodec {
    fun encode(document: BackupDocument): String {
        val buffer = Buffer()
        JsonWriter.of(buffer).use { writer ->
            writer.beginObject()
            writer.name("app").value(BackupFormat.APP)
            writer.name("format").value(BackupFormat.FORMAT.toLong())
            writer.name("exportedAt").value(document.exportedAt)
            writer.name("stash")
            LibraryCodec.writeStash(writer, document.stash)
            writer.name("history")
            LibraryCodec.writeHistory(writer, document.history)
            writer.name("resume")
            writeResume(writer, document.resume)
            writer.endObject()
        }
        return buffer.readUtf8()
    }

    fun decode(raw: String?): BackupParseResult {
        if (raw.isNullOrBlank()) return malformed()
        return try {
            val header = readHeader(raw)
            when {
                header.app != BackupFormat.APP ->
                    BackupParseResult.Rejected(RejectReason.WRONG_APP, BackupFormat.MESSAGE_WRONG_APP)
                header.format == null -> malformed()
                header.format != BackupFormat.FORMAT.toString() ->
                    BackupParseResult.Rejected(
                        RejectReason.UNSUPPORTED_FORMAT,
                        BackupFormat.unsupportedFormatMessage(header.format)
                    )
                else -> BackupParseResult.Ok(readDocument(raw))
            }
        } catch (e: Exception) {
            malformed()
        }
    }

    private fun malformed() = BackupParseResult.Rejected(RejectReason.MALFORMED, BackupFormat.MESSAGE_MALFORMED)

    /** [app] is null when missing or not a string; [format] is the number's text, or null when missing. */
    private class Header(val app: String?, val format: String?)

    /**
     * Reads "app" and "format" from a copy of the reader, so a file from another app or a newer format is reported as
     * that before its lists are looked at. Scanning the whole top-level object also rejects broken JSON here.
     */
    private fun readHeader(raw: String): Header {
        val reader = JsonReader.of(Buffer().writeUtf8(raw))
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) throw IllegalArgumentException("not an object")
        val scan = reader.peekJson()
        var app: String? = null
        var format: String? = null
        scan.beginObject()
        while (scan.hasNext()) {
            when (scan.nextName()) {
                "app" -> app = if (scan.peek() == JsonReader.Token.STRING) scan.nextString() else scan.skipValue().let { null }
                "format" -> format = when (scan.peek()) {
                    JsonReader.Token.NUMBER -> scan.nextString()
                    else -> scan.skipValue().let { "?" }
                }
                else -> scan.skipValue()
            }
        }
        scan.endObject()
        return Header(app, format)
    }

    private fun readDocument(raw: String): BackupDocument =
        JsonReader.of(Buffer().writeUtf8(raw)).use { reader ->
            var exportedAt = 0L
            var stash = emptyList<StashEntry>()
            var history = emptyList<HistoryEntry>()
            var resume = emptyMap<String, ResumeEntry>()
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "exportedAt" -> exportedAt = reader.nextLong()
                    "stash" -> stash = LibraryCodec.readStash(reader)
                    "history" -> history = LibraryCodec.readHistory(reader)
                    "resume" -> resume = readResume(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            // Anything after the document (a truncated or concatenated file) is malformed.
            check(reader.peek() == JsonReader.Token.END_DOCUMENT) { "trailing data" }
            BackupDocument(exportedAt, stash, history, resume)
        }

    private fun writeResume(writer: JsonWriter, resume: Map<String, ResumeEntry>) {
        writer.beginObject()
        for ((key, e) in resume.toSortedMap()) {
            writer.name(key)
            writer.beginObject()
            writer.name("positionMs").value(e.positionMs)
            writer.name("durationMs").value(e.durationMs)
            writer.name("infoHash").value(e.infoHash)
            e.fileIdx?.let { writer.name("fileIdx").value(it.toLong()) }
            writer.endObject()
        }
        writer.endObject()
    }

    private fun readResume(reader: JsonReader): Map<String, ResumeEntry> {
        val out = linkedMapOf<String, ResumeEntry>()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            var positionMs: Long? = null
            var durationMs: Long? = null
            var infoHash: String? = null
            var fileIdx: Int? = null
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "positionMs" -> positionMs = reader.nextLong()
                    "durationMs" -> durationMs = reader.nextLong()
                    "infoHash" -> infoHash = reader.nextString()
                    "fileIdx" ->
                        fileIdx = if (reader.peek() == JsonReader.Token.NULL) reader.nextNull<Any>().let { null } else reader.nextInt()
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (key.isNotBlank() && positionMs != null && positionMs >= 0 && durationMs != null && infoHash != null) {
                val entry = ResumeEntry(positionMs, durationMs, infoHash, fileIdx?.takeIf { it >= 0 })
                // The resume store keeps entries as text; one that does not read back (a ';' in the hash) is dropped.
                if (ResumeEntry.decode(entry.encode()) == entry) out[key] = entry
            }
        }
        reader.endObject()
        return out
    }
}
