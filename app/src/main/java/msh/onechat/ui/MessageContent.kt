package msh.onechat.ui

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.zip.GZIPInputStream
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import msh.onechat.R
import org.drinkless.tdlib.TdApi
import java.io.File

private fun dur(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)

@Composable
private fun Caption(caption: TdApi.FormattedText?, color: Color) {
    if (caption != null && caption.text.isNotEmpty()) {
        SelectionContainer { Text(caption.text, color = color, modifier = Modifier.padding(top = 4.dp)) }
    }
}

/** [messageId] identifies the message for the shared player (one note plays at a time). */
@Composable
fun MessageContentView(content: TdApi.MessageContent, color: Color, messageId: Long = 0L) {
    when (content) {
        is TdApi.MessageText -> SelectionContainer { Text(content.text.text, color = color) }
        is TdApi.MessagePhoto -> Column {
            PhotoView(content.photo)
            Caption(content.caption, color)
        }
        is TdApi.MessageVideo -> Column {
            val v = content.video
            VideoPreview(v.video, v.thumbnail, v.minithumbnail, v.width, v.height, v.duration, loop = false)
            Caption(content.caption, color)
        }
        is TdApi.MessageAnimation -> Column {
            val a = content.animation
            VideoPreview(a.animation, a.thumbnail, a.minithumbnail, a.width, a.height, a.duration, loop = true)
            Caption(content.caption, color)
        }
        is TdApi.MessageVideoNote -> VideoNoteView(content.videoNote, messageId)
        is TdApi.MessageVoiceNote -> Column {
            VoiceNoteView(content.voiceNote, messageId, color)
            Caption(content.caption, color)
        }
        is TdApi.MessageSticker -> StickerView(content.sticker)
        is TdApi.MessageAnimatedEmoji -> {
            val st = content.animatedEmoji?.sticker
            if (st != null) StickerView(st, 120.dp) else Text(content.emoji, fontSize = 56.sp)
        }
        is TdApi.MessageDice -> Text("${content.emoji} ${content.value}", color = color, fontSize = 32.sp)
        else -> Text("[не поддерживается: ${content.javaClass.simpleName}]", color = color)
    }
}

// ---------------------------------------------------------------- thumbnails

