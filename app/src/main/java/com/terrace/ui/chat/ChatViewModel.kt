package com.terrace.ui.chat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.terrace.data.AppPreferences
import com.terrace.data.api.ShellToolClient
import com.terrace.data.ServerProfile
import com.terrace.data.db.AppDatabase
import com.terrace.data.model.ChatSession
import com.terrace.data.model.Message
import com.terrace.engine.ChatEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 流式发布节拍间隔（毫秒）：与 kelivo-agent 对齐 50ms 一拍 */
private const val STREAM_PUBLISH_MS = 50L

/**
 * 流式展示状态：独立于 [ChatUiState]，只有流式块按 provider 读取，
 * 避免每拍刷新触发整页 ChatScreen 重组。
 */
data class StreamingDisplay(
    val content: String = "",
    val reasoning: String = "",
)

data class ChatUiState(
    val messages: List<Message> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val sessionTitle: String = "新对话",
    val allSessions: List<ChatSession> = emptyList(),
    val totalHit: Int = 0,
    val totalMiss: Int = 0,
    val totalOut: Int = 0,
    val totalCost: Double = 0.0,
    val model: String = "",
    val balance: String = "",
    val symbol: String = "¥",
    /** 上下文水位（服务端 usage 事件带 context_* 才有；limit=0 表示服务端没给，percent 是 0~1） */
    val contextUsed: Int = 0,
    val contextLimit: Int = 0,
    val contextPercent: Double = 0.0,
    /** 本轮 id：中途插话要用它指认目标（来自 SSE 的 turn 事件） */
    val turnId: String? = null,
    /** 服务端是否开了中途插话（同样是 turn 事件里带的） */
    val interjectSupported: Boolean = false,
    /** 正在等 /interject 回执（这期间别重复发） */
    val interjecting: Boolean = false,
    /** 一次性提示（插话成功/已排队等），用 Snackbar 展示 */
    val notice: String? = null,
    /** 排队中的条数：服务端插不了话时，这些话等本轮结束自动发 */
    val pendingCount: Int = 0,
    /** 当前连接的服务端；null 表示未连接服务端（host 未配置），顶栏显示软件名 */
    val activeServer: ServerProfile? = null,
    /** 已保存的服务端列表，顶栏点击可切换 */
    val servers: List<ServerProfile> = emptyList()
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = ChatEngine(application)
    private val db = AppDatabase.getInstance(application)

    var uiState by mutableStateOf(ChatUiState())
        private set

    /** 流式展示状态（打字机平滑后的 content/reasoning），仅流式块读取 */
    var streaming by mutableStateOf(StreamingDisplay())
        private set

    // 流式缓冲：onContent/onReasoning 在 IO 线程写入，主线程按节拍推进；所有访问在 streamLock 内
    private val streamLock = Any()
    private val contentSmoother = StreamSmoother()
    private val reasoningSmoother = StreamSmoother()
    /** 用户上滑浏览历史时挂起流式刷新（平滑器照常推进，仅不刷新界面） */
    private var streamDeferred = false

    private var currentSessionId: String = ""
    private var loadJob: Job? = null

    /** 插不进本轮、等着本轮结束后再发的消息（只在当前会话内有效） */
    private val pending = ArrayDeque<String>()

    init {
        refreshServers()
        viewModelScope.launch {
            db.sessionDao().getAllSessions().collect { sessions ->
                uiState = uiState.copy(allSessions = sessions)
                sessions.find { it.id == currentSessionId }?.let {
                    uiState = uiState.copy(sessionTitle = it.title)
                }
            }
        }
    }

    /** 从本地配置同步当前服务端与已保存列表（设置页返回 / 切换后调用） */
    fun refreshServers() {
        val active = AppPreferences.activeProfile()
        val servers = AppPreferences.servers()
        if (uiState.activeServer != active || uiState.servers != servers) {
            uiState = uiState.copy(activeServer = active, servers = servers)
        }
    }

    /** 顶栏点击切换服务端：生成中不允许切换，避免请求打到一半换了服务端 */
    fun switchServer(profile: ServerProfile) {
        if (uiState.isLoading) return
        if (AppPreferences.isActive(profile)) return
        AppPreferences.switchTo(profile)
        refreshServers()
        uiState = uiState.copy(notice = "已切换到 ${profile.title}")
    }

    fun initSession(sessionId: String) {
        if (sessionId == "new") {
            viewModelScope.launch {
                resetPending()
                currentSessionId = engine.createSession()
                uiState = uiState.copy(messages = emptyList(), error = null)
                loadMessages()
            }
        } else {
            resetPending()
            currentSessionId = sessionId
            uiState = uiState.copy(messages = emptyList(), error = null)
            loadMessages()
        }
    }

    fun switchToSession(sessionId: String) {
        if (sessionId == currentSessionId || uiState.isLoading) return
        resetPending()
        currentSessionId = sessionId
        uiState = uiState.copy(messages = emptyList(), error = null)
        loadMessages()
    }

    fun startNewSession() {
        if (uiState.isLoading) return
        viewModelScope.launch {
            resetPending()
            currentSessionId = engine.createSession()
            uiState = uiState.copy(messages = emptyList(), error = null)
            loadMessages()
        }
    }

    private fun resetPending() {
        if (pending.isEmpty()) return
        pending.clear()
        uiState = uiState.copy(pendingCount = 0)
    }

    private fun loadMessages() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            db.messageDao().getMessagesBySession(currentSessionId).collect { messages ->
                val session = db.sessionDao().getSession(currentSessionId)
                uiState = uiState.copy(
                    messages = messages,
                    sessionTitle = session?.title ?: "新对话",
                    totalHit = session?.totalHit ?: 0,
                    totalMiss = session?.totalMiss ?: 0,
                    totalOut = session?.totalOut ?: 0,
                    totalCost = session?.totalCost ?: 0.0,
                    model = session?.model ?: "",
                    balance = session?.balance ?: "",
                    symbol = session?.symbol ?: "¥",
                    contextUsed = session?.contextUsed ?: 0,
                    contextLimit = session?.contextLimit ?: 0,
                    contextPercent = session?.contextPercent ?: 0.0
                )
            }
        }
    }

    /**
     * 输入框的统一出口：没在跑就发新一轮，正在跑就插话。
     *
     * 规则是「能插就插，插不了就当后续轮次的新问题」：
     * - 插得进：这句话作为 user 消息插进正在跑的那一轮，模型下一步就能看到；
     * - 插不进（服务端不支持 / 这一轮已过工具边界 / 已结束）：排进队列，本轮结束后自动发出去。
     *
     * 不管哪条路，消息都会**立刻**出现在主界面（先落本地库，再等服务端回执），
     * 用户不会出现"发了但界面上什么都没有"的空窗。
     */
    fun submit(text: String) {
        val t = text.trim()
        if (t.isEmpty() || currentSessionId.isBlank()) return
        if (!uiState.isLoading) {
            sendMessage(t)
            return
        }

        val sessionId = currentSessionId
        val turnId = uiState.turnId
        // interjecting 期间又来一句：直接排队，不并发打服务端
        val supported = uiState.interjectSupported
        val canInterject = supported && turnId != null && !uiState.interjecting

        if (canInterject) uiState = uiState.copy(interjecting = true)

        viewModelScope.launch {
            // 先落库：主界面立刻看到这句话（是不是插话，看能不能插）
            engine.insertUserMessage(sessionId, t, interjected = canInterject)
            if (sessionId == currentSessionId) loadMessages()

            if (!canInterject) {
                enqueue(
                    t,
                    if (!supported) "服务端不支持中途插话，已排到本轮结束后发送" else null,
                )
                uiState = uiState.copy(interjecting = false)
                return@launch
            }

            when (val r = engine.interject(t, turnId, sessionId)) {
                is ShellToolClient.Interject.Injected ->
                    uiState = uiState.copy(notice = "已插入本轮，模型会照新要求继续")
                ShellToolClient.Interject.Idle -> enqueue(t)
                is ShellToolClient.Interject.NotDelivered -> enqueue(t)
                ShellToolClient.Interject.Unsupported -> enqueue(t)
                is ShellToolClient.Interject.Failed -> {
                    uiState = uiState.copy(notice = "插话没成功（${r.message}），已排到本轮结束后发送")
                    enqueue(t)
                }
            }
            uiState = uiState.copy(interjecting = false)
        }
    }

    /** 排进队列，本轮结束后作为新问题发出；若本轮已经结束就立刻发 */
    private fun enqueue(text: String, reason: String? = null) {
        if (!uiState.isLoading) {
            uiState = uiState.copy(notice = "本轮已结束，已作为新消息发送")
            sendMessage(text, persistUserMessage = false)
            return
        }
        pending.addLast(text)
        uiState = uiState.copy(
            notice = reason ?: "这一轮插不进去，已排队，本轮结束后自动发送",
            pendingCount = pending.size,
        )
    }

    /** 本轮结束：把排队的下一条放出去（消息早已落库，别再插一条） */
    private fun flushPending() {
        if (uiState.isLoading || pending.isEmpty()) return
        val next = pending.removeFirst()
        uiState = uiState.copy(pendingCount = pending.size)
        sendMessage(next, persistUserMessage = false)
    }

    fun sendMessage(text: String, persistUserMessage: Boolean = true) {
        if (text.isBlank() || uiState.isLoading || currentSessionId.isBlank()) return
        uiState = uiState.copy(
            isLoading = true, error = null,
            turnId = null, interjectSupported = false
        )
        clearStreaming()
        viewModelScope.launch {
            // 流式缓冲：onContent/onReasoning 在 IO 线程追加，主线程每 STREAM_PUBLISH_MS 推进一拍平滑器并发布快照。
            // 平滑器按 backlog 分段取片 + 滑动平均，输出平稳且天然 clamp 到目标长度（不会越界）。
            val publishJob = launch {
                while (isActive) {
                    delay(STREAM_PUBLISH_MS)
                    publishStreamTick()
                }
            }
            try {
                val result = engine.sendMessage(
                    sessionId = currentSessionId,
                    question = text,
                    onContent = { delta -> synchronized(streamLock) { contentSmoother.append(delta) } },
                    onReasoning = { delta -> synchronized(streamLock) { reasoningSmoother.append(delta) } },
                    onRoundComplete = {
                        // 本轮已按时间线落库，清空流式缓冲，改由数据库消息渲染
                        synchronized(streamLock) {
                            contentSmoother.clear()
                            reasoningSmoother.clear()
                        }
                    },
                    onTurn = { turnId ->
                        // 服务端登记了本轮（只有支持插话的版本才发 turn）：可以插话了
                        uiState = uiState.copy(turnId = turnId, interjectSupported = true)
                    },
                    onNotice = { msg ->
                        // 服务端 warning / handoff：水位告警、限流重试、交接文档注入等
                        uiState = uiState.copy(notice = msg)
                    },
                    persistUserMessage = persistUserMessage
                )
                publishJob.cancel()
                // 收尾贴齐当前目标，避免残留滞后（随后切换为落库消息展示）
                applyStreaming(
                    synchronized(streamLock) {
                        contentSmoother.flush()
                        reasoningSmoother.flush()
                        StreamingDisplay(contentSmoother.visible(), reasoningSmoother.visible())
                    }
                )
                result.fold(
                    onSuccess = {
                        clearStreaming()
                        uiState = uiState.copy(isLoading = false, error = null)
                    },
                    onFailure = { e ->
                        clearStreaming()
                        uiState = uiState.copy(
                            isLoading = false,
                            error = e.message ?: "未知错误"
                        )
                    }
                )
                // 本轮结束：清掉插话目标（旧 id 已经过期），再放排队的下一条
                uiState = uiState.copy(turnId = null, interjectSupported = false)
                // 回复结束后重新读取会话，确保 token / 费用 / 余额已同步
                loadMessages()
                flushPending()
            } catch (e: Throwable) {
                publishJob.cancel()
                clearStreaming()
                uiState = uiState.copy(
                    isLoading = false,
                    error = "发送失败: ${e.message}"
                )
            }
        }
    }

    /** 主线程节拍：推进平滑器并发布当前可见切片 */
    private fun publishStreamTick() {
        val next = synchronized(streamLock) {
            contentSmoother.advance()
            reasoningSmoother.advance()
            StreamingDisplay(contentSmoother.visible(), reasoningSmoother.visible())
        }
        applyStreaming(next)
    }

    private fun applyStreaming(next: StreamingDisplay) {
        if (streamDeferred) return
        if (next != streaming) streaming = next
    }

    /**
     * 用户上滑浏览历史/离开底部时挂起流式刷新；回到底部或静置后恢复。
     * 挂起期间平滑器照常推进，恢复时直接应用当前进度（不会积压后爆发）。
     */
    fun setStreamDeferred(deferred: Boolean) {
        if (streamDeferred == deferred) return
        streamDeferred = deferred
        if (!deferred) {
            applyStreaming(
                synchronized(streamLock) {
                    StreamingDisplay(contentSmoother.visible(), reasoningSmoother.visible())
                }
            )
        }
    }

    private fun clearStreaming() {
        synchronized(streamLock) {
            contentSmoother.clear()
            reasoningSmoother.clear()
        }
        streamDeferred = false
        if (streaming != StreamingDisplay()) streaming = StreamingDisplay()
    }

    /** 重新生成：重发本轮最近的用户问题。 */
    fun regenerate() {
        if (uiState.isLoading) return
        val lastUser = uiState.messages.lastOrNull { it.role == "user" }?.content
        if (!lastUser.isNullOrBlank()) sendMessage(lastUser)
    }

    fun clearError() {
        uiState = uiState.copy(error = null)
    }

    fun clearNotice() {
        uiState = uiState.copy(notice = null)
    }

    fun getSessionId(): String = currentSessionId
}
