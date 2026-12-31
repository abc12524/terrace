package com.terrace.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terrace.BuildConfig
import com.terrace.data.AppPreferences
import com.terrace.data.ServerProfile
import com.terrace.data.api.ShellToolClient
import com.terrace.ui.theme.*
import kotlinx.coroutines.launch

// ==================== 设置页 ====================

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    var host by remember { mutableStateOf(AppPreferences.host) }
    var port by remember { mutableStateOf(AppPreferences.port) }
    var accessKey by remember { mutableStateOf(AppPreferences.accessKey) }
    var name by remember {
        mutableStateOf(
            AppPreferences.servers()
                .firstOrNull { it.key == AppPreferences.activeKey() }
                ?.name.orEmpty()
        )
    }
    var testing by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }
    var servers by remember { mutableStateOf(AppPreferences.servers()) }
    var showServer by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val p = LocalTerminalPalette.current

    fun save() {
        if (host.isBlank()) return
        AppPreferences.saveServer(
            ServerProfile(
                name = name.trim().ifBlank { host.trim() },
                host = host,
                port = port,
                accessKey = accessKey,
            )
        )
        host = AppPreferences.host
        port = AppPreferences.port
        accessKey = AppPreferences.accessKey
        name = AppPreferences.servers()
            .firstOrNull { it.key == AppPreferences.activeKey() }?.name.orEmpty()
        servers = AppPreferences.servers()
    }

    fun switchTo(profile: ServerProfile) {
        AppPreferences.switchTo(profile)
        host = AppPreferences.host
        port = AppPreferences.port
        accessKey = AppPreferences.accessKey
        name = profile.name
        testMsg = null
        servers = AppPreferences.servers()
    }

    fun testConnection() {
        save()
        scope.launch {
            testing = true
            testMsg = null
            val client = ShellToolClient()
            client.health().fold(
                onSuccess = {
                    testOk = true
                    // 顺手查插话能力：/interject/status 是 go-shell 与新版 shell-tool 才有的接口，
                    // 查得到就说明能中途插话，并把等待上限告诉用户
                    client.interjectStatus().fold(
                        onSuccess = { s ->
                            testMsg = if (s.grace > 0) {
                                "连接成功 · 支持中途插话（最多等 ${s.grace} 秒）"
                            } else {
                                "连接成功 · 支持中途插话"
                            }
                        },
                        onFailure = { e ->
                            val m = e.message.orEmpty()
                            testMsg = if (m.contains("验证码")) m
                            else "连接成功 · 该服务端不支持中途插话"
                        }
                    )
                },
                onFailure = { testOk = false; testMsg = it.message ?: "连接失败" }
            )
            testing = false
        }
    }

    fun stepBack() {
        if (showServer) showServer = false else onBack()
    }

    BackHandler(enabled = showServer) { showServer = false }

    Scaffold(
        containerColor = p.background,
        topBar = {
            SettingsTopBar(
                title = if (showServer) "服务端连接" else "设置",
                onBack = {
                    haptics(HapticsType.Light)
                    stepBack()
                },
            )
        },
    ) { padding ->
        AnimatedContent(
            targetState = showServer,
            modifier = Modifier.fillMaxSize().padding(padding),
            transitionSpec = {
                if (targetState) {
                    (
                        slideInHorizontally(
                            animationSpec = tween(AppMotion.settingsMs, easing = AppMotion.ease)
                        ) { it / 4 } + fadeIn(tween(AppMotion.settingsMs))
                        ) togetherWith (
                        slideOutHorizontally(
                            animationSpec = tween(AppMotion.settingsMs, easing = AppMotion.ease)
                        ) { -it / 4 } + fadeOut(tween(AppMotion.settingsMs))
                        )
                } else {
                    (
                        slideInHorizontally(
                            animationSpec = tween(AppMotion.settingsMs, easing = AppMotion.ease)
                        ) { -it / 4 } + fadeIn(tween(AppMotion.settingsMs))
                        ) togetherWith (
                        slideOutHorizontally(
                            animationSpec = tween(AppMotion.settingsMs, easing = AppMotion.ease)
                        ) { it / 4 } + fadeOut(tween(AppMotion.settingsMs))
                        )
                }
            },
            label = "settingsPage",
        ) { serverPage ->
            if (serverPage) {
                ServerPage(
                    name = name,
                    host = host,
                    port = port,
                    accessKey = accessKey,
                    testing = testing,
                    testMsg = testMsg,
                    testOk = testOk,
                    onNameChange = { name = it; testMsg = null },
                    onHostChange = { host = it; testMsg = null },
                    onPortChange = { v -> port = v.filter { it.isDigit() }; testMsg = null },
                    onAccessKeyChange = { v -> accessKey = v.trim(); testMsg = null },
                    onSaveTest = { haptics(HapticsType.Light); testConnection() },
                )
            } else {
                SettingsRootPage(
                    servers = servers,
                    host = host,
                    port = port,
                    hasAccessKey = accessKey.isNotBlank(),
                    onOpenServer = {
                        haptics(HapticsType.Light)
                        showServer = true
                    },
                    onSwitch = { haptics(HapticsType.Light); switchTo(it) },
                    onDelete = {
                        haptics(HapticsType.Light)
                        AppPreferences.removeServer(it)
                        servers = AppPreferences.servers()
                    },
                )
            }
        }
    }
}

