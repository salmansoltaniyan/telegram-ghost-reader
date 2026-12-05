package com.salman.telegramreader

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.g000sha256.tdl.dto.Message
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { Root() } }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), content = content)
    }
}

@Composable
private fun Root() {
    val auth by Telegram.auth.collectAsState()
    val error by Telegram.error.collectAsState()

    LaunchedEffect(Unit) { Updater.checkSilently() }

    if (auth == Telegram.Auth.Ready) MainScreens() else AuthScreen(auth)

    error?.let {
        AlertDialog(
            onDismissRequest = Telegram::clearError,
            confirmButton = { TextButton(onClick = Telegram::clearError) { Text("باشه") } },
            title = { Text("خطا") },
            text = { Text(it) },
        )
    }
}

// ---------------- Login ----------------

@Composable
private fun AuthScreen(auth: Telegram.Auth) {
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (auth) {
            Telegram.Auth.Loading, Telegram.Auth.Ready -> CircularProgressIndicator()

            Telegram.Auth.NeedApiKeys -> {
                var id by rememberSaveable { mutableStateOf("") }
                var hash by rememberSaveable { mutableStateOf("") }
                Text(
                    "api_id و api_hash را از my.telegram.org → API development tools بگیرید و اینجا وارد کنید.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    id, { id = it.filter(Char::isDigit) },
                    label = { Text("api_id") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    hash, { hash = it.trim() },
                    label = { Text("api_hash") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { Telegram.submitApiKeys(id.toInt(), hash) },
                    enabled = id.isNotEmpty() && id.length <= 9 && hash.length >= 16,
                ) { Text("ادامه") }
            }

            Telegram.Auth.WaitPhone -> SingleField(
                hint = "شماره تلفن با کد کشور، مثلاً +98912…",
                label = "شماره تلفن",
                keyboard = KeyboardType.Phone,
                onSubmit = { Telegram.submitPhone(it) },
            )

            Telegram.Auth.WaitCode -> SingleField(
                hint = "کد ورود را تلگرام (در خود اپ تلگرام یا با SMS) فرستاده است.",
                label = "کد ورود",
                keyboard = KeyboardType.Number,
                onSubmit = { Telegram.submitCode(it) },
            )

            is Telegram.Auth.WaitPassword -> SingleField(
                hint = "رمز دو مرحله‌ای" + if (auth.hint.isNotBlank()) " (راهنما: ${auth.hint})" else "",
                label = "رمز",
                keyboard = KeyboardType.Password,
                password = true,
                onSubmit = { Telegram.submitPassword(it) },
            )

            is Telegram.Auth.Unsupported -> {
                Text("این مرحله‌ی ورود پشتیبانی نمی‌شود: ${auth.name}\nبا اپ رسمی تلگرام کار ورود را کامل کنید و دوباره امتحان کنید.")
                Spacer(Modifier.height(16.dp))
                Button(onClick = { Telegram.logOut() }) { Text("شروع دوباره") }
            }
        }
        Spacer(Modifier.height(32.dp))
        UpdateButton()
    }
}

/** "Check for update" text button that opens the update dialog. */
@Composable
private fun UpdateButton() {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true; Updater.startCheck(scope) }) {
        Text("بررسی آپدیت (نسخه ${BuildConfig.VERSION_NAME})")
    }
    if (open) UpdateDialog(onClose = { open = false })
}

