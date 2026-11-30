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
        startMs: Long,
        endMs: Long,
        baseName: String
    ): Uri {
        require(startMs >= 0) { "Start time must be zero or greater" }
        require(endMs > startMs) { "End time must be after start time" }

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
            val startUs = startMs * 1000L
            val requestedEndUs = if (endMs == Long.MAX_VALUE) Long.MAX_VALUE else endMs * 1000L
            val endUs = minOf(requestedEndUs, durationUs)
            require(startUs < endUs) { "Start time is beyond the audio duration" }

            extractor.selectTrack(sourceTrack)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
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
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val sampleTime = extractor.sampleTime
                if (sampleTime >= endUs) break
                if (sampleTime >= startUs) {
                    info.set(0, size, sampleTime - startUs, extractor.sampleFlags)
                    muxer.writeSampleData(outputTrack, buffer, info)
                    written++
                }
                extractor.advance()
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
