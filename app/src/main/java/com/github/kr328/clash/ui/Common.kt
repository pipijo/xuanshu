package com.github.kr328.clash.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// 玄枢 XuanShu v4: deep indigo + teal UI, mihomo core underneath.

@Composable
fun MihomoTheme(
    darkMode: com.github.kr328.clash.design.model.DarkMode =
        com.github.kr328.clash.design.model.DarkMode.Auto,
    content: @Composable () -> Unit,
) {
    val dark = when (darkMode) {
        com.github.kr328.clash.design.model.DarkMode.Auto -> isSystemInDarkTheme()
        com.github.kr328.clash.design.model.DarkMode.ForceLight -> false
        com.github.kr328.clash.design.model.DarkMode.ForceDark -> true
    }
    // v4.9 iOS 液态玻璃强化：surface 系透明度大幅提高（alpha 0.18–0.58），
    // 鲜艳彩色光晕明显透过卡片/弹层/对话框，一眼看出是玻璃；
    // 背景彩色光晕透过玻璃；文字色不变保对比度。
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFF2DD4BF),
        onPrimary = Color(0xFF03211C),
        primaryContainer = Color(0xFF0E3A3F),
        onPrimaryContainer = Color(0xFF99F6E4),
        secondary = Color(0xFF818CF8),
        onSecondary = Color(0xFF171233),
        secondaryContainer = Color(0xFF2A2766),
        onSecondaryContainer = Color(0xFFE0E7FF),
        tertiary = Color(0xFF38BDF8),
        background = Color(0xFF070B18),
        onBackground = Color(0xFFE6ECF8),
        surface = Color(0xFF1B2A57).copy(alpha = 0.38f),
        onSurface = Color(0xFFE6ECF8),
        surfaceVariant = Color(0xFF2A3F7C).copy(alpha = 0.30f),
        onSurfaceVariant = Color(0xFF9FB0D0),
        surfaceContainerLowest = Color(0xFF16265C).copy(alpha = 0.18f),
        surfaceContainerLow = Color(0xFF223468).copy(alpha = 0.22f),
        surfaceContainer = Color(0xFF2A3F7C).copy(alpha = 0.28f),
        surfaceContainerHigh = Color(0xFF223468).copy(alpha = 0.42f),
        surfaceContainerHighest = Color(0xFF354D94).copy(alpha = 0.45f),
        outline = Color(0xFF5E71A8),
        outlineVariant = Color(0xFF2A3A68),
        error = Color(0xFFFCA5A5),
    ) else lightColorScheme(
        primary = Color(0xFF2563EB),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDBEAFE),
        onPrimaryContainer = Color(0xFF172554),
        secondary = Color(0xFF0D9488),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFCCFBF1),
        onSecondaryContainer = Color(0xFF04211D),
        tertiary = Color(0xFF7C3AED),
        background = Color(0xFFE3ECFF),
        onBackground = Color(0xFF0F1B33),
        surface = Color.White.copy(alpha = 0.35f),
        onSurface = Color(0xFF0F1B33),
        surfaceVariant = Color.White.copy(alpha = 0.30f),
        onSurfaceVariant = Color(0xFF52658C),
        surfaceContainerLowest = Color.White.copy(alpha = 0.22f),
        surfaceContainerLow = Color.White.copy(alpha = 0.28f),
        surfaceContainer = Color.White.copy(alpha = 0.36f),
        surfaceContainerHigh = Color.White.copy(alpha = 0.52f),
        surfaceContainerHighest = Color.White.copy(alpha = 0.58f),
        outline = Color(0xFF8CA3C7),
        outlineVariant = Color(0xFFD3E0F2),
        error = Color(0xFFB91C1C),
    )
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(10.dp),
                small = RoundedCornerShape(16.dp),
                medium = RoundedCornerShape(22.dp),
                large = RoundedCornerShape(28.dp),
                extraLarge = RoundedCornerShape(32.dp),
            ),
            typography = Typography(
                headlineMedium = TextStyle(
                    fontSize = 28.sp, fontWeight = FontWeight.Bold,
                ),
                titleLarge = TextStyle(
                    fontSize = 22.sp, fontWeight = FontWeight.Bold,
                ),
                titleMedium = TextStyle(
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                ),
                titleSmall = TextStyle(
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                ),
            ),
            content = content,
        )
    }
}


/** 当前是否深色（主题内提供，玻璃/渐变等视觉层据此取色）。 */
val LocalDarkTheme = compositionLocalOf { false }

/** 强调渐变：青绿 → 蓝 → 紫（选中药丸、主按钮、速度数字等）。 */
val AccentGradient = Brush.horizontalGradient(
    listOf(Color(0xFF2DD4BF), Color(0xFF38BDF8), Color(0xFF818CF8))
)

