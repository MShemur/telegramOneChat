# OneChat: личный Telegram-клиент на один чат (Android)

## Цель
Android-приложение, которое после входа в аккаунт показывает **только один** выбранный чат.
В нём можно читать и писать сообщения, смотреть фото, видео и кружочки, а также записывать и отправлять кружочки с фронтальной камеры.

## Стек
- Kotlin, Jetpack Compose (Material3), одна Activity.
- TDLib (официальная, собрана из исходников tdlib/td): Java-интерфейс `org.drinkless.tdlib.Client` / `TdApi`.
  `TdApi.java` и `Client.java` лежат в `app/src/main/java/org/drinkless/tdlib/`, нативная `libtdjni.so` в `app/src/main/jniLibs/arm64-v8a/`.
- Media3 ExoPlayer (воспроизведение), Media3 Transformer + Effect (обрезка кружочка в квадрат), CameraX (запись), Coil (картинки из локальных файлов).
- minSdk 26, target/compileSdk 35, только ABI arm64-v8a.

## Окружение сборки (всё на D:, ничего на C:)
- `. D:\Tools\Android\env.ps1` выставляет JAVA_HOME (JDK 17), ANDROID_HOME, GRADLE_USER_HOME=D:\Tools\Android\.gradle, ANDROID_USER_HOME, TEMP.
- Gradle 8.11.1 распакован в `D:\Tools\Android\gradle-8.11.1` (для генерации wrapper).
- Сборка: `.\gradlew.bat assembleDebug` в каталоге проекта.

## Экраны и поведение
1. **Ключи API**: при первом запуске поля api_id и api_hash (их пользователь берёт на my.telegram.org). Хранятся в SharedPreferences, в коде их нет.
2. **Вход**: номер телефона → код → пароль 2FA (если есть). Это состояния TDLib AuthorizationStateWaitPhoneNumber / WaitCode / WaitPassword. Для прочих состояний показывается текст с именем состояния. Ошибки TDLib выводятся под полем ввода.
3. **Выбор чата** (один раз): LoadChats(ChatListMain) + GetChats, список названий с поиском. По нажатию chatId сохраняется в prefs, и приложение больше никогда не показывает другие чаты.
4. **Чат**:
   - заголовок с названием чата, меню «Сменить чат» (сбрасывает chatId) и «Выйти из аккаунта» (LogOut);
   - история: GetChatHistory порциями по 50, догрузка при прокрутке вверх; LazyColumn с reverseLayout;
   - живые обновления: UpdateNewMessage, UpdateMessageSendSucceeded (замена временного id), UpdateMessageContent, UpdateDeleteMessages, UpdateFile (прогресс загрузки);
   - OpenChat при показе экрана, CloseChat при уходе; ViewMessages для видимых входящих;
   - пузыри слева/справа (isOutgoing), время HH:mm, в группах имя отправителя.
   - Содержимое:
     - Text: текст;
     - Photo: картинка (DownloadFile, показ через Coil), подпись;
     - Video и Animation: превью (thumbnail/minithumbnail), значок play, длительность. По нажатию полноэкранный плеер: загрузка с прогрессом, затем ExoPlayer по локальному файлу;
     - VideoNote: круг ~220dp, превью; по нажатию загрузка и проигрывание прямо в круге со звуком, повторное нажатие останавливает;
     - VoiceNote: кнопка play/pause и длительность;
     - Sticker: webp показывается картинкой, иначе эмодзи;
     - остальное: «[не поддерживается: <тип>]».
5. **Поле ввода**: текст + «Отправить» (SendMessage с InputMessageText). Когда текст пустой, вместо «Отправить» стоит кнопка кружочка.
6. **Запись кружочка**: разрешения CAMERA и RECORD_AUDIO; превью фронтальной камеры CameraX в круге. Нажатие начинает запись, повторное останавливает, через 60 с запись останавливается сама.
   После записи Media3 Transformer обрезает видео в квадрат 384×384 (H.264/AAC, mp4, cacheDir).
   Затем выбор «Отправить / Переснять / Отмена». Отправка: SendMessage с InputMessageVideoNote(InputFileLocal(path), thumbnail=null, duration, length=384).

## Не входит
Push-уведомления (без FCM нельзя), другие чаты, секретные чаты, звонки.
