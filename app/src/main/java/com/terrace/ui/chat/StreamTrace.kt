package com.terrace.ui.chat

import android.content.ClipData
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terrace.data.model.Message
import com.terrace.ui.theme.*
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

// ==================== 思考流：数据分组 ====================

internal enum class StepKind { THINK, TOOL }

/** script skill 的一次写操作（create / add / edit / delete）结果 */
internal data class ScriptEdit(
    val file: String,
    val action: String,
    val diff: String,
    val added: Int,
    val removed: Int,
    val dryRun: Boolean,
)

/** 思考流中的一步：思维链文本，或一次工具调用 */
internal data class TraceStep(
    val kind: StepKind,
    val text: String = "",
    val callId: String? = null,
    val toolName: String? = null,
    val title: String = "",
    val command: String = "",
    val body: String = "",
    val argsJson: String = "",
    val resultJson: String = "",
    val running: Boolean = false,
    val failed: Boolean = false,
    val edit: ScriptEdit? = null,
)

internal sealed class StreamItem {
    data class Bubble(val msg: Message) : StreamItem()
    data class Trace(
        val key: Long,
        val steps: List<TraceStep>,
    ) : StreamItem()
}

private data class PendingCall(val id: String?, val name: String, val args: String)

/** 工具块的稳定 key：服务端 id 可能为空，退化为下标 */
private fun stepKey(step: TraceStep, index: Int): String =
    step.callId?.takeIf { it.isNotBlank() } ?: "tool-$index"


/**
 * 把消息序列折叠成「气泡 + 思考流」：
 * 一次回答里的思维链、工具调用与工具结果都并入同一条思考流，正文单独成气泡。
 *
 * 服务端在工具轮边界会把「思考 + 旁白 + tool_calls」落成一条 assistant，
 * 紧跟若干条 tool 结果，因此按 assistant/tool 的顺序累积即可还原时间线。
 */
internal fun groupStreamItems(messages: List<Message>): List<StreamItem> {
    val out = mutableListOf<StreamItem>()
    var steps = mutableListOf<TraceStep>()
    var traceKey = 0L

    fun flush() {
        if (steps.isNotEmpty()) {
            // 未落到结果的步骤（异常中断）标记为结束，避免一直显示「执行中」
            val sealed = steps.map { s ->
                if (s.running) s.copy(running = false, body = s.body.ifBlank { "(未执行)" }) else s
            }
            out.add(StreamItem.Trace(traceKey, sealed))
        }
        steps = mutableListOf()
        traceKey = 0L
    }

    fun begin(id: Long) {
        if (traceKey == 0L) traceKey = id
    }

    for (m in messages) {
        when (m.role) {
            "assistant" -> {
                val calls = parseToolCalls(m.toolCalls)
                val think = m.reasoningContent.orEmpty().trim()
                val content = m.content.trim()

                if (think.isNotBlank()) {
                    begin(m.id)
                    steps += TraceStep(kind = StepKind.THINK, text = think)
                }
                if (calls.isNotEmpty()) {
                    begin(m.id)
                    // 工具调用轮里的旁白也算思考内容
                    if (content.isNotBlank()) {
                        steps += TraceStep(kind = StepKind.THINK, text = content)
                    }
                    calls.forEach { steps += pendingStep(it) }
                } else if (content.isNotBlank()) {
                    flush()
                    out += StreamItem.Bubble(m)
                }
            }

            "tool" -> {
                begin(m.id)
                applyToolResult(steps, m)
            }

            else -> {
                flush()
                out += StreamItem.Bubble(m)
            }
        }
    }
    flush()
    return out
}

/**
 * 解析 assistant.toolCalls。
 *
 * 兼容两种格式：shell-tool 服务端落库的扁平格式 `{id,name,arguments}`，
 * 以及 OpenAI 风格 `{id,function:{name,arguments}}`。
 */
