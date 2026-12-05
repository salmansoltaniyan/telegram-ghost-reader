package com.salman.telegramreader

import dev.g000sha256.tdl.dto.Audio
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageAnimation
import dev.g000sha256.tdl.dto.MessageAudio
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageSticker
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.MessageVideoNote
import dev.g000sha256.tdl.dto.MessageVoiceNote
import dev.g000sha256.tdl.dto.Minithumbnail
import dev.g000sha256.tdl.dto.Photo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Text to show for a message. Media is described in words; files are not downloaded. */
fun Message.displayText(): String = when (val c = content) {
    is MessageText -> c.text.text
    is MessagePhoto -> "📷 Photo" + c.caption.asCaption()
    is MessageVideo -> "🎬 Video" + c.caption.asCaption()
    is MessageAnimation -> "🎞 GIF" + c.caption.asCaption()
    is MessageDocument -> "📄 ${c.document.fileName}" + c.caption.asCaption()
    is MessageAudio -> "🎵 ${c.audio.displayLabel()}" + c.caption.asCaption()
    is MessageVoiceNote -> "🎤 Voice (${formatDuration(c.voiceNote.duration)})" + c.caption.asCaption()
    is MessageVideoNote -> "⏺ Video message (${formatDuration(c.videoNote.duration)})"
    is MessageSticker -> "${c.sticker.emoji} Sticker"
    else -> "[" + (c::class.simpleName ?: "").removePrefix("Message") + "]"
}

private fun Audio.displayLabel(): String =
    listOf(performer, title)
        .filter { it.isNotBlank() }
        .joinToString(" - ")
        .ifBlank { fileName.ifBlank { "Audio" } }

fun formatDuration(seconds: Int): String = "%d:%02d".format(seconds.coerceAtLeast(0) / 60, seconds.coerceAtLeast(0) % 60)

/** Photo or video attached to a message, if any. */
sealed interface Media {
    val width: Int
    val height: Int
    val mini: Minithumbnail?

    data class Image(
        val preview: TdFile,
        val full: TdFile,
        override val width: Int,
        override val height: Int,
        override val mini: Minithumbnail?,
    ) : Media

    data class Clip(
        val file: TdFile,
        val thumb: TdFile?,
        override val width: Int,
        override val height: Int,
        override val mini: Minithumbnail?,
        val duration: Int,
        val isGif: Boolean,
    ) : Media
}

/** Downloadable/playable voice note or audio attachment. */
data class AudioAttachment(
    val file: TdFile,
    val title: String,
    val subtitle: String?,
    val duration: Int,
    val isVoice: Boolean,
)

fun Message.media(): Media? = when (val c = content) {
    is MessagePhoto -> c.photo.toMedia()
    is MessageVideo -> with(c.video) { Media.Clip(video, thumbnail?.file, width, height, minithumbnail, duration, false) }
    is MessageAnimation -> with(c.animation) { Media.Clip(animation, thumbnail?.file, width, height, minithumbnail, duration, true) }
    is MessageVideoNote -> with(c.videoNote) { Media.Clip(video, thumbnail?.file, length, length, minithumbnail, duration, false) }
    else -> null
}

fun Message.audioAttachment(): AudioAttachment? = when (val c = content) {
    is MessageVoiceNote -> AudioAttachment(
        file = c.voiceNote.voice,
        title = "Voice message",
        subtitle = null,
        duration = c.voiceNote.duration,
        isVoice = true,
    )
    is MessageAudio -> {
        val label = c.audio.displayLabel()
        AudioAttachment(
            file = c.audio.audio,
            title = label,
            subtitle = c.audio.fileName.takeIf { it.isNotBlank() && it != label },
            duration = c.audio.duration,
            isVoice = false,
        )
    }
    else -> null
}

private fun Photo.toMedia(): Media? {
    val bySize = sizes.sortedBy { maxOf(it.width, it.height) }
    if (bySize.isEmpty()) return null
    val preview = bySize.lastOrNull { maxOf(it.width, it.height) <= 1280 } ?: bySize.first()
    val full = bySize.last()
    return Media.Image(preview.photo, full.photo, full.width, full.height, minithumbnail)
}

/** Caption of a media message, or the text of a text message. */
fun Message.bodyText(): String = when (val c = content) {
    is MessageText -> c.text.text
    is MessagePhoto -> c.caption.text
    is MessageVideo -> c.caption.text
    is MessageAnimation -> c.caption.text
    is MessageVoiceNote -> c.caption.text
    is MessageAudio -> c.caption.text
    is MessageVideoNote -> ""
    else -> displayText()
}

private fun FormattedText.asCaption(): String = if (text.isBlank()) "" else "\n$text"

private val timeFormat = SimpleDateFormat("HH:mm", Locale.US)
private val dateTimeFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)

fun Message.timeText(): String {
    val d = Date(date * 1000L)
    val today = System.currentTimeMillis() / 86_400_000L == d.time / 86_400_000L
    return if (today) timeFormat.format(d) else dateTimeFormat.format(d)
}