/** 页面背景渐变：深色深空微光，浅色清爽浅蓝灰。 */
@Composable
fun appBackgroundBrush(): Brush =
    if (LocalDarkTheme.current) Brush.linearGradient(
        listOf(Color(0xFF06324A), Color(0xFF0B1E4B), Color(0xFF2A0A4A), Color(0xFF3D0A3A))
    ) else Brush.linearGradient(
        listOf(Color(0xFFB8F1E4), Color(0xFFC7DEFF), Color(0xFFE3D4FF), Color(0xFFFFD6EC))
    )

/**
 * 液态玻璃边缘高光描边（v4.8）：顶部亮、底部淡的渐变描边，
 * 模拟 iOS Liquid Glass 边缘折射高光。
 */
@Composable
fun glassBorder(): BorderStroke = BorderStroke(
    1.5.dp,
    if (LocalDarkTheme.current) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.90f),
                Color(0xFF7DD3FC).copy(alpha = 0.45f),
                Color.White.copy(alpha = 0.18f),
                Color(0xFFC4B5FD).copy(alpha = 0.40f),
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 1f),
                Color.White.copy(alpha = 0.85f),
                Color(0xFF93C5FD).copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.90f),
            )
        )
    },
)

/** 玻璃面背景刷：上亮下透的白色渐变，叠在半透明 surface 上出折射感。 */
@Composable
fun glassBrush(alphaScale: Float = 1f): Brush =
    if (LocalDarkTheme.current) Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.26f * alphaScale),
            Color.White.copy(alpha = 0.10f * alphaScale),
            Color.White.copy(alpha = 0.04f * alphaScale),
        )
    ) else Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.45f * alphaScale),
            Color.White.copy(alpha = 0.28f * alphaScale),
            Color.White.copy(alpha = 0.26f * alphaScale),
        )
    )


/**
 * 液态玻璃下拉菜单（v4.11）：半透明玻璃面 + 高光描边 + 大圆角，
 * 替代默认 Material 菜单的实心方块样式，与全 App 玻璃 UI 统一。
 * DropdownMenu 自带从锚点展开的淡入缩放动画。
 */
@Composable
fun GlassMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalDarkTheme.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier
            .shadow(
                24.dp, RoundedCornerShape(24.dp),
                ambientColor = Color(0xFF2563EB).copy(alpha = 0.35f),
                spotColor = Color(0xFF7C3AED).copy(alpha = 0.35f),
            )
            .clip(RoundedCornerShape(24.dp))
            .background(glassBrush(1.4f))
            .border(glassBorder(), RoundedCornerShape(24.dp))
            .padding(vertical = 6.dp),
        shape = RoundedCornerShape(24.dp),
        containerColor = if (dark) Color(0xFF1B2A57).copy(alpha = 0.55f)
            else Color.White.copy(alpha = 0.62f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        content = content,
    )
}

@Composable
fun GlassMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    DropdownMenuItem(
        text = text,
        onClick = onClick,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
        colors = MenuDefaults.itemColors(
            textColor = MaterialTheme.colorScheme.onSurface,
            leadingIconColor = MaterialTheme.colorScheme.primary,
            trailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = Modifier.padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(16.dp)),
    )
}

/** 玻璃圆形图标按钮（v4.11）：三点等入口与液态玻璃 UI 统一。 */
@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    contentDescription: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    iconModifier: Modifier = Modifier,
) {
    Box(
        Modifier.size(44.dp)
            .shadow(
                10.dp, CircleShape,
                ambientColor = Color(0xFF2563EB).copy(alpha = 0.30f),
                spotColor = Color(0xFF7C3AED).copy(alpha = 0.30f),
            )
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .background(glassBrush())
            .border(glassBorder(), CircleShape)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = contentDescription,
            modifier = Modifier.size(22.dp).then(iconModifier),
            tint = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
    }
}

/**
 * v4.12 全 App 玻璃化配色助手：开关/复选/滑杆/输入框/对话框/按钮/
 * 分段控件/进度条等默认 Material 组件统一半透明玻璃 + 渐变强调色，
 * 不再留实心生硬样式（日志「最新」、状态条停止按钮等同理）。
 */
@Composable
fun glassDialogColor(): Color =
    if (LocalDarkTheme.current) Color(0xFF1B2A57).copy(alpha = 0.72f)
    else Color.White.copy(alpha = 0.78f)

@Composable
fun glassSwitchColors() = androidx.compose.material3.SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = Color(0xFF0EA5B7).copy(alpha = 0.85f),
    checkedBorderColor = Color.White.copy(alpha = 0.65f),
    uncheckedThumbColor = Color.White.copy(alpha = 0.92f),
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        .copy(alpha = 0.45f),
    uncheckedBorderColor = Color.White.copy(alpha = 0.45f),
)

