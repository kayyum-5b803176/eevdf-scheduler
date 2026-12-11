package com.eevdf.capabilities.filemanager

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileOpsTest {

    private lateinit var root: File

    @Before fun setUp() { root = Files.createTempDirectory("fm-test").toFile() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun file(path: String, text: String = "x"): File =
        File(root, path).also { it.parentFile?.mkdirs(); it.writeText(text) }

    private fun dir(path: String): File = File(root, path).also { it.mkdirs() }

    private val keepBoth = ConflictResolver { Resolution(Choice.KEEP_BOTH) }
    private fun always(choice: Choice) = ConflictResolver { Resolution(choice, applyToAll = true) }

    // ── names ─────────────────────────────────────────────────────────────────

    @Test fun uniqueNameAddsANumberBeforeTheExtension() {
        file("a.txt")
        file("a (1).txt")
        assertEquals("a (2).txt", FileOps.uniqueName(root, "a.txt").name)
        assertEquals("fresh.txt", FileOps.uniqueName(root, "fresh.txt").name)
    }

    @Test fun checkNameRejectsBadAndTakenNames() {
        file("taken.txt")
        assertNotNull(FileOps.checkName("", root))
        assertNotNull(FileOps.checkName("..", root))
        assertNotNull(FileOps.checkName("a/b", root))
        assertNotNull(FileOps.checkName("taken.txt", root))
        assertNull(FileOps.checkName("free.txt", root))
    }

    @Test fun renamingToItsOwnNameIsNotAConflict() {
        val f = file("same.txt")
        assertNull(FileOps.checkName("same.txt", root, except = f))
    }

    // ── create / rename / delete ──────────────────────────────────────────────

    @Test fun createRenameAndDelete() {
        val folder = FileOps.createFolder(root, "docs")
        assertNotNull(folder)
        assertTrue(folder!!.isDirectory)
        val created = FileOps.createFile(folder, "n.txt")
        assertNotNull(created)
        val renamed = FileOps.rename(created!!, "m.txt")
        assertEquals("m.txt", renamed!!.name)
        assertFalse(created.exists())
        assertTrue(FileOps.deleteTree(folder))
        assertFalse(folder.exists())
    }

    // ── copy / move ───────────────────────────────────────────────────────────

    @Test fun copyKeepsTheSourceAndCopiesFolders() {
        file("src/a.txt", "A")
        file("src/sub/b.txt", "B")
        val dest = dir("dest")
        val result = FileOps.copy(listOf(File(root, "src")), dest, keepBoth)
        assertTrue(result.ok)
        assertEquals("A", File(root, "dest/src/a.txt").readText())
        assertEquals("B", File(root, "dest/src/sub/b.txt").readText())
        assertTrue(File(root, "src/a.txt").exists())
    }

    @Test fun moveRemovesTheSource() {
        file("a.txt", "A")
        val dest = dir("dest")
        val result = FileOps.move(listOf(File(root, "a.txt")), dest, keepBoth)
        assertTrue(result.ok)
        assertFalse(File(root, "a.txt").exists())
        assertEquals("A", File(dest, "a.txt").readText())
        assertEquals(1, result.placed.size)
    }

    @Test fun conflictKeepBothNumbersTheNewCopy() {
        file("a.txt", "new")
        file("dest/a.txt", "old")
        FileOps.copy(listOf(File(root, "a.txt")), File(root, "dest"), keepBoth)
        assertEquals("old", File(root, "dest/a.txt").readText())
        assertEquals("new", File(root, "dest/a (1).txt").readText())
    }

    @Test fun conflictReplaceOverwrites() {
        file("a.txt", "new")
        file("dest/a.txt", "old")
        FileOps.copy(listOf(File(root, "a.txt")), File(root, "dest"), always(Choice.REPLACE))
        assertEquals("new", File(root, "dest/a.txt").readText())
    }

    @Test fun conflictSkipLeavesTheTargetAndCountsIt() {
        file("a.txt", "new")
        file("dest/a.txt", "old")
        val result = FileOps.copy(listOf(File(root, "a.txt")), File(root, "dest"), always(Choice.SKIP))
        assertEquals("old", File(root, "dest/a.txt").readText())
        assertEquals(1, result.skipped)
    }

    @Test fun conflictCancelStopsTheJob() {
        file("a.txt")
        file("b.txt")
        file("dest/a.txt", "old")
        file("dest/b.txt", "old")
        val result = FileOps.copy(
            listOf(File(root, "a.txt"), File(root, "b.txt")), File(root, "dest"),
            ConflictResolver { Resolution(Choice.CANCEL) },
        )
        assertTrue(result.cancelled)
        assertEquals("old", File(root, "dest/b.txt").readText())
    }

    @Test fun aFolderCannotBeCopiedIntoItself() {
        val src = dir("src")
        val inner = dir("src/inner")
        val result = FileOps.copy(listOf(src), inner, keepBoth)
        assertFalse(result.ok)
        assertFalse(File(src, "inner/src").exists())
    }

    @Test fun cancelBeforeStartDoesNothing() {
        file("a.txt")
        val dest = dir("dest")
        val control = JobControl().also { it.cancel() }
        val result = FileOps.copy(listOf(File(root, "a.txt")), dest, keepBoth, control)
        assertTrue(result.cancelled)
        assertFalse(File(dest, "a.txt").exists())
    }

    @Test fun progressReachesTheTotal() {
        file("a.txt", "x".repeat(1000))
        val dest = dir("dest")
        var lastDone = -1L
        var lastTotal = -1L
        FileOps.copy(listOf(File(root, "a.txt")), dest, keepBoth, JobControl(), ProgressSink { done, total, _ ->
            lastDone = done; lastTotal = total
        })
        assertEquals(1000L, lastTotal)
        assertEquals(lastTotal, lastDone)
    }

    // ── zip ───────────────────────────────────────────────────────────────────

    @Test fun zipThenUnzipRoundTrips() {
        file("src/a.txt", "A")
        file("src/sub/b.txt", "B")
        val zip = File(root, "out.zip")
        assertTrue(FileOps.zip(listOf(File(root, "src")), zip).ok)
        val names = FileOps.listZip(zip).map { it.name }
        assertTrue(names.any { it.endsWith("a.txt") })
        assertTrue(names.any { it.endsWith("b.txt") })
        val out = File(root, "out")
        assertTrue(FileOps.unzip(zip, out, keepBoth).ok)
        assertEquals("A", File(out, "src/a.txt").readText())
        assertEquals("B", File(out, "src/sub/b.txt").readText())
    }

    @Test fun unzipRefusesEntriesThatEscapeTheFolder() {
        val zip = File(root, "evil.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("../escaped.txt"))
            z.write("bad".toByteArray())
            z.closeEntry()
            z.putNextEntry(java.util.zip.ZipEntry("fine.txt"))
            z.write("ok".toByteArray())
            z.closeEntry()
        }
        val out = dir("out")
        val result = FileOps.unzip(zip, out, keepBoth)
        assertFalse(File(root, "escaped.txt").exists())
        assertEquals("ok", File(out, "fine.txt").readText())
        assertFalse(result.ok)
    }

    // ── checksum and sizes ────────────────────────────────────────────────────

    @Test fun sha256OfKnownText() {
        val f = file("h.txt", "abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", FileOps.sha256(f))
    }

    @Test fun sizeAndCountWalkFolders() {
        file("d/a.txt", "12345")
        file("d/s/b.txt", "123")
        assertEquals(8L, FileOps.sizeOf(File(root, "d")))
        assertEquals(3, FileOps.countItems(File(root, "d")))   // a.txt, s, b.txt
    }

    @Test fun isInsideComparesRealPaths() {
        val d = dir("d/e")
        assertTrue(FileOps.isInside(d, File(root, "d")))
        assertFalse(FileOps.isInside(File(root, "d"), d))
        assertFalse(FileOps.isInside(File(root, "dd"), File(root, "d")))
    }

    // ── trash ─────────────────────────────────────────────────────────────────

    @Test fun trashAndRestore() {
        val f = file("docs/a.txt", "A")
        val trashDir = Trash.dirFor(root)
        assertNotNull(Trash.trash(f, trashDir, now = 1000L))
        assertFalse(f.exists())
        val items = Trash.list(trashDir)
        assertEquals(1, items.size)
        assertEquals("a.txt", items[0].name)
        assertEquals(1000L, items[0].deletedAt)
        val back = Trash.restore(items[0])
        assertEquals(f.absolutePath, back!!.absolutePath)
        assertEquals("A", f.readText())
        assertTrue(Trash.list(trashDir).isEmpty())
    }

    @Test fun restoreDoesNotOverwriteATakenSpot() {
        val f = file("a.txt", "old")
        val trashDir = Trash.dirFor(root)
        Trash.trash(f, trashDir, now = 1L)
        file("a.txt", "newer")
        val back = Trash.restore(Trash.list(trashDir).single())
        assertEquals("a (1).txt", back!!.name)
        assertEquals("newer", File(root, "a.txt").readText())
    }

    @Test fun purgeDeletesOnlyOldItems() {
        val trashDir = Trash.dirFor(root)
        Trash.trash(file("old.txt"), trashDir, now = 1_000L)
        Trash.trash(file("new.txt"), trashDir, now = 9_000L)
        val purged = Trash.purge(trashDir, olderThanMs = 5_000L, now = 10_000L)
        assertEquals(1, purged)
        assertEquals(listOf("new.txt"), Trash.list(trashDir).map { it.name })
    }

    @Test fun emptyClearsEverything() {
        val trashDir = Trash.dirFor(root)
        Trash.trash(file("a.txt"), trashDir, now = 1L)
        Trash.trash(file("b.txt"), trashDir, now = 2L)
        assertEquals(2, Trash.empty(trashDir))
        assertTrue(Trash.list(trashDir).isEmpty())
    }
}