// ==================== 顶栏 ====================

/** 终端顶栏：透明 40dp 返回点击区 · 左对齐等宽标题 · 右侧 40dp 占位 */
@Composable
private fun SettingsTopBar(title: String, onBack: () -> Unit) {
    val p = LocalTerminalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(p.background)
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBack,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "返回",
                modifier = Modifier.size(22.dp),
                tint = p.text,
            )
        }
        Crossfade(
            targetState = title,
            animationSpec = tween(AppMotion.fastMs),
            label = "settingsTitle",
            modifier = Modifier.weight(1f),
        ) { text ->
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, end = 8.dp),
            )
        }
        Box(Modifier.size(40.dp))
    }
}

// ==================== 分组面板 ====================

/** 分组标题：终端式小标签 ▸ 标题 */
@Composable
private fun GroupTitle(text: String) {
    val p = LocalTerminalPalette.current
    Text(
        "▸ $text",
        Modifier.padding(start = 2.dp, top = 18.dp, bottom = 8.dp),
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        color = p.muted,
    )
}

/** 分组：白底 1dp 描边 10dp 圆角面板，无阴影 */
@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    val p = LocalTerminalPalette.current
    Surface(
        color = p.sidebar,
        shape = AppRadii.terminal,
        border = BorderStroke(1.dp, p.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 2.dp), content = content)
    }
}

/** 面板内分隔线：左右各留 14dp */
@Composable
private fun FieldDivider() {
    val p = LocalTerminalPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(p.borderSoft)
    )
}

// ==================== 根页 ====================

@Composable
private fun SettingsRootPage(
    servers: List<ServerProfile>,
    host: String,
    port: String,
    hasAccessKey: Boolean,
    onOpenServer: () -> Unit,
    onSwitch: (ServerProfile) -> Unit,
    onDelete: (ServerProfile) -> Unit,
) {
    val p = LocalTerminalPalette.current
    val activeDisplay = if (host.isBlank()) "未配置" else "$host:$port"
    val activeKey = ServerProfile.keyOf(host, port)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(4.dp))

        GroupTitle("连接")
        SettingsGroup {
            ConnectionRow(
                value = activeDisplay,
                hasAccessKey = hasAccessKey,
                onClick = onOpenServer,
            )
        }

        GroupTitle("已保存的服务端")
        SettingsGroup {
            if (servers.isEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "尚未保存服务端",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        color = p.muted,
                    )
                }
            } else {
                servers.forEachIndexed { index, profile ->
                    if (index > 0) FieldDivider()
                    ServerRow(
                        profile = profile,
                        active = profile.key == activeKey,
                        onClick = { onSwitch(profile) },
                        onDelete = { onDelete(profile) },
                    )
                }
            }
        }

        GroupTitle("关于")
        SettingsGroup {
            AboutRow()
        }

        Footnote("对话历史仅保存在本机 SQLite\n不向服务端读取历史记录")
    }
}

