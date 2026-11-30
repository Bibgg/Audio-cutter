package com.bigico.audiocutter

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import kotlin.math.abs
import kotlin.math.max

/**
 * Decodes the audio track into normalized peak values for the waveform.
 * Runs on a worker thread. Partial results are reported while decoding.
 */
object WaveformEngine {
    fun read(
        context: Context,
        uri: Uri,
        bucketCount: Int,
        isCancelled: () -> Boolean,
        onProgress: (List<Float>, Int) -> Unit
    ): List<Float> {
        require(bucketCount > 0)
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var track = -1
            var inputFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    track = index
                    inputFormat = format
                    break
                }
            }
            val format = requireNotNull(inputFormat) { "No audio track found" }
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION))
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L) else 1L
            extractor.selectTrack(track)
            val codec = MediaCodec.createDecoderByType(mime)
            decoder = codec
            codec.configure(format, null, null, 0)
            codec.start()

            val peaks = FloatArray(bucketCount)
            var loudest = 0f
            fun snapshot(): List<Float> = peaks.map {
                if (loudest <= 0f) 0.04f else (it / loudest).coerceIn(0.04f, 1f)
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1) else 1
            var isFloat = false
            var shorts = ShortArray(0)
            var floats = FloatArray(0)
            var lastOutputAt = SystemClock.elapsedRealtime()
            var lastReportAt = lastOutputAt

            while (!outputDone) {
                if (isCancelled()) throw CancellationException()

                // Fill every free input buffer without waiting.
                while (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(0)
                    if (inputIndex < 0) break
                    val inputBuffer = codec.getInputBuffer(inputIndex)!!
                    inputBuffer.clear()
                    val size = extractor.readSampleData(inputBuffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }

                // Wait briefly for the first output, then take everything that is ready.
                var outputIndex = codec.dequeueOutputBuffer(info, 5_000)
                while (outputIndex != MediaCodec.INFO_TRY_AGAIN_LATER && !outputDone) {
                    if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val output = codec.outputFormat
                        if (output.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                            sampleRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                        if (output.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        isFloat = output.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            output.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (outputIndex >= 0) {
                        lastOutputAt = SystemClock.elapsedRealtime()
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && info.size > 0) {
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)
                            val pcm = outputBuffer.slice().order(ByteOrder.nativeOrder())
                            val count = info.size / (if (isFloat) 4 else 2)
                            // Bulk copy is far faster than reading one sample at a time.
                            if (isFloat) {
                                if (floats.size < count) floats = FloatArray(count)
                                pcm.asFloatBuffer().get(floats, 0, count)
                            } else {
                                if (shorts.size < count) shorts = ShortArray(count)
                                pcm.asShortBuffer().get(shorts, 0, count)
                            }
                            val samplesPerSecond = sampleRate.toLong() * channels
                            // A subset of the samples is enough to draw the shape.
                            var i = 0
                            while (i < count) {
                                val value = if (isFloat) abs(floats[i]) else abs(shorts[i] / 32768f)
                                val timeUs = info.presentationTimeUs + i * 1_000_000L / samplesPerSecond
                                val bucket = (timeUs.coerceAtLeast(0L) * bucketCount / durationUs)
                                    .coerceAtMost(bucketCount - 1L).toInt()
                                val peak = value.coerceAtMost(1f)
                                peaks[bucket] = max(peaks[bucket], peak)
                                loudest = max(loudest, peak)
                                i += 3 * channels + 1
                            }
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                    if (!outputDone) outputIndex = codec.dequeueOutputBuffer(info, 0)
                }

                val now = SystemClock.elapsedRealtime()
                check(now - lastOutputAt < 15_000) { "The phone's audio decoder stopped responding" }
                if (now - lastReportAt > 700) {
                    lastReportAt = now
                    val percent = (info.presentationTimeUs * 100 / durationUs).coerceIn(0L, 99L).toInt()
                    onProgress(snapshot(), percent)
                }
            }
            return snapshot()
        } finally {
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }
}
