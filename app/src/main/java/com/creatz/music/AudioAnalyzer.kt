package com.creatz.music

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class AudioAnalysisResult(
    val key: String,
    val mode: String,
    val bpm: Int,
    val keyConfidence: Int,
    val bpmConfidence: Int
) {
    val keyLabel: String get() = "$key $mode"
}

/**
 * Offline audio analysis. Decodes the selected audio track with Android's
 * platform codec, then estimates tempo from the onset envelope and key from
 * a chroma profile. Results are estimates, not guaranteed ground truth.
 */
object AudioAnalyzer {
    private const val TARGET_RATE = 11025
    private val noteNames = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
    private val majorProfile = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val minorProfile = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    fun analyze(context: Context, uri: Uri): AudioAnalysisResult {
        val samples = decodeMono(context, uri)
        require(samples.size >= TARGET_RATE * 8) { "Please choose an audio file at least 8 seconds long." }
        val bpmResult = detectBpm(samples)
        val keyResult = detectKey(samples)
        return AudioAnalysisResult(
            key = noteNames[keyResult.first],
            mode = if (keyResult.second) "Major" else "Minor",
            bpm = bpmResult.first,
            keyConfidence = keyResult.third,
            bpmConfidence = bpmResult.second
        )
    }

    private fun decodeMono(context: Context, uri: Uri): FloatArray {
        val extractor = MediaExtractor()
        val chunks = ArrayList<FloatArray>()
        var total = 0
        try {
            extractor.setDataSource(context, uri, null)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                if (candidate.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i
                    format = candidate
                    break
                }
            }
            require(track >= 0 && format != null) { "No supported audio track was found." }
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var sourceRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                while (!outputDone) {
                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(10000)
                        if (inputIndex >= 0) {
                            val input = codec.getInputBuffer(inputIndex)!!
                            val size = extractor.readSampleData(input, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    when (val outputIndex = codec.dequeueOutputBuffer(info, 10000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFormat = codec.outputFormat
                            sourceRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outputIndex >= 0) {
                            val output = codec.getOutputBuffer(outputIndex)
                            if (output != null && info.size > 0) {
                                output.position(info.offset)
                                output.limit(info.offset + info.size)
                                val buffer = output.slice().order(ByteOrder.LITTLE_ENDIAN)
                                val count = info.size / 2
                                val mono = FloatArray(count / max(1, channels))
                                var write = 0
                                var frame = 0
                                while (buffer.remaining() >= 2 * channels) {
                                    var sum = 0f
                                    repeat(channels) { sum += buffer.short.toFloat() / 32768f }
                                    if (frame % max(1, sourceRate / TARGET_RATE) == 0) {
                                        mono[write++] = sum / channels
                                    }
                                    frame++
                                }
                                if (write > 0) {
                                    val trimmed = mono.copyOf(write)
                                    chunks.add(trimmed)
                                    total += trimmed.size
                                    require(total <= TARGET_RATE * 60 * 12) { "Audio is longer than the 12-minute analysis limit." }
                                }
                            }
                            outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
        } finally {
            extractor.release()
        }
        return FloatArray(total).also { result ->
            var offset = 0
            chunks.forEach { chunk -> chunk.copyInto(result, offset); offset += chunk.size }
        }
    }

    private fun detectBpm(samples: FloatArray): Pair<Int, Int> {
        val hop = 256
        val envelope = DoubleArray(samples.size / hop)
        var previous = 0.0
        for (i in envelope.indices) {
            val start = i * hop
            var energy = 0.0
            for (j in start until min(start + hop, samples.size)) {
                val value = samples[j].toDouble()
                energy += value * value
            }
            val rms = sqrt(energy / hop)
            envelope[i] = max(0.0, rms - previous)
            previous = rms
        }
        val mean = envelope.average()
        for (i in envelope.indices) envelope[i] = max(0.0, envelope[i] - mean * 0.35)
        val minLag = (60.0 * TARGET_RATE / (hop * 200.0)).toInt().coerceAtLeast(1)
        val maxLag = (60.0 * TARGET_RATE / (hop * 60.0)).toInt().coerceAtMost(envelope.size / 2)
        var bestLag = minLag
        var best = Double.NEGATIVE_INFINITY
        var second = 0.0
        for (lag in minLag..maxLag) {
            var correlation = 0.0
            for (i in 0 until envelope.size - lag) correlation += envelope[i] * envelope[i + lag]
            if (correlation > best) { second = best; best = correlation; bestLag = lag }
            else if (correlation > second) second = correlation
        }
        val raw = 60.0 * TARGET_RATE / (bestLag * hop)
        val normalized = when {
            raw < 75 -> raw * 2
            raw > 150 -> raw / 2
            else -> raw
        }.coerceIn(60.0, 200.0)
        val confidence = if (best <= 0.0) 0 else ((best - max(0.0, second)) / best * 100).toInt().coerceIn(0, 100)
        return normalized.toInt() to confidence
    }

    private fun detectKey(samples: FloatArray): Triple<Int, Boolean, Int> {
        val chroma = DoubleArray(12)
        val windowSize = 4096
        val step = 2048
        val maxStart = min(samples.size - windowSize, TARGET_RATE * 45)
        var windows = 0
        var start = 0
        while (start <= maxStart) {
            val spectrum = DoubleArray(12)
            for (note in 0 until 12) {
                val midiBase = 48 + note
                var energy = 0.0
                for (octave in 0..3) {
                    val frequency = 440.0 * 2.0.pow((midiBase + octave * 12 - 69) / 12.0)
                    if (frequency < TARGET_RATE / 2.0) energy += goertzel(samples, start, windowSize, frequency)
                }
                spectrum[note] = energy
            }
            val total = spectrum.sum()
            if (total > 1e-12) {
                for (i in 0..11) chroma[i] += spectrum[i] / total
                windows++
            }
            start += step
        }
        require(windows > 0) { "Not enough audio data to estimate the key." }
        val normalized = chroma.map { it / windows }.toDoubleArray()
        var bestScore = Double.NEGATIVE_INFINITY
        var runnerUp = Double.NEGATIVE_INFINITY
        var bestRoot = 0
        var bestMajor = true
        for (root in 0..11) {
            for (major in listOf(true, false)) {
                val profile = if (major) majorProfile else minorProfile
                var score = 0.0
                for (i in 0..11) score += normalized[(i + root) % 12] * profile[i]
                if (score > bestScore) { runnerUp = bestScore; bestScore = score; bestRoot = root; bestMajor = major }
                else if (score > runnerUp) runnerUp = score
            }
        }
        val confidence = if (bestScore <= 0.0) 0 else (((bestScore - runnerUp) / bestScore) * 100).toInt().coerceIn(0, 100)
        return Triple(bestRoot, bestMajor, confidence)
    }

    private fun goertzel(data: FloatArray, offset: Int, size: Int, frequency: Double): Double {
        val omega = 2.0 * PI * frequency / TARGET_RATE
        val coefficient = 2.0 * cos(omega)
        var q1 = 0.0
        var q2 = 0.0
        for (i in 0 until size) {
            val window = 0.5 - 0.5 * cos(2.0 * PI * i / (size - 1))
            val q0 = data[offset + i] * window + coefficient * q1 - q2
            q2 = q1
            q1 = q0
        }
        return max(0.0, q1 * q1 + q2 * q2 - coefficient * q1 * q2)
    }

    private fun Double.pow(power: Double): Double = kotlin.math.exp(ln(this) * power)
}
