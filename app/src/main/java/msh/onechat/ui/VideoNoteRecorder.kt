package msh.onechat.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import msh.onechat.R
import java.io.File
import kotlin.math.ceil

private const val MAX_MS = 60_000L
private const val NOTE_SIZE = 384

private sealed interface Stage {
    object Camera : Stage
    class Processing(val raw: File, val recordedMs: Long) : Stage
    class Ready(val file: File, val durationSec: Int) : Stage
    class Failed(val message: String) : Stage
}

private fun outgoingDir(ctx: Context): File = File(ctx.filesDir, "outgoing").apply {
    mkdirs()
    // Sent files are kept (TDLib uploads asynchronously); sweep leftovers older than a day.
    val limit = System.currentTimeMillis() - 24 * 3600 * 1000L
    // Only unprocessed leftovers: sent note_*.mp4 stay, TDLib keeps pointing at them for playback of own notes.
    listFiles()?.forEach { if (it.name.startsWith("raw_") && it.lastModified() < limit) it.delete() }
}

/** Full-screen video-note recorder. [onSend] gets the final .mp4 path and duration in seconds. */
@Composable
fun VideoNoteRecorder(onClose: () -> Unit, onSend: (path: String, durationSec: Int) -> Unit) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        granted = res[Manifest.permission.CAMERA] == true && res[Manifest.permission.RECORD_AUDIO] == true
        asked = true
    }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }
    var stage by remember { mutableStateOf<Stage>(Stage.Camera) }
    BackHandler { onClose() }

    Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            when {
                !granted -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(
                        if (asked) "Нет доступа к камере или микрофону. Разрешите их в настройках приложения." else "Запрашиваю доступ к камере и микрофону…",
                        color = Color.White,
                    )
                    Button(onClick = onClose, modifier = Modifier.padding(top = 16.dp)) { Text("Закрыть") }
                }
                else -> when (val st = stage) {
                    is Stage.Camera -> CameraStage(
                        onClose = onClose,
                        onRecorded = { raw, ms -> stage = Stage.Processing(raw, ms) },
                    )
                    is Stage.Processing -> ProcessingStage(st.raw, st.recordedMs, onDone = { stage = it })
                    is Stage.Ready -> ReadyStage(
                        st, onSend = { onSend(st.file.absolutePath, st.durationSec) },
                        onRetake = { st.file.delete(); stage = Stage.Camera },
                        onCancel = { st.file.delete(); onClose() },
                    )
                    is Stage.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Text(st.message, color = Color.White)
                        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { stage = Stage.Camera }) { Text("Переснять") }
                            OutlinedButton(onClick = onClose) { Text("Закрыть") }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun CameraStage(onClose: () -> Unit, onRecorded: (File, Long) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(ctx) }
    val previewView = remember {
        PreviewView(ctx).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var stopping by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var startMark by remember { mutableLongStateOf(0L) }
    var hint by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(ctx)
        var provider: ProcessCameraProvider? = null
        var disposed = false
        future.addListener({
            if (disposed) return@addListener // screen left before the provider was ready: do not open the camera
            try {
                val p = future.get()
                provider = p
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build()
                val vc = VideoCapture.withOutput(recorder)
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, vc)
                videoCapture = vc
            } catch (e: Exception) {
                cameraError = "Не удалось открыть камеру: ${e.message}"
            }
        }, executor)
        onDispose {
            disposed = true
            recording?.stop()
            provider?.unbindAll()
        }
    }

    fun stopRecording() {
        if (recording != null && !stopping) {
            stopping = true
            recording?.stop()
        }
    }

    fun startRecording() {
        val vc = videoCapture ?: return
        hint = null
        val file = File(outgoingDir(ctx), "raw_${System.currentTimeMillis()}.mp4")
        val startAt = SystemClock.elapsedRealtime()
        recording = vc.output.prepareRecording(ctx, FileOutputOptions.Builder(file).setDurationLimitMillis(MAX_MS).build())
            .withAudioEnabled()
            .start(executor) { ev ->
                if (ev is VideoRecordEvent.Finalize) {
                    val ms = ev.recordingStats.recordedDurationNanos / 1_000_000
                    recording = null
                    stopping = false
                    when {
                        ev.hasError() && (!file.exists() || file.length() == 0L) -> {
                            file.delete()
                            hint = "Ошибка записи (код ${ev.error})"
                        }
                        ms < 1000 -> {
                            file.delete()
                            hint = "Слишком короткая запись (меньше 1 с)"
                        }
                        else -> onRecorded(file, ms)
                    }
                }
            }
        elapsed = 0
        // timer lives in the LaunchedEffect below; remember the start there
        startMark = startAt
    }

    LaunchedEffect(recording) {
        if (recording != null) {
            while (recording != null) {
                elapsed = SystemClock.elapsedRealtime() - startMark
                if (elapsed >= MAX_MS) {
                    stopRecording()
                    break
                }
                delay(50)
            }
        }
    }

    val isRec = recording != null
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (cameraError != null) {
            Text(cameraError!!, color = Color.White)
            Button(onClick = onClose, modifier = Modifier.padding(top = 16.dp)) { Text("Закрыть") }
            return@Column
        }
        Box(Modifier.size(300.dp).clip(CircleShape).background(Color.DarkGray)) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
        }
        val secs = elapsed / 1000
        Text(
            "%d:%02d".format(secs / 60, secs % 60), color = Color.White,
            modifier = Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium,
        )
        Text(hint ?: if (isRec) "Запись… нажмите, чтобы остановить" else "Нажмите, чтобы начать", color = Color.LightGray, modifier = Modifier.padding(top = 4.dp))
        Box(Modifier.padding(top = 20.dp).size(88.dp), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 5.dp.toPx()
                drawCircle(Color.White.copy(alpha = 0.3f), style = Stroke(w))
                drawArc(
                    Color.Red, -90f, 360f * (elapsed.toFloat() / MAX_MS).coerceIn(0f, 1f), false,
                    topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w),
                    style = Stroke(w, cap = StrokeCap.Round),
                )
            }
            Box(
                Modifier.size(64.dp).background(if (isRec) Color.Red else Color.White, CircleShape)
                    .clickable(enabled = videoCapture != null && !stopping) {
                        if (isRec) stopRecording() else startRecording()
                    },
                Alignment.Center,
            ) {
                if (isRec) Icon(IconStop, "Стоп", tint = Color.White, modifier = Modifier.size(32.dp))
                else Icon(IconCamera, "Запись", tint = Color.Black, modifier = Modifier.size(32.dp))
            }
        }
        OutlinedButton(onClick = onClose, enabled = !isRec, modifier = Modifier.padding(top = 16.dp)) { Text("Отмена", color = Color.White) }
    }
}

