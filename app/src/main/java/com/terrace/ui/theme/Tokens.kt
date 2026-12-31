package com.terrace.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * 设计令牌 — 终端风格：圆角收小到 6/10/12dp、面板一律 1dp 描边无阴影，
 * 间距与动效时长沿用同一套数值。
 */
object AppRadii {
    /** 工具调用圆角面板（Rich box.ROUNDED 的移动端映射） */
    val panel = RoundedCornerShape(12.dp)
    /** 输入框 / 状态块 / 设置分组等终端容器 */
    val terminal = RoundedCornerShape(10.dp)
    /** 终端内联小元素（提示符、标签、会话行） */
    val terminalSmall = RoundedCornerShape(6.dp)
    val tile = RoundedCornerShape(8.dp)
    val capsule = RoundedCornerShape(28.dp)

    // ---- 兼容别名：全部收敛到终端圆角 ----
    val card = panel
    val group = terminal
    val toolResult = panel
    val sessionRow = terminalSmall
    val field = terminal
    val button = terminal
    val input = terminal
    val search = terminal
    val drawer = RoundedCornerShape(0.dp)
    val appIcon = tile
    val welcomeLogo = RoundedCornerShape(14.dp)

    val userBubble = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomEnd = 6.dp,
        bottomStart = 18.dp,
    )
}

object AppSpacing {
    val pageHorizontal = 16.dp
    val messageGap = 14.dp
    val listTop = 10.dp
    val listBottom = 4.dp
    val drawerWidthFraction = 0.8f
}

object AppElevation {
    val soft = 0.dp
    val drawer = 12.dp
}

object AppMotion {
    const val drawerMs = 280
    const val fastMs = 180
    const val messageMs = 360
    const val settingsMs = 240

    /** cubic-bezier(.22,.61,.36,1) */
    val ease = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f)
}
