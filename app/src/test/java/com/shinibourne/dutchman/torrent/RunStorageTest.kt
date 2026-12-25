package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.RunStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RunStorageTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun runIdsAreUniqueAndDirsSeparate() {
        val root = tmp.newFolder("torrents")
        val a = RunStorage.newRunId()
        val b = RunStorage.newRunId()
        assertNotEquals(a, b)
        assertNotEquals(RunStorage.runDir(root, a), RunStorage.runDir(root, b))
        assertEquals(root, RunStorage.runDir(root, a).parentFile)
    }

    @Test fun staleCleanupKeepsOnlyTheCurrentRun() {
        val root = tmp.newFolder("torrents")
        val keep = File(root, "current").apply { mkdirs() }
        File(keep, "movie.mkv").writeText("x")
        val old = File(root, "old-run").apply { mkdirs() }
        File(old, "sub/movie.mkv").apply { parentFile.mkdirs(); writeText("y") }
        val legacy = File(root, "legacy.part").apply { writeText("z") }

        val stale = RunStorage.staleEntries(root, "current")
        assertEquals(setOf("old-run", "legacy.part"), stale.map { it.name }.toSet())
        assertEquals(2, RunStorage.deleteAll(stale))

        assertTrue(File(keep, "movie.mkv").exists())
        assertFalse(old.exists())
        assertFalse(legacy.exists())
    }

    @Test fun missingRootHasNoStaleEntries() {
        assertEquals(emptyList<File>(), RunStorage.staleEntries(File(tmp.root, "nope"), "x"))
    }

    @Test fun runStartedLaterIsNotInEarlierList() {
        val root = tmp.newFolder("torrents")
        File(root, "a").mkdirs()
        val listForB = RunStorage.staleEntries(root, "b") // taken when B starts
        File(root, "b").mkdirs() // B's run creates its directory afterwards
        RunStorage.deleteAll(listForB)
        assertTrue(File(root, "b").exists())
        assertFalse(File(root, "a").exists())
    }
}
