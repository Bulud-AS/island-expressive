package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

class CustomFontImportSizeTest {
    @Test fun streamsPastOld32MiBLimitWithoutAllocatingTheFileInMemory() {
        val size = 40L * 1024 * 1024
        val header = "ttcf".toByteArray()
        var position = 0L
        val input = object : InputStream() {
            override fun read(): Int {
                if (position >= size) return -1
                val value = if (position < header.size) header[position.toInt()].toInt() else 0
                position++
                return value
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (position >= size) return -1
                if (position < header.size) return super.read(b, off, len)
                val count = minOf(size - position, len.toLong()).toInt()
                position += count
                return count
            }
        }
        var copied = 0L
        var diskChecks = 0
        val output = object : OutputStream() {
            override fun write(b: Int) { copied++ }
            override fun write(b: ByteArray, off: Int, len: Int) { copied += len }
        }
        assertArrayEquals(header, CustomFontStorage.copyFont(input, output, { diskChecks++; 512L * 1024 * 1024 }))
        assertEquals(size, copied)
        assertTrue(diskChecks > 1)
    }

    @Test fun leavesStorageHeadroomAndRejectsAnInvalidHeaderBeforeWriting() {
        val output = ByteArrayOutputStream()
        try {
            CustomFontStorage.copyFont(ByteArrayInputStream("ttcf".toByteArray()), output, { 16L * 1024 * 1024 })
            fail("Should preserve free storage")
        } catch (e: CustomFontStorage.ImportRejected) {
            assertEquals(CustomFontImportError.InsufficientStorage, e.reason)
        }
        try {
            CustomFontStorage.copyFont(ByteArrayInputStream("PNG!".toByteArray()), output, { Long.MAX_VALUE })
            fail("Should refuse invalid data")
        } catch (e: CustomFontStorage.ImportRejected) {
            assertEquals(CustomFontImportError.UnsupportedFormat, e.reason)
        }
        assertEquals(0, output.size())
    }
}
