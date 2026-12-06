package com.natureaidirector.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Decodes the selected video's audio locally and estimates beat times from
 * short-window PCM energy. No network service or external model is used.
 */
class AudioBeatAnalyzer(private val context: Context) {
    data class Result(val bpm: Double?, val beatTimesMs: List<Long>)

    fun analyze(uri: Uri): Result {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = candidate
                    break
                }
            }
            if (audioTrack < 0 || format == null) return Result(null, emptyList())
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return Result(null, emptyList())
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val windowSamples = (sampleRate * channels / 10).coerceAtLeast(1)
            var windowCount = 0
            var squareSum = 0.0
            val energy = ArrayList<Double>()
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(10000)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)!!
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = decoder.dequeueOutputBuffer(info, 10000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = decoder.outputFormat
                        if (out.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (out.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val buffer = decoder.getOutputBuffer(outputIndex)
                        if (buffer != null && info.size > 0) {
                            val pcm = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                            pcm.position(info.offset)
                            pcm.limit(info.offset + info.size)
                            while (pcm.remaining() >= 2) {
                                val value = pcm.short.toInt()
                                squareSum += value.toDouble() * value.toDouble()
                                windowCount++
                                if (windowCount >= windowSamples) {
                                    energy.add(sqrt(squareSum / windowCount))
                                    squareSum = 0.0
                                    windowCount = 0
                                }
                            }
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        decoder.releaseOutputBuffer(outputIndex, false)
                        if (eos) outputDone = true
                    }
                }
            }
            if (windowCount > 0) energy.add(sqrt(squareSum / windowCount))
            return detectBeats(energy)
        } catch (_: Exception) {
            return Result(null, emptyList())
        } finally {
            try { decoder?.stop() } catch (_: Exception) { }
            try { decoder?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }

    private fun detectBeats(energy: List<Double>): Result {
        if (energy.size < 30) return Result(null, emptyList())
        val smoothed = energy.indices.map { i ->
            val from = (i - 1).coerceAtLeast(0)
            val to = (i + 1).coerceAtMost(energy.lastIndex)
            energy.subList(from, to + 1).average()
        }
        val mean = smoothed.average()
        val variance = smoothed.map { (it - mean) * (it - mean) }.average()
        val threshold = mean + sqrt(variance) * 0.35
        val peaks = ArrayList<Int>()
        for (i in 2 until smoothed.size - 2) {
            val v = smoothed[i]
            if (v >= threshold && v >= smoothed[i - 1] && v > smoothed[i + 1] &&
                (peaks.isEmpty() || i - peaks.last() >= 3)) peaks.add(i)
        }
        if (peaks.size < 4) return Result(null, emptyList())
        val intervals = peaks.zipWithNext { a, b -> b - a }
            .filter { it in 3..10 }
        if (intervals.size < 3) return Result(null, emptyList())
        val sorted = intervals.sorted()
        val median = sorted[sorted.size / 2].toDouble()
        var bpm = 600.0 / median
        if (bpm > 160.0) bpm /= 2.0
        if (bpm < 70.0) bpm *= 2.0
        if (bpm !in 70.0..160.0) return Result(null, emptyList())
        val beats = peaks.map { it * 100L }
        return Result(bpm, beats)
    }
}
