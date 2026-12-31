package com.terrace.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.compose.elements.MarkdownTableBasicText
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownPadding
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.markdownAlertColors
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState
import com.terrace.data.ServerProfile
import com.terrace.data.model.ChatSession
import com.terrace.data.model.Message
import com.terrace.ui.theme.*
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxThemes
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes

@Composable
fun ChatScreen(
    sessionId: String,
    onNavigateToSettings: () -> Unit,
    onNavigateToSessions: () -> Unit = {},
    viewModel: ChatViewModel = viewModel()
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val p = LocalTerminalPalette.current

    // 从设置 / 会话整页返回时保留当前会话，只有首次进入才初始化
    LaunchedEffect(sessionId) {
        if (viewModel.getSessionId().isBlank()) viewModel.initSession(sessionId)
    }

    val state = viewModel.uiState
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    var drawerProgress by remember { mutableFloatStateOf(0f) }
    var drawerAnimJob by remember { mutableStateOf<Job?>(null) }
    // 容器宽度（px）：把拖动位移换算成 0..1 的抽屉进度
    var containerWidthPx by remember { mutableFloatStateOf(0f) }
    val drawerWidthPx = containerWidthPx * AppSpacing.drawerWidthFraction

    val showJumpToBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible < info.totalItemsCount - 1
        }
    }

    suspend fun animateDrawerToSuspend(target: Float) {
        animate(
            initialValue = drawerProgress,
            targetValue = target,
            animationSpec = tween(AppMotion.drawerMs, easing = AppMotion.ease),
        ) { value, _ -> drawerProgress = value }
    }

    fun animateDrawerTo(target: Float) {
        drawerAnimJob?.cancel()
        drawerAnimJob = scope.launch { animateDrawerToSuspend(target) }
    }

    fun closeDrawerThen(action: () -> Unit) {
        drawerAnimJob?.cancel()
        drawerAnimJob = scope.launch {
            animateDrawerToSuspend(0f)
            action()
        }
    }

    fun settleDrawer(velocity: Float) {
        val target = when {
            velocity > 350f -> 1f
            velocity < -350f -> 0f
            drawerProgress >= 0.5f -> 1f
            else -> 0f
        }
        animateDrawerTo(target)
    }

    // 只在完全展开时订阅布尔值，避免拖动过程中整页重组
    val drawerOpen by remember { derivedStateOf { drawerProgress > 0.99f } }

    // 抽屉展开时按返回键先收起抽屉
    BackHandler(enabled = drawerOpen) { animateDrawerTo(0f) }

    // 整屏横向拖动：右滑拉出会话抽屉，左滑推回；竖向滚动仍由列表自己消费
    val dragState = rememberDraggableState { delta ->
        if (drawerWidthPx > 0f) {
            drawerAnimJob?.cancel()
            drawerProgress = (drawerProgress + delta / drawerWidthPx).coerceIn(0f, 1f)
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(p.background)
            .onSizeChanged { containerWidthPx = it.width.toFloat() }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStarted = {
                    drawerAnimJob?.cancel()
                    keyboard?.hide()
                },
                onDragStopped = { velocity -> settleDrawer(velocity) },
            )
    ) {
        val drawerWidthDp = maxWidth * AppSpacing.drawerWidthFraction
        val cornerPx = with(density) { 24.dp.toPx() }
        val shadowPx = with(density) { AppElevation.drawer.toPx() }

        // 终端侧栏：白底 · 品牌区 · 新会话主按钮 · 搜索 · 会话列表 · 底部设置
        SessionDrawer(
            sessions = state.allSessions,
            currentId = viewModel.getSessionId(),
            onSelect = {
                closeDrawerThen { viewModel.switchToSession(it) }
            },
            onNewSession = {
                closeDrawerThen {
                    viewModel.startNewSession()
                    haptics(HapticsType.Light)
                }
            },
            onSettings = {
                closeDrawerThen(onNavigateToSettings)
            },
            onOpenSessionsPage = {
                closeDrawerThen(onNavigateToSessions)
            },
            modifier = Modifier.width(drawerWidthDp).fillMaxHeight(),
        )

        // 主界面：右移 80%、圆角与投影随进度出现
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = drawerWidthPx * drawerProgress
                    shape = RoundedCornerShape(cornerPx * drawerProgress)
                    clip = drawerProgress > 0.001f
                    shadowElevation = shadowPx * drawerProgress
                    ambientShadowColor = Color.Black.copy(alpha = 0.30f)
                    spotShadowColor = Color.Black.copy(alpha = 0.34f)
                }
        ) {
            Scaffold(
                containerColor = p.background,
                topBar = {
                    ChatTopBar(
                        title = state.sessionTitle,
                        showTitle = state.messages.isNotEmpty() || state.isLoading,
                        serverLabel = state.activeServer?.title?.takeIf { it.isNotBlank() } ?: "terrace",
                        connected = state.activeServer != null,
                        servers = state.servers,
                        activeKey = state.activeServer?.key,
                        generating = state.isLoading,
                        onMenu = {
                            keyboard?.hide()
                            haptics(HapticsType.Light)
                            animateDrawerTo(1f)
                        },
                        onNew = {
                            viewModel.startNewSession()
                            haptics(HapticsType.Light)
                        },
                        onSwitchServer = { viewModel.switchServer(it) },
                        onManageServers = {
                            keyboard?.hide()
                            onNavigateToSettings()
                        },
                    )
                },
                bottomBar = {
                    ChatBottomBar(
                        state = state,
                        sessionId = viewModel.getSessionId(),
                        value = inputText,
                        onValueChange = { inputText = it },
                        canSend = inputText.isNotBlank() && !state.interjecting,
                        onSend = {
                            viewModel.submit(inputText.trim())
                            inputText = ""
                            haptics(HapticsType.Light)
                        },
                    )
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    val displayMessages = state.messages.filter { it.role != "system" }
                    if (displayMessages.isEmpty() && !state.isLoading) {
                        WelcomeScreen()
                    } else {
                        StreamChatList(
                            state = state,
                            listState = listState,
                            onRegenerate = { viewModel.regenerate(); haptics(HapticsType.Light) },
                            streaming = { viewModel.streaming },
                            onDeferredChange = viewModel::setStreamDeferred,
                        )
                    }

                    if (showJumpToBottom) {
                        GoToBottomButton(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp),
                            onClick = {
                                scope.launch {
                                    val last = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                    listState.animateScrollToItem(last)
                                }
                                haptics(HapticsType.Light)
                            },
                        )
                    }

                    val banner = state.error ?: state.notice
                    if (banner != null) {
                        // 插话结果也走这里：终端提示条，成功/告警区分配色
                        TerminalBanner(
                            text = banner,
                            isError = state.error != null,
                            onClose = {
                                if (state.error != null) viewModel.clearError()
                                else viewModel.clearNotice()
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }

        // 左边缘保留手势排除区：从屏幕最左侧起手右滑时也不被系统返回手势抢走
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(24.dp)
                .systemGestureExclusion()
        )

        // 打开态：右侧留白点击关闭（左滑推回由整屏横向拖动处理）
        if (drawerOpen) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(1f - AppSpacing.drawerWidthFraction)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics(HapticsType.Light)
                        animateDrawerTo(0f)
                    }
            )
        }
    }
}