@Composable
fun glassCheckboxColors() = androidx.compose.material3.CheckboxDefaults.colors(
    checkedColor = Color(0xFF0EA5B7).copy(alpha = 0.90f),
    checkmarkColor = Color.White,
    uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
)

@Composable
fun glassSliderColors() = androidx.compose.material3.SliderDefaults.colors(
    thumbColor = Color.White,
    activeTrackColor = Color(0xFF0EA5B7).copy(alpha = 0.90f),
    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        .copy(alpha = 0.50f),
    activeTickColor = Color.White.copy(alpha = 0.80f),
    inactiveTickColor = Color.White.copy(alpha = 0.45f),
)

@Composable
fun glassTextFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        .copy(alpha = 0.55f),
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
        .copy(alpha = 0.42f),
    focusedBorderColor = Color(0xFF38BDF8).copy(alpha = 0.85f),
    unfocusedBorderColor = Color.White.copy(alpha = 0.50f),
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    cursorColor = MaterialTheme.colorScheme.primary,
)

@Composable
fun glassButtonColors() = androidx.compose.material3.ButtonDefaults.buttonColors(
    containerColor = Color(0xFF0EA5B7).copy(alpha = 0.88f),
    contentColor = Color.White,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
        .copy(alpha = 0.45f),
    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun glassTextButtonColors() = androidx.compose.material3.ButtonDefaults.textButtonColors(
    contentColor = MaterialTheme.colorScheme.primary,
)

@Composable
fun glassSegmentedColors() =
    androidx.compose.material3.SegmentedButtonDefaults.colors(
        activeContainerColor = Color(0xFF0EA5B7).copy(alpha = 0.82f),
        activeContentColor = Color.White,
        activeBorderColor = Color.White.copy(alpha = 0.55f),
        inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainer
            .copy(alpha = 0.35f),
        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        inactiveBorderColor = Color.White.copy(alpha = 0.40f),
    )

/**
 * 全屏液态玻璃背景（v4.9）：鲜艳网格渐变底 + 五团大面积高饱和光晕（青绿/蓝/紫/粉/青），
 * 光晕用 Modifier.blur 真模糊（API 31+ RenderEffect，低版本自动无模糊降级），
 * 让半透明玻璃卡片/底栏/弹层有彩色内容可透。光晕是静态层，
 * 不随列表滚动重绘，控制 HyperOS 上大面积模糊的掉帧风险；
 * 列表项本身只用半透明+高光模拟玻璃，不做逐项 backdrop 模糊。
 */
@Composable
fun GlassBackdrop() {
    val dark = LocalDarkTheme.current
    Box(
        Modifier
            .fillMaxSize()
            .background(appBackgroundBrush())
    ) {
        val orbs = if (dark) listOf(
            Color(0xFF14B8A6) to 0.95f,
            Color(0xFF2563EB) to 0.95f,
            Color(0xFF9333EA) to 0.90f,
            Color(0xFFDB2777) to 0.75f,
            Color(0xFF0891B2) to 0.80f,
        ) else listOf(
            Color(0xFF2DD4BF) to 0.95f,
            Color(0xFF60A5FA) to 0.95f,
            Color(0xFFA78BFA) to 0.90f,
            Color(0xFFF472B6) to 0.80f,
            Color(0xFF22D3EE) to 0.85f,
        )
        // 左上青绿、右上蓝、右下紫、左下粉、中央青：大面积高饱和，
        // 玻璃卡片压上去能明显透出彩色（v4.9 强化，旧版太淡看不出玻璃）
        val positions = listOf(
            Alignment.TopStart,
            Alignment.TopEnd,
            Alignment.BottomEnd,
            Alignment.BottomStart,
            Alignment.Center,
        )
        val sizes = listOf(520.dp, 480.dp, 520.dp, 440.dp, 380.dp)
        orbs.forEachIndexed { i, (color, alpha) ->
            Box(
                Modifier
                    .align(positions[i])
                    .size(sizes[i])
                    .blur(64.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(color.copy(alpha = alpha), Color.Transparent)
                        ),
                        CircleShape,
                    )
            )
        }
    }
}

enum class DashItem(val key: String, val label: String) {
    Profile("profile", "配置"),
    Remaining("remaining", "剩余流量"),
    Upload("upload", "代理上传"),
    Download("download", "代理下载"),
    ClashMode("clash_mode", "模式"),
    Connections("connections", "连接"),
    Debug("debug", "调试"),
}