@Composable
private fun SettingsRowBase(
    selected: Boolean,
    onClick: (() -> Unit)?,
    content: @Composable RowScope.() -> Unit,
) {
    val p = LocalTerminalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = when {
        selected -> p.selected
        pressed && onClick != null -> p.hover
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ConnectionRow(value: String, hasAccessKey: Boolean, onClick: () -> Unit) {
    val p = LocalTerminalPalette.current
    SettingsRowBase(selected = false, onClick = onClick) {
        ServerGlyph(color = p.muted, size = 18.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            "服务端连接",
            fontFamily = FontFamily.Monospace,
            fontSize = 13.5.sp,
            color = p.text,
        )
        if (hasAccessKey) {
            Spacer(Modifier.width(8.dp))
            CodeTag()
        }
        Spacer(Modifier.weight(1f))
        Text(
            value,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = p.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "›",
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            color = p.faint,
        )
    }
}

/** 「验证码」小标签：一眼看出这个连接是带访问码的 */
@Composable
private fun CodeTag() {
    val p = LocalTerminalPalette.current
    Box(
        Modifier
            .clip(AppRadii.terminalSmall)
            .background(p.accent.copy(alpha = 0.08f))
            .border(1.dp, p.accent.copy(alpha = 0.35f), AppRadii.terminalSmall)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            "验证码",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            color = p.accent,
        )
    }
}

@Composable
private fun ServerRow(
    profile: ServerProfile,
    active: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalTerminalPalette.current
    val tint = if (active) p.accent else p.text
    SettingsRowBase(selected = active, onClick = if (active) null else onClick) {
        ServerGlyph(color = if (active) p.accent else p.muted, size = 18.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                profile.name.ifBlank { profile.display },
                fontFamily = FontFamily.Monospace,
                fontSize = 13.5.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.display,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = if (active) p.accent.copy(alpha = 0.8f) else p.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (profile.hasCode) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "· 验证码",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = if (active) p.accent.copy(alpha = 0.8f) else p.muted,
                    )
                }
            }
        }
        if (active) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Filled.Check,
                contentDescription = "当前",
                tint = p.accent,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(AppRadii.terminalSmall)
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "删除",
                    tint = p.muted,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                "›",
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                color = p.faint,
            )
        }
    }
}

@Composable
private fun AboutRow() {
    val p = LocalTerminalPalette.current
    SettingsRowBase(selected = false, onClick = null) {
        Box(
            Modifier
                .size(40.dp)
                .clip(AppRadii.tile)
                .background(p.accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "tr",
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = p.onAccent,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "terrace",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.5.sp,
                color = p.text,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "版本 ${BuildConfig.VERSION_NAME}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = p.muted,
            )
        }
    }
}

// ==================== 二级页：服务端连接 ====================