// ==================== 顶栏 ====================

@Composable
private fun ChatTopBar(
    title: String,
    showTitle: Boolean,
    serverLabel: String,
    connected: Boolean,
    servers: List<ServerProfile>,
    activeKey: String?,
    generating: Boolean,
    onMenu: () -> Unit,
    onNew: () -> Unit,
    onSwitchServer: (ServerProfile) -> Unit,
    onManageServers: () -> Unit,
) {
    val p = LocalTerminalPalette.current
    val haptics = rememberHaptics()
    var serverMenuOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(p.background)) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onMenu,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                TwoLineMenuIcon(tint = p.text)
            }

            // 顶栏标题 = 服务端切换入口：未连接显示 terrace，已连接显示服务端名称（未命名用 IP）
            Box(Modifier.weight(1f)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(AppRadii.terminalSmall)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics(HapticsType.Light)
                            serverMenuOpen = true
                        }
                        .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            serverLabel,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (connected) p.text else p.muted,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "▾",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = p.muted,
                        )
                    }
                    if (showTitle && title.isNotBlank() && title != "新对话") {
                        Text(
                            title,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = p.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                DropdownMenu(
                    expanded = serverMenuOpen,
                    onDismissRequest = { serverMenuOpen = false },
                    shape = AppRadii.terminal,
                    containerColor = p.elevated,
                    tonalElevation = 0.dp,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, p.border),
                ) {
                    if (servers.isEmpty()) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "尚未保存服务端",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = p.muted,
                                )
                            },
                            onClick = {},
                            enabled = false,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        )
                    } else {
                        servers.forEach { profile ->
                            val active = profile.key == activeKey
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            profile.title,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 13.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) p.accent else p.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (profile.name.isNotBlank() && profile.title != profile.bareHost) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                profile.display,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp,
                                                color = p.muted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                },
                                trailingIcon = if (active) {
                                    {
                                        Text(
                                            "✓",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 13.sp,
                                            color = p.accent,
                                        )
                                    }
                                } else null,
                                onClick = {
                                    serverMenuOpen = false
                                    haptics(HapticsType.Light)
                                    onSwitchServer(profile)
                                },
                                enabled = !generating,
                                contentPadding = PaddingValues(horizontal = 14.dp),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .height(1.dp)
                            .background(p.borderSoft)
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (connected) "管理服务端…" else "前往设置连接服务端…",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp,
                                color = p.text,
                            )
                        },
                        onClick = {
                            serverMenuOpen = false
                            haptics(HapticsType.Light)
                            onManageServers()
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    )
                }
            }

            StatusPill(generating = generating)
            Spacer(Modifier.width(2.dp))

            Box(
                Modifier
                    .size(44.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onNew,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = "新对话",
                    modifier = Modifier.size(24.dp),
                    tint = p.text,
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(p.borderSoft),
        )
    }
}

