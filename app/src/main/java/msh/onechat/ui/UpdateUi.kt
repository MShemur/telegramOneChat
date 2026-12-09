package msh.onechat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import msh.onechat.OneChatApp
import msh.onechat.Updater

/** Strip at the top of the app when a newer release exists. */
@Composable
fun UpdateBar(app: OneChatApp) {
    val rel by app.update.collectAsStateWithLifecycle()
    val progress by app.updateProgress.collectAsStateWithLifecycle()
    val r = rel ?: return
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Доступна версия ${r.versionName}",
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { app.installUpdate() }, enabled = progress == null) {
                Text(if (progress == null) "Обновить" else "Загрузка ${((progress ?: 0f) * 100).toInt()}%")
            }
        }
        val p = progress
        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

/** GitHub token for update checks + "check now". */
@Composable
fun UpdateDialog(app: OneChatApp, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var token by remember { mutableStateOf(app.prefs.ghToken) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Обновления") },
        text = {
            Column {
                Text("Установлена версия ${Updater.currentName(ctx)}", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Обновления берутся из релизов ${Updater.REPO}. Токен нужен, только если репозиторий приватный " +
                        "(fine-grained, доступ к этому репозиторию, Contents: Read-only). Иначе оставьте поле пустым.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = token, onValueChange = { token = it.trim() },
                    label = { Text("GitHub-токен (необязательно)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                app.prefs.ghToken = token
                app.checkUpdate(manual = true)
                onClose()
            }) { Text("Проверить") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