/** 首页组件三档尺寸：小=半宽矮，中=半宽高，大=全宽高。 */
enum class DashSize(val key: String, val label: String, val span: Int, val heightDp: Int) {
    Small("small", "小", 1, 152),
    Medium("medium", "中", 1, 216),
    Large("large", "大", 2, 216);

    fun next(): DashSize = entries[(ordinal + 1) % entries.size]
}

fun defaultDashSize(item: DashItem): DashSize = when (item) {
    DashItem.Profile, DashItem.Remaining, DashItem.ClashMode ->
        DashSize.Large
    else -> DashSize.Small
}

/**
 * 首页组件布局：网格跨度半宽(1)/全宽(2) + 格内宽度比例 + 连续高度 dp。
 * v4.2 起宽度可在半宽到全宽之间连续拉：span 决定占几列，
 * widthFraction 决定在所占列宽里实际占多少（右边缘拖动实时改）。
 */
data class DashLayout(val span: Int, val heightDp: Int, val widthFraction: Float = 1f) {
    val wide: Boolean get() = span >= 2
    val compact: Boolean get() = heightDp < 170
    /** 占整行宽度的比例（0.325–1.0）。 */
    val rowFraction: Float get() = span / 2f * widthFraction
}

const val DASH_MIN_HEIGHT_DP = 72
const val DASH_MAX_HEIGHT_DP = 320

fun clampDashHeight(heightDp: Int): Int =
    heightDp.coerceIn(DASH_MIN_HEIGHT_DP, DASH_MAX_HEIGHT_DP)

/** 组件框实际高度下限（字体调到最小时防内容挤没）。 */
const val DASH_MIN_SCALED_HEIGHT_DP = 56

/**
 * 组件框实际高度 = 保存的基准高度 × 字体倍率（v4.4）：
 * 字体调小框变矮、调大框变高，宽度不变；调字体不改保存布局，
 * 调回 100% 恢复原高。下限 56dp 防内容挤没。
 */
fun scaledDashHeight(baseHeightDp: Int, fontScale: Float): Int =
    kotlin.math.round(baseHeightDp * clampFontScale(fontScale)).toInt()
        .coerceAtLeast(DASH_MIN_SCALED_HEIGHT_DP)

/** 编辑拖高时手指移动的实际 dp 换算回基准高度增量（与字体倍率叠加不打架）。 */
fun dashHeightBaseDelta(actualDeltaDp: Int, fontScale: Float): Int =
    kotlin.math.round(actualDeltaDp / clampFontScale(fontScale)).toInt()

fun clampDashSpan(span: Int): Int = if (span >= 2) 2 else 1

/** 格内宽度比例钳制：半宽格内至少 65%，全宽格内至少 52%（约半行）。 */
fun clampDashWidthFraction(span: Int, fraction: Float): Float =
    if (span >= 2) fraction.coerceIn(0.52f, 1f) else fraction.coerceIn(0.65f, 1f)

/**
 * 按占整行的目标比例吸附到网格：<=52% 占半宽列，>52% 占全宽列，
 * 列内比例连续，拖右边缘时宽度顺滑变化、跨过半行自动换列并让位。
 */
fun snapDashWidth(rowFraction: Float): Pair<Int, Float> {
    val row = rowFraction.coerceIn(0.325f, 1f)
    return if (row <= 0.52f) 1 to clampDashWidthFraction(1, row * 2f)
    else 2 to clampDashWidthFraction(2, row)
}

/** 字号随组件大小缩放：面积越大字越大，钳制 0.78–1.30 保可读。 */
fun dashFontScale(layout: DashLayout): Float {
    val area = (layout.heightDp / 180f) * (layout.rowFraction / 0.5f)
    return kotlin.math.sqrt(area).coerceIn(0.78f, 1.30f)
}

/** 旧三档尺寸迁移为新布局：小=半宽152，中=半宽216，大=全宽216。 */
fun migrateDashLayout(size: DashSize): DashLayout =
    DashLayout(span = size.span, heightDp = clampDashHeight(size.heightDp))

/** 新布局写回旧三档键（降级兼容）：全宽=大，半宽按高度分小/中。 */
fun nearestDashSize(layout: DashLayout): DashSize = when {
    layout.wide -> DashSize.Large
    layout.heightDp >= 190 -> DashSize.Medium
    else -> DashSize.Small
}

fun steppedDashHeight(heightDp: Int, deltaDp: Int): Int =
    clampDashHeight(heightDp + deltaDp)

