package com.bigico.audiocutter

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var audioUri: Uri? = null
    private var player: MediaPlayer? = null
    private lateinit var selectedLabel: TextView
    private lateinit var startInput: EditText
    private lateinit var endInput: EditText
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar

    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            audioUri = it
            selectedLabel.text = "Selected audio: " + (it.lastPathSegment ?: "audio file")
        }
    }
    private val pickVideo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { export(it, 0L, Long.MAX_VALUE, "video-audio") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            layoutParams = ViewGroup.LayoutParams(-1, -1)
        }
        root.addView(TextView(this).apply { text = "Audio Cutter"; textSize = 28f })
        root.addView(TextView(this).apply {
            text = "Local audio tools • files stay on your device"
            textSize = 14f
        })
        root.addView(button("Choose audio") { pickAudio.launch(arrayOf("audio/*")) })
        selectedLabel = TextView(this).apply { text = "No audio selected"; setPadding(0, 12, 0, 12) }
        root.addView(selectedLabel)
        startInput = EditText(this).apply { hint = "Start time (seconds)"; setText("0"); inputType = 8194 }
        endInput = EditText(this).apply { hint = "End time (seconds; blank = end)"; inputType = 8194 }
        root.addView(startInput)
        root.addView(endInput)
        root.addView(button("Preview selected audio") { preview() })
        root.addView(button("Trim and save as M4A") {
            val uri = audioUri
            if (uri == null) toast("Choose an audio file first")
            else {
                val start = startInput.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                val end = endInput.text.toString().toDoubleOrNull()?.let { (it * 1000).toLong() } ?: Long.MAX_VALUE
                export(uri, (start * 1000).toLong(), end, "trimmed-audio")
            }
        })
        root.addView(button("Extract audio from video (M4A)") {
            pickVideo.launch(arrayOf("video/*"))
        })
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = ProgressBar.GONE
            isIndeterminate = true
        }
        root.addView(progress)
        status = TextView(this).apply { text = "Ready"; setPadding(0, 16, 0, 0) }
        root.addView(status)
        root.addView(TextView(this).apply {
            text = "MVP: compatible audio streams are remuxed without re-encoding. MP3 encoding, multi-clip merge, volume/fade effects, and a saved-file library are not implemented yet."
            textSize = 12f
            setPadding(0, 18, 0, 0)
        })
        setContentView(root)
    }

    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { action() }
    }

    private fun preview() {
        val uri = audioUri ?: return toast("Choose an audio file first")
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, uri)
                setOnPreparedListener { it.start(); status.text = "Preview playing" }
                setOnCompletionListener { status.text = "Preview complete" }
                prepareAsync()
            }
        } catch (e: Exception) { toast("Preview failed: ${e.message}") }
    }

    private fun export(uri: Uri, startMs: Long, endMs: Long, baseName: String) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 73)
            toast("Allow storage access, then tap export again")
            return
        }
        progress.visibility = ProgressBar.VISIBLE
        status.text = "Processing media…"
        worker.execute {
            try {
                val saved = MediaEngine.trimOrExtract(this, uri, startMs, endMs, baseName)
                runOnUiThread {
                    progress.visibility = ProgressBar.GONE
                    status.text = "Saved: ${saved.lastPathSegment ?: "M4A file"}"
                    toast("Export saved to Music/AudioCutter")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progress.visibility = ProgressBar.GONE
                    status.text = "Export failed"
                    toast(e.message ?: "Unsupported audio format")
                }
            }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        player?.release()
        worker.shutdown()
        super.onDestroy()
    }
}