/** 终端状态 pill：绿点「就绪」/ amber 脉冲点「生成中…」 */
@Composable
private fun StatusPill(generating: Boolean) {
    val p = LocalTerminalPalette.current
    val dot = if (generating) p.warn else p.ok
    val pulse = if (generating) {
        val transition = rememberInfiniteTransition(label = "statusPulse")
        val alpha by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "statusDotAlpha",
        )
        alpha
    } else 1f
    Row(
        Modifier
            .clip(CircleShape)
            .background(p.elevated)
            .border(1.dp, p.border, CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(dot.copy(alpha = pulse)))
        Spacer(Modifier.width(5.dp))
        Text(
            if (generating) "生成中…" else "就绪",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            color = p.muted,
            maxLines = 1,
        )
    }
}

/** 顶栏 ☰：真机是两横（上长下短），不是系统三横图标 */
@Composable
private fun TwoLineMenuIcon(tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val stroke = 2.dp.toPx()
        drawLine(tint, Offset(size.width * 0.14f, size.height * 0.34f),
            Offset(size.width * 0.86f, size.height * 0.34f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.14f, size.height * 0.64f),
            Offset(size.width * 0.62f, size.height * 0.64f), stroke, StrokeCap.Round)
    }
}

// ==================== 欢迎页 ====================

@Composable
private fun WelcomeScreen() {
    val p = LocalTerminalPalette.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "tr",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    color = p.onAccent,
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "❯ terrace · shell-tool",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = p.muted,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "输入问题开始对话",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = p.muted,
            )
        }
    }
}

// ==================== 底部输入栏 ====================