@Composable
private fun ServerPage(
    name: String,
    host: String,
    port: String,
    accessKey: String,
    testing: Boolean,
    testMsg: String?,
    testOk: Boolean,
    onNameChange: (String) -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onAccessKeyChange: (String) -> Unit,
    onSaveTest: () -> Unit,
) {
    val p = LocalTerminalPalette.current
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        GroupTitle("服务端连接")
        SettingsGroup {
            ServerField(
                label = "名称",
                value = name,
                placeholder = "可选",
                onValueChange = onNameChange,
            )
            FieldDivider()
            ServerField(
                label = "Host",
                value = host,
                placeholder = "192.168.1.10",
                onValueChange = onHostChange,
            )
            FieldDivider()
            ServerField(
                label = "端口",
                value = port,
                placeholder = "8000",
                onValueChange = onPortChange,
                keyboardType = KeyboardType.Number,
            )
            FieldDivider()
            ServerField(
                label = "访问验证码",
                value = accessKey,
                placeholder = "服务端没配就留空",
                onValueChange = onAccessKeyChange,
                masked = true,
            )
        }

        Footnote(
            "验证码即服务端 .env 的 API_ACCESS_KEY（至少 8 位）\n" +
                "留空表示该服务端不校验；每个服务端各存一份，切换时一起切换"
        )

        // 主按钮：accent 实底、10dp 圆角、等宽 Bold、通栏、无阴影
        Button(
            onClick = onSaveTest,
            enabled = !testing && host.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp),
            shape = AppRadii.terminal,
            elevation = null,
            colors = ButtonDefaults.buttonColors(
                containerColor = p.accent,
                contentColor = p.onAccent,
                disabledContainerColor = p.accent.copy(alpha = 0.35f),
                disabledContentColor = p.onAccent.copy(alpha = 0.7f),
            ),
            contentPadding = PaddingValues(horizontal = 20.dp),
        ) {
            if (testing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = p.onAccent.copy(alpha = 0.7f),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (testing) "测试中…" else "保存并测试",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        if (testMsg != null && !testing) {
            TestNote(ok = testOk, message = testMsg)
        }

        Footnote("修改后自动保存到本机")
    }
}

/**
 * 终端式可编辑字段：等宽小标签在上，输入容器白底 + 1dp 描边，聚焦时描边转为 accent。
 */
@Composable
private fun ServerField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    masked: Boolean = false,
) {
    val p = LocalTerminalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var revealed by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) p.accent else p.border,
        label = "fieldBorder",
    )

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
        Text(
            label,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            color = p.muted,
        )
        Spacer(Modifier.height(5.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(AppRadii.terminal)
                .background(p.elevated)
                .border(
                    width = if (focused) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = AppRadii.terminal,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = p.text,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    visualTransformation = if (masked && !revealed) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    cursorBrush = SolidColor(p.accent),
                    interactionSource = interaction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                )
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = p.faint,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                }
            }
            if (masked && value.isNotEmpty()) {
                // 手机上没有物理键盘，看不清容易输错，给个显式开关
                Text(
                    text = if (revealed) "隐藏" else "显示",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = p.muted,
                    modifier = Modifier
                        .clip(AppRadii.terminalSmall)
                        .clickable { revealed = !revealed }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/** 结果反馈条：成功用 ok、失败用 err，浅底 + 1dp 描边 + 符号前缀 */
@Composable
private fun TestNote(ok: Boolean, message: String) {
    val p = LocalTerminalPalette.current
    val tint = if (ok) p.ok else p.err
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        shape = AppRadii.terminalSmall,
        color = tint.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (ok) "✓" else "⚠",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = tint,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                message,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = p.text,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 底部说明：终端式等宽小字页脚 */
@Composable
private fun Footnote(text: String) {
    val p = LocalTerminalPalette.current
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 24.dp),
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 17.sp,
        textAlign = TextAlign.Center,
        color = p.faint,
    )
}

// ==================== 线性图标 ====================

@Composable
private fun ServerGlyph(color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val stroke = 1.7f * s
        drawRoundRect(
            color = color,
            topLeft = Offset(3 * s, 4 * s),
            size = Size(18 * s, 12 * s),
            cornerRadius = CornerRadius(2 * s, 2 * s),
            style = Stroke(width = stroke),
        )
        drawLine(
            color,
            Offset(8 * s, 20 * s),
            Offset(16 * s, 20 * s),
            stroke,
            StrokeCap.Round,
        )
    }
}