private fun parseToolCalls(json: String?): List<PendingCall> {
    if (json.isNullOrBlank()) return emptyList()
    return try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val fn = o.optJSONObject("function")
            val name = fn?.optString("name").orEmpty().ifBlank { o.optString("name") }
            if (name.isBlank()) null else PendingCall(
                id = o.optString("id").takeIf { it.isNotBlank() },
                name = name,
                args = fn?.optString("arguments", "").orEmpty().ifBlank { o.optString("arguments", "") },
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun parseJson(json: String?): JSONObject? = try {
    if (json.isNullOrBlank()) null else JSONObject(json)
} catch (_: Exception) {
    null
}

private fun argsOf(json: String?): JSONObject? = parseJson(json)

private val SCRIPT_WRITE_ACTIONS = setOf("create", "add", "edit", "delete")

/** 是否是 `skill` 工具里对 `script` skill 的调用 */
private fun isScriptCall(name: String, args: JSONObject?): Boolean =
    (name == "skill" && args?.optString("skill") == "script") || name == "script"

/** script 调用的真正参数对象（skill 工具的参数嵌在 arguments 里） */
private fun scriptParams(args: JSONObject?): JSONObject? =
    args?.optJSONObject("arguments") ?: args

private fun scriptAction(args: JSONObject?): String =
    scriptParams(args)?.optString("action").orEmpty()

private fun isScriptEdit(name: String, args: JSONObject?): Boolean =
    isScriptCall(name, args) && scriptAction(args) in SCRIPT_WRITE_ACTIONS

private fun scriptFile(args: JSONObject?): String {
    val p = scriptParams(args) ?: return ""
    return p.optString("file_path").ifBlank { p.optString("url") }
}

private fun toolTitle(name: String, args: JSONObject?): String {
    if (isScriptCall(name, args)) {
        val act = scriptAction(args)
        return if (act.isBlank()) "Script" else "Script · $act"
    }
    return when (name) {
        "execute_system_command" -> "Shell"
        "get_system_info" -> "系统信息"
        "skill" -> when {
            args?.optBoolean("all") == true -> "Skill 列表"
            else -> args?.optString("skill").orEmpty().ifBlank { "" }
                .let { if (it.isBlank()) "Skill" else "Skill · $it" }
        }
        "skill_hub" -> "Skill Hub · " + args?.optString("action").orEmpty().ifBlank { "list" }
        else -> name.ifBlank { "工具" }
    }
}

private fun commandOf(name: String, args: JSONObject?): String {
    if (isScriptCall(name, args)) return ""
    return when (name) {
        "execute_system_command" -> args?.optString("command").orEmpty()
        "skill" -> {
            val skillName = args?.optString("skill").orEmpty()
            if (skillName.isBlank()) "" else {
                val act = args?.optJSONObject("arguments")?.optString("action").orEmpty()
                if (act.isBlank()) "skill $skillName" else "skill $skillName $act"
            }
        }
        "skill_hub" -> {
            val act = args?.optString("action").orEmpty().ifBlank { "list" }
            "skill_hub $act " + args?.optString("name").orEmpty()
        }
        else -> ""
    }
}

private fun pendingStep(c: PendingCall): TraceStep {
    val args = argsOf(c.args)
    return TraceStep(
        kind = StepKind.TOOL,
        callId = c.id,
        toolName = c.name,
        title = toolTitle(c.name, args),
        command = if (isScriptEdit(c.name, args)) scriptFile(args) else commandOf(c.name, args),
        argsJson = c.args,
        running = true,
    )
}

private fun applyToolResult(steps: MutableList<TraceStep>, m: Message) {
    val toolName = m.toolName.orEmpty()
    val argsJson = m.toolArgs
        ?.takeIf { it.isNotBlank() }
        ?: steps.firstOrNull { it.running && it.toolName == toolName }?.argsJson
        ?: ""
    val args = argsOf(argsJson)
    val edit = if (isScriptEdit(toolName, args)) buildScriptEdit(args, m.content) else null
    val step = TraceStep(
        kind = StepKind.TOOL,
        callId = m.toolCallId,
        toolName = toolName,
        title = toolTitle(toolName, args),
        command = if (isScriptEdit(toolName, args)) scriptFile(args) else commandOf(toolName, args),
        body = resultBody(m.content),
        argsJson = argsJson,
        resultJson = m.content,
        running = false,
        failed = resultFailed(m.content),
        edit = edit,
    )
    val byCall = m.toolCallId?.let { id -> steps.indexOfFirst { it.callId == id } } ?: -1
    val byName = steps.indexOfFirst { it.running && it.toolName == toolName }
    val idx = when {
        byCall >= 0 -> byCall
        byName >= 0 -> byName
        else -> -1
    }
    if (idx >= 0) steps[idx] = step else steps += step
}

private fun resultFailed(content: String): Boolean {
    val o = parseJson(content) ?: return false
    if (o.has("error")) return true
    if (o.optString("status") == "error") return true
    if (o.has("success") && !o.optBoolean("success")) return true
    if (o.has("exit_code") && o.optInt("exit_code") != 0) return true
    return false
}

/** 工具结果 → 展示文本：解包 shell/python 的 output、skill 信封的 result 等 */
private fun resultBody(content: String): String {
    val o = parseJson(content) ?: return content
    if (o.has("error")) {
        return o.optString("error").ifBlank { content }
    }
    if (o.optString("status") == "error") {
        val msg = o.optString("message").ifBlank { o.optString("error") }
        return msg.ifBlank { content }
    }
    if (o.has("output")) {
        val out = o.optString("output")
        val code = if (o.has("exit_code")) o.optInt("exit_code") else 0
        return if (code != 0) "$out\n(exit $code)" else out
    }
    if (o.has("result")) {
        val r = o.opt("result")
        return when {
            r is String -> r
            r is JSONObject -> r.toString(2)
            r is JSONArray -> r.toString(2)
            r != null -> r.toString()
            else -> ""
        }
    }
    return if (o.length() > 0) o.toString(2) else content
}

private fun buildScriptEdit(args: JSONObject?, content: String): ScriptEdit? {
    val p = scriptParams(args) ?: return null
    val act = p.optString("action")
    if (act !in SCRIPT_WRITE_ACTIONS) return null
    val env = parseJson(content) ?: return null
    val res = env.optJSONObject("result") ?: env
    val file = res.optString("file").ifBlank {
        p.optString("file_path").ifBlank { p.optString("url") }
    }
    val diff = res.optString("diff")
    if (diff.isBlank() && act != "create") return null
    var added = 0
    var removed = 0
    diff.lineSequence().forEach { line ->
        if (line.startsWith("+") && !line.startsWith("+++")) added++
        if (line.startsWith("-") && !line.startsWith("---")) removed++
    }
    return ScriptEdit(
        file = file,
        action = res.optString("action").ifBlank { act },
        diff = diff,
        added = added,
        removed = removed,
        dryRun = res.optBoolean("dry_run"),
    )
}

// ==================== 思考流：渲染 ====================

/** 新版会话列表：思考流 + 正文气泡 + 流式占位 + token 统计 */
@Composable
internal fun StreamChatList(
    state: ChatUiState,
    listState: LazyListState,
    onRegenerate: () -> Unit,
    streaming: () -> StreamingDisplay,
    onDeferredChange: (Boolean) -> Unit,
) {
    val display = remember(state.messages) { state.messages.filter { it.role != "system" } }
    val streamItems = remember(display) { groupStreamItems(display) }

    LaunchedEffect(streamItems.size, state.isLoading) {
        if (!state.isLoading && streamItems.isNotEmpty()) {
            listState.animateScrollToItem(streamItems.lastIndex)
        }
    }
    // 滚动协调：用户上滑离开底部挂起流式刷新；底部带内才自动跟随流式输出
    StreamingScrollCoordinator(
        listState = listState,
        isLoading = state.isLoading,
        targetIndex = streamItems.size,
        streamLength = { streaming().let { it.content.length + it.reasoning.length } },
        onDeferredChange = onDeferredChange,
    )

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.messageGap),
        contentPadding = PaddingValues(
            start = AppSpacing.pageHorizontal,
            end = AppSpacing.pageHorizontal,
            top = AppSpacing.listTop,
            bottom = AppSpacing.listBottom,
        ),
    ) {
        items(
            count = streamItems.size,
            key = { index ->
                when (val it = streamItems[index]) {
                    is StreamItem.Bubble -> it.msg.id
                    // 思考流起始消息可能与某条正文同 id（只有思维链、无工具调用时），
                    // 加前缀避免 LazyColumn key 重复导致闪退。
                    is StreamItem.Trace -> "trace-${it.key}"
                }
            },
        ) { index ->
            Box(
                Modifier.animateItem(
                    fadeInSpec = tween(AppMotion.messageMs, easing = AppMotion.ease),
                    placementSpec = null,
                    fadeOutSpec = null,
                )
            ) {
                when (val it = streamItems[index]) {
                    is StreamItem.Bubble -> if (it.msg.role == "user") {
                        UserBubble(it.msg)
                    } else {
                        AssistantBubble(it.msg, onRegenerate)
                    }
                    is StreamItem.Trace -> ThinkingTrace(it.steps)
                }
            }
        }

        if (state.isLoading) {
            item(key = "streaming") {
                // 在 item 作用域读取独立流式状态：每拍只重组流式块，不牵连整页
                val s = streaming()
                StreamingTraceBlock(
                    content = s.content,
                    reasoning = s.reasoning,
                )
            }
        }

        if (state.messages.any { it.role == "assistant" }) {
            item(key = "token_footer") {
                TokenFooter(
                    cacheHit = state.totalHit,
                    cacheMiss = state.totalMiss,
                    sessionOut = state.totalOut,
                    totalCost = state.totalCost,
                    family = state.model,
                    balance = state.balance,
                    symbol = state.symbol,
                    contextUsed = state.contextUsed,
                    contextLimit = state.contextLimit,
                    contextPercent = state.contextPercent,
                )
            }
        }
    }
}

