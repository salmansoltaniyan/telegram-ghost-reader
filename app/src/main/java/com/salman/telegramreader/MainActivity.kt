package com.salman.telegramreader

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.g000sha256.tdl.dto.Message
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { Root() } }
    }
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF0A58CA),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E6FF),
    onPrimaryContainer = Color(0xFF071A38),
    secondary = Color(0xFF2B4C7E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5ECF6),
    onSecondaryContainer = Color(0xFF102033),
    tertiary = Color(0xFF0E6B3A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD2F4DF),
    onTertiaryContainer = Color(0xFF082D18),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF0D1117),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0D1117),
    surfaceVariant = Color(0xFFEEF1F5),
    onSurfaceVariant = Color(0xFF2F3742),
    outline = Color(0xFF5C6573),
    outlineVariant = Color(0xFFD0D7E0),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF70A8FF),
    onPrimary = Color(0xFF061B38),
    primaryContainer = Color(0xFF1B3A6B),
    onPrimaryContainer = Color(0xFFEAF2FF),
    secondary = Color(0xFF9BBCEB),
    onSecondary = Color(0xFF0A1D36),
    secondaryContainer = Color(0xFF1E2633),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Color(0xFF66D195),
    onTertiary = Color(0xFF052412),
    tertiaryContainer = Color(0xFF15442A),
    onTertiaryContainer = Color(0xFFE2FCEB),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFF3F6FA),
    surface = Color(0xFF151A22),
    onSurface = Color(0xFFF3F6FA),
    surfaceVariant = Color(0xFF222934),
    onSurfaceVariant = Color(0xFFC9D1DC),
    outline = Color(0xFF8B95A5),
    outlineVariant = Color(0xFF2D3644),
)

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground, content = content)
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
            confirmButton = { TextButton(onClick = Telegram::clearError) { Text("OK") } },
            title = { Text("Error") },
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
                    "Get your api_id and api_hash from my.telegram.org → API development tools and enter them below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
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
                ) { Text("Continue") }
            }

            Telegram.Auth.WaitPhone -> SingleField(
                hint = "Phone number with country code, e.g. +15551234567",
                label = "Phone number",
                keyboard = KeyboardType.Phone,
                onSubmit = { Telegram.submitPhone(it) },
            )

            Telegram.Auth.WaitCode -> SingleField(
                hint = "Enter the login code Telegram sent (in the Telegram app or via SMS).",
                label = "Login code",
                keyboard = KeyboardType.Number,
                onSubmit = { Telegram.submitCode(it) },
            )

            is Telegram.Auth.WaitPassword -> SingleField(
                hint = "Two-step verification password" + if (auth.hint.isNotBlank()) " (hint: ${auth.hint})" else "",
                label = "Password",
                keyboard = KeyboardType.Password,
                password = true,
                onSubmit = { Telegram.submitPassword(it) },
            )

            is Telegram.Auth.Unsupported -> {
                Text(
                    "Unsupported login step: ${auth.name}\nComplete login in the official Telegram app and try again.",
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { Telegram.logOut() }) { Text("Start over") }
            }
        }
        Spacer(Modifier.height(32.dp))
        UpdateButton()
    }
}

/** "Check for updates" text button that opens the update dialog. */
@Composable
private fun UpdateButton() {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true; Updater.startCheck(scope) }) {
        Text("Check for updates (v${BuildConfig.VERSION_NAME})")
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
    Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value, { value = it; sent = false },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Button(onClick = { sent = true; onSubmit(value) }, enabled = value.isNotBlank() && !sent) {
        Text("Continue")
    }
}

// ---------------- Chats ----------------

private sealed class ListTab(val key: String, val label: String) {
    data object All : ListTab("all", "All")
    data class Category(val catLabel: String, val category: Telegram.ChatCategory) :
        ListTab("cat:${category.name}", catLabel)
    data class Folder(val id: Int, val folderTitle: String) :
        ListTab("folder:$id", folderTitle)
}

