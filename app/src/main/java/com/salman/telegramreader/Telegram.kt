package com.salman.telegramreader

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AuthorizationState
import dev.g000sha256.tdl.dto.AuthorizationStateClosed
import dev.g000sha256.tdl.dto.AuthorizationStateClosing
import dev.g000sha256.tdl.dto.AuthorizationStateLoggingOut
import dev.g000sha256.tdl.dto.AuthorizationStateReady
import dev.g000sha256.tdl.dto.AuthorizationStateWaitCode
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPassword
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPhoneNumber
import dev.g000sha256.tdl.dto.AuthorizationStateWaitTdlibParameters
import dev.g000sha256.tdl.dto.ChatListFolder
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.ChatPosition
import dev.g000sha256.tdl.dto.ChatType
import dev.g000sha256.tdl.dto.ChatTypeBasicGroup
import dev.g000sha256.tdl.dto.ChatTypePrivate
import dev.g000sha256.tdl.dto.ChatTypeSecret
import dev.g000sha256.tdl.dto.ChatTypeSupergroup
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageSender
import dev.g000sha256.tdl.dto.MessageSenderChat
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.OptionValueBoolean
import dev.g000sha256.tdl.dto.UpdateAuthorizationState
import dev.g000sha256.tdl.dto.UpdateChatFolders
import dev.g000sha256.tdl.dto.UpdateChatLastMessage
import dev.g000sha256.tdl.dto.UpdateChatPosition
import dev.g000sha256.tdl.dto.UpdateChatReadInbox
import dev.g000sha256.tdl.dto.UpdateChatTitle
import dev.g000sha256.tdl.dto.UpdateNewChat
import dev.g000sha256.tdl.dto.UpdateNewMessage
import dev.g000sha256.tdl.dto.UpdateUser
import dev.g000sha256.tdl.dto.User
import dev.g000sha256.tdl.dto.UserTypeBot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Wraps the TDLib client.
 *
 * The one rule this app is built on: it never calls viewMessages, openChat,
 * readAllChatMentions or anything else that tells Telegram a message was seen.
 * Telegram only shows the second tick after one of those calls, so messages
 * loaded here stay "unread" for the sender.
 */
object Telegram {

    sealed interface Auth {
        data object Loading : Auth
        data object NeedApiKeys : Auth
        data object WaitPhone : Auth
        data object WaitCode : Auth
        data class WaitPassword(val hint: String) : Auth
        data object Ready : Auth
        data class Unsupported(val name: String) : Auth
    }

    enum class ChatCategory { Private, Bot, Group, Channel }

    data class ChatFolderItem(val id: Int, val title: String)

    data class FoldersState(
        val folders: List<ChatFolderItem> = emptyList(),
        val mainPosition: Int = 0,
    )

    data class ChatItem(
        val id: Long,
        val title: String,
        val category: ChatCategory,
        val privateUserId: Long?,
        val lastMessage: Message?,
        val order: Long,
        val folderOrders: Map<Int, Long>,
        val unreadCount: Int,
        val lastReadInboxMessageId: Long,
    )

    // All state changes run on this single thread, so the maps need no locking for writes.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val stateDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + stateDispatcher)

    private lateinit var prefs: SharedPreferences
    private lateinit var tdlibDir: File
    private lateinit var client: TdlClient
    private var updatesJob: Job? = null
    private var lastState: AuthorizationState? = null

    private val chats = ConcurrentHashMap<Long, ChatItem>()
    private val users = ConcurrentHashMap<Long, User>()

    private val _auth = MutableStateFlow<Auth>(Auth.Loading)
    val auth: StateFlow<Auth> = _auth

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _chatList = MutableStateFlow<List<ChatItem>>(emptyList())
    val chatList: StateFlow<List<ChatItem>> = _chatList

    private val _folders = MutableStateFlow(FoldersState())
    val folders: StateFlow<FoldersState> = _folders

