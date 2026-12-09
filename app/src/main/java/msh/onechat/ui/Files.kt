package msh.onechat.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import msh.onechat.TdClient
import org.drinkless.tdlib.TdApi
import java.io.File

val LocalTd = staticCompositionLocalOf<TdClient> { error("TdClient not provided") }
val LocalPlayback = staticCompositionLocalOf<PlaybackController> { error("PlaybackController not provided") }

/** Local path if the file is fully downloaded. */
val TdApi.File?.readyPath: String?
    get() = if (this != null && local.isDownloadingCompleted && local.path.isNotEmpty()) local.path else null

/** Download progress 0..1, or null if unknown / not downloading. */
val TdApi.File?.progress: Float?
    get() {
        if (this == null) return null
        val total = maxOf(size, expectedSize)
        if (total <= 0) return null
        return (local.downloadedSize.toFloat() / total).coerceIn(0f, 1f)
    }

/**
 * Current state of a TDLib file (live, updated by UpdateFile). If [download] is true the download is
 * started once (already-downloaded or in-progress files are not requested again).
 */
@Composable
fun rememberTdFile(file: TdApi.File?, download: Boolean = true): State<TdApi.File?> {
    val td = LocalTd.current
    val id = file?.id ?: -1
    // Files TDLib never reported via UpdateFile (e.g. already in the cache) keep the state from the message.
    val flow = remember(id) { td.files.map { it[id] ?: file }.distinctUntilChanged() }
    val state = flow.collectAsState(initial = td.files.value[id] ?: file)
    LaunchedEffect(id, download) {
        if (file != null && download) td.download(td.files.value[id] ?: file)
    }
    return state
}

/** Single shared player for video notes and voice messages of a chat screen. */
class PlaybackController(context: android.content.Context) {
    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_SPEECH)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .build()

    /** Key (message id) of what is currently playing, or null. */
    var current by mutableStateOf<Long?>(null)
        private set

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) stop()
            }
        })
    }

    fun play(key: Long, path: String) {
        player.stop()
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.prepare()
        player.playWhenReady = true
        current = key
    }

    fun stop() {
        player.stop()
        player.clearMediaItems()
        current = null
    }

    fun release() {
        current = null
        player.release()
    }
}