/**
 * 流式滚动协调（对齐 kelivo 的滚动门控）：
 *  - 用户滚动且离开底部带（>24dp）：挂起流式刷新（回调 true），平滑器在后台照常推进；
 *  - 回到底部带内或停止滚动静置 160ms：恢复刷新（回调 false），直接应用当前进度；
 *  - 流式内容增长时只在底部带内自动跟随滚到底，用户上滑查看历史不会被拽回。
 */
@Composable
internal fun StreamingScrollCoordinator(
    listState: LazyListState,
    isLoading: Boolean,
    targetIndex: Int,
    streamLength: () -> Int,
    onDeferredChange: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val tolerance = with(density) { 24.dp.toPx() }
    val nearBottom by remember(listState, tolerance) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            last.index >= total - 1 &&
                (last.offset + last.size - info.viewportEndOffset) <= tolerance
        }
    }
    val scrolling by remember(listState) {
        derivedStateOf { listState.isScrollInProgress }
    }
    val holdDefer = scrolling && !nearBottom
    LaunchedEffect(isLoading, holdDefer) {
        if (!isLoading) {
            onDeferredChange(false)
            return@LaunchedEffect
        }
        if (holdDefer) {
            onDeferredChange(true)
        } else {
            delay(160)
            onDeferredChange(false)
        }
    }
    // 在独立作用域读取流式长度：仅本协调器随长度重组
    val len = streamLength()
    LaunchedEffect(len, isLoading, nearBottom) {
        if (isLoading && len > 0 && nearBottom) {
            listState.scrollToItem(targetIndex)
        }
    }
}

