package com.shinibourne.dutchman.data.library

import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import okio.Buffer

/**
 * JSON for the library lists. Pure Kotlin (Moshi's streaming reader/writer, no Android classes), so it is unit-tested
 * on the JVM and a later backup can reuse [encodeDocument] / [decodeDocument].
 *
 * Decoding never throws: malformed JSON gives an empty list, and a single entry that is invalid is dropped.
 */
object LibraryCodec {
    private const val DOCUMENT_VERSION = 1

    fun encodeStash(entries: List<StashEntry>): String = write { writeStash(it, entries) }

    fun decodeStash(raw: String?): List<StashEntry> = read(raw, emptyList()) { readStash(it) }

    fun encodeHistory(entries: List<HistoryEntry>): String = write { writeHistory(it, entries) }

    fun decodeHistory(raw: String?): List<HistoryEntry> = read(raw, emptyList()) { readHistory(it) }

    fun encodeDocument(document: LibraryDocument): String = write { writer ->
        writer.beginObject()
        writer.name("version").value(DOCUMENT_VERSION.toLong())
        writer.name("stash")
        writeStash(writer, document.stash)
        writer.name("history")
        writeHistory(writer, document.history)
        writer.endObject()
    }

    fun decodeDocument(raw: String?): LibraryDocument =
        read(raw, LibraryDocument(emptyList(), emptyList())) { reader ->
            var stash = emptyList<StashEntry>()
            var history = emptyList<HistoryEntry>()
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "stash" -> stash = readStash(reader)
                    "history" -> history = readHistory(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            LibraryDocument(stash, history)
        }

    private inline fun write(block: (JsonWriter) -> Unit): String {
        val buffer = Buffer()
        JsonWriter.of(buffer).use(block)
        return buffer.readUtf8()
    }

    private inline fun <T> read(raw: String?, fallback: T, block: (JsonReader) -> T): T {
        if (raw.isNullOrBlank()) return fallback
        return try {
            JsonReader.of(Buffer().writeUtf8(raw)).use { reader ->
                val value = block(reader)
                // Anything after the value (a truncated or concatenated file) is malformed.
                if (reader.peek() != JsonReader.Token.END_DOCUMENT) fallback else value
            }
        } catch (e: Exception) {
            fallback
        }
    }

    // --- stash ---

    internal fun writeStash(writer: JsonWriter, entries: List<StashEntry>) {
        writer.beginArray()
        for (e in entries) {
            writer.beginObject()
            writer.name("kind").value(e.kind.name)
            writer.name("id").value(e.id.toLong())
            writer.name("title").value(e.title)
            e.posterUrl?.let { writer.name("posterUrl").value(it) }
            writer.name("addedAt").value(e.addedAt)
            writer.endObject()
        }
        writer.endArray()
    }

    internal fun readStash(reader: JsonReader): List<StashEntry> {
        val out = mutableListOf<StashEntry>()
        reader.beginArray()
        while (reader.hasNext()) {
            var kind: LibraryKind? = null
            var id: Int? = null
            var title: String? = null
            var posterUrl: String? = null
            var addedAt: Long? = null
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "kind" -> kind = reader.nextKind()
                    "id" -> id = reader.nextInt()
                    "title" -> title = reader.nextString()
                    "posterUrl" -> posterUrl = reader.nextNullableString()
                    "addedAt" -> addedAt = reader.nextLong()
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (kind != null && id != null && !title.isNullOrBlank() && addedAt != null) {
                out += StashEntry(kind, id, title, posterUrl, addedAt)
            }
        }
        reader.endArray()
        return out
    }

    // --- history ---

    internal fun writeHistory(writer: JsonWriter, entries: List<HistoryEntry>) {
        writer.beginArray()
        for (e in entries) {
            writer.beginObject()
            writer.name("kind").value(e.kind.name)
            writer.name("id").value(e.id.toLong())
            writer.name("title").value(e.title)
            e.posterUrl?.let { writer.name("posterUrl").value(it) }
            e.season?.let { writer.name("season").value(it.toLong()) }
            e.episode?.let { writer.name("episode").value(it.toLong()) }
            writer.name("positionMs").value(e.positionMs)
            writer.name("durationMs").value(e.durationMs)
            writer.name("updatedAt").value(e.updatedAt)
            writer.endObject()
        }
        writer.endArray()
    }

    internal fun readHistory(reader: JsonReader): List<HistoryEntry> {
        val out = mutableListOf<HistoryEntry>()
        reader.beginArray()
        while (reader.hasNext()) {
            var kind: LibraryKind? = null
            var id: Int? = null
            var title: String? = null
            var posterUrl: String? = null
            var season: Int? = null
            var episode: Int? = null
            var positionMs: Long? = null
            var durationMs: Long? = null
            var updatedAt: Long? = null
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "kind" -> kind = reader.nextKind()
                    "id" -> id = reader.nextInt()
                    "title" -> title = reader.nextString()
                    "posterUrl" -> posterUrl = reader.nextNullableString()
                    "season" -> season = reader.nextNullableInt()
                    "episode" -> episode = reader.nextNullableInt()
                    "positionMs" -> positionMs = reader.nextLong()
                    "durationMs" -> durationMs = reader.nextLong()
                    "updatedAt" -> updatedAt = reader.nextLong()
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (kind != null && id != null && !title.isNullOrBlank() &&
                positionMs != null && positionMs >= 0 && durationMs != null && updatedAt != null
            ) {
                out += HistoryEntry(kind, id, title, posterUrl, season, episode, positionMs, durationMs, updatedAt)
            }
        }
        reader.endArray()
        return out
    }

    /** An unknown kind (a newer app wrote it) reads as null, which drops the entry. */
    private fun JsonReader.nextKind(): LibraryKind? {
        val name = nextString()
        return LibraryKind.entries.firstOrNull { it.name == name }
    }

    private fun JsonReader.nextNullableString(): String? =
        if (peek() == JsonReader.Token.NULL) nextNull<Any>().let { null } else nextString()

    private fun JsonReader.nextNullableInt(): Int? =
        if (peek() == JsonReader.Token.NULL) nextNull<Any>().let { null } else nextInt()
}
