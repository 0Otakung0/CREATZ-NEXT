package com.creatz.music

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.roundToInt
import org.metrolist.beatweave.MusicAnalyzer
import kotlin.math.max
import kotlin.math.min

data class AudioAnalysisResult(
    val key: String,
    val mode: String,
    val bpm: Int,
    val keyConfidence: Int,
    val bpmConfidence: Int
) {
    val keyLabel: String get() = if (key == "Unknown") "Unknown" else "$key $mode"
}

/**
 * Offline audio analysis. Decodes the selected audio track with Android's
 * platform codec, then estimates tempo from the onset envelope and key from
 * a chroma profile. Results are estimates, not guaranteed ground truth.
 */
object AudioAnalyzer {
    private const val TARGET_RATE = 11025
    private const val MAX_ANALYSIS_SECONDS = 12 * 60

    fun analyze(context: Context, uri: Uri): AudioAnalysisResult {
        val samples = decodeMono(context, uri)
        require(samples.size >= TARGET_RATE * 3) { "Please choose an audio file at least 3 seconds long." }
        val analysis = MusicAnalyzer().analyze(samples, TARGET_RATE)
        val keyParts = analysis.keyEstimate.trim().split(Regex("\\s+"))
        val key = keyParts.firstOrNull()?.takeIf { it != "unknown" } ?: "Unknown"
        val mode = keyParts.getOrNull(1)?.replaceFirstChar { it.uppercase() } ?: ""
        return AudioAnalysisResult(
            key = key,
            mode = mode,
            bpm = analysis.bpm.roundToInt().coerceIn(0, 300),
            keyConfidence = (analysis.keyConfidence * 100).roundToInt().coerceIn(0, 100),
            bpmConfidence = (analysis.tempoConfidence * 100).roundToInt().coerceIn(0, 100)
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

}
