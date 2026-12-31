package com.terrace.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 终端风格色板（仅浅色）—— 对标 shell-tool（Rich 终端 TUI）视觉语言，
 * 与 android-agent 完全一致：
 *   白底 #FFFFFF / 页面底 #FAFAFA、描边 #E4E4E7、面板描边 #D4D4D8
 *   主强调 cyan-700 #0E7490；ok/warn/err/blue 对应语义色。
 * 应用固定浅色主题，不再提供深色色板。
 */

/** 终端语义色（通过 [LocalTerminalPalette] 读取） */
data class TerminalColors(
    val background: Color,
    val sidebar: Color,
    val elevated: Color,
    val hover: Color,
    val selected: Color,
    val border: Color,
    val borderSoft: Color,
    val panelBorder: Color,
    val text: Color,
    val textSecondary: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val ok: Color,
    val warn: Color,
    val err: Color,
    val blue: Color,
)

val LightTerminalColors = TerminalColors(
    background = Color(0xFFFAFAFA),
    sidebar = Color(0xFFFFFFFF),
    elevated = Color(0xFFFFFFFF),
    hover = Color(0xFFF4F4F5),
    selected = Color(0xFFEFEFF1),
    border = Color(0xFFE4E4E7),
    borderSoft = Color(0xFFEFEFF1),
    panelBorder = Color(0xFFD4D4D8),
    text = Color(0xFF18181B),
    textSecondary = Color(0xFF3F3F46),
    muted = Color(0xFF71717A),
    faint = Color(0xFFA1A1AA),
    accent = Color(0xFF0E7490),
    accentSoft = Color(0xFF0891B2),
    onAccent = Color(0xFFFFFFFF),
    // 语义色按白底 WCAG AA（≥4.5:1）取值：ok/warn 取 700 档，避免小字发虚
    ok = Color(0xFF15803D),
    warn = Color(0xFFA16207),
    err = Color(0xFFDC2626),
    blue = Color(0xFF1D4ED8),
)

/** 默认浅色色板 */
val LocalTerminalPalette = staticCompositionLocalOf { LightTerminalColors }

/** 用户气泡：accent 稀释到白底（≈8%）的浅青底 + 同色系描边，与终端强调色保持一致 */
val UserBubbleBg = Color(0xFFE8F3F5)
val UserBubbleBorder = Color(0xFFD2E5E9)

/** 兼容旧调用：返回当前终端色板（固定浅色） */
@Composable
fun appPalette(): TerminalColors = LocalTerminalPalette.current
