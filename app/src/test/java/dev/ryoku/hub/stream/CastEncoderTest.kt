package dev.ryoku.hub.stream

import dev.ryoku.hub.link.LinkException
import org.junit.Assert.*
import org.junit.Test

class CastEncoderTest {
    @Test fun rotationKeepsTheSameScaleAndCodecAlignment() {
        assertEquals(CastSize(720,1600),castSize(1080,2400))
        assertEquals(CastSize(1600,720),castSize(2400,1080))
        assertEquals(CastSize(720,1280),castSize(720,1280))
        val app = castSize(829,531)
        assertEquals(CastSize(832,528),app)
        assertEquals(CastSize(app.height,app.width),castSize(531,829))
    }

    @Test fun keepsAnnexBStartCodesAndConvertsLengthPrefixedUnitsInPlace() {
        for (prefix in listOf(byteArrayOf(0,0,1),byteArrayOf(0,0,0,1))) {
            val original = prefix + byteArrayOf(103,66,0,30) + prefix + byteArrayOf(104,17,18)
            assertArrayEquals(original.copyOf(),original.annexB())
        }
        val input = byteArrayOf(0,0,0,4,103,66,0,30,0,0,0,3,104,17,18)
        assertSame(input,input.annexB())
        assertArrayEquals(byteArrayOf(0,0,0,1,103,66,0,30,0,0,0,1,104,17,18),input)
    }

    @Test fun rejectsTruncatedAndInvalidLengths() {
        for (invalid in listOf(byteArrayOf(0,0),byteArrayOf(0,0,0,2,103),
            byteArrayOf(0,0,0,0,103),byteArrayOf(-1,-1,-1,-1,103))) {
            assertThrows(LinkException::class.java) { invalid.annexB() }
        }
    }

    @Test fun eachFrameEndsAtAnExplicitBoundaryEvenWhenThePhoneGoesStill() {
        val config = byteArrayOf(0,0,0,1,103,66,0,30,0,0,0,1,104,17,18)
        val key = byteArrayOf(0,0,0,1,101,20,21)
        val delta = byteArrayOf(0,0,1,65,43)
        val boundary = byteArrayOf(0,0,0,1,9,0xf0.toByte())
        assertArrayEquals(config + key + boundary,key.castFrame(config))
        assertArrayEquals(delta + boundary,delta.castFrame(null))
    }
}
