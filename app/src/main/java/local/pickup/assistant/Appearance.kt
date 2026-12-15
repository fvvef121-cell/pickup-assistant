package local.pickup.assistant

import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color

internal fun pickupColors(dark: Boolean): ColorScheme {
    val paper = if (dark) Color.Black else Color.White
    val ink = if (dark) Color(0xFFF6F6F6) else Color(0xFF151515)
    val muted = if (dark) Color(0xFFBBBBBB) else Color(0xFF606060)
    val panel = if (dark) Color(0xFF181818) else Color.White
    val selected = if (dark) Color(0xFF303030) else Color(0xFFEDEDED)
    val soft = if (dark) Color(0xFF1B1B1B) else Color(0xFFF4F4F4)
    val line = if (dark) Color(0xFF393939) else Color(0xFFE2E2E2)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        background = paper, onBackground = ink, surface = paper, onSurface = ink,
        surfaceTint = Color.Transparent, surfaceVariant = soft, onSurfaceVariant = muted,
        surfaceContainer = panel, surfaceContainerLowest = paper, surfaceContainerLow = soft,
        surfaceContainerHigh = if (dark) Color(0xFF222222) else Color(0xFFF7F7F7),
        surfaceContainerHighest = selected, surfaceDim = panel, surfaceBright = soft,
        primary = ink, onPrimary = paper, primaryContainer = selected, onPrimaryContainer = ink,
        secondary = muted, onSecondary = paper, secondaryContainer = selected, onSecondaryContainer = ink,
        tertiary = ink, onTertiary = paper, tertiaryContainer = selected, onTertiaryContainer = ink,
        inverseSurface = ink, inverseOnSurface = paper, inversePrimary = paper,
        outline = if (dark) Color(0xFF727272) else Color(0xFF999999), outlineVariant = line
    )
}

internal fun automaticHint(auto: Boolean, read: Boolean, receive: Boolean) = when {
    !read && !receive -> "请先在下方允许接收或读取短信。不开权限也可以粘贴短信或手动添加。"
    !auto -> "关闭时，手机照常收短信。想添加取件码时，请在首页点「扫描短信」。"
    !receive -> "现在只在打开应用时查找取件码。允许「接收新短信」后，短信一到就能自动添加。"
    !read -> "只处理刚收到的短信。允许「读取短信」后，打开应用时还能找回漏掉的取件码。"
    else -> "打开应用时，还会检查最近的短信，找回漏掉的取件码。"
}
