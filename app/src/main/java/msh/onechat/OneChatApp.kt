package msh.onechat

import android.app.Application
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class OneChatApp : Application() {
    lateinit var prefs: Prefs
        private set

    private val _client = MutableStateFlow<TdClient?>(null)
    val client: StateFlow<TdClient?> = _client.asStateFlow()

    private val _chatId = MutableStateFlow(0L)
    val chatId: StateFlow<Long> = _chatId.asStateFlow()

    val keysError = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        _chatId.value = prefs.chatId
        if (prefs.hasKeys) startClient()
    }

    fun saveKeys(apiId: Int, apiHash: String) {
        prefs.apiId = apiId
        prefs.apiHash = apiHash
        keysError.value = null
        startClient()
    }

    private fun startClient() {
        _client.value = TdClient(
            this, prefs.apiId, prefs.apiHash,
            onParametersError = { c, msg ->
                // Keys rejected: forget them, close that client, go back to the keys screen.
                keysError.value = msg
                prefs.clearKeys()
                c.close()
            },
            onClosed = { c -> onClientClosed(c) },
        )
    }

    /** User chose to re-enter API keys: forget them and close the client (keys screen appears after Closed). */
    fun resetKeys() {
        prefs.clearKeys()
        keysError.value = null
        _client.value?.close()
    }

    /** Called by a client that reached AuthorizationStateClosed. Stale clients are ignored. */
    private fun onClientClosed(c: TdClient) {
        if (_client.value !== c) return
        if (prefs.hasKeys) startClient() else _client.value = null
    }

    fun setChat(id: Long) {
        prefs.chatId = id
        _chatId.value = id
    }

    // ------------------------------------------------------------ updates from GitHub Releases

    private val appScope = MainScope()

    /** A newer release than the installed build, if one was found. */
    val update = MutableStateFlow<Updater.Release?>(null)

    /** Non-null while an update is downloading (0..1). */
    val updateProgress = MutableStateFlow<Float?>(null)

    private var lastCheck = 0L

    private fun say(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    /** [manual]: user asked (always checks, reports "up to date" and errors); otherwise at most every 6 hours, silent. */
    fun checkUpdate(manual: Boolean) {
        val token = prefs.ghToken
        if (token.isBlank()) {
            if (manual) say("Укажите GitHub-токен")
            return
        }
        val now = System.currentTimeMillis()
        if (!manual && now - lastCheck < 6 * 3600_000L) return
        lastCheck = now
        appScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { Updater.latest(token) }
                val cur = Updater.currentCode(this@OneChatApp)
                if (r != null && r.code > cur) {
                    update.value = r
                    if (manual) say("Доступна версия ${r.versionName}")
                } else {
                    update.value = null
                    if (manual) say("Установлена последняя версия (${Updater.currentName(this@OneChatApp)})")
                }
            } catch (e: Exception) {
                Log.e("OneChat.Update", "check failed", e)
                if (manual) say(e.message ?: "Ошибка проверки обновлений")
            }
        }
    }

    fun installUpdate() {
        val r = update.value ?: return
        if (updateProgress.value != null) return
        updateProgress.value = 0f
        appScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    Updater.download(this@OneChatApp, prefs.ghToken, r) { p -> updateProgress.value = p }
                }
                if (!Updater.install(this@OneChatApp, f)) say("Разрешите установку для OneChat и нажмите «Обновить» ещё раз")
            } catch (e: Exception) {
                Log.e("OneChat.Update", "download failed", e)
                say(e.message ?: "Ошибка скачивания обновления")
            } finally {
                updateProgress.value = null
            }
        }
    }
}
