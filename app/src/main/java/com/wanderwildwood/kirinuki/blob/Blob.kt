package com.wanderwildwood.kirinuki.blob

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

fun blobFile(
    itemId: Long,
    filesDir: File,
): File = File(filesDir, "$itemId.txt.gz")

@Throws(IOException::class)
fun blobInputStream(
    itemId: Long,
    filesDir: File,
): InputStream = GZIPInputStream(blobFile(itemId = itemId, filesDir = filesDir).inputStream())

/**
 * Stores an article's text. It is written aside and moved into place whole, so a write cut
 * short (the process killed mid-sync) leaves the old file or none, never a broken one: a
 * server article is written only once and would otherwise fail to load for good.
 */
@Throws(IOException::class)
fun writeBlob(
    itemId: Long,
    filesDir: File,
    text: String,
) {
    val target = blobFile(itemId = itemId, filesDir = filesDir)
    // A sync hands every article of a changed feed back here, most of them as they were: rewriting
    // each one was a third of a sync's processor time. The file is left as it is when it already
    // holds this text.
    if (blobHolds(target, text)) return
    val partial = File(target.path + ".part")
    try {
        GZIPOutputStream(partial.outputStream()).bufferedWriter().use { it.write(text) }
        if (!partial.renameTo(target)) {
            throw IOException("could not move the article text into place")
        }
    } catch (e: Throwable) {
        partial.delete()
        throw e
    }
}

fun blobFullFile(
    itemId: Long,
    filesDir: File,
): File = File(filesDir, "$itemId.full.html.gz")

@Throws(IOException::class)
fun blobFullInputStream(
    itemId: Long,
    filesDir: File,
): InputStream = GZIPInputStream(blobFullFile(itemId = itemId, filesDir = filesDir).inputStream())

@Throws(IOException::class)
fun blobFullOutputStream(
    itemId: Long,
    filesDir: File,
): OutputStream = GZIPOutputStream(blobFullFile(itemId = itemId, filesDir = filesDir).outputStream())

/**
 * Whether the gzip file [file] holds exactly [text] (as UTF-8, the way [writeBlob] writes it). The length
 * in the gzip trailer is checked first, so a text of another length costs no reading. False when it cannot
 * be told: no file, a file that cannot be read, or anything that is not this text.
 */
internal fun blobHolds(
    file: File,
    text: String,
): Boolean {
    if (!file.isFile) return false
    return try {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val storedLength =
            java.io.RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < GZIP_TRAILER) return false
                raf.seek(raf.length() - 4)
                val b = ByteArray(4)
                raf.readFully(b)
                (b[0].toLong() and 0xff) or ((b[1].toLong() and 0xff) shl 8) or
                    ((b[2].toLong() and 0xff) shl 16) or ((b[3].toLong() and 0xff) shl 24)
            }
        if (storedLength != (bytes.size.toLong() and 0xffffffffL)) return false
        GZIPInputStream(file.inputStream()).use { input ->
            val buffer = ByteArray(8192)
            var at = 0
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (at + n > bytes.size) return false
                for (i in 0 until n) if (buffer[i] != bytes[at + i]) return false
                at += n
            }
            at == bytes.size
        }
    } catch (e: IOException) {
        false
    }
}

// The smallest gzip file: a 10-byte header, an empty deflate block and the 8-byte trailer.
private const val GZIP_TRAILER = 18
