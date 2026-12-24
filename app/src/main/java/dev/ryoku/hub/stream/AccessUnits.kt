package dev.ryoku.hub.stream

import dev.ryoku.hub.tr
import dev.ryoku.hub.link.LinkException
import java.io.DataInputStream
import java.io.InputStream

internal const val MAX_UNIT = 4 * 1024 * 1024

internal data class AvcStart(val sps: ByteArray, val pps: ByteArray, val offset: Int)

internal class AccessUnits(stream: InputStream) {
    private val input = DataInputStream(stream.buffered())
    var width = 0
        private set
    var height = 0
        private set
    var bytes = ByteArray(0)
        private set
    var size = 0
        private set

    fun read(): Boolean {
        width = input.readUnsignedShort()
        height = input.readUnsignedShort()
        size = input.readInt()
        if (size == 0) return false
        if (width !in 1..4096 || height !in 1..4096 || size !in 4..MAX_UNIT)
            throw LinkException(tr("Invalid desktop video frame."))
        if (bytes.size < size) bytes = ByteArray(maxOf(size,65536))
        input.readFully(bytes,0,size)
        if (prefix(0) == 0) throw LinkException(tr("Invalid desktop video stream."))
        return true
    }

    private fun prefix(i: Int): Int {
        if (i + 3 >= size || bytes[i] != 0.toByte() || bytes[i+1] != 0.toByte()) return 0
        if (bytes[i+2] == 1.toByte()) return 3
        if (i + 4 < size && bytes[i+2] == 0.toByte() && bytes[i+3] == 1.toByte()) return 4
        return 0
    }

    // MediaCodec requires a four-byte start code on each AVC configuration buffer.
    fun start(): AvcStart {
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        var i = 0
        while (i < size) {
            val first = i + prefix(i)
            val type = bytes[first].toInt() and 31
            if (type == 5) {
                if (sps != null && pps != null) return AvcStart(sps,pps,i)
                break
            }
            i = first + 1
            while (i < size && prefix(i) == 0) i++
            if (type == 7 || type == 8) {
                if (i - first !in 2..65536) break
                val data = byteArrayOf(0,0,0,1) + bytes.copyOfRange(first,i)
                if (type == 7) sps = data else pps = data
            }
        }
        throw LinkException(tr("The desktop didn’t send a complete key frame."))
    }
}
