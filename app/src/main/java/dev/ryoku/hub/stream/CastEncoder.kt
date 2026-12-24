package dev.ryoku.hub.stream

import dev.ryoku.hub.tr
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.SystemClock
import android.view.Surface
import dev.ryoku.hub.link.LinkException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import kotlin.math.roundToInt

internal data class CastSize(val width: Int, val height: Int)

internal fun castSize(width: Int, height: Int): CastSize {
    val scale = minOf(1.0,1600.0 / maxOf(width,height),896.0 / minOf(width,height))
    fun aligned(value: Int) = (value * scale / 8).roundToInt().coerceAtLeast(2) * 8
    return CastSize(aligned(width),aligned(height))
}

internal fun ByteArray.annexB(): ByteArray {
    if (size >= 4 && this[0] == 0.toByte() && this[1] == 0.toByte() &&
        (this[2] == 1.toByte() || (this[2] == 0.toByte() && this[3] == 1.toByte()))) return this
    val data = ByteBuffer.wrap(this)
    while (data.hasRemaining()) {
        if (data.remaining() < 5) throw LinkException(tr("Invalid phone video frame."))
        val length = data.int
        if (length !in 1..data.remaining()) throw LinkException(tr("Invalid phone video frame."))
        data.putInt(data.position() - 4,1)
        data.position(data.position() + length)
    }
    return this
}

// Let a raw AVC decoder present the last frame even if the phone stops drawing.
private val delimiter = byteArrayOf(0,0,0,1,9,0xf0.toByte())

internal fun ByteArray.castFrame(headers: ByteArray?): ByteArray {
    val offset = headers?.size ?: 0
    val frame = ByteArray(offset + size + delimiter.size)
    headers?.copyInto(frame)
    annexB().copyInto(frame,offset)
    delimiter.copyInto(frame,offset + size)
    return frame
}

internal class CastEncoder(private val projection: MediaProjection, private val dpi: Int) {
    @Volatile private var size = CastSize(0,0)

    fun resize(width: Int, height: Int) {
        if (width > 0 && height > 0) size = castSize(width,height)
    }

    fun stream(job: Job, write: (ByteArray) -> Unit) {
        var display: VirtualDisplay? = null
        try {
            while (job.isActive) {
                val next = size
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,next.width,next.height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE,4_000_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE,30)
                    setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER,30f)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1)
                    setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER,100_000L)
                }
                val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                var input: Surface? = null
                try {
                    codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
                    input = codec.createInputSurface()
                    codec.start()
                    job.ensureActive()
                    // Android grants one virtual display per consent, including across rotations.
                    if (display == null) {
                        display = projection.createVirtualDisplay("Ryoku Hub",next.width,next.height,dpi,
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,input,null,null)
                            ?: throw LinkException(tr("Android couldn’t start sharing. Try again."))
                    } else {
                        display.resize(next.width,next.height,dpi)
                        display.surface = input
                    }
                    drain(codec,next,job,write)
                } finally {
                    display?.surface = null
                    input?.release()
                    codec.release()
                }
            }
        } finally {
            display?.release()
        }
    }

    private fun drain(codec: MediaCodec, active: CastSize, job: Job, write: (ByteArray) -> Unit) {
        val info = MediaCodec.BufferInfo()
        var headers = byteArrayOf()
        var last = SystemClock.elapsedRealtime()
        val started = last
        var sent = false
        while (job.isActive && active == size) {
            val index = codec.dequeueOutputBuffer(info,100_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val format = codec.outputFormat
                fun config(key: String) = format.getByteBuffer(key)?.duplicate()?.let {
                    ByteArray(it.remaining()).apply { it.get(this) }.annexB()
                } ?: byteArrayOf()
                headers = config("csd-0") + config("csd-1")
            } else if (index >= 0) {
                val bytes = try {
                    val buffer = checkNotNull(codec.getOutputBuffer(index))
                    ByteArray(info.size).apply { buffer.get(this) }
                } finally {
                    codec.releaseOutputBuffer(index,false)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0)
                    throw LinkException(tr("Android ended screen sharing."))
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    if (headers.isEmpty()) headers = bytes.annexB()
                } else if (bytes.isNotEmpty()) {
                    job.ensureActive()
                    val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    write(bytes.castFrame(if (key) headers else null))
                    sent = true
                    last = SystemClock.elapsedRealtime()
                }
            }
            val now = SystemClock.elapsedRealtime()
            if (!sent && now - started > 8_000) throw LinkException(tr("No picture yet. Try sharing the full display."))
            if (now - last >= 1_000) {
                job.ensureActive()
                write(byteArrayOf())
                last = now
            }
        }
    }
}
