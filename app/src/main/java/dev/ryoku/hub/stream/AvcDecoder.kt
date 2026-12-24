package dev.ryoku.hub.stream

import dev.ryoku.hub.tr
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Surface
import dev.ryoku.hub.link.LinkException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

internal fun decode(input: InputStream, surface: Surface, check: () -> Unit, size: (Int,Int) -> Unit) {
    val units = AccessUnits(input)
    var decoder: AvcDecoder? = null
    try {
        while (true) {
            check()
            if (!units.read()) continue
            check()
            var offset = 0
            if (decoder?.width != units.width || decoder.height != units.height) {
                val config = units.start()
                decoder?.close()
                decoder = AvcDecoder(units.width, units.height)
                decoder.start(config,surface)
                size(units.width,units.height)
                offset = config.offset
            }
            decoder.submit(units,offset)
        }
    } catch (_: IllegalArgumentException) {
        throw LinkException(tr("This device can’t decode that resolution. Try Balanced."))
    } catch (_: IllegalStateException) {
        throw LinkException(tr("The video decoder stopped. Try a lower resolution."))
    } finally {
        decoder?.close()
    }
}

private class AvcDecoder(val width: Int, val height: Int) : MediaCodec.Callback(), AutoCloseable {
    private val codec = try {
        MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    } catch (_: IOException) {
        throw LinkException(tr("H.264 decoding is unavailable on this phone."))
    }
    private val output = HandlerThread("Hub video", Process.THREAD_PRIORITY_DISPLAY)
    private val slots = LinkedBlockingQueue<Int>()

    fun start(config: AvcStart, surface: Surface) {
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val format = MediaFormat.createVideoFormat(mime,width,height).apply {
            setByteBuffer("csd-0",ByteBuffer.wrap(config.sps))
            setByteBuffer("csd-1",ByteBuffer.wrap(config.pps))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,MAX_UNIT)
            if (Build.VERSION.SDK_INT >= 30 && codec.codecInfo.getCapabilitiesForType(mime).isFeatureSupported(FEATURE_LowLatency))
                setInteger(MediaFormat.KEY_LOW_LATENCY,1)
        }
        output.start()
        codec.setCallback(this,Handler(output.looper))
        codec.configure(format,surface,null,0)
        codec.start()
    }

    fun submit(unit: AccessUnits, offset: Int) {
        val slot = slots.poll(1,TimeUnit.SECONDS)
        if (slot == null || slot < 0) throw LinkException(tr("The video decoder stalled. Try a lower resolution."))
        val buffer = codec.getInputBuffer(slot) ?: throw LinkException(tr("Video decoding is unavailable."))
        val length = unit.size - offset
        if (length > buffer.capacity()) throw LinkException(tr("This frame is too large. Try a lower resolution."))
        buffer.clear()
        buffer.put(unit.bytes,offset,length)
        codec.queueInputBuffer(slot,0,length,System.nanoTime()/1000,0)
    }

    override fun onInputBufferAvailable(codec: MediaCodec, index: Int) { slots.offer(index) }
    override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
    override fun onError(codec: MediaCodec, error: MediaCodec.CodecException) { slots.offer(-1) }

    override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
        try {
            codec.releaseOutputBuffer(index,true)
        } catch (_: IllegalStateException) {
            slots.offer(-1)
        }
    }

    override fun close() {
        try { codec.release() } finally { output.quitSafely() }
    }
}
