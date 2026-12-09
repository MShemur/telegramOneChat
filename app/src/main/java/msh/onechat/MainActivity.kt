package msh.onechat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import msh.onechat.ui.ApiKeysScreen
import msh.onechat.ui.AuthScreen
import msh.onechat.ui.ChatPickerScreen
import msh.onechat.ui.ChatScreen
import msh.onechat.ui.UpdateBar
import org.drinkless.tdlib.TdApi

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as OneChatApp
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                    Column {
                        UpdateBar(app)
                        Box(Modifier.weight(1f)) { Root(app) }
                    }
                }
            }
        }
    }

    private var updateJob: Job? = null

    /** Like LangUp: look for a new version every time the app comes to the screen, then every 5 minutes. */
    override fun onResume() {
        super.onResume()
        val app = application as OneChatApp
        app.checkUpdate(manual = false)
        updateJob?.cancel()
        updateJob = lifecycleScope.launch {
            while (true) {
                delay(5 * 60_000L)
                app.checkUpdate(manual = false)
            }
        }
    }

    override fun onPause() {
        updateJob?.cancel()
        updateJob = null
        super.onPause()
    }
}

/** Navigation by plain state: keys -> auth -> chat picker -> chat. */
@Composable
fun Root(app: OneChatApp) {
    val client by app.client.collectAsStateWithLifecycle()
    val c = client
    if (c == null) {
        val err by app.keysError.collectAsStateWithLifecycle()
        ApiKeysScreen(err) { id, hash -> app.saveKeys(id, hash) }
        return
    }
    val auth by c.authState.collectAsStateWithLifecycle()
    val chatId by app.chatId.collectAsStateWithLifecycle()

    LaunchedEffect(auth) {
        when (auth) {
            is TdApi.AuthorizationStateLoggingOut -> app.setChat(0)
            else -> {}
        }
    }

    when (auth) {
        is TdApi.AuthorizationStateReady ->
            if (chatId == 0L) ChatPickerScreen(c) { app.setChat(it) }
            else ChatScreen(c, chatId, onSwitchChat = { app.setChat(0) })
        else -> AuthScreen(c, auth, onResetKeys = { app.resetKeys() })
    }
}