/** 订阅流量信息（subscription-userinfo 响应头），字节与到期秒级时间戳。 */
data class SubscriptionInfo(
    val upload: Long,
    val download: Long,
    val total: Long,
    val expireSec: Long,
    val fetchedAt: Long,
) {
    val used: Long get() = upload + download
    val remaining: Long get() = if (total > 0) (total - used).coerceAtLeast(0) else 0
    val hasTotal: Boolean get() = total > 0
    /** expire 缺失或为 0 = 无限期限（用户规则）。 */
    val unlimited: Boolean get() = expireSec <= 0
    fun expired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expireSec > 0 && nowMs / 1000 > expireSec
}

/**
 * 解析 subscription-userinfo 头，如
 * "upload=1024; download=2048; total=10737418240; expire=1735689600"。
 * 无头/空/无任何流量字段时返回 null（界面显示「配置未提供流量信息」）。
 */
fun parseSubscriptionUserInfo(header: String?, fetchedAt: Long): SubscriptionInfo? {
    if (header.isNullOrBlank()) return null
    var upload: Long? = null
    var download: Long? = null
    var total: Long? = null
    var expire = 0L
    header.split(';').forEach { part ->
        val kv = part.split('=', limit = 2)
        if (kv.size != 2) return@forEach
        val value = kv[1].trim().toLongOrNull() ?: return@forEach
        when (kv[0].trim().lowercase()) {
            "upload" -> upload = value
            "download" -> download = value
            "total" -> total = value
            "expire" -> expire = value
        }
    }
    if (upload == null && download == null && total == null) return null
    return SubscriptionInfo(
        upload = (upload ?: 0).coerceAtLeast(0),
        download = (download ?: 0).coerceAtLeast(0),
        total = (total ?: 0).coerceAtLeast(0),
        expireSec = expire.coerceAtLeast(0),
        fetchedAt = fetchedAt,
    )
}

data class RemoteMeta(
    val url: String,
    val autoUpdate: Boolean,
    val intervalMinutes: Int,
    val lastUpdatedAt: Long,
)

/**
 * 解析保存的首页组件顺序：未知 key（包括 v4.4 已移除的 app_traffic/system_proxy）直接丢弃，
 * 其余组件顺序保留；缺失的组件按默认顺序补到末尾（剩余流量补到配置之后）。
 */
fun resolveDashOrder(savedKeys: List<String>): List<DashItem> {
    val saved = savedKeys.mapNotNull { k ->
        DashItem.entries.firstOrNull { it.key == k }
    }.distinct()
    if (saved.isEmpty()) return DashItem.entries
    val result = saved.toMutableList()
    // v4 新增「剩余流量」：旧布局无此项时插到配置之后，其余旧顺序保留
    if (DashItem.Remaining !in result) {
        val idx = result.indexOf(DashItem.Profile)
        result.add(if (idx >= 0) idx + 1 else 0, DashItem.Remaining)
    }
    DashItem.entries.filter { it !in result }.forEach { result.add(it) }
    return result
}

class UiPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("mihomo_box_v3", Context.MODE_PRIVATE)

    fun dashOrder(): List<DashItem> =
        resolveDashOrder(prefs.getString("dash_order", null)?.split(",").orEmpty())

    fun dashSize(item: DashItem): DashSize {
        val key = prefs.getString("dash_size_${item.key}", null)
        return DashSize.entries.firstOrNull { it.key == key } ?: defaultDashSize(item)
    }

    fun setDashSize(item: DashItem, size: DashSize) {
        prefs.edit().putString("dash_size_${item.key}", size.key).apply()
    }

    /** v4.1 布局：新键优先；无新键时由旧三档尺寸迁移（不丢旧选择）。 */
    fun dashLayout(item: DashItem): DashLayout {
        val span = prefs.getInt("dash_span_${item.key}", -1)
        val height = prefs.getInt("dash_height_${item.key}", -1)
        val width = prefs.getFloat("dash_width_${item.key}", -1f)
        if (span < 0 && height < 0 && width < 0) return migrateDashLayout(dashSize(item))
        val migrated = migrateDashLayout(dashSize(item))
        val finalSpan = clampDashSpan(if (span < 0) migrated.span else span)
        return DashLayout(
            span = finalSpan,
            heightDp = clampDashHeight(if (height < 0) migrated.heightDp else height),
            // 旧布局无宽度键 = 占满所占列宽（半宽/全宽原样迁移）
            widthFraction = clampDashWidthFraction(finalSpan, if (width < 0) 1f else width),
        )
    }

    fun setDashLayout(item: DashItem, layout: DashLayout) {
        val span = clampDashSpan(layout.span)
        val normalized = DashLayout(
            span = span,
            heightDp = clampDashHeight(layout.heightDp),
            widthFraction = clampDashWidthFraction(span, layout.widthFraction),
        )
        prefs.edit()
            .putInt("dash_span_${item.key}", normalized.span)
            .putInt("dash_height_${item.key}", normalized.heightDp)
            .putFloat("dash_width_${item.key}", normalized.widthFraction)
            // 同步旧三档键，降级回 v4.0 时尺寸接近
            .putString("dash_size_${item.key}", nearestDashSize(normalized).key)
            .apply()
    }

    fun setDashOrder(items: List<DashItem>) {
        prefs.edit().putString("dash_order", items.joinToString(",") { it.key }).apply()
    }

    fun dashEnabled(item: DashItem): Boolean =
        if (item == DashItem.Profile) true
        else prefs.getBoolean("dash_enabled_${item.key}", true)

    fun setDashEnabled(item: DashItem, enabled: Boolean) {
        prefs.edit().putBoolean("dash_enabled_${item.key}", enabled).apply()
    }

    fun resetDash() {
        val e = prefs.edit()
        e.remove("dash_order")
        DashItem.entries.forEach {
            e.remove("dash_enabled_${it.key}")
            e.remove("dash_size_${it.key}")
            e.remove("dash_span_${it.key}")
            e.remove("dash_height_${it.key}")
            e.remove("dash_width_${it.key}")
        }
        e.apply()
    }

    fun profileIcon(uuid: UUID): String = prefs.getString("profile_icon_$uuid", "默认") ?: "默认"

    fun setProfileIcon(uuid: UUID, icon: String) {
        prefs.edit().putString("profile_icon_$uuid", icon).apply()
    }

    fun remoteMeta(uuid: UUID): RemoteMeta? {
        val raw = prefs.getString("remote_meta_$uuid", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            RemoteMeta(
                o.optString("url"),
                o.optBoolean("auto", true),
                o.optInt("interval", 60),
                o.optLong("updated", 0),
            )
        }.getOrNull()
    }

    fun setRemoteMeta(uuid: UUID, meta: RemoteMeta?) {
        val e = prefs.edit()
        if (meta == null) {
            e.remove("remote_meta_$uuid")
        } else {
            e.putString(
                "remote_meta_$uuid",
                JSONObject()
                    .put("url", meta.url)
                    .put("auto", meta.autoUpdate)
                    .put("interval", meta.intervalMinutes)
                    .put("updated", meta.lastUpdatedAt)
                    .toString()
            )
        }
        e.apply()
    }

    fun allRemoteMetas(): Map<UUID, RemoteMeta> =
        prefs.all.keys.filter { it.startsWith("remote_meta_") }.mapNotNull { k ->
            val uuid = runCatching { UUID.fromString(k.removePrefix("remote_meta_")) }.getOrNull()
            val meta = uuid?.let { remoteMeta(it) }
            if (uuid != null && meta != null) uuid to meta else null
        }.toMap()

    fun subscriptionInfo(uuid: UUID): SubscriptionInfo? {
        val raw = prefs.getString("sub_info_$uuid", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            SubscriptionInfo(
                o.optLong("upload"), o.optLong("download"), o.optLong("total"),
                o.optLong("expire"), o.optLong("fetched"),
            )
        }.getOrNull()
    }

    fun setSubscriptionInfo(uuid: UUID, info: SubscriptionInfo?) {
        val e = prefs.edit()
        if (info == null) {
            e.remove("sub_info_$uuid")
        } else {
            e.putString(
                "sub_info_$uuid",
                JSONObject()
                    .put("upload", info.upload).put("download", info.download)
                    .put("total", info.total).put("expire", info.expireSec)
                    .put("fetched", info.fetchedAt).toString()
            )
        }
        e.apply()
    }

    fun trafficCheckedAt(uuid: UUID): Long = prefs.getLong("sub_checked_$uuid", 0)

    fun setTrafficCheckedAt(uuid: UUID, timeMs: Long) {
        prefs.edit().putLong("sub_checked_$uuid", timeMs).apply()
    }

    var powerReportEnabled: Boolean
        get() = prefs.getBoolean("power_report_enabled", false)
        set(v) = prefs.edit().putBoolean("power_report_enabled", v).apply()

    var startedAt: Long
        get() = prefs.getLong("started_at", 0)
        set(v) = prefs.edit().putLong("started_at", v).apply()

    /** 全 App 字体缩放（v4.4）：0.85–1.30，默认 1.0 不改变现有观感。 */
    var fontScale: Float
        get() = clampFontScale(prefs.getFloat("font_scale", 1f))
        set(v) = prefs.edit().putFloat("font_scale", clampFontScale(v)).apply()

    /** 流量/到期提醒设置（v4.4）。 */
    var reminderSettings: ReminderSettings
        get() = ReminderSettings(
            enabled = prefs.getBoolean("reminder_enabled", true),
            lowTrafficGb = prefs.getInt("reminder_low_gb", 10),
            lowTrafficPercent = prefs.getInt("reminder_low_percent", 10),
            expireDays = prefs.getInt("reminder_expire_days", 3),
        )
        set(v) = prefs.edit()
            .putBoolean("reminder_enabled", v.enabled)
            .putInt("reminder_low_gb", v.lowTrafficGb)
            .putInt("reminder_low_percent", v.lowTrafficPercent)
            .putInt("reminder_expire_days", v.expireDays)
            .apply()

    /** 已发送提醒的防骚扰键集合（同配置同阈值每天最多一次）。 */
    fun reminderSentKeys(): Set<String> =
        prefs.getStringSet("reminder_sent_keys", emptySet())?.toSet() ?: emptySet()

    fun markReminderSent(key: String) {
        // 只保留近几天的键，避免无限增长（键尾是 yyyyMMdd）
        val today = key.substringAfterLast('|')
        val kept = reminderSentKeys().filter {
            it.substringAfterLast('|') >= today
        }.toSet() + key
        prefs.edit().putStringSet("reminder_sent_keys", kept).apply()
    }

    /** 打开应用自动开启代理（v4.2，默认开）：冷启动有配置且未运行时自动启动。 */
    var autoStartOnLaunch: Boolean
        get() = prefs.getBoolean("auto_start_on_launch", true)
        set(v) = prefs.edit().putBoolean("auto_start_on_launch", v).apply()

    /** 组弹层展开的组名集合（v4.2）：关弹层/杀 App 重开都保留。 */
    fun expandedGroups(): Set<String> {
        val raw = prefs.getString("expanded_groups", null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotEmpty() } }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun setExpandedGroups(groups: Set<String>) {
        prefs.edit().putString("expanded_groups", JSONArray(groups.toList()).toString()).apply()
    }

    /** 节点下载测速结果（v4.5，按配置+组+节点持久化）。 */
    fun downloadSpeeds(): List<StoredDownloadSpeed> =
        parseDownloadSpeeds(prefs.getString("download_speeds", null))

    fun saveDownloadSpeed(entry: StoredDownloadSpeed) {
        val merged = mergeDownloadSpeed(
            downloadSpeeds(), entry, System.currentTimeMillis()
        )
        prefs.edit()
            .putString("download_speeds", serializeDownloadSpeeds(merged))
            .apply()
    }
}

