package com.wanderwildwood.kirinuki.blob

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class BlobTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun aWrittenTextReadsBackAndLeavesNothingAside() {
        val dir = tmp.newFolder("articles")
        writeBlob(3L, dir, "Tomas Reyes on the morning ferry.")

        assertEquals("Tomas Reyes on the morning ferry.", blobInputStream(3L, dir).bufferedReader().use { it.readText() })
        assertFalse(File(blobFile(3L, dir).path + ".part").exists())
    }

    @Test
    fun aSecondWriteReplacesTheFirst() {
        val dir = tmp.newFolder("articles")
        writeBlob(4L, dir, "First draft.")
        writeBlob(4L, dir, "Second draft.")

        assertEquals("Second draft.", blobInputStream(4L, dir).bufferedReader().use { it.readText() })
    }

    @Test
    fun aWriteThatCannotBeMovedIntoPlaceLeavesNoPartFile() {
        val dir = tmp.newFolder("articles")
        // A non-empty directory where the file should go: the move fails.
        blobFile(5L, dir).mkdirs()
        File(blobFile(5L, dir), "inside").writeText("x")

        assertFailsWith<IOException> { writeBlob(5L, dir, "Ada Whitlock's notes.") }
        assertFalse(File(blobFile(5L, dir).path + ".part").exists())
    }

    // A write is seen by the file's inode changing: writeBlob always writes aside and moves the new file in.
    private fun inode(f: File): Any? = java.nio.file.Files.getAttribute(f.toPath(), "unix:ino")

    @Test
    fun anUnchangedTextIsNotWrittenAgain() {
        val dir = tmp.newFolder("articles")
        val text = "Ada Whitlock's notes on the tide tables, \u00e9t\u00e9 \u2014 and an emoji \uD83C\uDF0A.\n".repeat(400)
        writeBlob(6L, dir, text)
        val before = inode(blobFile(6L, dir))
        blobFile(6L, dir).setLastModified(1_000_000L)

        writeBlob(6L, dir, text)

        assertEquals(before, inode(blobFile(6L, dir)))
        assertEquals(1_000_000L, blobFile(6L, dir).lastModified())
        assertEquals(text, blobInputStream(6L, dir).bufferedReader().use { it.readText() })
    }

    @Test
    fun aChangedTextIsWritten() {
        val dir = tmp.newFolder("articles")
        writeBlob(7L, dir, "Episode notes, first version.")
        blobFile(7L, dir).setLastModified(1_000_000L)
        // The same length, one letter different: the length alone cannot tell.
        writeBlob(7L, dir, "Episode notes, first versioN.")
        assertEquals("Episode notes, first versioN.", blobInputStream(7L, dir).bufferedReader().use { it.readText() })
        kotlin.test.assertNotEquals(1_000_000L, blobFile(7L, dir).lastModified())

        writeBlob(7L, dir, "Longer episode notes, second version.")
        assertEquals("Longer episode notes, second version.", blobInputStream(7L, dir).bufferedReader().use { it.readText() })
        writeBlob(7L, dir, "")
        assertEquals("", blobInputStream(7L, dir).bufferedReader().use { it.readText() })
    }

    @Test
    fun aTextThatIsAPrefixOrLongerIsNotTakenForTheSame() {
        val dir = tmp.newFolder("articles")
        writeBlob(8L, dir, "abcdef")
        assertFalse(blobHolds(blobFile(8L, dir), "abc"))
        assertFalse(blobHolds(blobFile(8L, dir), "abcdefg"))
        kotlin.test.assertTrue(blobHolds(blobFile(8L, dir), "abcdef"))
    }

    @Test
    fun aBrokenOrMissingFileIsWrittenOver() {
        val dir = tmp.newFolder("articles")
        assertFalse(blobHolds(blobFile(9L, dir), "anything"))
        blobFile(9L, dir).writeBytes(ByteArray(40) { 7 })
        assertFalse(blobHolds(blobFile(9L, dir), "anything"))
        writeBlob(9L, dir, "anything")
        assertEquals("anything", blobInputStream(9L, dir).bufferedReader().use { it.readText() })
    }
}
