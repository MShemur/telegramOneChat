package msh.onechat.ui

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import msh.onechat.TdClient
import msh.onechat.TdException
import org.drinkless.tdlib.TdApi

/**
 * Per-screen holder (NOT an androidx ViewModel): created by the chat screen with `remember`
 * and torn down with [dispose] when the screen leaves composition (chat switch, logout,
 * client recreation, rotation).
 */
class ChatViewModel(private val td: TdClient, private val chatId: Long) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Newest first (index 0 = bottom of the reversed list). */
    private val _messages = MutableStateFlow<List<TdApi.Message>>(emptyList())
    val messages: StateFlow<List<TdApi.Message>> = _messages.asStateFlow()

    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _isGroup = MutableStateFlow(false)
    val isGroup: StateFlow<Boolean> = _isGroup.asStateFlow()

    /** Sender names, key "u<id>" or "c<id>". */
    private val _names = MutableStateFlow<Map<String, String>>(emptyMap())
    val names: StateFlow<Map<String, String>> = _names.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private var visible = false
    private var opened = false
    private var disposed = false
    private var loadingFlag = false
    private var endReached = false
    private var emptyRetries = 0
    private val viewed = HashSet<Long>()
    private val requestedNames = HashSet<String>()

    init {
        scope.launch { td.updates.collect { handleUpdate(it) } }
        scope.launch {
            try {
                val chat = td.send(TdApi.GetChat(chatId))
                _title.value = chat.title
                _isGroup.value = chat.type !is TdApi.ChatTypePrivate
            } catch (e: TdException) {
                reportError(e)
            }
        }
        // OpenChat first, then the first history request.
        scope.launch {
            openChat()
            loadOlder(initial = true)
        }
    }

    private fun reportError(e: TdException) {
        _error.value = e.message ?: "Ошибка ${e.code}"
    }

    fun clearError() {
        _error.value = null
    }

    private suspend fun openChat() {
        if (opened || disposed) return
        opened = true
        try {
            td.send(TdApi.OpenChat(chatId))
        } catch (e: TdException) {
            Log.e("OneChat.Chat", "OpenChat failed", e)
            reportError(e)
        }
    }

    private fun closeChat() {
        if (!opened) return
        opened = false
        td.fire(TdApi.CloseChat(chatId))
    }

    fun onStart() {
        visible = true
        scope.launch { openChat() }
        markViewed()
    }

    fun onStop() {
        visible = false
        closeChat()
    }

    /** Screen left composition: stop everything, close the chat in TDLib. */
    fun dispose() {
        if (disposed) return
        visible = false
        closeChat()
        disposed = true
        scope.cancel()
    }

    fun loadOlder(initial: Boolean = false) {
        if (disposed || loadingFlag || endReached) return
        loadingFlag = true
        _loading.value = true
        scope.launch {
            var failed = false
            try {
                var got = 0
                var guard = 0
                var staleRetries = 0
                while (guard++ < 10) {
                    val from = _messages.value.lastOrNull()?.id ?: 0L
                    val res = td.send(TdApi.GetChatHistory(chatId, from, 0, 50, false)).messages
                    if (res.isEmpty() && got == 0 && _messages.value.isEmpty() && emptyRetries < 3) {
                        // TDLib may answer empty for a chat that is not loaded locally yet.
                        emptyRetries++
                        delay(400)
                        continue
                    }
                    val known = _messages.value.mapTo(HashSet()) { it.id }
                    val fresh = res.filter { it.id !in known }
                    if (res.isEmpty()) {
                        endReached = true
                        break
                    }
                    if (fresh.isEmpty()) {
                        // Only already-known messages (e.g. just `from` itself): TDLib may still be
                        // fetching older ones from the server. Retry a little before giving up for now.
                        if (staleRetries++ < 2) {
                            delay(400)
                            continue
                        }
                        break
                    }
                    merge(fresh)
                    got += fresh.size
                    if (got >= (if (initial) 30 else 1)) break
                }
            } catch (e: TdException) {
                failed = true
                reportError(e)
            } finally {
                if (failed) {
                    // do not hammer TDLib: the scroll listener re-triggers when loading ends
                    try {
                        delay(2000)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        loadingFlag = false
                        _loading.value = false
                        throw e
                    }
                }
                loadingFlag = false
                _loading.value = false
            }
        }
    }

    private fun merge(list: List<TdApi.Message>) {
        _messages.update { cur ->
            val byId = LinkedHashMap<Long, TdApi.Message>()
            cur.forEach { byId[it.id] = it }
            list.forEach { byId[it.id] = it }
            byId.values.sortedByDescending { it.id }
        }
        resolveNames(list)
        markViewed()
    }

    private fun handleUpdate(u: TdApi.Object) {
        when (u) {
            is TdApi.UpdateNewMessage -> if (u.message.chatId == chatId) merge(listOf(u.message))
            is TdApi.UpdateMessageSendSucceeded -> if (u.message.chatId == chatId) {
                _messages.update { cur -> cur.filter { it.id != u.oldMessageId } }
                merge(listOf(u.message))
            }
            is TdApi.UpdateMessageSendFailed -> if (u.message.chatId == chatId) {
                _messages.update { cur -> cur.filter { it.id != u.oldMessageId } }
                merge(listOf(u.message)) // its sendingState is MessageSendingStateFailed
                _error.value = "Не удалось отправить: ${u.error.message}"
            }
            is TdApi.UpdateMessageContent -> if (u.chatId == chatId) {
                _messages.update { cur ->
                    cur.map { m ->
                        if (m.id == u.messageId) {
                            m.content = u.newContent
                            copyOf(m)
                        } else m
                    }
                }
            }
            is TdApi.UpdateDeleteMessages -> if (u.chatId == chatId && u.isPermanent) {
                val ids = u.messageIds.toSet()
                _messages.update { cur -> cur.filter { it.id !in ids } }
            }
            else -> {}
        }
    }

    /** Messages are mutable Java objects; a shallow copy makes StateFlow/Compose see the change. */
    private fun copyOf(m: TdApi.Message): TdApi.Message {
        val c = TdApi.Message()
        c.id = m.id; c.senderId = m.senderId; c.chatId = m.chatId; c.sendingState = m.sendingState
        c.isOutgoing = m.isOutgoing; c.date = m.date; c.content = m.content
        return c
    }

    private fun markViewed() {
        if (!visible) return
        val ids = _messages.value.filter { !it.isOutgoing && viewed.add(it.id) }.map { it.id }
        if (ids.isEmpty()) return
        scope.launch {
            try {
                td.send(TdApi.ViewMessages(chatId, ids.toLongArray(), null, true))
            } catch (e: TdException) {
                Log.e("OneChat.Chat", "ViewMessages failed", e)
            }
        }
    }

    private fun resolveNames(list: List<TdApi.Message>) {
        if (!_isGroup.value && _title.value.isNotEmpty()) return
        for (m in list) {
            if (m.isOutgoing) continue
            val key = when (val s = m.senderId) {
                is TdApi.MessageSenderUser -> "u${s.userId}"
                is TdApi.MessageSenderChat -> "c${s.chatId}"
                else -> continue
            }
            if (!requestedNames.add(key)) continue
            scope.launch {
                try {
                    val name = if (key[0] == 'u') {
                        val user = td.send(TdApi.GetUser(key.substring(1).toLong()))
                        "${user.firstName} ${user.lastName}".trim()
                    } else {
                        td.send(TdApi.GetChat(key.substring(1).toLong())).title
                    }
                    _names.update { it + (key to name) }
                } catch (e: TdException) {
                    Log.e("OneChat.Chat", "resolve name $key failed", e)
                }
            }
        }
    }

    fun send(text: String) {
        if (text.isBlank()) return
        scope.launch {
            try {
                td.send(
                    TdApi.SendMessage(
                        chatId, null, null, null, null,
                        TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, true),
                    )
                )
            } catch (e: TdException) {
                reportError(e)
            }
        }
    }

    fun sendVideoNote(path: String, durationSec: Int) {
        scope.launch {
            try {
                td.send(
                    TdApi.SendMessage(
                        chatId, null, null, null, null,
                        TdApi.InputMessageVideoNote(
                            TdApi.InputVideoNote(TdApi.InputFileLocal(path), null, durationSec, 384), null,
                        ),
                    )
                )
            } catch (e: TdException) {
                reportError(e)
            }
        }
    }

    fun logOut() {
        scope.launch {
            try {
                td.send(TdApi.LogOut())
            } catch (e: TdException) {
                reportError(e)
            }
        }
    }
}