/** 正文气泡：只渲染正文（思考与工具已在思考流里），保留复制 / 重新生成 */
@Composable
private fun AssistantBubble(msg: Message, onRegenerate: () -> Unit) {
    if (msg.content.isBlank()) return
    val context = LocalContext.current
    val haptics = rememberHaptics()

    Column(Modifier.fillMaxWidth()) {
        MarkdownBody(msg.content)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FooterIcon(Icons.Outlined.ContentCopy, "复制") {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("terrace", msg.content))
                haptics(HapticsType.Light)
            }
            FooterIcon(Icons.Outlined.Refresh, "重新生成", onRegenerate)
            Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * 思考流：思维链与工具调用按时间顺序内联，不做整体折叠。
 */
@Composable
internal fun ThinkingTrace(steps: List<TraceStep>) {
    if (steps.isEmpty()) return

    Column(Modifier.fillMaxWidth()) {
        // 循环内必须给每个工具块独立的 composition key，否则 rememberSaveable
        // 会生成重复 key，多步工具调用时直接抛异常闪退。
        steps.forEachIndexed { index, step ->
            when (step.kind) {
                StepKind.THINK -> ThinkText(step.text)
                StepKind.TOOL -> key(stepKey(step, index)) {
                    ToolBlock(step, stepKey(step, index))
                }
            }
        }
    }
}

/** 思考正文：灰色斜体等宽（对齐 console._THINK_STYLE = grey58 italic） */
@Composable
private fun ThinkText(text: String) {
    if (text.isBlank()) return
    val p = LocalTerminalPalette.current
    SelectionContainer {
        Text(
            text = text,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            fontFamily = FontFamily.Monospace,
            fontStyle = FontStyle.Italic,
            color = p.muted,
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        )
    }
}

@Composable
private fun ToolBlock(step: TraceStep, blockKey: String) {
    val p = LocalTerminalPalette.current
    var expanded by rememberSaveable(blockKey) { mutableStateOf(true) }
    var detail by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppRadii.panel,
        color = p.elevated,
        border = BorderStroke(1.dp, p.panelBorder),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(AppRadii.terminalSmall)
                    .clickable { expanded = !expanded }
                    .padding(vertical = 6.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) "▾ " else "▸ ",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    color = p.accent,
                )
                Text(
                    step.title,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                StatusDot(step)
                Spacer(Modifier.width(8.dp))
                Text(
                    "详情",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = p.muted,
                    modifier = Modifier
                        .clip(AppRadii.terminalSmall)
                        .clickable { detail = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    animationSpec = tween(AppMotion.fastMs, easing = AppMotion.ease),
                    expandFrom = Alignment.Top,
                ) + fadeIn(tween(AppMotion.fastMs)),
                exit = shrinkVertically(
                    animationSpec = tween(AppMotion.fastMs, easing = AppMotion.ease),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(tween(120)),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 4.dp)
                ) {
                    val edit = step.edit
                    if (edit != null) {
                        ScriptDiffView(edit, step.body, blockKey)
                    } else {
                        TerminalView(step, blockKey)
                    }
                }
            }
        }
    }

    if (detail) {
        val title = step.toolName
            ?.takeIf { it.isNotBlank() }
            ?.let { "工具调用: $it" }
            ?: step.title
        val body = buildString {
            if (step.argsJson.isNotBlank()) {
                append("参数:\n").append(step.argsJson).append("\n\n")
            }
            append("结果:\n").append(step.resultJson.ifBlank { step.body })
        }
        DetailSheet(title = title, body = body, onDismiss = { detail = false })
    }
}