    private val _newMessages = MutableSharedFlow<Message>(extraBufferCapacity = 256)
    val newMessages: SharedFlow<Message> = _newMessages

    fun preferTelegramFolders(): Boolean = prefs.getBoolean("prefer_tg_folders", true)

    fun setPreferTelegramFolders(prefer: Boolean) {
        prefs.edit().putBoolean("prefer_tg_folders", prefer).apply()
    }

    fun start(context: Context) {
        prefs = context.getSharedPreferences("telegram", Context.MODE_PRIVATE)
        tdlibDir = File(context.filesDir, "tdlib")
        scope.launch { startClient() }
    }

    private fun startClient() {
        client = TdlClient.create()
        updatesJob?.cancel()
        // Subscribe before the first request: update flows do not replay.
        updatesJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            client.allUpdates.collect { update ->
                when (update) {
                    is UpdateAuthorizationState -> onAuthState(update.authorizationState)
                    is UpdateUser -> {
                        users[update.user.id] = update.user
                        var changed = false
                        for ((id, chat) in chats) {
                            if (chat.privateUserId == update.user.id) {
                                val updatedCategory = if (update.user.type is UserTypeBot) {
                                    ChatCategory.Bot
                                } else {
                                    ChatCategory.Private
                                }
                                if (chat.category != updatedCategory) {
                                    chats[id] = chat.copy(category = updatedCategory)
                                    changed = true
                                }
                            }
                        }
                        if (changed) publishChats()
                    }
                    is UpdateChatFolders -> {
                        val items = update.chatFolders.map {
                            ChatFolderItem(id = it.id, title = it.name.text.text)
                        }
                        _folders.value = FoldersState(folders = items, mainPosition = update.mainChatListPosition)
                        scope.launch {
                            items.forEach { folder ->
                                client.loadChats(chatList = ChatListFolder(chatFolderId = folder.id), limit = 200)
                            }
                        }
                    }
                    is UpdateNewChat -> {
                        val c = update.chat
                        val privateUid = (c.type as? ChatTypePrivate)?.userId
                        chats[c.id] = ChatItem(
                            id = c.id,
                            title = c.title,
                            category = c.type.toCategory(privateUid),
                            privateUserId = privateUid,
                            lastMessage = c.lastMessage,
                            order = mainOrder(c.positions),
                            folderOrders = folderOrders(c.positions),
                            unreadCount = c.unreadCount,
                            lastReadInboxMessageId = c.lastReadInboxMessageId,
                        )
                        publishChats()
                    }
                    is UpdateChatTitle -> editChat(update.chatId) { it.copy(title = update.title) }
                    is UpdateChatLastMessage -> editChat(update.chatId) {
                        it.copy(
                            lastMessage = update.lastMessage,
                            order = mainOrder(update.positions),
                            folderOrders = folderOrders(update.positions),
                        )
                    }
                    is UpdateChatPosition -> when (val list = update.position.list) {
                        is ChatListMain -> editChat(update.chatId) { it.copy(order = update.position.order) }
                        is ChatListFolder -> editChat(update.chatId) { chat ->
                            val updated = chat.folderOrders.toMutableMap()
                            if (update.position.order == 0L) {
                                updated.remove(list.chatFolderId)
                            } else {
                                updated[list.chatFolderId] = update.position.order
                            }
                            chat.copy(folderOrders = updated)
                        }
                        else -> Unit
                    }
                    is UpdateChatReadInbox -> editChat(update.chatId) {
                        it.copy(
                            unreadCount = update.unreadCount,
                            lastReadInboxMessageId = update.lastReadInboxMessageId,
                        )
                    }
                    is UpdateNewMessage -> _newMessages.tryEmit(update.message)
                    else -> Unit
                }
            }
        }
        scope.launch {
            // Any first request makes TDLib report its authorization state.
            client.setLogVerbosityLevel(newVerbosityLevel = 1)
        }
    }

    private fun ChatType.toCategory(privateUserId: Long?): ChatCategory = when (this) {
        is ChatTypePrivate -> if (privateUserId != null && users[privateUserId]?.type is UserTypeBot) {
            ChatCategory.Bot
        } else {
            ChatCategory.Private
        }
        is ChatTypeSecret -> ChatCategory.Private
        is ChatTypeBasicGroup -> ChatCategory.Group
        is ChatTypeSupergroup -> if (isChannel) ChatCategory.Channel else ChatCategory.Group
    }

    private fun mainOrder(positions: Array<ChatPosition>): Long =
        positions.firstOrNull { it.list is ChatListMain }?.order ?: 0L

    private fun folderOrders(positions: Array<ChatPosition>): Map<Int, Long> =
        buildMap {
            for (p in positions) {
                val list = p.list
                if (list is ChatListFolder && p.order != 0L) put(list.chatFolderId, p.order)
            }
        }

    private fun editChat(id: Long, change: (ChatItem) -> ChatItem) {
        val old = chats[id] ?: return
        chats[id] = change(old)
        publishChats()
    }

    private fun publishChats() {
        _chatList.value = chats.values
            .filter { it.order != 0L || it.folderOrders.isNotEmpty() }
            .sortedByDescending { it.order }
    }

    // Runs inside the update collector, so it must not wait for request results here:
    // requests are launched separately and the collector keeps draining updates.
    private fun onAuthState(state: AuthorizationState) {
        lastState = state
        when (state) {
            is AuthorizationStateWaitTdlibParameters -> {
                val id = prefs.getInt("api_id", 0)
                val hash = prefs.getString("api_hash", null)
                if (id == 0 || hash.isNullOrBlank()) {
                    _auth.value = Auth.NeedApiKeys
                } else {
                    scope.launch { sendTdlibParameters(id, hash) }
                }
            }
            is AuthorizationStateWaitPhoneNumber -> _auth.value = Auth.WaitPhone
            is AuthorizationStateWaitCode -> _auth.value = Auth.WaitCode
            is AuthorizationStateWaitPassword -> _auth.value = Auth.WaitPassword(state.passwordHint)
            is AuthorizationStateReady -> {
                _auth.value = Auth.Ready
                scope.launch {
                    // Never show this account as "online" because of this app.
                    client.setOption(name = "online", value = OptionValueBoolean(value = false))
                    client.loadChats(chatList = ChatListMain(), limit = 200)
                }
            }
            is AuthorizationStateLoggingOut, is AuthorizationStateClosing -> _auth.value = Auth.Loading
            is AuthorizationStateClosed -> {
                // After log out the client is finished; start a fresh one for the next login.
                chats.clear()
                users.clear()
                _folders.value = FoldersState()
                publishChats()
                _auth.value = Auth.Loading
                scope.launch { startClient() }
            }
            else -> _auth.value = Auth.Unsupported(state::class.simpleName ?: "?")
        }
    }

    private suspend fun sendTdlibParameters(apiId: Int, apiHash: String) {
        _auth.value = Auth.Loading
        val result = client.setTdlibParameters(
            useTestDc = false,
            databaseDirectory = tdlibDir.absolutePath,
            filesDirectory = File(tdlibDir, "files").absolutePath,
            databaseEncryptionKey = ByteArray(0),
            useFileDatabase = true,
            useChatInfoDatabase = true,
            useMessageDatabase = true,
            useSecretChats = false,
            apiId = apiId,
            apiHash = apiHash,
            systemLanguageCode = "en",
            deviceModel = Build.MODEL ?: "Android",
            systemVersion = Build.VERSION.RELEASE ?: "",
            applicationVersion = "1.0",
        )
        if (result is TdlResult.Failure) {
            prefs.edit().remove("api_id").remove("api_hash").apply()
            _error.value = "Invalid api_id or api_hash: ${result.message}"
            _auth.value = Auth.NeedApiKeys
        }
    }

    // ---- Called from the UI ----

    fun clearError() {
        _error.value = null
    }

    fun submitApiKeys(apiId: Int, apiHash: String) = scope.launch {
        prefs.edit().putInt("api_id", apiId).putString("api_hash", apiHash.trim()).apply()
        if (lastState is AuthorizationStateWaitTdlibParameters) sendTdlibParameters(apiId, apiHash.trim())
    }

    fun submitPhone(phone: String) = scope.launch {
        client.setAuthenticationPhoneNumber(phoneNumber = phone.trim()).reportFailure()
    }

    fun submitCode(code: String) = scope.launch {
        client.checkAuthenticationCode(code = code.trim()).reportFailure()
    }

    fun submitPassword(password: String) = scope.launch {
        client.checkAuthenticationPassword(password = password).reportFailure()
    }

    fun logOut() = scope.launch {
        client.logOut().reportFailure()
    }

    private fun TdlResult<*>.reportFailure() {
        if (this is TdlResult.Failure) _error.value = message
    }

    fun chat(id: Long): ChatItem? = chats[id]

    /**
     * Loads up to [want] messages older than [fromMessageId] (0 = newest), newest first.
     * getChatHistory only reads; it does not mark anything as read.
     * TDLib may return fewer messages than asked while it fetches from the server, so ask again.
     */
    suspend fun loadHistory(chatId: Long, fromMessageId: Long = 0L, want: Int = 50): List<Message> =
        withContext(stateDispatcher) {
            val out = ArrayList<Message>()
            var from = fromMessageId
            repeat(6) {
                when (val r = client.getChatHistory(
                    chatId = chatId,
                    fromMessageId = from,
                    offset = 0,
                    limit = want - out.size,
                    onlyLocal = false,
                )) {
                    is TdlResult.Success -> {
                        val msgs = r.result.messages.filterNotNull()
                        if (msgs.isEmpty()) return@withContext out
                        out += msgs
                        from = msgs.last().id
                        if (out.size >= want) return@withContext out
                    }
                    is TdlResult.Failure -> {
                        _error.value = r.message
                        return@withContext out
                    }
                }
            }
            out
        }

    /**
     * Searches messages inside a chat without marking anything as read.
     */
    suspend fun searchChatMessages(
        chatId: Long,
        query: String,
        fromMessageId: Long = 0L,
        limit: Int = 50,
    ): List<Message> = withContext(stateDispatcher) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        when (val r = client.searchChatMessages(
            chatId = chatId,
            query = trimmed,
            fromMessageId = fromMessageId,
            offset = 0,
            limit = limit,
        )) {
            is TdlResult.Success -> r.result.messages.toList()
            is TdlResult.Failure -> {
                _error.value = r.message
                emptyList()
            }
        }
    }

    /**
     * Downloads a file and returns its local path, or null on failure.
     * Downloading media (including voice notes) does not call openMessageContent
     * or mark the message as read/listened.
     */
    suspend fun download(file: TdFile): String? {
        if (file.local.isDownloadingCompleted) return file.local.path
        val r = client.downloadFile(fileId = file.id, priority = 1, offset = 0L, limit = 0L, synchronous = true)
        return (r as? TdlResult.Success)?.result?.local?.takeIf { it.isDownloadingCompleted }?.path
    }

    /** Download progress of a file, 0..1. */
    fun progress(fileId: Int): Flow<Float> = client.fileUpdates
        .filter { it.file.id == fileId }
        .map { u ->
            val total = if (u.file.size > 0) u.file.size else u.file.expectedSize
            if (total > 0) u.file.local.downloadedSize.toFloat() / total else 0f
        }

    fun cancelDownload(fileId: Int) = scope.launch {
        client.cancelDownloadFile(fileId = fileId, onlyIfPending = false)
    }

    fun senderName(sender: MessageSender): String = when (sender) {
        is MessageSenderUser -> users[sender.userId]?.let { "${it.firstName} ${it.lastName}".trim() } ?: ""
        is MessageSenderChat -> chats[sender.chatId]?.title ?: ""
    }
}
