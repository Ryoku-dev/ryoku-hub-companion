package dev.ryoku.hub.stream

import dev.ryoku.hub.link.LinkException
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.FilterInputStream
import org.junit.Assert.*
import org.junit.Test

class AccessUnitsTest {
    private val idr = byteArrayOf(
        0,0,0,1,9,16,
        0,0,1,103,66,0,30,
        0,0,0,1,104,17,18,
        0,0,1,6,14,
        0,0,1,101,20,21
    )

    private fun frame(data: ByteArray, width: Int = 1920, height: Int = 1080, length: Int = data.size) =
        ByteArrayOutputStream().apply {
            DataOutputStream(this).apply {
                writeShort(width)
                writeShort(height)
                writeInt(length)
                write(data)
            }
        }.toByteArray()

    @Test fun readsFragmentedFramesAndNormalizesParameterSetPrefixes() {
        val bytes = frame(byteArrayOf(),0,0) + frame(idr) + frame(idr,720,1280)
        val units = AccessUnits(object : FilterInputStream(bytes.inputStream()) {
            override fun read(buffer: ByteArray, off: Int, len: Int) = super.read(buffer,off,minOf(2,len))
        })
        assertFalse(units.read())
        assertTrue(units.read())
        assertEquals(1920,units.width)
        val start = units.start()
        assertArrayEquals(byteArrayOf(0,0,0,1,103,66,0,30),start.sps)
        assertArrayEquals(byteArrayOf(0,0,0,1,104,17,18),start.pps)
        assertArrayEquals(byteArrayOf(0,0,1,101,20,21),units.bytes.copyOfRange(start.offset,units.size))
        assertTrue(units.read())
        assertEquals(720,units.width)
        assertEquals(1280,units.height)
        assertThrows(EOFException::class.java) { units.read() }
    }

    @Test fun rejectsBadLengthsAndDimensionsBeforeAllocation() {
        for (frame in listOf(frame(idr,0),frame(idr,4097),frame(idr,1,65535),
            frame(idr,length = -1),frame(idr,length = 3),frame(idr,length = MAX_UNIT+1))) {
            val units = AccessUnits(frame.inputStream())
            assertThrows(LinkException::class.java) { units.read() }
            assertEquals(0,units.bytes.size)
        }
    }

    @Test fun refusesTruncatedOrNonAnnexBFrames() {
        assertThrows(EOFException::class.java) { AccessUnits(frame(idr).dropLast(1).toByteArray().inputStream()).read() }
        for (bad in listOf(byteArrayOf(1,2,3,4),byteArrayOf(0,0,0,1))) {
            assertThrows(LinkException::class.java) { AccessUnits(frame(bad).inputStream()).read() }
        }
    }

    @Test fun cannotReuseOldFrameBytesAfterResize() {
        val delta = byteArrayOf(0,0,1,65,43)
        val input = AccessUnits((frame(idr) + frame(delta,720,1280)).inputStream())
        assertTrue(input.read())
        assertTrue(input.read())
        assertThrows(LinkException::class.java) { input.start() }
    }

    @Test fun requiresBothParameterSetsBeforeAnIdr() {
        for (missing in listOf(idr.copyOfRange(13,idr.size),idr.copyOfRange(0,13) + idr.copyOfRange(20,idr.size),idr.copyOfRange(0,25))) {
            val input = AccessUnits(frame(missing).inputStream())
            assertTrue(input.read())
            assertThrows(LinkException::class.java) { input.start() }
        }
    }
}
