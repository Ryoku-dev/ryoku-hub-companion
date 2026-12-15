package dev.ryoku.hub.ryotunes.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
internal class Waveform(private val levels: MutableStateFlow<FloatArray>) : TeeAudioProcessor.AudioBufferSink {
    private var pcm16 = false
    private var next = 0L

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        pcm16 = encoding == C.ENCODING_PCM_16BIT
        next = 0L
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (!pcm16 || levels.subscriptionCount.value == 0) return
        val now = System.nanoTime()
        if (now < next) return
        next = now + 33_000_000L
        levels.value = peaks(buffer)
    }

    fun renderers(context: Context) = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(TeeAudioProcessor(this@Waveform))).build()
    }
}

internal fun peaks(buffer: ByteBuffer): FloatArray {
    val samples = buffer.asReadOnlyBuffer().order(ByteOrder.nativeOrder()).asShortBuffer()
    return FloatArray(36) { i ->
        var peak = 0
        for (j in i * samples.limit() / 36 until (i + 1) * samples.limit() / 36) {
            peak = maxOf(peak, abs(samples[j].toInt()))
        }
        sqrt(peak / 32768f)
    }
}
