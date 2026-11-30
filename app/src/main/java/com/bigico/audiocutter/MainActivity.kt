package com.bigico.audiocutter

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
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
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

private val Ink = Color(0xFF10131D)
private val Panel = Color(0xFF1B2030)
private val Accent = Color(0xFF8B7CFF)
private val Mint = Color(0xFF59E1C1)
private val Muted = Color(0xFF9AA3B8)

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val player = PreviewPlayer(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(16, 19, 29)
        window.navigationBarColor = android.graphics.Color.rgb(16, 19, 29)
        setContent {
            AudioCutterTheme {
                AudioCutterHome(
                    player = player,
                    onExport = { uri, ranges, onStatus -> export(uri, ranges, onStatus) }
                )
            }
        }
    }

    private fun export(uri: Uri, ranges: List<LongRange>, onStatus: (String, Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 73)
            onStatus("Allow storage access, then tap Save again", false)
            return
        }
        onStatus("Saving…", true)
        worker.execute {
            try {
                MediaEngine.trimOrExtract(this, uri, ranges, "audio-cutter")
                runOnUiThread { finishExport("Saved in Music/AudioCutter folder", onStatus) }
            } catch (e: Exception) {
                runOnUiThread { finishExport("Save failed: ${e.message ?: "unknown error"}", onStatus) }
            }
        }
    }

    private fun finishExport(message: String, onStatus: (String, Boolean) -> Unit) {
        onStatus(message, false)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onStop() {
        player.pause()
        super.onStop()
    }

    override fun onDestroy() {
        player.release()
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

/** Small wrapper around MediaPlayer that supports play, pause and exact seeking. */
private class PreviewPlayer(private val context: android.content.Context) {
    private var media: MediaPlayer? = null
    private var ready = false

    val isPlaying: Boolean get() = ready && media?.isPlaying == true
    val positionMs: Long get() = if (ready) media?.currentPosition?.toLong() ?: 0L else 0L
    var completed = false
        private set

    fun load(uri: Uri, onError: (String) -> Unit) {
        release()
        try {
            media = MediaPlayer().apply {
                setDataSource(context, uri)
                setOnPreparedListener { ready = true }
                setOnCompletionListener { completed = true }
                setOnErrorListener { _, _, _ ->
                    ready = false
                    onError("This audio format could not be previewed")
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            onError(e.message ?: "Preview failed")
        }
    }

    fun seekTo(ms: Long) {
        if (!ready) return
        completed = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) media?.seekTo(ms, MediaPlayer.SEEK_CLOSEST)
        else media?.seekTo(ms.toInt())
    }

    fun play(fromMs: Long): Boolean {
        if (!ready) return false
        seekTo(fromMs)
        media?.start()
        return true
    }

    fun pause() {
        if (isPlaying) media?.pause()
    }

    fun release() {
        ready = false
        completed = false
        media?.release()
        media = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioCutterHome(
    player: PreviewPlayer,
    onExport: (Uri, List<LongRange>, (String, Boolean) -> Unit) -> Unit
) {
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var audioName by remember { mutableStateOf("No audio selected") }
    var editor by remember { mutableStateOf<TrimState?>(null) }
    var loadId by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Ready when you are") }
    var busy by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var waveform by remember { mutableStateOf<List<Float>>(emptyList()) }
    var waveformPercent by remember { mutableStateOf<Int?>(null) }
    val context = LocalContext.current

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            audioUri = uri
            audioName = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "Selected audio"
            status = ""
            waveform = emptyList()
            waveformPercent = null
            editor = null
            playing = false
            player.release()
            loadId++
        }
    }

    // The editor opens as soon as the length is known; the waveform fills in afterwards.
    LaunchedEffect(loadId) {
        val selected = audioUri ?: return@LaunchedEffect
        player.load(selected) { status = it }
        val durationMs = try {
            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, selected)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally { retriever.release() }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            0L
        }
        if (durationMs <= 0L) {
            status = "Could not open this audio file"
            return@LaunchedEffect
        }
        editor = TrimState(durationMs)
        status = ""
        waveformPercent = 0
        try {
            // About 50 peaks per second keeps detail when zoomed in.
            val buckets = (durationMs / 20).coerceIn(500L, 60_000L).toInt()
            val peaks = withContext(Dispatchers.IO) {
                WaveformEngine.read(context, selected, buckets, { !isActive }) { partial, percent ->
                    ensureActive()
                    waveform = partial
                    waveformPercent = percent
                }
            }
            waveform = peaks
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            status = "Waveform could not be drawn, but you can still cut: ${e.message ?: "unsupported audio"}"
        }
        waveformPercent = null
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onExport(uri, listOf(0L until Long.MAX_VALUE)) { message, loading ->
                status = message
                busy = loading
            }
        }
    }

    // Moves the playhead during playback, stops at the end marker and, in Trim Middle mode,
    // skips over the part that will be removed.
    LaunchedEffect(playing, editor) {
        val state = editor ?: return@LaunchedEffect
        var skippedAt = 0L
        while (playing) {
            delay(30)
            if (!player.isPlaying && !player.completed) { playing = false; break }
            val position = player.positionMs
            val finished = player.completed || (!state.removeMiddle && position >= state.endMs)
            if (finished) {
                player.pause()
                playing = false
                state.playheadMs = if (state.removeMiddle) 0L else state.startMs
            } else if (state.removeMiddle && position >= state.startMs && position < state.endMs &&
                SystemClock.elapsedRealtime() - skippedAt > 400) {
                skippedAt = SystemClock.elapsedRealtime()
                if (state.endMs >= state.durationMs) {
                    player.pause()
                    playing = false
                    state.playheadMs = 0L
                } else player.seekTo(state.endMs)
            } else {
                state.playheadMs = position.coerceIn(0L, state.durationMs)
            }
            state.follow()
        }
    }

    if (audioUri != null) {
        val close: () -> Unit = {
            player.release()
            playing = false
            editor = null
            waveform = emptyList()
            waveformPercent = null
            audioUri = null
            status = "Ready when you are"
            loadId++
        }
        BackHandler(onBack = close)
        Scaffold(
            containerColor = Ink,
            topBar = {
                TopAppBar(
                    title = { Text(audioName, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = close) { Icon(Icons.Default.Close, "Close editor") } },
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = Ink)
                )
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val state = editor
                if (state == null) {
                    if (status.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                } else {
                    TrimEditor(
                        state = state,
                        peaks = waveform,
                        playing = playing,
                        onPlayPause = {
                            if (playing) {
                                player.pause()
                                playing = false
                            } else {
                                var from = state.playheadMs
                                if (state.removeMiddle) {
                                    if (from >= state.durationMs - 50) from = 0L
                                } else if (from < state.startMs || from >= state.endMs - 50) {
                                    from = state.startMs
                                }
                                if (player.play(from)) playing = true
                                else status = "Preview is not ready yet"
                            }
                        },
                        onSeek = { player.seekTo(it) },
                        onScrubStart = {
                            player.pause()
                            playing = false
                        }
                    )
                    waveformPercent?.let { Text("Loading waveform… $it%", color = Muted, fontSize = 12.sp) }
                    Button(
                        onClick = {
                            val uri = audioUri
                            val ranges = state.keptRanges
                            if (ranges.isEmpty()) status = "Nothing would be left after removing that part"
                            else if (uri != null) onExport(uri, ranges) { message, loading ->
                                status = message
                                busy = loading
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14A3FF))
                    ) {
                        Icon(Icons.Default.ContentCut, null)
                        Spacer(Modifier.width(7.dp))
                        Text(if (busy) "Saving…" else "Save audio", fontWeight = FontWeight.Bold)
                    }
                }
                if (status.isNotEmpty()) Text(status, fontSize = 13.sp)
            }
        }
        return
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
                        Text("1.2", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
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
                    SectionHeading("MORE TOOLS", "01")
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
