@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.creatz.music

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * A lock-free snapshot feed from the decoded PCM stream to the UI.
 * Values are normalized RMS energy, not BPM or microphone input.
 */
object AudioLevelStore {
    private const val BAND_COUNT = 32
    @Volatile private var current = FloatArray(BAND_COUNT)

    @Synchronized
    fun publish(raw: FloatArray) {
        val previous = current
        current = FloatArray(BAND_COUNT) { index ->
            val target = raw.getOrElse(index) { 0f }.coerceIn(0f, 1f)
            // Perceptual lift makes quieter musical passages visible without
            // forcing silence to glow; asymmetric smoothing preserves transients.
            val perceptual = target.pow(0.72f)
            val smoothing = if (perceptual > previous[index]) 0.48f else 0.16f
            (previous[index] + (perceptual - previous[index]) * smoothing).coerceIn(0f, 1f)
        }
    }

    fun snapshot(): FloatArray = current.copyOf()

    @Synchronized
    fun reset() {
        current = FloatArray(BAND_COUNT)
    }
}

/**
 * Observes decoded PCM samples while passing the exact same audio bytes onward.
 * Rust measures 32 logarithmic frequency bands; the Kotlin fallback uses RMS slices.
 */
@androidx.media3.common.util.UnstableApi
class AudioLevelProcessor : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_FLOAT -> 4
            else -> 0
        }
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        if (bytesPerSample > 0) {
            val analysis = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val frameCount = analysis.remaining() / (bytesPerSample * channels)
            if (frameCount > 0) {
                val rustLevels = RustAudioBridge.analyzePcmBuffer(analysis, bytesPerSample, channels, inputAudioFormat.sampleRate)
                if (rustLevels != null) {
                    AudioLevelStore.publish(rustLevels)
                } else {
                    // Keep a Kotlin fallback if the native library is unavailable.
                    val sums = DoubleArray(32)
                    val counts = IntArray(32)
                    for (frame in 0 until frameCount) {
                        val band = (frame * 32 / frameCount).coerceIn(0, 31)
                        var frameEnergy = 0.0
                        repeat(channels) {
                            val sample = when (encoding) {
                                C.ENCODING_PCM_16BIT -> analysis.short.toFloat() / 32768f
                                C.ENCODING_PCM_FLOAT -> analysis.float.coerceIn(-1f, 1f)
                                else -> 0f
                            }
                            frameEnergy += sample.toDouble() * sample.toDouble()
                        }
                        sums[band] += frameEnergy / channels
                        counts[band]++
                    }
                    val levels = FloatArray(32) { index ->
                        if (counts[index] == 0) 0f
                        else (kotlin.math.sqrt(sums[index] / counts[index]).toFloat() * 2.1f).coerceIn(0f, 1f)
                    }
                    AudioLevelStore.publish(levels)
                }
            }
        }

        // Copy through without changing the PCM sent to the audio output.
        val output = replaceOutputBuffer(inputBuffer.remaining())
        output.put(inputBuffer)
        output.flip()
    }

    override fun onFlush() {
        AudioLevelStore.reset()
    }

    override fun onReset() {
        AudioLevelStore.reset()
    }
}

/** Installs the PCM observer in Media3's normal audio output chain. */
@androidx.media3.common.util.UnstableApi
class AudioLevelRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean
    ): AudioSink? {
        return DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(AudioLevelProcessor()))
            .build()
    }
}
