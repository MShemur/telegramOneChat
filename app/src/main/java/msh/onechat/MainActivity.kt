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

    override fun onStart() {
        super.onStart()
        (application as OneChatApp).checkUpdate(manual = false)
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