@Composable
private fun ProcessingStage(raw: File, recordedMs: Long, onDone: (Stage) -> Unit) {
    val ctx = LocalContext.current
    var percent by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    DisposableEffect(raw) {
        val out = File(outgoingDir(ctx), "note_${System.currentTimeMillis()}.mp4")
        val presentation = Presentation.createForWidthAndHeight(NOTE_SIZE, NOTE_SIZE, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(raw)))
            .setEffects(Effects(emptyList(), listOf(presentation)))
            .build()
        var finished = false
        val transformer = Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    raw.delete()
                    scope.launch {
                        val ms = withContext(Dispatchers.IO) {
                            try {
                                val r = MediaMetadataRetriever()
                                try {
                                    r.setDataSource(out.absolutePath)
                                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                                } finally {
                                    r.release()
                                }
                            } catch (e: Exception) {
                                null
                            }
                        } ?: recordedMs
                        onDone(Stage.Ready(out, ceil(ms / 1000.0).toInt().coerceIn(1, 60)))
                    }
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    finished = true
                    raw.delete()
                    out.delete()
                    onDone(Stage.Failed("Ошибка обработки видео: ${exportException.message}"))
                }
            })
            .build()
        transformer.start(item, out.absolutePath)
        val poll = scope.launch {
            val holder = ProgressHolder()
            while (!finished) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) percent = holder.progress
                delay(200)
            }
        }
        onDispose {
            poll.cancel()
            if (!finished) {
                transformer.cancel()
                out.delete()
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Color.White)
        Text("Обработка…" + (percent?.let { " $it%" } ?: ""), color = Color.White, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun ReadyStage(st: Stage.Ready, onSend: () -> Unit, onRetake: () -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val player = remember(st.file) {
        ExoPlayer.Builder(ctx.applicationContext).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(st.file)))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(300.dp).clip(CircleShape).background(Color.Black)) {
            AndroidView(
                factory = { c -> LayoutInflater.from(c).inflate(R.layout.player_texture, null) as PlayerView },
                update = { it.player = player },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text("${st.durationSec} с", color = Color.White, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSend) { Text("Отправить") }
            OutlinedButton(onClick = onRetake) { Text("Переснять", color = Color.White) }
            OutlinedButton(onClick = onCancel) { Text("Отмена", color = Color.White) }
        }
    }
}
