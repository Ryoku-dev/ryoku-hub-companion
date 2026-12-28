package dev.ryoku.hub.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread
import javax.crypto.spec.SecretKeySpec

class VaultTest {
    @JvmField
    @Rule
    val dir = TemporaryFolder()

    private fun vault() = GcmVault(SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES"))

    @Test fun sealingHidesTheBytesAndGivesThemBack() {
        val plain = "token=abc123 pin=4821".toByteArray()
        val sealed = vault().seal(plain)
        assertArrayEquals(plain, vault().open(sealed))
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains("abc123"))
        assertEquals(plain.size + 12 + 16, sealed.size)
    }

    // Two first writes into a folder that is not there yet: the one that loses making it still has its
    // folder, so neither may report that nothing was saved.
    @Test fun twoFirstWritesAtOnceBothLand() {
        repeat(300) { round ->
            val folder = File(dir.root, "$round/jobs")
            val start = CyclicBarrier(2)
            val saved = BooleanArray(2)
            (0..1).map { i ->
                thread {
                    start.await()
                    saved[i] = writeBytes(File(folder, "$i.gcm"), byteArrayOf(1))
                }
            }.forEach { it.join() }
            assertTrue("round $round: ${saved.toList()}", saved.all { it })
        }
    }
}
