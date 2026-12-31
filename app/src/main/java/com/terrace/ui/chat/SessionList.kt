package com.terrace.ui.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terrace.data.model.ChatSession
import com.terrace.ui.theme.AppRadii
import com.terrace.ui.theme.HapticsType
import com.terrace.ui.theme.LocalTerminalPalette
import com.terrace.ui.theme.rememberHaptics
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 会话列表的公共内容：对话页推拉抽屉与独立会话页共用同一套实现。
 */

/** 终端品牌区：accent 圆角方块 tr 徽标 + terrace + 副标题 */
@Composable
internal fun SessionBrandHeader() {
    val p = LocalTerminalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(p.accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "tr",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = p.onAccent,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                "terrace",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = p.text,
            )
            Text(
                "shell-tool · 终端",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                color = p.muted,
            )
        }
    }
}

/** 搜索框（终端细边框行）：抽屉里点击进入独立会话页 */
@Composable
internal fun SessionSearchBar(onClick: (() -> Unit)? = null) {
    val p = LocalTerminalPalette.current
    Box(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(AppRadii.terminal)
                .background(p.elevated)
                .border(1.dp, p.border, AppRadii.terminal)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(onClick = onClick)
                    } else Modifier
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Search,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = p.muted,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "搜索会话…",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = p.muted,
            )
        }
    }
}

@Composable
internal fun SessionListBody(
    sessions: List<ChatSession>,
    currentId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalTerminalPalette.current
    val groups = remember(sessions) {
        groupSessions(sessions.filter { it.messageCount > 0 })
    }

    if (groups.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "❯",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = p.faint,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "还没有历史会话",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = p.muted,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        groups.forEach { group ->
            item(key = "hdr_${group.label}") {
                Text(
                    group.label,
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = p.muted,
                )
            }
            items(group.sessions, key = { it.id }) { session ->
                SessionTile(
                    session = session,
                    active = session.id == currentId,
                    onClick = { onSelect(session.id) },
                )
            }
        }
    }
}

/** 底部设置入口：等宽「设置」+ ›，与终端侧栏统一 */
@Composable
internal fun SessionAccountRow(
    onSettings: () -> Unit,
    onAccountClick: (() -> Unit)? = null,
) {
    val p = LocalTerminalPalette.current
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.borderSoft))
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .clip(AppRadii.terminal)
                .clickable(onClick = onAccountClick ?: onSettings)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Settings,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = p.muted,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "设置",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = p.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Text(
                "›",
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                color = p.muted,
            )
        }
    }
}

/** 会话条目：终端列表行，选中 selected 圆角底，等宽标题 + muted 元信息 */
@Composable
private fun SessionTile(session: ChatSession, active: Boolean, onClick: () -> Unit) {
    val p = LocalTerminalPalette.current
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(
        when {
            active -> p.selected
            pressed -> p.hover
            else -> Color.Transparent
        },
        label = "sessionTile",
    )
    val title = if (session.title.isBlank()) "未命名对话" else session.title

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(AppRadii.terminalSmall)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null) {
                haptics(HapticsType.Light)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(
            title,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) p.accent else p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "${fmtSessionTime(session.createdAt)} · ${session.messageCount} 条消息",
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace,
            color = p.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ==================== 分组 ====================

private data class SessionGroup(val label: String, val sessions: List<ChatSession>)

private fun fmtSessionTime(ms: Long): String {
    val now = Calendar.getInstance()
    val d = Calendar.getInstance().also { it.timeInMillis = ms }
    return when {
        sameDay(now, d) -> "今天 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
        isYesterday(now, d) -> "昨天 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(ms))
    }
}

private fun sameDay(a: Calendar, b: Calendar) =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

private fun isYesterday(now: Calendar, d: Calendar): Boolean {
    val y = Calendar.getInstance().also { it.timeInMillis = now.timeInMillis - 86400000L }
    return sameDay(y, d)
}

private fun groupSessions(all: List<ChatSession>): List<SessionGroup> {
    val now = Calendar.getInstance()
    val weekStart = Calendar.getInstance().also {
        it.add(Calendar.DAY_OF_WEEK, it.firstDayOfWeek - it.get(Calendar.DAY_OF_WEEK))
        it.set(Calendar.HOUR_OF_DAY, 0); it.set(Calendar.MINUTE, 0)
        it.set(Calendar.SECOND, 0); it.set(Calendar.MILLISECOND, 0)
    }
    val today = mutableListOf<ChatSession>()
    val yesterday = mutableListOf<ChatSession>()
    val week = mutableListOf<ChatSession>()
    val earlier = mutableListOf<ChatSession>()
    for (session in all.sortedByDescending { it.createdAt }) {
        val c = Calendar.getInstance().also { it.timeInMillis = session.createdAt }
        when {
            sameDay(now, c) -> today.add(session)
            isYesterday(now, c) -> yesterday.add(session)
            c.timeInMillis >= weekStart.timeInMillis -> week.add(session)
            else -> earlier.add(session)
        }
    }
    val result = mutableListOf<SessionGroup>()
    if (today.isNotEmpty()) result.add(SessionGroup("今天", today))
    if (yesterday.isNotEmpty()) result.add(SessionGroup("昨天", yesterday))
    if (week.isNotEmpty()) result.add(SessionGroup("本周", week))
    if (earlier.isNotEmpty()) result.add(SessionGroup("更早", earlier))
    return result
}
