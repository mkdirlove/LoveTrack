package com.lovetrack.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.provider.MediaStore
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.lovetrack.app.data.ChatMessage
import com.lovetrack.app.data.VoiceRecorder
import com.lovetrack.app.data.compressForUpload
import com.lovetrack.app.data.copyUriToCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val MEDIA_LABELS = setOf("📷 Photo", "🎬 Video", "🎤 Voice message")

@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    myId: String?,
    myName: String,
    partnerName: String,
    onSend: (String) -> Unit,
    onSendMedia: (file: File, kind: String, contentType: String, ext: String, caption: String?, durationMs: Int?) -> Unit,
    mediaFile: suspend (String) -> File,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var sendError by remember { mutableStateOf<String?>(null) }
    var busyPreparing by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val recorder = remember { VoiceRecorder(ctx) }

    var micGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        if (!granted) sendError = "Allow microphone access to record voice notes"
    }

    // Picks an image or video from the phone's library. The result is prepared off the main thread.
    fun prepareAndSend(uri: android.net.Uri, isVideo: Boolean) {
        busyPreparing = true
        sendError = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (isVideo) {
                        val mime = ctx.contentResolver.getType(uri) ?: "video/mp4"
                        val file = copyUriToCache(ctx, uri, "mp4")
                        onSendMedia(file, "video", mime, "mp4", null, null)
                    } else {
                        val bytes = compressForUpload(ctx, uri)
                        val file = File(ctx.cacheDir, "photo-${System.currentTimeMillis()}.jpg").apply { writeBytes(bytes) }
                        onSendMedia(file, "image", "image/jpeg", "jpg", null, null)
                    }
                }
            } catch (e: Exception) {
                sendError = "Couldn't send that: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                busyPreparing = false
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }?.let { prepareAndSend(it, isVideo = false) }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }?.let { prepareAndSend(it, isVideo = true) }
    }

    // Keep the newest message in view.
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        ScreenHeader("Chat")
        Spacer(Modifier.height(12.dp))

        if (messages.isEmpty()) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("💬", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(8.dp))
                Text(
                    "No messages yet. Say hi to $partnerName!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(messages, key = { _, m -> m.id }) { _, m ->
                    MessageRow(m, mine = m.senderId == myId, name = if (m.senderId == myId) myName else partnerName, mediaFile = mediaFile)
                }
            }
        }

        if (recording) {
            Text("● Recording… let go to send", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (busyPreparing) {
            Text("Preparing…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        sendError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                photoPicker.launch(
                    Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).setType("image/*"),
                )
            }) { Text("📷") }
            TextButton(onClick = {
                videoPicker.launch(
                    Intent(Intent.ACTION_PICK, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setType("video/*"),
                )
            }) { Text("🎬") }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(1000) },
                placeholder = { Text("Write something sweet…") },
                shape = RoundedCornerShape(28.dp),
                maxLines = 3,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            if (text.isNotBlank()) {
                FilledIconButton(
                    onClick = {
                        val clean = text.trim()
                        onSend(clean)
                        text = ""
                    },
                    modifier = Modifier.height(52.dp).width(52.dp),
                ) {
                    Text("➤", fontWeight = FontWeight.Bold)
                }
            } else {
                // Hold to record a voice note, let go to send it.
                Surface(
                    shape = CircleShape,
                    color = if (recording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(52.dp)
                        .pointerInput(micGranted) {
                            detectTapGestures(onPress = {
                                if (!micGranted) {
                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    return@detectTapGestures
                                }
                                if (recorder.start()) {
                                    recording = true
                                    sendError = null
                                }
                                tryAwaitRelease()
                                if (recording) {
                                    recording = false
                                    val note = recorder.stop()
                                    if (note != null) {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                try {
                                                    onSendMedia(note.file, "audio", "audio/mp4", "m4a", null, note.durationMs)
                                                } catch (e: Exception) {
                                                    sendError = "Couldn't send that: ${e.message}"
                                                }
                                            }
                                        }
                                    } else {
                                        sendError = "Hold a little longer to record a voice note"
                                    }
                                }
                            })
                        },
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Text("🎤")
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageRow(m: ChatMessage, mine: Boolean, name: String, mediaFile: suspend (String) -> File) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Text(
                "$name · ${timeLabel(m.createdAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
            val bubbleShape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (mine) 20.dp else 6.dp,
                bottomEnd = if (mine) 6.dp else 20.dp,
            )
            val bubbleColor = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
            val textColor = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            val path = m.mediaPath

            if (m.kind == "text" || path == null) {
                Surface(shape = bubbleShape, color = bubbleColor) {
                    Text(
                        m.body,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            } else {
                Surface(shape = bubbleShape, color = bubbleColor) {
                    Column(modifier = Modifier.padding(6.dp)) {
                        when (m.kind) {
                            "image" -> ImageMedia(path, mediaFile)
                            "video" -> VideoMedia(path, mediaFile, textColor)
                            "audio" -> VoiceMedia(path, m.durationMs, mediaFile, textColor)
                        }
                        if (m.body !in MEDIA_LABELS) {
                            Text(
                                m.body,
                                style = MaterialTheme.typography.bodyLarge,
                                color = textColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageMedia(path: String, mediaFile: suspend (String) -> File) {
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                BitmapFactory.decodeFile(
                    mediaFile(path).absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = 2 },
                )?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(
        modifier = Modifier.width(220.dp).aspectRatio(0.75f).clip(RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val img = image
        if (img != null) {
            Image(bitmap = img, contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text("Loading photo…")
        }
    }
}

@Composable
private fun VideoMedia(path: String, mediaFile: suspend (String) -> File, textColor: androidx.compose.ui.graphics.Color) {
    var open by remember { mutableStateOf(false) }
    var file by remember { mutableStateOf<File?>(null) }
    Box(
        modifier = Modifier
            .width(220.dp)
            .height(140.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
            .clickable {
                open = true
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("▶  Video", color = textColor, style = MaterialTheme.typography.titleMedium)
    }
    if (open) {
        LaunchedEffect(path) {
            if (file == null) file = runCatching { mediaFile(path) }.getOrNull()
        }
        Dialog(onDismissRequest = { open = false }) {
            Surface(shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(12.dp)) {
                    val f = file
                    if (f != null) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(260.dp),
                            factory = { c ->
                                VideoView(c).apply {
                                    setMediaController(MediaController(c).also { it.setAnchorView(this) })
                                    setVideoPath(f.absolutePath)
                                    start()
                                }
                            },
                        )
                    } else {
                        Text("Loading video…")
                    }
                    TextButton(onClick = { open = false }, modifier = Modifier.align(Alignment.End)) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun VoiceMedia(path: String, durationMs: Int?, mediaFile: suspend (String) -> File, textColor: androidx.compose.ui.graphics.Color) {
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val scope = rememberCoroutineScope()
    DisposableEffect(path) {
        onDispose {
            player?.release()
            player = null
        }
    }
    val label = durationMs?.let { ms -> "%d:%02d".format(ms / 60_000, (ms / 1000) % 60) } ?: "Voice"
    Row(
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = {
            if (playing) {
                player?.pause()
                playing = false
                return@TextButton
            }
            // Load the file on the first tap, then resume it from where it paused.
            scope.launch {
                val existing = player
                if (existing != null) {
                    existing.start()
                    playing = true
                    return@launch
                }
                val f = runCatching { mediaFile(path) }.getOrNull() ?: return@launch
                val mp = MediaPlayer()
                mp.setDataSource(f.absolutePath)
                mp.prepare()
                mp.setOnCompletionListener {
                    playing = false
                    it.seekTo(0)
                }
                player = mp
                mp.start()
                playing = true
            }
        }) { Text(if (playing) "⏸" else "▶", color = textColor) }
        Text("🎤 $label", color = textColor, style = MaterialTheme.typography.bodyLarge)
    }
}

private val TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

private fun timeLabel(epochMs: Long): String = TIME_FORMAT.format(Instant.ofEpochMilli(epochMs))
