package msh.onechat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import msh.onechat.TdClient
import org.drinkless.tdlib.TdApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(client: TdClient, chatId: Long, onSwitchChat: () -> Unit) {
    // Bound to composition, not to the Activity store: a new client / chat always gets a fresh instance.
    val vm = remember(client, chatId) { ChatViewModel(client, chatId) }
    DisposableEffect(vm) { onDispose { vm.dispose() } }
    val scope = rememberCoroutineScope()
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    val playback = remember { PlaybackController(appCtx) }
    DisposableEffect(playback) { onDispose { playback.release() } }
    var recorderOpen by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val title by vm.title.collectAsStateWithLifecycle()
    val isGroup by vm.isGroup.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onStart() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onStop(); playback.stop() }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(error) {
        error?.let {
            snackbar.showSnackbar(it)
            vm.clearError()
        }
    }

    var menuOpen by remember { mutableStateOf(false) }
    var updatesOpen by remember { mutableStateOf(false) }
    if (updatesOpen) UpdateDialog(appCtx.applicationContext as msh.onechat.OneChatApp) { updatesOpen = false }

    CompositionLocalProvider(LocalTd provides client, LocalPlayback provides playback) {
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Меню")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Сменить чат") }, onClick = {
                            menuOpen = false
                            onSwitchChat()
                        })
                        DropdownMenuItem(text = { Text("Обновления…") }, onClick = {
                            menuOpen = false
                            updatesOpen = true
                        })
                        DropdownMenuItem(text = { Text("Выйти из аккаунта") }, onClick = {
                            menuOpen = false
                            vm.logOut()
                        })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // load older messages when scrolled near the top (= end of the reversed list)
            LaunchedEffect(listState) {
                snapshotFlow {
                    val info = listState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                    // size and loading are part of the key: re-evaluated after each load finishes
                    Triple(last >= info.totalItemsCount - 5, messages.size, loading)
                }.collect { (nearTop, _, isLoading) -> if (nearTop && !isLoading) vm.loadOlder() }
            }
            // stick to the newest message if the user is already at the bottom
            LaunchedEffect(messages.firstOrNull()?.id) {
                if (listState.firstVisibleItemIndex <= 1 || messages.firstOrNull()?.isOutgoing == true) listState.scrollToItem(0)
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(messages, key = { it.id }) { m ->
                    MessageBubble(m, isGroup, names)
                }
            }
            HorizontalDivider()
            InputBar(onSend = {
                vm.send(it)
                scope.launch { listState.scrollToItem(0) }
            }, onRecord = { playback.stop(); recorderOpen = true })
        }
    }
    if (recorderOpen) {
        VideoNoteRecorder(
            onClose = { recorderOpen = false },
            onSend = { path, d ->
                vm.sendVideoNote(path, d)
                recorderOpen = false
                scope.launch { listState.scrollToItem(0) }
            },
        )
    }
    }
    }
}

private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

@Composable
private fun MessageBubble(m: TdApi.Message, isGroup: Boolean, names: Map<String, String>) {
    val out = m.isOutgoing
    val bg = if (out) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (out) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = if (out) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            Modifier.widthIn(max = 300.dp)
                .background(bg, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            if (isGroup && !out) {
                val key = when (val s = m.senderId) {
                    is TdApi.MessageSenderUser -> "u${s.userId}"
                    is TdApi.MessageSenderChat -> "c${s.chatId}"
                    else -> null
                }
                val name = key?.let { names[it] }
                if (name != null) {
                    Text(name, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
            }
            MessageContentView(m.content, fg, m.id)
            val status = if (!out) "" else when (m.sendingState) {
                is TdApi.MessageSendingStatePending -> "⏱ "
                is TdApi.MessageSendingStateFailed -> "! "
                else -> ""
            }
            Text(
                status + timeFormat.format(Date(m.date * 1000L)),
                color = fg.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}

@Composable
private fun InputBar(onSend: (String) -> Unit, onRecord: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            placeholder = { Text("Сообщение") },
            maxLines = 5,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.padding(start = 8.dp)) {
            if (text.isBlank()) {
                IconButton(onClick = onRecord) { Icon(IconCamera, contentDescription = "Записать кружочек") }
            } else {
                Button(onClick = {
                    onSend(text)
                    text = ""
                }) { Text("Отправить") }
            }
        }
    }
}
