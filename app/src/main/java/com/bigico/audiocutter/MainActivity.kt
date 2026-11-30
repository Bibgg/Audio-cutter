package com.bigico.audiocutter

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

private val Ink = Color(0xFF10131D)
private val Panel = Color(0xFF1B2030)
private val Accent = Color(0xFF8B7CFF)
private val Mint = Color(0xFF59E1C1)
private val Muted = Color(0xFF9AA3B8)

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var player: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(16, 19, 29)
        window.navigationBarColor = android.graphics.Color.rgb(16, 19, 29)
        setContent {
            AudioCutterTheme {
                AudioCutterHome(
                    onPreview = { uri, onPlaying, onError -> preview(uri, onPlaying, onError) },
                    onStopPreview = { stopPreview() },
                    onExport = { uri, start, end, onStatus ->
                        export(uri, start, end, onStatus)
                    }
                )
            }
        }
    }

    private fun preview(uri: Uri, onPlaying: () -> Unit, onError: (String) -> Unit) {
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, uri)
                setOnPreparedListener { it.start(); onPlaying() }
                setOnCompletionListener { it.seekTo(0) }
                setOnErrorListener { _, _, _ -> onError("This audio format could not be previewed"); true }
                prepareAsync()
            }
        } catch (e: Exception) {
            onError(e.message ?: "Preview failed")
        }
    }

    private fun stopPreview() {
        try { player?.pause() } catch (_: Exception) {}
    }

    private fun export(uri: Uri, startMs: Long, endMs: Long, onStatus: (String, Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 73)
            onStatus("Allow storage access, then tap Export again", false)
            return
        }
        onStatus("Processing audio…", true)
        worker.execute {
            try {
                val saved = MediaEngine.trimOrExtract(this, uri, startMs, endMs, "audio-cutter")
                runOnUiThread {
                    onStatus("Saved to Music/AudioCutter • ${saved.lastPathSegment ?: "M4A file"}", false)
                }
            } catch (e: Exception) {
                runOnUiThread { onStatus(e.message ?: "Export failed", false) }
            }
        }
    }

    override fun onDestroy() {
        player?.release()
        worker.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun AudioCutterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent,
        secondary = Mint,
        background = Ink,
        surface = Panel,
        onPrimary = Color.White,
        onBackground = Color.White,
        onSurface = Color.White
    ), content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioCutterHome(
    onPreview: (Uri, () -> Unit, (String) -> Unit) -> Unit,
    onStopPreview: () -> Unit,
    onExport: (Uri, Long, Long, (String, Boolean) -> Unit) -> Unit
) {
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var audioName by remember { mutableStateOf("No audio selected") }
    var startSeconds by remember { mutableStateOf("0") }
    var endSeconds by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Ready when you are") }
    var busy by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            audioUri = uri
            audioName = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "Selected audio"
            status = "Audio loaded. Set your trim range."
            playing = false
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onExport(uri, 0L, Long.MAX_VALUE) { message, loading ->
                status = message
                busy = loading
            }
        }
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("BIGICO AUDIO", fontSize = 11.sp, color = Mint, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text("Cutter Studio", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    Surface(shape = CircleShape, color = Panel, modifier = Modifier.padding(end = 16.dp)) {
                        Text("1.1", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth()
                            .background(Brush.linearGradient(listOf(Color(0xFF302D58), Color(0xFF202A3D), Panel)))
                            .padding(22.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(color = Accent.copy(alpha = 0.18f), shape = RoundedCornerShape(50)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                                    Icon(Icons.Default.GraphicEq, null, tint = Mint, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text("YOUR AUDIO WORKSPACE", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                            Text("Make every second\ncount.", fontSize = 31.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Trim, preview and extract audio — right on your device.", color = Muted, fontSize = 13.sp)
                            Button(
                                onClick = { pickAudio.launch(arrayOf("audio/*")) },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().height(52.dp)
                            ) {
                                Icon(Icons.Default.FolderOpen, null)
                                Spacer(Modifier.width(9.dp))
                                Text("Choose audio file", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeading("EDIT YOUR AUDIO", "01")
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(color = Accent.copy(alpha = 0.18f), shape = RoundedCornerShape(14.dp)) {
                                    Icon(Icons.Default.AudioFile, null, tint = Accent, modifier = Modifier.padding(12.dp).size(24.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(audioName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (audioUri == null) "Choose a track to begin" else "Ready for editing", color = Muted, fontSize = 12.sp)
                                }
                            }
                            WaveformPreview()
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = startSeconds, onValueChange = { startSeconds = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                                    label = { Text("Start · sec") }, singleLine = true, modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = endSeconds, onValueChange = { endSeconds = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                                    label = { Text("End · sec") }, placeholder = { Text("End") }, singleLine = true, modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val uri = audioUri
                                        if (uri != null) {
                                            if (playing) { onStopPreview(); playing = false }
                                            else onPreview(uri, { playing = true }, { status = it })
                                        } else status = "Choose an audio file first"
                                    },
                                    modifier = Modifier.weight(1f).height(50.dp),
                                    shape = RoundedCornerShape(15.dp)
                                ) {
                                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (playing) "Pause" else "Preview")
                                }
                                Button(
                                    onClick = {
                                        val uri = audioUri
                                        val start = startSeconds.toDoubleOrNull() ?: 0.0
                                        val end = endSeconds.toDoubleOrNull()
                                        if (uri == null) status = "Choose an audio file first"
                                        else if (start < 0 || (end != null && end <= start)) status = "End time must be after start time"
                                        else onExport(uri, (start * 1000).toLong(), end?.let { (it * 1000).toLong() } ?: Long.MAX_VALUE) { message, loading ->
                                            status = message
                                            busy = loading
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f).height(50.dp),
                                    shape = RoundedCornerShape(15.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                                ) {
                                    Icon(Icons.Default.ContentCut, null)
                                    Spacer(Modifier.width(5.dp))
                                    Text("Export M4A")
                                }
                            }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeading("MORE TOOLS", "02")
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { pickVideo.launch(arrayOf("video/*")) }.padding(17.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(color = Mint.copy(alpha = 0.14f), shape = RoundedCornerShape(14.dp)) {
                                Icon(Icons.Default.VideoFile, null, tint = Mint, modifier = Modifier.padding(12.dp).size(24.dp))
                            }
                            Spacer(Modifier.width(13.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Extract audio from video", fontWeight = FontWeight.SemiBold)
                                Text("Save the soundtrack as an M4A file", color = Muted, fontSize = 12.sp)
                            }
                            Text("›", color = Mint, fontSize = 28.sp)
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171D2A)), shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Mint)
                        else Icon(Icons.Default.GraphicEq, null, tint = Mint, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(11.dp))
                        Column {
                            Text(if (busy) "WORKING" else "STATUS", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Text(status, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
            item {
                Text("PRIVATE BY DESIGN  •  FILES STAY ON YOUR DEVICE", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, number: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(number, color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(9.dp))
        Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    }
}

@Composable
private fun WaveformPreview() {
    val heights = listOf(18, 28, 14, 34, 23, 42, 26, 16, 37, 48, 25, 34, 19, 43, 29, 16, 38, 25, 46, 20, 32, 15, 40, 27, 18, 35, 23, 44, 16, 30, 21, 39, 25, 17, 34, 45, 22, 31, 18, 40)
    Row(
        modifier = Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(15.dp)).background(Color(0xFF141927)).padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        heights.forEachIndexed { index, height ->
            Box(
                modifier = Modifier.weight(1f).height(height.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (index < 15) Accent else Color(0xFF46506A))
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("00:00", color = Muted, fontSize = 10.sp)
        Text("WAVEFORM PREVIEW", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
        Text("END", color = Muted, fontSize = 10.sp)
    }
}
