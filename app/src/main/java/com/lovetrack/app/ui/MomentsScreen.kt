package com.lovetrack.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lovetrack.app.data.Moment
import com.lovetrack.app.data.compressForUpload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Shared photos in a grid. Adding a photo compresses it, asks for a caption, then uploads it. */
@Composable
fun MomentsScreen(
    moments: List<Moment>,
    myId: String?,
    myName: String,
    partnerName: String,
    busy: Boolean,
    error: String?,
    loadImage: suspend (String) -> ByteArray,
    onUpload: (ByteArray, String?) -> Unit,
    onDelete: (Moment) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var prepError by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<Moment?>(null) }

    // Pick from the phone's image library (MediaStore). Its URIs stay readable even where the
    // Files app restricts access, which is why the generic document picker failed on this phone.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) pendingUri = uri
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            ScreenHeader("Moments")
            Text(
                "Photos you share are pinned to where they were taken, and show on the map.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            if (moments.isEmpty()) {
                Text(
                    "No moments yet. Share your first photo 💕",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
            ) {
                items(moments, key = { it.id }) { m ->
                    MomentTile(m, loadImage) { viewing = m }
                }
            }

            if (busy) Text("Uploading…", style = MaterialTheme.typography.bodySmall)
            (prepError ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }

        ExtendedFloatingActionButton(
            onClick = {
                val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                    .setType("image/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    picker.launch(intent)
                } catch (e: ActivityNotFoundException) {
                    prepError = "No gallery app found to pick a photo"
                }
            },
            icon = { Text("📷") },
            text = { Text(if (preparing) "Preparing…" else "Add photo") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    pendingUri?.let { uri ->
        CaptionDialog(
            onConfirm = { caption ->
                pendingUri = null
                preparing = true
                scope.launch {
                    prepError = null
                    try {
                        val bytes = withContext(Dispatchers.IO) { compressForUpload(ctx, uri) }
                        onUpload(bytes, caption)
                    } catch (e: Exception) {
                        prepError = "Couldn't use that photo: ${e.message ?: e.javaClass.simpleName}"
                    } finally {
                        preparing = false
                    }
                }
            },
            onCancel = { pendingUri = null },
        )
    }

    viewing?.let { m ->
        MomentViewer(
            moment = m,
            byName = if (m.userId == myId) myName else partnerName,
            canDelete = m.userId == myId,
            loadImage = loadImage,
            onDismiss = { viewing = null },
            onDelete = {
                viewing = null
                onDelete(m)
            },
        )
    }
}

@Composable
private fun MomentTile(m: Moment, loadImage: suspend (String) -> ByteArray, onClick: () -> Unit) {
    val image by produceState<ImageBitmap?>(initialValue = null, key1 = m.storagePath) {
        val key = "thumb:${m.storagePath}"
        ImageCache.get(key)?.let {
            value = it
            return@produceState
        }
        val bmp = withContext(Dispatchers.IO) {
            runCatching { decode(loadImage(m.storagePath), sample = 4) }.getOrNull()
        }
        if (bmp != null) ImageCache.put(key, bmp)
        value = bmp
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val img = image
                if (img != null) {
                    Image(
                        bitmap = img,
                        contentDescription = m.caption,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            }
            m.caption?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun MomentViewer(
    moment: Moment,
    byName: String,
    canDelete: Boolean,
    loadImage: suspend (String) -> ByteArray,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(initialValue = null, key1 = moment.storagePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { decode(loadImage(moment.storagePath), sample = 2) }.getOrNull()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(16.dp)) {
                val img = image
                if (img != null) {
                    Image(
                        bitmap = img,
                        contentDescription = moment.caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    )
                } else {
                    Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(moment.caption ?: "No caption", style = MaterialTheme.typography.titleMedium)
                Text(
                    "$byName · ${dateLabel(moment.createdAt)}" +
                        if (moment.lat != null && moment.lng != null) " · 📍 pinned on the map" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canDelete) {
                        TextButton(onClick = { confirmDelete = true }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this photo?") },
            text = { Text("It's removed for both of you, from the grid and the map. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CaptionDialog(onConfirm: (String?) -> Unit, onCancel: () -> Unit) {
    var caption by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Share a moment") },
        text = {
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it.take(200) },
                placeholder = { Text("Caption (optional)") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(caption.trim().ifEmpty { null }) }) { Text("Share") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** In-memory thumbnail cache, so scrolling the grid doesn't download photos again. */
private object ImageCache {
    private val cache = LruCache<String, ImageBitmap>(40)
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

private fun decode(bytes: ByteArray, sample: Int): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.asImageBitmap()

private val DATE_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.systemDefault())

private fun dateLabel(epochMs: Long): String = DATE_FORMAT.format(Instant.ofEpochMilli(epochMs))