@Composable
private fun StatusDot(step: TraceStep) {
    val p = LocalTerminalPalette.current
    when {
        step.running -> PulsingDot(p.warn)
        step.failed -> Box(Modifier.size(6.dp).clip(CircleShape).background(p.err))
        else -> Box(Modifier.size(6.dp).clip(CircleShape).background(p.ok))
    }
}

@Composable
private fun PulsingDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "toolRunning")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "dotAlpha",
    )
    Box(Modifier.size(6.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
}

@Composable
private fun TerminalView(step: TraceStep, blockKey: String) {
    val p = LocalTerminalPalette.current
    var full by rememberSaveable(blockKey) { mutableStateOf(false) }
    val lines = remember(step.body) { step.body.lines() }
    val limit = 26
    val shown = if (full || lines.size <= limit) step.body else lines.take(limit).joinToString("\n")

    SelectionContainer {
        Column {
            if (step.command.isNotBlank()) {
                Text(
                    "$ " + step.command,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = p.accent,
                )
                Spacer(Modifier.height(8.dp))
            }
            when {
                step.running && step.body.isBlank() -> Text(
                    "执行中…",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = p.muted,
                )
                step.body.isBlank() -> Text(
                    "(无输出)",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = p.muted,
                )
                else -> Text(
                    shown,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = p.textSecondary,
                )
            }
            if (!full && lines.size > limit) {
                Text(
                    "▸ 展开全部（${lines.size} 行）",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = p.accent,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clip(AppRadii.terminalSmall)
                        .clickable { full = true }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun ScriptDiffView(edit: ScriptEdit, fallbackBody: String, blockKey: String) {
    val p = LocalTerminalPalette.current
    var full by rememberSaveable(blockKey) { mutableStateOf(false) }
    val lines = remember(edit.diff) { edit.diff.lines().filter { it.isNotBlank() } }
    val limit = 60

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                edit.file.ifBlank { "(未命名文件)" },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = p.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (edit.added > 0) {
                Text(
                    "+${edit.added}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = p.ok,
                )
            }
            if (edit.removed > 0) {
                Spacer(Modifier.width(4.dp))
                Text(
                    "−${edit.removed}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = p.err,
                )
            }
            if (edit.dryRun) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "预览",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = p.muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(p.hover)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }

        if (lines.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (edit.action == "create") {
                    (if (edit.dryRun) "将创建 " else "已创建 ") + edit.file
                } else {
                    fallbackBody.ifBlank { "已${edit.action}" }
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = p.textSecondary,
            )
        } else {
            Spacer(Modifier.height(2.dp))
            SelectionContainer {
                Column(Modifier.fillMaxWidth()) {
                    lines.take(if (full) lines.size else limit).forEach { line ->
                        DiffLine(line)
                    }
                }
            }
            if (!full && lines.size > limit) {
                Text(
                    "▸ 展开全部 diff（${lines.size} 行）",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = p.accent,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clip(AppRadii.terminalSmall)
                        .clickable { full = true }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun DiffLine(line: String) {
    val p = LocalTerminalPalette.current
    val added = line.startsWith("+") && !line.startsWith("+++")
    val removed = line.startsWith("-") && !line.startsWith("---")
    val hunk = line.startsWith("@@")
    val meta = line.startsWith("+++") || line.startsWith("---") ||
        line.startsWith("diff ") || line.startsWith("index ")

    val fg = when {
        added -> p.ok
        removed -> p.err
        meta -> p.faint
        hunk -> p.muted
        else -> p.textSecondary
    }
    val bg = when {
        added -> p.ok.copy(alpha = 0.08f)
        removed -> p.err.copy(alpha = 0.08f)
        hunk -> p.hover
        else -> Color.Transparent
    }

    Text(
        line.ifEmpty { " " },
        fontFamily = FontFamily.Monospace,
        fontSize = 11.5.sp,
        lineHeight = 17.sp,
        color = fg,
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = 4.dp),
    )
}

/**
 * 流式思考预览（对齐 kelivo 的 preview 态）：最大高度 [maxHeight]、内容增长自动贴底、
 * 溢出时上下渐隐。不用每拍对全文 split/截断，长思考也始终看到最新出现的文字。
 */
@Composable
internal fun StreamingReasoningPreview(
    text: String,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 100.dp,
) {
    val p = LocalTerminalPalette.current
    val scroll = rememberScrollState()
    // 内容增长后贴到底部（新文字出现即滚动到最新）
    LaunchedEffect(scroll.maxValue) {
        if (scroll.maxValue > 0) scroll.scrollTo(scroll.maxValue)
    }
    val hasOverflow = scroll.maxValue > 0
    val density = LocalDensity.current
    val topFadePx = with(density) { 12.dp.toPx() }
    val bottomFadePx = with(density) { 28.dp.toPx() }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .then(
                if (hasOverflow) {
                    Modifier.drawWithContent {
                        drawContent()
                        val h = size.height
                        if (h > 0f) {
                            val top = (topFadePx / h).coerceIn(0f, 0.45f)
                            val bottom = (1f - bottomFadePx / h).coerceIn(0.55f, 1f)
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    top to Color.Black,
                                    bottom to Color.Black,
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    }
                } else {
                    Modifier
                }
            )
            .verticalScroll(scroll)
    ) {
        SelectionContainer {
            Text(
                text,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                fontFamily = FontFamily.Monospace,
                fontStyle = FontStyle.Italic,
                color = p.muted,
            )
        }
    }
}

/** 流式中的思考流：灰色等宽推理文本 + 处理中工具行 + 正文 */
@Composable
internal fun StreamingTraceBlock(content: String, reasoning: String) {
    val p = LocalTerminalPalette.current
    Column(Modifier.fillMaxWidth()) {
        if (reasoning.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "▾ 思考过程",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = p.muted,
                )
                Spacer(Modifier.weight(1f))
                BlinkingCursor(color = p.muted)
            }
            Spacer(Modifier.height(4.dp))
            StreamingReasoningPreview(reasoning)
            Spacer(Modifier.height(4.dp))
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PulsingDot(p.warn)
            Spacer(Modifier.width(6.dp))
            Text(
                "正在处理",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                color = p.muted,
                modifier = Modifier.weight(1f),
            )
            StreamingDots()
        }

        if (content.isBlank()) {
            Row(
                Modifier.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StreamingDots()
                Spacer(Modifier.width(10.dp))
                Text(
                    "正在思考…",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = p.muted,
                )
            }
        } else {
            MarkdownBody(content, streaming = true)
            BlinkingCursor(color = p.muted)
        }
    }
}