@Composable
private fun MiniThumb(mini: TdApi.Minithumbnail?, modifier: Modifier = Modifier) {
    val bmp = remember(mini) {
        mini?.let { BitmapFactory.decodeByteArray(it.data, 0, it.data.size)?.asImageBitmap() }
    }
    if (bmp != null) {
        Image(bmp, null, modifier = modifier, contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
    } else {
        Box(modifier.background(Color.Gray.copy(alpha = 0.4f)))
    }
}

/** Minithumbnail first, replaced by the real thumbnail when it is downloaded (JPEG/WebP only). */
@Composable
private fun Preview(thumb: TdApi.Thumbnail?, mini: TdApi.Minithumbnail?, modifier: Modifier) {
    val usable = thumb != null && (thumb.format is TdApi.ThumbnailFormatJpeg || thumb.format is TdApi.ThumbnailFormatWebp)
    val f by rememberTdFile(if (usable) thumb!!.file else null)
    Box(modifier) {
        MiniThumb(mini, Modifier.fillMaxSize())
        val path = f.readyPath
        if (path != null) {
            AsyncImage(File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun PhotoView(photo: TdApi.Photo) {
    val size = photo.sizes.lastOrNull { it.width <= 1280 } ?: photo.sizes.lastOrNull()
    if (size == null) {
        Text("[Фото]")
        return
    }
    val f by rememberTdFile(size.photo)
    var full by remember { mutableStateOf(false) }
    val ratio = if (size.width > 0 && size.height > 0) size.width.toFloat() / size.height else 1f
    val mod = Modifier.width(260.dp).aspectRatio(ratio.coerceIn(0.4f, 2.5f)).clip(RoundedCornerShape(8.dp))
        .clickable { full = true }
    val path = f.readyPath
    Box(mod, Alignment.Center) {
        MiniThumb(photo.minithumbnail, Modifier.fillMaxSize())
        if (path != null) AsyncImage(File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (f?.local?.isDownloadingActive == true) CircularProgressIndicator(color = Color.White)
    }
    if (full) FullscreenPhoto(photo, preview = path) { full = false }
}

/** Largest size of the photo, pinch to zoom, double tap to reset; the chat preview is shown until it loads. */
@Composable
private fun FullscreenPhoto(photo: TdApi.Photo, preview: String?, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler(onBack = onClose)
        val big = photo.sizes.maxByOrNull { it.width.toLong() * it.height }
        val f by rememberTdFile(big?.photo)
        val path = f.readyPath ?: preview
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { scale = 1f; offset = Offset.Zero })
                },
        ) {
            if (path != null) {
                AsyncImage(
                    File(path), null,
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale; scaleY = scale
                        translationX = offset.x; translationY = offset.y
                    },
                    contentScale = ContentScale.Fit,
                )
            } else {
                MiniThumb(photo.minithumbnail, Modifier.fillMaxSize())
            }
            if (f.readyPath == null) {
                val p = f.progress
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    if (p != null) Text("${(p * 100).toInt()}%", color = Color.White, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(16.dp).size(44.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape).clickable(onClick = onClose),
                Alignment.Center,
            ) { Icon(IconClose, "Закрыть", tint = Color.White, modifier = Modifier.size(24.dp)) }
        }
    }
}

@Composable
private fun DurationBadge(sec: Int, modifier: Modifier) {
    Text(
        dur(sec), color = Color.White, fontSize = 12.sp,
        modifier = modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun PlayBadge(modifier: Modifier = Modifier) {
    Box(modifier.size(48.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), Alignment.Center) {
        Icon(IconPlay, null, tint = Color.White, modifier = Modifier.size(32.dp))
    }
}

// ---------------------------------------------------------------- video / animation

@Composable
private fun VideoPreview(
    file: TdApi.File, thumb: TdApi.Thumbnail?, mini: TdApi.Minithumbnail?,
    w: Int, h: Int, duration: Int, loop: Boolean,
) {
    var full by remember { mutableStateOf(false) }
    val playback = LocalPlayback.current
    val ratio = if (w > 0 && h > 0) w.toFloat() / h else 1.33f
    Box(
        Modifier.width(260.dp).aspectRatio(ratio.coerceIn(0.4f, 2.5f)).clip(RoundedCornerShape(8.dp))
            .clickable {
                playback.stop()
                full = true
            },
        Alignment.Center,
    ) {
        Preview(thumb, mini, Modifier.fillMaxSize())
        PlayBadge()
        DurationBadge(duration, Modifier.align(Alignment.BottomStart).padding(6.dp))
    }
    if (full) FullscreenPlayer(file, loop) { full = false }
}

@Composable
private fun FullscreenPlayer(file: TdApi.File, loop: Boolean, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler(onBack = onClose)
        val f by rememberTdFile(file)
        val path = f.readyPath
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (path == null) {
                val p = f.progress
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Text(
                        "Загрузка" + (p?.let { " ${(it * 100).toInt()}%" } ?: ""),
                        color = Color.White, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            } else {
                val ctx = LocalContext.current
                val player = remember(path) {
                    ExoPlayer.Builder(ctx.applicationContext).build().apply {
                        setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(path))))
                        repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                        prepare()
                        playWhenReady = true
                    }
                }
                DisposableEffect(player) { onDispose { player.release() } }
                AndroidView(
                    factory = { c ->
                        PlayerView(c).apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            useController = true
                            this.player = player
                        }
                    },
                    update = { it.player = player },
                    onRelease = { it.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(16.dp).size(44.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape).clickable(onClick = onClose),
                Alignment.Center,
            ) { Icon(IconClose, "Закрыть", tint = Color.White, modifier = Modifier.size(24.dp)) }
        }
    }
}

// ---------------------------------------------------------------- video note

@Composable
private fun VideoNoteView(note: TdApi.VideoNote, key: Long) {
    val playback = LocalPlayback.current
    var wanted by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    val f by rememberTdFile(note.video, download = wanted)
    val path = f.readyPath
    val playing = playback.current == key

    LaunchedEffect(wanted, path) {
        if (wanted && path != null && playback.current != key) playback.play(key, path)
    }
    LaunchedEffect(playing) {
        if (playing) {
            started = true
        } else if (started) {
            started = false
            wanted = false
        }
    }
    Box(
        Modifier.size(220.dp).clip(CircleShape).background(Color.Black).clickable {
            if (playing || wanted) {
                if (playing) playback.stop()
                wanted = false
            } else {
                wanted = true
            }
        },
        Alignment.Center,
    ) {
        if (playing) {
            AndroidView(
                factory = { c -> LayoutInflater.from(c).inflate(R.layout.player_texture, null) as PlayerView },
                update = { it.player = playback.player },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Preview(note.thumbnail, note.minithumbnail, Modifier.fillMaxSize())
            if (wanted && path == null) {
                val p = f.progress
                CircularProgressIndicator(color = Color.White)
                if (p != null) Text("${(p * 100).toInt()}%", color = Color.White, fontSize = 12.sp)
            } else {
                PlayBadge()
            }
            DurationBadge(note.duration, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
        }
    }
}

// ---------------------------------------------------------------- voice note

@Composable
private fun VoiceNoteView(note: TdApi.VoiceNote, key: Long, color: Color) {
    val playback = LocalPlayback.current
    var wanted by remember { mutableStateOf(false) }
    val f by rememberTdFile(note.voice, download = true)
    val path = f.readyPath
    val playing = playback.current == key
    var progress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(wanted, path) {
        if (wanted && path != null && playback.current != key) playback.play(key, path)
    }
    LaunchedEffect(playing) {
        if (playing) {
            while (true) {
                val d = playback.player.duration
                val total = if (d > 0) d.toFloat() else note.duration * 1000f
                progress = if (total > 0) (playback.player.currentPosition / total).coerceIn(0f, 1f) else 0f
                delay(150)
            }
        } else {
            progress = 0f
            wanted = false
        }
    }
    Row(Modifier.width(220.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).background(color.copy(alpha = 0.15f), CircleShape).clickable {
                if (playing) {
                    playback.stop()
                    wanted = false
                } else {
                    wanted = true
                }
            },
            Alignment.Center,
        ) {
            if (wanted && !playing && path == null) {
                CircularProgressIndicator(Modifier.size(24.dp), color = color, strokeWidth = 2.dp)
            } else {
                Icon(if (playing) IconPause else IconPlay, null, tint = color, modifier = Modifier.size(26.dp))
            }
        }
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = color)
            Text(dur(note.duration), color = color.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// ---------------------------------------------------------------- sticker

/**
 * WebP: the image itself. TGS (Lottie, gzipped JSON): animated. WebM (video sticker): its static
 * thumbnail, since the hardware decoders drop the alpha channel. The emoji is shown until the file is ready.
 */
@Composable
private fun StickerView(s: TdApi.Sticker, size: Dp = 160.dp) {
    Box(Modifier.size(size), Alignment.Center) {
        when (s.format) {
            is TdApi.StickerFormatWebp -> StickerImage(s.sticker, s.emoji, size)
            is TdApi.StickerFormatTgs -> TgsSticker(s.sticker, s.emoji, size)
            else -> {
                val t = s.thumbnail
                if (t != null && (t.format is TdApi.ThumbnailFormatWebp || t.format is TdApi.ThumbnailFormatJpeg)) {
                    StickerImage(t.file, s.emoji, size)
                } else if (t != null && t.format is TdApi.ThumbnailFormatTgs) {
                    TgsSticker(t.file, s.emoji, size)
                } else {
                    EmojiFallback(s.emoji, size)
                }
            }
        }
    }
}

@Composable
private fun EmojiFallback(emoji: String, size: Dp) = Text(emoji, fontSize = (size.value * 0.4f).sp)

@Composable
private fun StickerImage(file: TdApi.File, emoji: String, size: Dp) {
    val f by rememberTdFile(file)
    val path = f.readyPath
    if (path != null) AsyncImage(File(path), emoji, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    else EmojiFallback(emoji, size)
}

@Composable
private fun TgsSticker(file: TdApi.File, emoji: String, size: Dp) {
    val f by rememberTdFile(file)
    val path = f.readyPath
    val json by produceState<String?>(null, path) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            try {
                GZIPInputStream(File(path).inputStream()).bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                null
            }
        }
    }
    val comp by rememberLottieComposition(
        if (json != null) LottieCompositionSpec.JsonString(json!!) else LottieCompositionSpec.JsonString("{}"),
        cacheKey = path,
    )
    if (json != null && comp != null) {
        LottieAnimation(comp, iterations = LottieConstants.IterateForever, modifier = Modifier.fillMaxSize())
    } else {
        EmojiFallback(emoji, size)
    }
}