private fun ListTab.chatsForTab(allChats: List<Telegram.ChatItem>): List<Telegram.ChatItem> = when (this) {
    ListTab.All -> allChats.filter { it.order != 0L }
    is ListTab.Category -> allChats.filter { it.order != 0L && it.category == category }
    is ListTab.Folder -> allChats
        .filter { (it.folderOrders[id] ?: 0L) != 0L }
        .sortedByDescending { it.folderOrders[id] ?: 0L }
}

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
    val foldersState by Telegram.folders.collectAsState()
    var preferTelegramFolders by rememberSaveable { mutableStateOf(Telegram.preferTelegramFolders()) }
    var selectedTabKey by rememberSaveable { mutableStateOf("all") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var updateOpen by remember { mutableStateOf(false) }
    val update by Updater.state.collectAsState()
    val scope = rememberCoroutineScope()

    val tabs = remember(foldersState, preferTelegramFolders) {
        if (preferTelegramFolders && foldersState.folders.isNotEmpty()) {
            val folderTabs = foldersState.folders.map { ListTab.Folder(it.id, it.title) }.toMutableList<ListTab>()
            val pos = foldersState.mainPosition.coerceIn(0, folderTabs.size)
            folderTabs.add(pos, ListTab.All)
            folderTabs
        } else {
            listOf(
                ListTab.All,
                ListTab.Category("Private", Telegram.ChatCategory.Private),
                ListTab.Category("Bots", Telegram.ChatCategory.Bot),
                ListTab.Category("Groups", Telegram.ChatCategory.Group),
                ListTab.Category("Channels", Telegram.ChatCategory.Channel),
            )
        }
    }
    val selectedTabIndex = tabs.indexOfFirst { it.key == selectedTabKey }.let { if (it >= 0) it else 0 }
    val activeTab = tabs[selectedTabIndex]

    if (searching) {
        BackHandler {
            searching = false
            query = ""
        }
    }

    val filteredChats = remember(chats, activeTab, query) {
        val tabChats = activeTab.chatsForTab(chats)
        val q = query.trim()
        if (q.isEmpty()) {
            tabChats
        } else {
            tabChats.filter { chat ->
                chat.title.contains(q, ignoreCase = true) ||
                    (chat.lastMessage?.displayText()?.contains(q, ignoreCase = true) == true)
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    title = {
                        if (searching) {
                            SearchTopBarField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = "Search chats...",
                            )
                        } else {
                            Text("Telegram Reader", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    actions = {
                        if (searching) {
                            TextButton(onClick = {
                                if (query.isNotEmpty()) query = "" else searching = false
                            }) { Text("✕") }
                        } else {
                            if (update is Updater.State.Available) {
                                TextButton(onClick = { updateOpen = true }) { Text("⬆ Update") }
                            }
                            TextButton(onClick = { searching = true }) { Text("🔍") }
                            Box {
                                TextButton(onClick = { menu = true }) { Text("⋮") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    if (foldersState.folders.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (preferTelegramFolders) {
                                                        "Tabs: Switch to Chat Types"
                                                    } else {
                                                        "Tabs: Switch to Telegram Folders"
                                                    },
                                                )
                                            },
                                            onClick = {
                                                menu = false
                                                val next = !preferTelegramFolders
                                                preferTelegramFolders = next
                                                Telegram.setPreferTelegramFolders(next)
                                                selectedTabKey = "all"
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Check for updates (v${BuildConfig.VERSION_NAME})") },
                                        onClick = {
                                            menu = false
                                            updateOpen = true
                                            Updater.startCheck(scope)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Log out") },
                                        onClick = { menu = false; confirmLogout = true },
                                    )
                                }
                            }
                        }
                    },
                )
                PrimaryScrollableTabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary,
                    edgePadding = 12.dp,
                ) {
                    tabs.forEach { tab ->
                        val unreadChats = remember(chats, tab) {
                            tab.chatsForTab(chats).count { it.unreadCount > 0 }
                        }
                        val label = if (unreadChats > 0) "${tab.label} ($unreadChats)" else tab.label
                        val selected = tab.key == activeTab.key
                        Tab(
                            selected = selected,
                            onClick = { selectedTabKey = tab.key },
                            selectedContentColor = MaterialTheme.colorScheme.primary,
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            text = {
                                Text(
                                    label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        when {
            chats.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            filteredChats.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isNotBlank()) "No matching chats" else "No chats in ${activeTab.label}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            else -> {
                LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                    items(filteredChats, key = { it.id }) { chat ->
                        ChatRow(chat) { onOpen(chat.id) }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    if (updateOpen) UpdateDialog(onClose = { updateOpen = false })

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; Telegram.logOut() }) { Text("Log out") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } },
            title = { Text("Log out?") },
            text = { Text("This will close your Telegram session in this app.") },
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
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                chat.lastMessage?.let {
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(
                        it.timeText(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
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
            Badge(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Text(chat.unreadCount.toString()) }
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

    var searching by rememberSaveable(chatId) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(chatId) { mutableStateOf("") }
    var searchLoading by remember(chatId) { mutableStateOf(false) }
    var remoteResults by remember(chatId) { mutableStateOf<List<Message>>(emptyList()) }

    DisposableEffect(chatId) {
        onDispose { AudioPlaybackManager.stop() }
    }

    if (searching) {
        BackHandler {
            searching = false
            searchQuery = ""
            remoteResults = emptyList()
        }
    }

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

    LaunchedEffect(chatId, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            remoteResults = emptyList()
            searchLoading = false
            return@LaunchedEffect
        }
        searchLoading = true
        delay(300L)
        remoteResults = Telegram.searchChatMessages(chatId, q)
        searchLoading = false
    }

    val activeQuery = searchQuery.trim()
    val isSearchActive = searching && activeQuery.isNotEmpty()
    val displayedMessages = remember(messages.toList(), remoteResults, activeQuery, isSearchActive) {
        if (!isSearchActive) {
            messages.toList()
        } else {
            val localMatches = messages.filter { it.displayText().contains(activeQuery, ignoreCase = true) }
            (remoteResults + localMatches)
                .distinctBy { it.id }
                .sortedByDescending { it.date }
        }
    }

    val nearTop by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= messages.size - 5
        }
    }
    LaunchedEffect(nearTop, loading, reachedStart, isSearchActive) {
        if (!isSearchActive && nearTop && !loading && !reachedStart && messages.isNotEmpty()) {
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                title = {
                    if (searching) {
                        SearchTopBarField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "Search in chat...",
                        )
                    } else {
                        Text(
                            chat?.title ?: "",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = {
                        if (searching) {
                            searching = false
                            searchQuery = ""
                            remoteResults = emptyList()
                        } else {
                            onBack()
                        }
                    }) { Text("‹ Back") }
                },
                actions = {
                    if (searching) {
                        TextButton(onClick = {
                            if (searchQuery.isNotEmpty()) {
                                searchQuery = ""
                                remoteResults = emptyList()
                            } else {
                                searching = false
                            }
                        }) { Text("✕") }
                    } else {
                        TextButton(onClick = { searching = true }) { Text("🔍") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val bannerText = when {
                isSearchActive && searchLoading -> "Searching for \"$activeQuery\"..."
                isSearchActive -> "${displayedMessages.size} result(s) for \"$activeQuery\""
                else -> "Ghost mode: messages are never marked as read"
            }
            Text(
                bannerText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            if (isSearchActive && !searchLoading && displayedMessages.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No messages found",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp),
                ) {
                    items(displayedMessages, key = { it.id }) { m ->
                        MessageBubble(
                            m = m,
                            unread = !m.isOutgoing && m.id > lastRead,
                            onMediaClick = { viewing = it },
                        )
                    }
                    if ((!isSearchActive && loading) || (isSearchActive && searchLoading)) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }
    }
    viewing?.let { MediaViewer(it, onClose = { viewing = null }) }

    // Keep the newest message in view when one arrives while already at the bottom.
    LaunchedEffect(messages.firstOrNull()?.id, isSearchActive) {
        if (!isSearchActive && listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }
}

@Composable
private fun MessageBubble(m: Message, unread: Boolean, onMediaClick: (Media) -> Unit) {
    val outgoing = m.isOutgoing
    val media = remember(m.id) { m.media() }
    val audio = remember(m.id) { m.audioAttachment() }

    val bubbleBg = when {
        outgoing -> MaterialTheme.colorScheme.primaryContainer
        unread -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val primaryText = when {
        outgoing -> MaterialTheme.colorScheme.onPrimaryContainer
        unread -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val secondaryText = when {
        outgoing -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
        unread -> MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        CompositionLocalProvider(LocalContentColor provides primaryText) {
            Column(
                Modifier
                    .widthIn(max = 320.dp)
                    .background(bubbleBg, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (!outgoing) {
                    val name = Telegram.senderName(m.senderId)
                    if (name.isNotEmpty()) {
                        Text(
                            name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (media != null || audio != null) {
                    Spacer(Modifier.height(4.dp))
                    if (media != null) {
                        MediaThumb(media, onClick = { onMediaClick(media) })
                    } else if (audio != null) {
                        AudioPlayerBubble(audio = audio, primaryText = primaryText, secondaryText = secondaryText)
                    }
                    val caption = m.bodyText()
                    if (caption.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(caption, color = primaryText, style = MaterialTheme.typography.bodyLarge)
                    }
                } else {
                    Text(m.displayText(), color = primaryText, style = MaterialTheme.typography.bodyLarge)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    (if (unread) "● NEW  " else "") + m.timeText(),
                    style = MaterialTheme.typography.labelSmall,
                    color = secondaryText,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}

@Composable
private fun SearchTopBarField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
