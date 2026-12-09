package msh.onechat

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TdException(val code: Int, message: String) : Exception(message)

/** One TDLib client per application. */
class TdClient(
    private val context: Context,
    private val apiId: Int,
    private val apiHash: String,
    private val onParametersError: (TdClient, String) -> Unit,
    private val onClosed: (TdClient) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _updates = MutableSharedFlow<TdApi.Object>(extraBufferCapacity = 4096)
    val updates: SharedFlow<TdApi.Object> = _updates.asSharedFlow()

    private val _files = MutableStateFlow<Map<Int, TdApi.File>>(emptyMap())

    /** Latest known state of every file TDLib has reported via UpdateFile. */
    val files: StateFlow<Map<Int, TdApi.File>> = _files.asStateFlow()

    /** Start (or continue) a download unless the file is already complete or downloading. */
    fun download(file: TdApi.File) {
        val cur = _files.value[file.id] ?: file
        if (cur.local.isDownloadingCompleted || cur.local.isDownloadingActive || !cur.local.canBeDownloaded) return
        fire(TdApi.DownloadFile(file.id, 1, 0, 0, false))
    }

    private val _authState = MutableStateFlow<TdApi.AuthorizationState?>(null)
    val authState: StateFlow<TdApi.AuthorizationState?> = _authState.asStateFlow()

    // lazy: the first update may arrive on the TDLib thread before create() returns
    private val client: Client by lazy {
        Client.create(
            { onUpdate(it) },
            { Log.e(TAG, "TDLib update handler exception", it) },
            { Log.e(TAG, "TDLib default exception", it) },
        )
    }

    init {
        try {
            Client.execute(TdApi.SetLogVerbosityLevel(1))
        } catch (e: Exception) {
            Log.e(TAG, "SetLogVerbosityLevel failed", e)
        }
        client // force creation
    }

    private fun onUpdate(obj: TdApi.Object) {
        if (obj is TdApi.UpdateAuthorizationState) {
            val st = obj.authorizationState
            Log.i(TAG, "auth state: ${st.javaClass.simpleName}")
            _authState.value = st
            if (st is TdApi.AuthorizationStateWaitTdlibParameters) sendParameters()
        }
        if (obj is TdApi.UpdateFile) _files.update { it + (obj.file.id to obj.file) }
        _updates.tryEmit(obj)
        if (obj is TdApi.UpdateAuthorizationState && obj.authorizationState is TdApi.AuthorizationStateClosed) {
            scope.cancel()
            onClosed(this)
        }
    }

    private fun sendParameters() {
        val dir = File(context.filesDir, "tdlib")
        val request = TdApi.SetTdlibParameters(
            false,
            dir.absolutePath,
            File(dir, "files").absolutePath,
            ByteArray(0),
            true, true, true, false,
            apiId,
            apiHash,
            "ru",
            Build.MODEL,
            Build.VERSION.RELEASE,
            "1.0",
        )
        scope.launch {
            try {
                send(request)
            } catch (e: TdException) {
                onParametersError(this@TdClient, e.message ?: "Ошибка ${e.code}")
            }
        }
    }

    suspend fun <T : TdApi.Object> send(f: TdApi.Function<T>): T =
        suspendCancellableCoroutine { cont ->
            client.send(f) { r ->
                if (!cont.isActive) return@send
                if (r is TdApi.Error) {
                    cont.resumeWithException(TdException(r.code, r.message))
                } else {
                    @Suppress("UNCHECKED_CAST")
                    cont.resume(r as T)
                }
            }
        }

    /** Fire-and-forget request; errors are only logged. */
    fun fire(f: TdApi.Function<*>) {
        try {
            client.send(f) { r -> if (r is TdApi.Error) Log.e(TAG, "fire ${f.javaClass.simpleName}: ${r.code} ${r.message}") }
        } catch (e: Exception) {
            Log.e(TAG, "fire ${f.javaClass.simpleName} failed", e)
        }
    }

    /** Fire-and-forget close. */
    fun close() = fire(TdApi.Close())

    private companion object {
        const val TAG = "OneChat.Td"
    }
}
