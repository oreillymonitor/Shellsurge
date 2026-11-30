package io.github.lordofpolls.shellwave.ssh

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class UriFileTransferTest {
    @Test
    fun overwriteTruncates() = assertEquals("wt", openMode(append = false))

    @Test
    fun appendDoesNotTruncate() = assertEquals("wa", openMode(append = true))

    @Test
    fun failedStat_isNotVerified() = assertNotNull(uploadVerificationError(null, 10L))

    @Test
    fun failedStat_withUnknownSize_isNotVerified() = assertNotNull(uploadVerificationError(null, -1L))

    @Test
    fun sizeMismatch_isReported() = assertNotNull(uploadVerificationError(5L, 10L))

    @Test
    fun matchingSize_passes() = assertNull(uploadVerificationError(10L, 10L))

    @Test
    fun unknownSourceSize_passes() = assertNull(uploadVerificationError(10L, -1L))

    @Test
    fun boundedOutputStream_allowsExactCapAndRejectsOneByteOver() {
        val backing = ByteArrayOutputStream()
        val out = BoundedOutputStream(backing, 5L)
        out.write(byteArrayOf(1, 2, 3, 4))
        out.write(5)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), backing.toByteArray())

        assertThrows(IOException::class.java) { out.write(6) }
        assertEquals(5, backing.size())
    }

    @Test
    fun boundedOutputStream_rejectsStraddlingChunkWithoutPartialWrite() {
        val backing = ByteArrayOutputStream()
        val out = BoundedOutputStream(backing, 5L)
        out.write(byteArrayOf(1, 2, 3))

        assertThrows(IOException::class.java) { out.write(byteArrayOf(4, 5, 6)) }
        assertArrayEquals(byteArrayOf(1, 2, 3), backing.toByteArray())
    }
}
