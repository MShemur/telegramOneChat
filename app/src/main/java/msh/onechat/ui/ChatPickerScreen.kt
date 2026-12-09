package msh.onechat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import msh.onechat.TdClient
import msh.onechat.TdException
import org.drinkless.tdlib.TdApi

private class ChatItem(val id: Long, val title: String)

@Composable
fun ChatPickerScreen(client: TdClient, onPick: (Long) -> Unit) {
    var chats by remember { mutableStateOf<List<ChatItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(client, attempt) {
        error = null
        chats = null
        try {
            var iter = 0
            while (iter++ < 50) {
                try {
                    client.send(TdApi.LoadChats(TdApi.ChatListMain(), 100))
                } catch (e: TdException) {
                    if (e.code == 404) break else throw e
                }
            }
            val ids = client.send(TdApi.GetChats(TdApi.ChatListMain(), 1000)).chatIds
            chats = coroutineScope {
                ids.map { id ->
                    async {
                        try {
                            client.send(TdApi.GetChat(id))
                        } catch (e: TdException) {
                            null
                        }
                    }
                }.mapNotNull { it.await() }.map { ChatItem(it.id, it.title) }
            }
        } catch (e: TdException) {
            error = e.message ?: "Ошибка ${e.code}"
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text("Выберите чат", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Поиск") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (error != null) {
            Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            Button(onClick = { attempt++ }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Повторить") }
        }
        val list = chats
        if (list == null && error == null) Text("Загрузка...", modifier = Modifier.padding(16.dp))
        if (list != null) {
            val shown = list.filter { it.title.contains(query.trim(), ignoreCase = true) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { item ->
                    Text(
                        item.title.ifBlank { "(без названия)" },
                        modifier = Modifier.fillMaxWidth().clickable { onPick(item.id) }.padding(16.dp),
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}
