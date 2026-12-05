package com.salman.telegramreader

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import dev.g000sha256.tdl.dto.Minithumbnail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

// ---------------- Audio / Voice playback ----------------

/**
 * Single shared ExoPlayer for voice notes and audio messages.
 * Playing directly from the downloaded TDLib file avoids openMessageContent,
 * so voice notes are never marked as listened.
 */
object AudioPlaybackManager {
    private var player: ExoPlayer? = null
    private var tickerJob: Job? = null
    private val mainScope = CoroutineScope(Dispatchers.Main)

    private val _activeFileId = MutableStateFlow<Int?>(null)
    val activeFileId: StateFlow<Int?> = _activeFileId

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs

    fun toggle(context: Context, fileId: Int, path: String, fallbackDurationSec: Int) {
        val current = player
        if (_activeFileId.value == fileId && current != null) {
            if (current.isPlaying) {
                current.pause()
            } else {
                if (current.playbackState == Player.STATE_ENDED) current.seekTo(0L)
                current.play()
            }
            return
        }

        releasePlayer()
        val p = ExoPlayer.Builder(context.applicationContext).build()
        player = p
        _activeFileId.value = fileId
        _positionMs.value = 0L
        _durationMs.value = fallbackDurationSec.coerceAtLeast(0) * 1000L

        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _isPlaying.value = playing
                if (playing) startTicker(p) else stopTicker()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (p.duration > 0L) _durationMs.value = p.duration
                if (state == Player.STATE_ENDED) {
                    p.seekTo(0L)
                    p.pause()
                    _positionMs.value = 0L
                }
            }
        })

        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        p.prepare()
        p.playWhenReady = true
    }

    fun seekTo(fileId: Int, fraction: Float) {
        val p = player ?: return
        if (_activeFileId.value != fileId) return
        val dur = if (p.duration > 0L) p.duration else _durationMs.value
        if (dur <= 0L) return
        val target = (dur * fraction.coerceIn(0f, 1f)).toLong()
        p.seekTo(target)
        _positionMs.value = target
    }

    fun stop() {
        releasePlayer()
    }

    private fun startTicker(p: ExoPlayer) {
        tickerJob?.cancel()
        tickerJob = mainScope.launch {
            while (isActive) {
                if (p.duration > 0L) _durationMs.value = p.duration
                _positionMs.value = p.currentPosition.coerceAtLeast(0L)
                delay(150L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun releasePlayer() {
        stopTicker()
        player?.release()
        player = null
        _activeFileId.value = null
        _isPlaying.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
    }
}

@Composable
fun AudioPlayerBubble(
    audio: AudioAttachment,
    primaryText: Color,
    secondaryText: Color,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var localPath by remember(audio.file.id) {
        mutableStateOf(
            audio.file.local.path.takeIf { audio.file.local.isDownloadingCompleted && it.isNotBlank() },
        )
    }
    var downloading by remember(audio.file.id) { mutableStateOf(false) }
    var failed by remember(audio.file.id) { mutableStateOf(false) }
    var downloadJob by remember(audio.file.id) { mutableStateOf<Job?>(null) }

    val progress by remember(audio.file.id) { Telegram.progress(audio.file.id) }.collectAsState(initial = 0f)
    val activeId by AudioPlaybackManager.activeFileId.collectAsState()
    val playing by AudioPlaybackManager.isPlaying.collectAsState()
    val positionMs by AudioPlaybackManager.positionMs.collectAsState()
    val durationMs by AudioPlaybackManager.durationMs.collectAsState()

    val isActive = activeId == audio.file.id
    val isThisPlaying = isActive && playing
    val totalMs = if (isActive && durationMs > 0L) durationMs else audio.duration.coerceAtLeast(0) * 1000L
    val currentMs = if (isActive) positionMs.coerceIn(0L, totalMs.coerceAtLeast(1L)) else 0L
    val sliderFraction = if (totalMs > 0L) (currentMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f

    Column(Modifier.width(250.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val path = localPath
            when {
                downloading -> {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .clickable {
                                downloadJob?.cancel()
                                Telegram.cancelDownload(audio.file.id)
                                downloading = false
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            progress = { progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.dp,
                        )
                        Text("✕", color = primaryText, style = MaterialTheme.typography.labelMedium)
                    }
                }

                path == null -> {
                    Button(
                        onClick = {
                            failed = false
                            downloading = true
                            downloadJob = scope.launch {
                                val downloaded = Telegram.download(audio.file)
                                downloading = false
                                if (downloaded != null) {
                                    localPath = downloaded
                                } else {
                                    failed = true
                                }
                            }
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(42.dp),
                    ) {
                        Text("⬇", style = MaterialTheme.typography.titleMedium)
                    }
                }

                else -> {
                    Button(
                        onClick = {
                            AudioPlaybackManager.toggle(context, audio.file.id, path, audio.duration)
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(42.dp),
                    ) {
                        Text(
                            if (isThisPlaying) "⏸" else "▶",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }

            Column(Modifier.weight(1f)) {
                Text(
                    audio.title,
                    color = primaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val statusText = when {
                    downloading -> "Downloading ${(progress * 100).toInt()}% (tap to cancel)"
                    failed -> "Download failed — tap ⬇ to retry"
                    path == null -> "${formatDuration(audio.duration)} · ${formatSize(audio.file)} · Tap ⬇ to download"
                    isActive -> "${formatDuration((currentMs / 1000L).toInt())} / ${formatDuration((totalMs / 1000L).toInt())}"
                    else -> formatDuration(audio.duration) + (audio.subtitle?.let { " · $it" } ?: "")
                }
                Text(
                    statusText,
                    color = if (failed) MaterialTheme.colorScheme.error else secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (localPath != null) {
            Slider(
                value = sliderFraction,
                onValueChange = { fraction ->
                    if (isActive) AudioPlaybackManager.seekTo(audio.file.id, fraction)
                },
                enabled = isActive && totalMs > 0L,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
            )
        }
    }
}

private fun formatSize(file: dev.g000sha256.tdl.dto.File): String {
    val bytes = if (file.size > 0L) file.size else file.expectedSize
    return when {
        bytes <= 0L -> "Audio"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}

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
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
            Text(
                if (media.isGif) "GIF" else formatDuration(media.duration),
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        } else if (image == null) {
            CircularProgressIndicator(color = Color.White)
        }
    }
}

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
        failed -> Text("Download failed", color = Color.White)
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
