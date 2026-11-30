package com.bigico.audiocutter

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Copies an already encoded audio stream into an M4A container without decoding.
 * This is fast and lossless, but the source codec must be accepted by MediaMuxer.
 */
object MediaEngine {
    fun trimOrExtract(
        context: Context,
        source: Uri,
        ranges: List<LongRange>,
        baseName: String
    ): Uri {
        require(ranges.isNotEmpty()) { "Nothing selected to export" }

        val extractor = MediaExtractor()
        val temp = File.createTempFile("audio-cutter-", ".m4a", context.cacheDir)
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, source, null)
            var sourceTrack = -1
            var sourceFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    sourceTrack = i
                    sourceFormat = trackFormat
                    break
                }
            }
            require(sourceTrack >= 0 && sourceFormat != null) { "No audio track found in this file" }
            val format = sourceFormat
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                Long.MAX_VALUE
            }
            extractor.selectTrack(sourceTrack)
            muxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outputTrack = muxer.addTrack(format)
            muxer.start()

            val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
            } else {
                1024 * 1024
            }
            val buffer = ByteBuffer.allocateDirect(maxSize)
            val info = MediaCodec.BufferInfo()
            var written = 0
            // Kept parts are written back to back, so removing a middle part leaves no gap.
            var offsetUs = 0L
            var lastOutUs = -1L
            var frameUs = 23_000L
            for (range in ranges) {
                val startUs = range.first * 1000L
                val requestedEndUs = if (range.last >= Long.MAX_VALUE / 1000L - 1) Long.MAX_VALUE
                else (range.last + 1) * 1000L
                val endUs = minOf(requestedEndUs, durationUs)
                if (startUs >= endUs) continue
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                var firstUs = -1L
                while (true) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val sampleTime = extractor.sampleTime
                    if (sampleTime >= endUs) break
                    if (sampleTime >= startUs) {
                        if (firstUs < 0) firstUs = sampleTime
                        val outUs = maxOf(offsetUs + sampleTime - firstUs, lastOutUs + 1)
                        if (lastOutUs >= 0 && outUs - lastOutUs in 1_000L..200_000L) frameUs = outUs - lastOutUs
                        info.set(0, size, outUs, extractor.sampleFlags)
                        muxer.writeSampleData(outputTrack, buffer, info)
                        lastOutUs = outUs
                        written++
                    }
                    extractor.advance()
                }
                if (lastOutUs >= 0) offsetUs = lastOutUs + frameUs
            }
            require(written > 0) { "No audio samples found in selected range" }
            muxer.stop()
            muxer.release()
            muxer = null
            return saveToMusic(context, temp, baseName)
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            extractor.release()
            temp.delete()
        }
    }

    private fun saveToMusic(context: Context, file: File, baseName: String): Uri {
        val safeName = baseName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "audio" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "${safeName}_${System.currentTimeMillis()}.m4a")
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/AudioCutter")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create output file in Music/AudioCutter")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    FileInputStream(file).use { input -> input.copyTo(output) }
                } ?: error("Could not open output file")
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val folder = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "AudioCutter"
            )
            if (!folder.exists() && !folder.mkdirs()) error("Cannot create Music/AudioCutter folder")
            val destination = File(folder, "${safeName}_${System.currentTimeMillis()}.m4a")
            FileInputStream(file).use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output) }
            }
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DATA, destination.absolutePath)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.DISPLAY_NAME, destination.name)
            }
            context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            return Uri.fromFile(destination)
        }
    }
}
