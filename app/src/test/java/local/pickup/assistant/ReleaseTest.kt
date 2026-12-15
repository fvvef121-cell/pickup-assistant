package local.pickup.assistant

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    @Test fun neutralLightAndDarkWithReadableText() {
        for (dark in listOf(false,true)) {
            val colors = pickupColors(dark)
            assertEquals(if (dark) Color.Black else Color.White, colors.surface)
            for (bg in listOf(colors.surface, colors.surfaceContainer, colors.surfaceContainerLow,
                colors.secondaryContainer)) {
                assertEquals(bg.red, bg.green, 0.001f)
                assertEquals(bg.blue, bg.green, 0.001f)
                for (fg in listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary)) {
                    val a = bg.luminance()
                    val b = fg.luminance()
                    assertTrue((maxOf(a,b) + 0.05f) / (minOf(a,b) + 0.05f) >= 4.5f)
                }
            }
        }
    }

    @Test fun automaticHelpReflectsEveryPermissionCombination() {
        for (auto in listOf(true,false)) for (read in listOf(true,false)) for (receive in listOf(true,false)) {
            val hint = automaticHint(auto,read,receive)
            assertTrue(when {
                !read && !receive -> "允许" in hint
                !auto -> "手机照常" in hint
                !read -> "读取短信" in hint
                !receive -> "接收新短信" in hint
                else -> "漏掉" in hint
            })
        }
    }
}