/** 恢复展开状态时只保留当前配置里还存在的组名（切配置后失效组名自动忽略）。 */
fun restoreExpandedGroups(saved: Set<String>, existingGroupNames: Collection<String>): Set<String> =
    saved.intersect(existingGroupNames.toSet())

/**
 * 冷启动是否自动开启代理：开关开、有已导入的选中配置、未在运行、
 * 本次冷启动还没尝试过，四者齐了才自动开（失败不循环重试）。
 */
fun shouldAutoStart(
    enabled: Boolean,
    hasActiveImportedProfile: Boolean,
    running: Boolean,
    alreadyAttempted: Boolean,
): Boolean = enabled && hasActiveImportedProfile && !running && !alreadyAttempted

data class ConnInfo(
    val id: String,
    val network: String,
    val type: String,
    val host: String,
    val dstIp: String,
    val dstPort: Int,
    val process: String,
    val upload: Long,
    val download: Long,
    val start: Long,
    val chains: List<String>,
    val rule: String,
) {
    val target: String get() = (host.ifEmpty { dstIp }) + ":" + dstPort
    val inbound: String get() = type.ifEmpty { "tun" }.lowercase()
}

fun parseConnections(json: String): List<ConnInfo> = runCatching {
    val arr = JSONArray(json)
    (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val chains = o.optJSONArray("chains")?.let { c ->
            (0 until c.length()).map { c.optString(it) }
        } ?: emptyList()
        ConnInfo(
            id = o.optString("id"),
            network = o.optString("network"),
            type = o.optString("type"),
            host = o.optString("host"),
            dstIp = o.optString("dstIp"),
            dstPort = o.optInt("dstPort"),
            process = o.optString("process"),
            upload = o.optLong("upload"),
            download = o.optLong("download"),
            start = o.optLong("start"),
            chains = chains,
            rule = o.optString("rule"),
        )
    }
}.getOrDefault(emptyList())

/**
 * 核心打包流量解包：高 32 位上传、低 32 位下载；
 * 每半字高 2 位是缩放档位，低 30 位是「值×100÷1024^档位」
 * （原生 down_scale_traffic 先乘 100 保两位小数），
 * 还原必须除以 100——旧版漏除，速度/累计放大 100 倍
 * （实际几 MB/s 显示一百多 MB/s 的根因，v4.4 修复）。
 * 首页/通知现已改用连接差分，此函数仅保留作兼容。
 */