/** 终端底部栏：状态行 → 终端输入框 */
@Composable
private fun ChatBottomBar(
    state: ChatUiState,
    sessionId: String,
    value: String,
    onValueChange: (String) -> Unit,
    canSend: Boolean,
    onSend: () -> Unit,
) {
    val p = LocalTerminalPalette.current
    val running = state.isLoading
    val focusSource = remember { MutableInteractionSource() }
    val focused by focusSource.collectIsFocusedAsState()
    val sendBg by animateColorAsState(
        targetValue = if (canSend) p.accent else p.hover,
        animationSpec = tween(AppMotion.fastMs, easing = AppMotion.ease),
        label = "sendBg",
    )
    val sendTint by animateColorAsState(
        targetValue = if (canSend) p.onAccent else p.faint,
        animationSpec = tween(AppMotion.fastMs, easing = AppMotion.ease),
        label = "sendTint",
    )
    // 跑着的时候边框换个色，暗示「现在发出去是插话」
    val borderColor by animateColorAsState(
        targetValue = when {
            focused -> p.accent
            running -> p.accent.copy(alpha = 0.45f)
            else -> p.border
        },
        animationSpec = tween(AppMotion.fastMs, easing = AppMotion.ease),
        label = "inputBorder",
    )

    Column(
        Modifier
            .fillMaxWidth()
            // 键盘弹出时把输入栏顶上去；用 union 取较大值，避免与导航栏内边距叠加
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        // 底部状态行：会话号 · 缓存命中率 · 模型
        if (state.totalHit + state.totalMiss + state.totalOut > 0 || state.contextUsed > 0) {
            StatusLine(state, sessionId, Modifier.padding(bottom = 6.dp))
        }

        // 终端输入框：白底 + 1dp 描边，左侧青色 ❯ 提示符
        Surface(
            shape = AppRadii.terminal,
            color = p.elevated,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        "❯",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        color = p.accent,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Box(
                        Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = value,
                            onValueChange = onValueChange,
                            interactionSource = focusSource,
                            textStyle = TextStyle(
                                fontSize = 15.sp,
                                lineHeight = 23.sp,
                                color = p.text,
                            ),
                            cursorBrush = SolidColor(p.accent),
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (value.isEmpty()) {
                            Text(
                                if (running) "这轮还在跑 · 发送即插话" else "输入消息…",
                                fontSize = 15.sp,
                                lineHeight = 23.sp,
                                color = p.muted,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (running) {
                        // 进行中：告诉用户这句话会去哪（插进本轮，插不进就排到后面）
                        Text(
                            if (state.pendingCount > 0) "运行中 · 已排队 ${state.pendingCount} 条"
                            else "运行中 · 插话待命",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            color = if (state.pendingCount > 0) p.warn else p.muted,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(sendBg)
                            .clickable(enabled = canSend, onClick = onSend),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.ArrowUpward,
                            contentDescription = if (running) "插话" else "发送",
                            modifier = Modifier.size(19.dp),
                            tint = sendTint,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 单行等宽状态栏：会话号 · 缓存命中率 · 模型名称。
 * 上下文水位与 token 明细已在文末用量卡展示，这里只留一眼可见的摘要。
 */
@Composable
private fun StatusLine(state: ChatUiState, sessionId: String, modifier: Modifier = Modifier) {
    val p = LocalTerminalPalette.current
    val totalCache = state.totalHit + state.totalMiss
    val hitRate = if (totalCache > 0) state.totalHit * 100f / totalCache else null

    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sessionId.isNotBlank()) {
            Text(
                "#${sessionId.takeLast(6)}",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                color = p.muted,
                maxLines = 1,
                modifier = Modifier.padding(start = 2.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            "缓存命中率",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            color = p.muted,
            maxLines = 1,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            if (hitRate == null) "—" else "${"%.0f".format(hitRate)}%",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            color = if (hitRate == null) p.muted else p.accent,
            maxLines = 1,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            state.model.ifBlank { "未知模型" },
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            color = p.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 终端提示条：红描边 + 浅红底 + ⚠ 前缀（错误）/ 绿描边 + ✓（通知） */
@Composable
private fun TerminalBanner(
    text: String,
    isError: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalTerminalPalette.current
    val tint = if (isError) p.err else p.ok
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppRadii.terminal,
        color = tint.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (isError) "⚠" else "✓",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = tint,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = tint,
                modifier = Modifier.weight(1f),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "关闭",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = tint,
                modifier = Modifier
                    .clip(AppRadii.terminalSmall)
                    .clickable(onClick = onClose)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun GoToBottomButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalTerminalPalette.current
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(p.elevated)
            .border(1.dp, p.border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = "回到底部",
            tint = p.text,
            modifier = Modifier.size(22.dp),
        )
    }
}

// ==================== 用户气泡 ====================

@Composable
internal fun UserBubble(msg: Message) {
    val p = LocalTerminalPalette.current
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
    ) {
        if (msg.interjected) {
            // 中途插进去的话：标一下，免得回看时分不清哪些是打断说的
            Box(
                Modifier
                    .padding(end = 4.dp, bottom = 4.dp)
                    .clip(AppRadii.terminalSmall)
                    .background(p.accent.copy(alpha = 0.08f))
                    .border(1.dp, p.accent.copy(alpha = 0.35f), AppRadii.terminalSmall)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    "插话",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = p.accent,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.86f).wrapContentWidth(Alignment.End, unbounded = false),
                shape = AppRadii.userBubble,
                color = UserBubbleBg,
                border = BorderStroke(1.dp, UserBubbleBorder),
                shadowElevation = 0.dp,
            ) {
                SelectionContainer {
                    Text(
                        msg.content,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        color = p.text,
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun FooterIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    val p = LocalTerminalPalette.current
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(
            icon, contentDescription = label, modifier = Modifier.size(16.dp),
            tint = p.muted,
        )
    }
}

@Composable
internal fun StreamingDots() {
    val p = LocalTerminalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            if (i > 0) Spacer(Modifier.width(3.dp))
            val transition = rememberInfiniteTransition(label = "streamDots$i")
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 0.9f,
                animationSpec = infiniteRepeatable(
                    animation = tween(420),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(i * 140),
                ),
                label = "dotAlpha$i",
            )
            Box(
                Modifier.size(6.dp).clip(CircleShape)
                    .background(p.muted.copy(alpha = alpha)),
            )
        }
    }
}

@Composable
internal fun BlinkingCursor(color: Color) {
    val transition = rememberInfiniteTransition(label = "cursorBlink")
    val alpha by transition.animateFloat(
        initialValue = 0.2f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "cursorAlpha",
    )
    Text(
        "▍", fontSize = 14.sp, fontFamily = FontFamily.Monospace,
        color = color.copy(alpha = alpha),
        modifier = Modifier.padding(top = 1.dp),
    )
}

// ==================== Markdown 渲染 ====================
//
// 终端 TUI 风格（对标 shell-tool 的 Rich 输出）：
//   正文 15sp / 行高 23sp、段间距 8dp（紧凑但不挤）
//   标题左对齐加粗、层级收窄，不走居中大字
//   代码块 等宽 12.5sp / 行高 19sp，白底 + 灰描边 + 语法高亮（浅色主题）
//   行内代码用 accent cyan；分隔线用边框色；表格等宽紧凑尺寸

private const val STREAM_RENDER_DEBOUNCE_CHARS = 8000
private const val STREAM_RENDER_DEBOUNCE_MS = 120L

@Composable
internal fun MarkdownBody(content: String, streaming: Boolean = false) {
    val renderText = rememberStreamingRenderText(content, streaming)
    val components = remember {
        markdownComponents(
            codeFence = { model -> ChatCodeBlock(model, fence = true) },
            codeBlock = { model -> ChatCodeBlock(model, fence = false) },
            horizontalRule = { RuleDivider() },
            table = { model -> AutoSizedTable(model) },
        )
    }
    val state = rememberMarkdownState(content = renderText, retainState = true)
    val typography = chatMarkdownTypography()
    val colors = chatMarkdownColors()
    val padding = chatMarkdownPadding()
    val dimens = markdownDimens(
        dividerThickness = 1.dp,
        codeBackgroundCornerSize = 12.dp,
        blockQuoteThickness = 2.dp,
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SelectionContainer {
            Markdown(
                markdownState = state,
                components = components,
                typography = typography,
                colors = colors,
                padding = padding,
                dimens = dimens,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 流式输出时的长文本节流：文本超过阈值后渲染文本按固定间隔刷新，
 * 避免每个打字机 tick 都重新解析整篇 Markdown；非流式或短文本直接同步。
 */
@Composable
private fun rememberStreamingRenderText(text: String, streaming: Boolean): String {
    val latest by rememberUpdatedState(text)
    val throttled = streaming && text.length >= STREAM_RENDER_DEBOUNCE_CHARS
    var rendered by remember { mutableStateOf(text) }
    // 非节流态：同步记录最新文本（进入节流时的起点），并直接返回最新
    SideEffect { if (!throttled) rendered = latest }
    LaunchedEffect(throttled) {
        if (!throttled) return@LaunchedEffect
        rendered = latest
        while (isActive) {
            delay(STREAM_RENDER_DEBOUNCE_MS)
            val cur = latest
            if (rendered != cur) rendered = cur
        }
    }
    return if (throttled) rendered else latest
}

/** 正文/列表 15sp·行高 23sp；代码等宽 12.5/19；标题左对齐加粗、层级收窄 */
@Composable
private fun chatMarkdownTypography(): MarkdownTypography {
    val p = LocalTerminalPalette.current
    val body = TextStyle(
        fontSize = 15.sp,
        lineHeight = 23.sp,
        color = p.text,
    )
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.5.sp,
        lineHeight = 19.sp,
        color = p.text,
    )
    return markdownTypography(
        text = body,
        paragraph = body,
        list = body,
        bullet = body.copy(color = p.muted),
        ordered = body.copy(color = p.muted),
        quote = body.copy(color = p.textSecondary),
        code = mono,
        // 行内代码：accent cyan
        inlineCode = mono.copy(fontSize = 13.sp, lineHeight = 20.sp, color = p.accent),
        // 标题降级为左对齐加粗独立行
        h1 = body.copy(fontSize = 19.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
        h2 = body.copy(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
        h3 = body.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
        h4 = body.copy(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold),
        h5 = body.copy(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
        h6 = body.copy(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        table = mono.copy(fontSize = 12.sp, lineHeight = 18.sp),
    )
}

/** 代码块底色 / 行内 chip 底色 / 分隔线颜色（固定浅色：白底面板 + 灰描边） */
@Composable
private fun chatMarkdownColors(): MarkdownColors {
    val p = LocalTerminalPalette.current
    return DefaultMarkdownColors(
        text = p.text,
        codeBackground = p.elevated,
        inlineCodeBackground = p.hover,
        dividerColor = p.border,
        tableBackground = Color.Transparent,
        alert = markdownAlertColors(),
    )
}

/** 块间距 8dp（终端紧凑排布），列表缩进 16dp */
@Composable
private fun chatMarkdownPadding(): MarkdownPadding = markdownPadding(
    block = 8.dp,
    list = 4.dp,
    listItemTop = 3.dp,
    listItemBottom = 3.dp,
    listIndent = 16.dp,
    codeBlock = PaddingValues(0.dp),
    blockQuote = PaddingValues(horizontal = 10.dp),
    blockQuoteText = PaddingValues(vertical = 2.dp),
)

// ==================== 代码块 ====================

@Composable
private fun ChatCodeBlock(model: MarkdownComponentModel, fence: Boolean) {
    val style = model.typography.code
    if (fence) {
        MarkdownCodeFence(model.content, model.node, style) { code, language, st ->
            CodeSurface(code, language, st)
        }
    } else {
        MarkdownCodeBlock(model.content, model.node, style) { code, language, st ->
            CodeSurface(code, language, st)
        }
    }
}

/** 代码块外壳：头部（语言 + 复制）+ 分隔线 + 高亮正文（终端面板样式） */
@Composable
private fun CodeSurface(code: String, language: String?, style: TextStyle) {
    val p = LocalTerminalPalette.current
    val bg = p.elevated
    val labelColor = p.muted
    val hairline = p.border

    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }

    val highlighted = remember(code, language) { highlightCode(code, language) }
    val label = language?.trim()?.takeIf { it.isNotBlank() } ?: "代码"

    Column(
        Modifier
            .fillMaxWidth()
            .clip(AppRadii.terminal)
            .background(bg)
            .border(1.dp, p.border, AppRadii.terminal),
    ) {
        // 头部：语言标签（等宽小写、灰）+ 右侧复制
        Row(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                        scope.launch {
                            delay(1500)
                            copied = false
                        }
                    }
                    .height(32.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CopyGlyph(tint = labelColor, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (copied) "已复制" else "复制",
                    fontSize = 11.sp,
                    color = labelColor,
                )
            }
        }

        // 头身分隔线
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(hairline),
        )

        Text(
            text = highlighted,
            style = style,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

/** 复制图标（两个圆角矩形叠角），不引 material-icons-extended */
@Composable
private fun CopyGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 1.4.dp.toPx()
        val w = size.width
        val h = size.height
        val r = w * 0.18f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.34f, h * 0.10f),
            size = Size(w * 0.56f, h * 0.56f),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.10f, h * 0.34f),
            size = Size(w * 0.56f, h * 0.56f),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

/** snipme/highlights：按语言着色，未知语言按纯文本处理 */
private fun highlightCode(code: String, language: String?): AnnotatedString {
    val syntax = language
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { SyntaxLanguage.getByName(it) }.getOrNull() }
    return runCatching {
        val builder = Highlights.Builder().theme(SyntaxThemes.default(darkMode = false))
        val spans = builder.code(code)
            .let { if (syntax != null) it.language(syntax) else it }
            .build()
            .getHighlights()
        buildAnnotatedString {
            append(code)
            spans.forEach { span ->
                val style = when (span) {
                    is ColorHighlight -> SpanStyle(color = Color(span.rgb))
                    is BoldHighlight -> SpanStyle(fontWeight = FontWeight.Bold)
                }
                val start = span.location.start.coerceIn(0, code.length)
                val end = span.location.end.coerceIn(start, code.length)
                if (start < end) addStyle(style, start, end)
            }
        }
    }.getOrElse { AnnotatedString(code) }
}

/** 分隔线：终端细边框色，90% 宽居中 */
@Composable
private fun RuleDivider() {
    val color = LocalTerminalPalette.current.border
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth(0.9f)
                .height(1.dp)
                .background(color),
        )
    }
}

/** 内容自适应的 markdown 表格：外边框 + 行分隔线，列宽按单元格文本估算。 */
@Composable
private fun AutoSizedTable(model: MarkdownComponentModel) {
    val p = LocalTerminalPalette.current
    val line = p.border
    val headerBg = p.hover
    val bodyBg = p.elevated
    val shape = AppRadii.terminal
    val src = model.content
    val style = model.typography.table
    val density = LocalDensity.current

    val rows = remember(model.node) {
        model.node.children
            .filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }
            .map { row -> row.children.filter { it.type == GFMTokenTypes.CELL } }
    }
    val colCount = rows.maxOfOrNull { it.size } ?: 0

    val colWidths = remember(model.node, src, density) {
        val em = with(density) { 14.sp.toPx() }
        val pad = with(density) { 26.dp.toPx() }
        val minW = with(density) { 44.dp.toPx() }
        val maxW = with(density) { 260.dp.toPx() }
        Array(colCount) { c ->
            var w = em * 2f
            rows.forEach { r ->
                r.getOrNull(c)?.let { cell ->
                    var cw = 0f
                    for (ch in src.substring(cell.startOffset, cell.endOffset)) {
                        cw += if (ch.code > 0x2E80) em else em * 0.55f
                    }
                    if (cw > w) w = cw
                }
            }
            (w + pad).coerceIn(minW, maxW)
        }
    }

    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Column(
            Modifier
                .border(1.dp, line, shape)
                .clip(shape)
                .background(bodyBg),
        ) {
            rows.forEachIndexed { ri, cells ->
                Row(
                    Modifier
                        .background(if (ri == 0) headerBg else Color.Transparent)
                        .drawBehind {
                            val stroke = 0.8f.dp.toPx()
                            var x = 0f
                            for (i in 0 until cells.size - 1) {
                                x += colWidths.getOrElse(i) { 0f }
                                drawLine(line, Offset(x, 0f), Offset(x, size.height), stroke)
                            }
                            if (ri != rows.lastIndex) {
                                val y = size.height - stroke / 2f
                                drawLine(line, Offset(0f, y), Offset(size.width, y), stroke)
                            }
                        },
                ) {
                    cells.forEachIndexed { ci, cell ->
                        Box(
                            Modifier
                                .width(with(density) { colWidths.getOrElse(ci) { 0f }.toDp() })
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            MarkdownTableBasicText(
                                content = src,
                                cell = cell,
                                style = if (ri == 0) style.copy(fontWeight = FontWeight.Bold) else style,
                                maxLines = Int.MAX_VALUE,
                                overflow = TextOverflow.Clip,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ==================== Token 统计底部（对齐终端用量卡） ====================

@Composable
internal fun TokenFooter(
    cacheHit: Int, cacheMiss: Int, sessionOut: Int,
    totalCost: Double, family: String, balance: String, symbol: String,
    contextUsed: Int = 0, contextLimit: Int = 0, contextPercent: Double = 0.0,
) {
    val p = LocalTerminalPalette.current
    val totalTokens = cacheHit + cacheMiss + sessionOut
    val hitRate = if (cacheHit + cacheMiss > 0) {
        cacheHit * 100f / (cacheHit + cacheMiss)
    } else null

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppRadii.terminal,
        color = p.elevated,
        border = BorderStroke(1.dp, p.border),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            // 标题：用量 模型 · 命中率
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "用量",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.text,
                )
                if (family.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        family,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = p.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (hitRate != null) {
                    Text(
                        " · 命中 ",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = p.muted,
                    )
                    Text(
                        "${"%.0f".format(hitRate)}%",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = p.textSecondary,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // 表头
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "项目",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = p.muted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "tokens",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = p.muted,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(88.dp),
                )
            }
            Spacer(Modifier.height(2.dp))

            TokenUsageRow("输入 · 命中", cacheHit)
            TokenUsageRow("输入 · 未命中", cacheMiss)
            TokenUsageRow("输出", sessionOut)
            TokenUsageRow("合计", totalTokens, bold = true)

            // 费用 + 余额行
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.borderSoft))
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "费用",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = p.muted,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "$symbol${"%.4f".format(totalCost)}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.accent,
                )
                Spacer(Modifier.weight(1f))
                if (balance.isNotBlank()) {
                    val bal = if (balance.startsWith("¥") || balance.startsWith("$")) {
                        balance
                    } else {
                        "$symbol$balance"
                    }
                    Text(
                        "余额 ",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        color = p.muted,
                    )
                    Text(
                        bal,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        color = p.ok,
                        maxLines = 1,
                    )
                }
            }

            if (contextLimit > 0) {
                val pct = contextUsed.toFloat() / contextLimit
                val pctColor = when {
                    pct >= 0.9f -> p.err
                    pct >= 0.7f -> p.warn
                    else -> p.accent
                }
                val pctText = if (contextPercent > 0.0) contextPercent * 100f else pct * 100f
                val line = buildAnnotatedString {
                    withStyle(SpanStyle(color = p.muted)) { append("上下文 ") }
                    withStyle(SpanStyle(color = p.textSecondary)) {
                        append("${"%,d".format(contextUsed)} / ${"%,d".format(contextLimit)}")
                    }
                    withStyle(SpanStyle(color = pctColor)) {
                        append(" (${"%.1f".format(pctText)}%)")
                    }
                }
                Text(
                    line,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TokenUsageRow(label: String, tokens: Int, bold: Boolean = false) {
    val p = LocalTerminalPalette.current
    val color = if (bold) p.text else p.textSecondary
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            fontWeight = weight,
            color = color,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${"%,d".format(tokens)}",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            fontWeight = weight,
            color = color,
            textAlign = TextAlign.End,
            modifier = Modifier.width(88.dp),
        )
    }
}

// ==================== 会话面板 ====================

@Composable
private fun SessionDrawer(
    sessions: List<ChatSession>,
    currentId: String,
    onSelect: (String) -> Unit,
    onNewSession: () -> Unit,
    onSettings: () -> Unit,
    onOpenSessionsPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalTerminalPalette.current
    Column(
        modifier
            .fillMaxSize()
            .background(p.sidebar)
    ) {
        SessionBrandHeader()
        // 新会话主按钮：accent 实底、等宽 Bold、通栏
        Surface(
            onClick = onNewSession,
            shape = AppRadii.terminal,
            color = p.accent,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 10.dp),
        ) {
            Row(
                Modifier.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "+ 新会话",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = p.onAccent,
                )
            }
        }
        SessionSearchBar(onClick = onOpenSessionsPage)
        SessionListBody(
            sessions = sessions,
            currentId = currentId,
            onSelect = onSelect,
            modifier = Modifier.weight(1f),
        )
        SessionAccountRow(onSettings = onSettings)
    }
}