@Composable
private fun SingleField(
    hint: String,
    label: String,
    keyboard: KeyboardType,
    password: Boolean = false,
    onSubmit: (String) -> Unit,
) {
    var value by rememberSaveable(label) { mutableStateOf("") }
    var sent by remember(label) { mutableStateOf(false) }
    Text(hint, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value, { value = it; sent = false },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Button(onClick = { sent = true; onSubmit(value) }, enabled = value.isNotBlank() && !sent) {
        Text("ادامه")
    }
}

// ---------------- Chats ----------------

@Composable
private fun MainScreens() {
    var openChatId by rememberSaveable { mutableStateOf<Long?>(null) }
    val id = openChatId
    if (id == null) {
        ChatListScreen(onOpen = { openChatId = it })
    } else {
        BackHandler { openChatId = null }
        ChatScreen(chatId = id, onBack = { openChatId = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatListScreen(onOpen: (Long) -> Unit) {
    val chats by Telegram.chatList.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var updateOpen by remember { mutableStateOf(false) }
    val update by Updater.state.collectAsState()
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("چت‌ها 👻") },
                actions = {
                    if (update is Updater.State.Available) {
                        TextButton(onClick = { updateOpen = true }) { Text("⬆ آپدیت") }
                    }
                    Box {
                        TextButton(onClick = { menu = true }) { Text("⋮") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("بررسی آپدیت (نسخه ${BuildConfig.VERSION_NAME})") },
                                onClick = {
                                    menu = false
                                    updateOpen = true
                                    Updater.startCheck(scope)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("خروج از حساب") },
                                onClick = { menu = false; confirmLogout = true },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (chats.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                items(chats, key = { it.id }) { chat ->
                    ChatRow(chat) { onOpen(chat.id) }
                    HorizontalDivider()
                }
            }
        }
    }

    if (updateOpen) UpdateDialog(onClose = { updateOpen = false })

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; Telegram.logOut() }) { Text("خروج") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("انصراف") } },
            title = { Text("خروج از حساب؟") },
            text = { Text("این نشست تلگرام در این اپ بسته می‌شود.") },
        )
    }
}

@Composable
private fun ChatRow(chat: Telegram.ChatItem, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    chat.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                chat.lastMessage?.let {
                    Text(it.timeText(), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                chat.lastMessage?.displayText()?.replace('\n', ' ') ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (chat.unreadCount > 0) {
            Spacer(Modifier.padding(4.dp))
            Badge { Text(chat.unreadCount.toString()) }
        }
    }
}

// ---------------- Messages (read only) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(chatId: Long, onBack: () -> Unit) {
    val chat = remember(chatId) { Telegram.chat(chatId) }
    // Kept at the value when the screen opened, so messages that were unread stay marked.
    val lastRead = remember(chatId) { chat?.lastReadInboxMessageId ?: 0L }

    val messages = remember(chatId) { mutableStateListOf<Message>() } // newest first
    var loading by remember(chatId) { mutableStateOf(true) }
    var reachedStart by remember(chatId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var viewing by remember(chatId) { mutableStateOf<Media?>(null) }

    LaunchedEffect(chatId) {
        launch {
            Telegram.newMessages.collect { m ->
                if (m.chatId == chatId && messages.none { it.id == m.id }) messages.add(0, m)
            }
        }
        val first = Telegram.loadHistory(chatId)
        messages.addAll(first.filter { f -> messages.none { it.id == f.id } })
        loading = false
    }

    val nearTop by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= messages.size - 5
        }
    }
    LaunchedEffect(nearTop, loading, reachedStart) {
        if (nearTop && !loading && !reachedStart && messages.isNotEmpty()) {
            loading = true
            val older = Telegram.loadHistory(chatId, fromMessageId = messages.last().id)
            if (older.isEmpty()) reachedStart = true
            messages.addAll(older.filter { o -> messages.none { it.id == o.id } })
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(chat?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ بازگشت") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                "حالت مخفی: پیام‌ها برای فرستنده خوانده‌شده نمی‌شوند",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
            ) {
                items(messages, key = { it.id }) { m ->
                    MessageBubble(m, unread = !m.isOutgoing && m.id > lastRead, onMediaClick = { viewing = it })
                }
                if (loading) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
    viewing?.let { MediaViewer(it, onClose = { viewing = null }) }

    // Keep the newest message in view when one arrives while already at the bottom.
    LaunchedEffect(messages.firstOrNull()?.id) {
        if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }
}

@Composable
private fun MessageBubble(m: Message, unread: Boolean, onMediaClick: (Media) -> Unit) {
    val outgoing = m.isOutgoing
    val media = remember(m.id) { m.media() }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .background(
                    when {
                        outgoing -> MaterialTheme.colorScheme.primaryContainer
                        unread -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (!outgoing) {
                val name = Telegram.senderName(m.senderId)
                if (name.isNotEmpty()) {
                    Text(
                        name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (media != null) {
                Spacer(Modifier.height(4.dp))
                MediaThumb(media, onClick = { onMediaClick(media) })
                val caption = m.bodyText()
                if (caption.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(caption, style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                Text(m.displayText(), style = MaterialTheme.typography.bodyLarge)
            }
            Text(
                (if (unread) "● جدید  " else "") + m.timeText(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}