fun trafficBytes(packed: Long, upload: Boolean): Long {
    val v = if (upload) packed ushr 32 else packed and 0xFFFFFFFFL
    val type = (v ushr 30) and 0x3
    val data = v and 0x3FFFFFFFL
    return when (type) {
        0L -> data
        1L -> data * 1024 / 100
        2L -> data * 1024 * 1024 / 100
        else -> data * 1024 * 1024 * 1024 / 100
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = bytes.toDouble()
    var i = -1
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return if (v >= 100) "%.0f %s".format(v, units[i]) else "%.1f %s".format(v, units[i])
}

fun formatSpeed(bytesPerSec: Long): String = formatBytes(bytesPerSec) + "/s"

fun formatRelative(timeMs: Long): String {
    if (timeMs <= 0) return "从未"
    val diff = System.currentTimeMillis() - timeMs
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000} 分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000} 小时前"
        else -> "${diff / 86_400_000} 天前"
    }
}

fun formatElapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun groupTypeLabel(type: String): String = when (type.lowercase()) {
    "select", "selector" -> "Selector"
    "urltest", "url-test", "fallback", "loadbalance", "load-balance" ->
        if (type.lowercase().startsWith("url")) "URLTest" else type.replaceFirstChar { it.uppercase() }
    else -> type.replaceFirstChar { it.uppercase() }
}

fun nodeTypeLabel(type: String, name: String): String = when {
    name.equals("DIRECT", true) || type.equals("direct", true) -> "Direct"
    name.equals("REJECT", true) || name.equals("REJECT-DROP", true) ||
        type.equals("reject", true) -> "Block"
    else -> type.uppercase()
}

/** 日志级别着色（仿 sing-box）：INFO 蓝、DEBUG 灰、TRACE 紫、WARN 橙、ERROR 红。 */
fun logLevelColor(level: String, dark: Boolean): Color = when (level.uppercase()) {
    "INFO" -> if (dark) Color(0xFF64B5F6) else Color(0xFF1565C0)
    "DEBUG" -> if (dark) Color(0xFFB0BEC5) else Color(0xFF616161)
    "TRACE" -> if (dark) Color(0xFFCE93D8) else Color(0xFF7B1FA2)
    "WARN", "WARNING" -> if (dark) Color(0xFFFFB74D) else Color(0xFFE65100)
    "ERROR" -> if (dark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    else -> if (dark) Color(0xFFB0BEC5) else Color(0xFF616161)
}

/** 配置图标目录（Material 图标子集，存图标名）。 */
val ProfileIconCatalog: List<Pair<String, androidx.compose.ui.graphics.vector.ImageVector>> =
    listOf(
        "description" to Icons.Default.Description,
        "dashboard" to Icons.Default.Dashboard,
        "home" to Icons.Default.Home,
        "public" to Icons.Default.Public,
        "rocket_launch" to Icons.Default.RocketLaunch,
        "shield" to Icons.Default.Shield,
        "bolt" to Icons.Default.Bolt,
        "wifi" to Icons.Default.Wifi,
        "vpn_key" to Icons.Default.VpnKey,
        "lock" to Icons.Default.Lock,
        "star" to Icons.Default.Star,
        "favorite" to Icons.Default.Favorite,
        "work" to Icons.Default.Work,
        "school" to Icons.Default.School,
        "sports_esports" to Icons.Default.SportsEsports,
        "movie" to Icons.Default.Movie,
        "music_note" to Icons.Default.MusicNote,
        "smart_toy" to Icons.Default.SmartToy,
        "flight" to Icons.Default.Flight,
        "language" to Icons.Default.Language,
        "cloud" to Icons.Default.Cloud,
        "dns" to Icons.Default.Dns,
        "router" to Icons.Default.Router,
        "settings" to Icons.Default.Settings,
        "build" to Icons.Default.Build,
        "code" to Icons.Default.Code,
        "terminal" to Icons.Default.Terminal,
        "phone_android" to Icons.Default.PhoneAndroid,
        "computer" to Icons.Default.Computer,
        "tv" to Icons.Default.Tv,
        "chat" to Icons.Default.Chat,
        "mail" to Icons.Default.Mail,
        "shopping_cart" to Icons.Default.ShoppingCart,
        "account_balance" to Icons.Default.AccountBalance,
        "science" to Icons.Default.Science,
        "pets" to Icons.Default.Pets,
        "eco" to Icons.Default.Eco,
        "wb_sunny" to Icons.Default.WbSunny,
        "nightlight" to Icons.Default.Nightlight,
        "flag" to Icons.Default.Flag,
    )

fun profileIconVector(name: String) =
    ProfileIconCatalog.firstOrNull { it.first == name }?.second
