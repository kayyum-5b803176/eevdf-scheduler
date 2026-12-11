package com.eevdf.capabilities.filemanager

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileListingTest {

    private lateinit var root: File

    @Before fun setUp() { root = Files.createTempDirectory("fm-list").toFile() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun file(path: String, text: String = "x"): File =
        File(root, path).also { it.parentFile?.mkdirs(); it.writeText(text) }

    private fun names(list: List<File>?) = list!!.map { it.name }

    @Test fun foldersComeFirstThenNaturalNameOrder() {
        file("file10.txt"); file("file2.txt"); file("B.txt")
        File(root, "zdir").mkdirs()
        val listed = Listing.list(root, showHidden = false, sorting = Sorting(SortKey.NAME, true))
        assertEquals(listOf("zdir", "B.txt", "file2.txt", "file10.txt"), names(listed))
    }

    @Test fun descendingReversesFilesButKeepsFoldersFirst() {
        file("a.txt"); file("b.txt")
        File(root, "d").mkdirs()
        val listed = Listing.list(root, false, Sorting(SortKey.NAME, ascending = false))
        assertEquals(listOf("d", "b.txt", "a.txt"), names(listed))
    }

    @Test fun sortBySizeAscending() {
        file("big.txt", "x".repeat(100)); file("small.txt", "x")
        val listed = Listing.list(root, false, Sorting(SortKey.SIZE, true))
        assertEquals(listOf("small.txt", "big.txt"), names(listed))
    }

    @Test fun hiddenFilesAreOptional() {
        file(".secret"); file("shown.txt")
        assertEquals(listOf("shown.txt"), names(Listing.list(root, false, Sorting())))
        assertEquals(listOf(".secret", "shown.txt"), names(Listing.list(root, true, Sorting())).sorted())
    }

    @Test fun extensionFilterKeepsFoldersAndMatchingFiles() {
        file("a.zip"); file("b.txt"); file("c.DB")
        File(root, "d").mkdirs()
        val listed = Listing.list(root, false, Sorting(), setOf("zip", "db"))
        assertEquals(listOf("d", "a.zip", "c.DB"), names(listed))
    }

    @Test fun unreadableFolderIsNull() {
        assertNull(Listing.list(File(root, "missing"), false, Sorting()))
    }

    @Test fun searchFindsNestedFilesIgnoringCase() {
        file("a/Report.txt"); file("a/b/report-2.txt"); file("other.txt")
        val found = Listing.search(root, "REPORT", showHidden = false)
        assertEquals(setOf("Report.txt", "report-2.txt"), found.map { it.name }.toSet())
    }

    @Test fun searchCanBeCancelled() {
        file("a/x.txt"); file("b/x.txt")
        assertTrue(Listing.search(root, "x", false, cancelled = { true }).isEmpty())
    }

    @Test fun sizeFormatting() {
        assertEquals("0 B", Fmt.size(0))
        assertEquals("1.0 KB", Fmt.size(1024))
        assertEquals("1.5 MB", Fmt.size(1_572_864))
    }

    @Test fun extensionIsLowerCaseWithoutDot() {
        assertEquals("zip", Fmt.extension(File("A.ZIP")))
        assertEquals("", Fmt.extension(File(".hidden")))
        assertEquals("", Fmt.extension(File("noext")))
    }

    @Test fun belowGivesTheFolderNamesAfterTheRoot() {
        assertEquals(listOf("a", "b"), Fmt.below(File("/r"), File("/r/a/b")))
        assertEquals(emptyList<String>(), Fmt.below(File("/r"), File("/r")))
        assertEquals(emptyList<String>(), Fmt.below(File("/r"), File("/rx/a")))
    }

    @Test fun naturalCompareOrdersNumbersByValue() {
        assertTrue(Listing.naturalCompare("file2", "file10") < 0)
        assertTrue(Listing.naturalCompare("a", "B") < 0)
    }
}
