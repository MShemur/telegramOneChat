package msh.onechat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import msh.onechat.TdClient
import msh.onechat.TdException
import org.drinkless.tdlib.TdApi

@Composable
private fun FormColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
fun ApiKeysScreen(error: String?, onSave: (Int, String) -> Unit) {
    var id by rememberSaveable { mutableStateOf("") }
    var hash by rememberSaveable { mutableStateOf("") }
    var local by remember { mutableStateOf<String?>(null) }
    FormColumn {
        Text("Ключи API Telegram", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Получите api_id и api_hash на my.telegram.org", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = id, onValueChange = { id = it.filter(Char::isDigit) },
            label = { Text("api_id") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = hash, onValueChange = { hash = it.trim() },
            label = { Text("api_hash") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val msg = local ?: error
        if (msg != null) {
            Spacer(Modifier.height(8.dp))
            Text(msg, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = {
            val n = id.toIntOrNull()
            if (n == null || n <= 0 || hash.isBlank()) local = "Введите api_id и api_hash"
            else {
                local = null
                onSave(n, hash)
            }
        }) { Text("Сохранить") }
    }
}


private fun codeHint(info: TdApi.AuthenticationCodeInfo?): String {
    if (info == null) return ""
    val where = when (info.type) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> "в приложение Telegram на другом вашем устройстве"
        is TdApi.AuthenticationCodeTypeSms, is TdApi.AuthenticationCodeTypeSmsWord,
        is TdApi.AuthenticationCodeTypeSmsPhrase -> "по SMS"
        is TdApi.AuthenticationCodeTypeCall, is TdApi.AuthenticationCodeTypeFlashCall,
        is TdApi.AuthenticationCodeTypeMissedCall -> "звонком"
        else -> return ""
    }
    return "Код отправлен $where (${info.phoneNumber})"
}

@Composable
fun AuthScreen(client: TdClient, state: TdApi.AuthorizationState?, onResetKeys: () -> Unit) {
    val scope = rememberCoroutineScope()
    var phone by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // not saveable: keep the 2FA password out of saved instance state
    var editPhone by rememberSaveable { mutableStateOf(false) }
    var error by remember(state?.javaClass) { mutableStateOf<String?>(null) }
    var busy by remember(state?.javaClass) { mutableStateOf(false) }

    fun submit(f: TdApi.Function<TdApi.Ok>, onDone: () -> Unit = {}) {
        busy = true
        error = null
        scope.launch {
            try {
                client.send(f)
                onDone()
            } catch (e: TdException) {
                val m = e.message ?: "Ошибка ${e.code}"
                error = if (m.contains("API_ID") || m.contains("API_HASH"))
                    "Неверные api_id/api_hash ($m). Измените ключи API."
                else m
            } finally {
                busy = false
            }
        }
    }

    FormColumn {
        when (state) {
            is TdApi.AuthorizationStateWaitPhoneNumber,
            is TdApi.AuthorizationStateWaitCode -> if (state is TdApi.AuthorizationStateWaitPhoneNumber || editPhone) {
                Text("Вход в Telegram", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it },
                    label = { Text("Номер телефона (+7...)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                ErrorAndButton(error, busy, "Далее") {
                    submit(TdApi.SetAuthenticationPhoneNumber(phone.trim(), null)) {
                        editPhone = false
                        code = ""
                    }
                }
                if (state is TdApi.AuthorizationStateWaitCode) {
                    TextButton(onClick = { editPhone = false }) { Text("Отмена") }
                }
            } else {
                val info = (state as TdApi.AuthorizationStateWaitCode).codeInfo
                Text("Введите код из Telegram", style = MaterialTheme.typography.headlineSmall)
                val hint = codeHint(info)
                if (hint.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(hint, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = code, onValueChange = { code = it.trim() },
                    label = { Text("Код") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                ErrorAndButton(error, busy, "Войти") { submit(TdApi.CheckAuthenticationCode(code)) }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { editPhone = true }, enabled = !busy) { Text("Изменить номер") }
                if (info?.nextType != null) {
                    OutlinedButton(onClick = { submit(TdApi.ResendAuthenticationCode()) }, enabled = !busy) {
                        Text("Отправить код ещё раз")
                    }
                }
            }

            is TdApi.AuthorizationStateWaitPassword -> {
                Text("Пароль двухфакторной защиты", style = MaterialTheme.typography.headlineSmall)
                if (!state.passwordHint.isNullOrEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Подсказка: ${state.passwordHint}", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text("Пароль") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                ErrorAndButton(error, busy, "Войти") { submit(TdApi.CheckAuthenticationPassword(password)) }
            }

            null, is TdApi.AuthorizationStateWaitTdlibParameters -> Text("Запуск...")
            is TdApi.AuthorizationStateLoggingOut -> Text("Выход из аккаунта...")
            is TdApi.AuthorizationStateClosing -> Text("Закрытие...")
            is TdApi.AuthorizationStateClosed -> Text("Перезапуск...")
            else -> Text("Неподдерживаемое состояние входа: ${state.javaClass.simpleName}")
        }
        if (state is TdApi.AuthorizationStateWaitPhoneNumber || state is TdApi.AuthorizationStateWaitCode ||
            state is TdApi.AuthorizationStateWaitPassword
        ) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onResetKeys) { Text("Изменить ключи API") }
        }
    }
}

@Composable
private fun ErrorAndButton(error: String?, busy: Boolean, label: String, onClick: () -> Unit) {
    if (error != null) {
        Spacer(Modifier.height(8.dp))
        Text(error, color = MaterialTheme.colorScheme.error)
    }
    Spacer(Modifier.height(16.dp))
    Button(onClick = onClick, enabled = !busy) { Text(label) }
    if (busy) {
        // Checking a 2FA password (and the first sync after login) can take a while: show that we are working.
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("Проверяю… это может занять до минуты", style = MaterialTheme.typography.bodySmall)
        }
    }
}
