package com.salman.telegramreader

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import dev.g000sha256.tdl.dto.Minithumbnail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ---------------- Bitmap loading ----------------

private val bitmapCache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Decodes an image file scaled down to about [maxSide] pixels, cached by path and size. */
private suspend fun loadBitmap(path: String, maxSide: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    val key = "$path@$maxSide"
    bitmapCache.get(key)?.let { return@withContext it }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return@withContext null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.asImageBitmap() ?: return@withContext null
    bitmapCache.put(key, bmp)
    bmp
}

private fun Minithumbnail.toBitmap(): ImageBitmap? =
    BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap()

// ---------------- In the message bubble ----------------

/** Photo or video preview inside a message. Photos download automatically; videos only on tap. */
@Composable
fun MediaThumb(media: Media, onClick: () -> Unit) {
    val ratio = if (media.width > 0 && media.height > 0) {
        (media.width.toFloat() / media.height).coerceIn(0.5f, 2f)
    } else 1f
    val mini = remember(media) { media.mini?.toBitmap() }
    var image by remember(media) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(media) {
        val file = when (media) {
            is Media.Image -> media.preview
            is Media.Clip -> media.thumb
        } ?: return@LaunchedEffect
        val path = Telegram.download(file) ?: return@LaunchedEffect
        image = loadBitmap(path, 800)
    }

    Box(
        Modifier
            .width(260.dp)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.15f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val shown = image ?: mini
        if (shown != null) {
            Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (media is Media.Clip) {
            Text(
                "▶",
                color = Color.White,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
            Text(
                if (media.isGif) "GIF" else formatDuration(media.duration),
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        } else if (image == null) {
            CircularProgressIndicator(color = Color.White)
        }
    }
}

private fun formatDuration(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

// ---------------- Full screen ----------------

@Composable
fun MediaViewer(media: Media, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            when (media) {
                is Media.Image -> PhotoFull(media)
                is Media.Clip -> VideoFull(media)
            }
            TextButton(
                onClick = onClose,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 32.dp, end = 8.dp),
            ) { Text("✕", color = Color.White) }
        }
    }
}

@Composable
private fun PhotoFull(media: Media.Image) {
    var image by remember(media) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(media) {
        // Show the smaller version first, then swap in the full size.
        Telegram.download(media.preview)?.let { image = loadBitmap(it, 1280) }
        Telegram.download(media.full)?.let { p -> loadBitmap(p, 2560)?.let { image = it } }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offsetX += pan.x
        offsetY += pan.y
        if (scale == 1f) { offsetX = 0f; offsetY = 0f }
    }
    val img = image
    if (img == null) {
        CircularProgressIndicator(color = Color.White)
    } else {
        Image(
            img, null,
            Modifier
                .fillMaxSize()
                .transformable(state)
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offsetX; translationY = offsetY
                },
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun VideoFull(media: Media.Clip) {
    var path by remember(media) { mutableStateOf<String?>(null) }
    var failed by remember(media) { mutableStateOf(false) }
    val progress by remember(media) { Telegram.progress(media.file.id) }.collectAsState(initial = 0f)

    LaunchedEffect(media) {
        val p = Telegram.download(media.file)
        if (p == null) failed = true else path = p
    }
    // Leaving before the download finishes cancels it.
    DisposableEffect(media) {
        onDispose { if (path == null) Telegram.cancelDownload(media.file.id) }
    }

    val p = path
    when {
        failed -> Text("دانلود ناموفق بود", color = Color.White)
        p == null -> Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
            Text("${(progress * 100).toInt()}%", color = Color.White, modifier = Modifier.padding(top = 80.dp))
        }
        else -> VideoPlayer(p, loop = media.isGif)
    }
}

@Composable
private fun VideoPlayer(path: String, loop: Boolean) {
    val context = LocalContext.current
    val player = remember(path) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
            repeatMode = if (loop) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { PlayerView(it).apply { this.player = player; useController = !loop } },
        modifier = Modifier.fillMaxSize(),
    )
}
