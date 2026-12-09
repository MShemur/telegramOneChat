package msh.onechat

import android.app.Application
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
}
