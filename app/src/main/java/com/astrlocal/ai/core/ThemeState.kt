package com.astrlocal.ai.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * 主题色预设。
 *
 * 每一套都有「深色模式」和「浅色模式」两组值：深色模式下的强调色要更亮一点，
 * 浅色模式下要压暗一点，否则白底上会糊。
 */
data class AccentPreset(
    val id: String,
    val label: String,
    val hint: String,
    val accent: Color,
    val soft: Color,
    val secondary: Color,
    val accentLight: Color,
    val softLight: Color,
    val secondaryLight: Color
)

object Accents {
    val all: List<AccentPreset> = listOf(
        AccentPreset(
            "violet", "星海紫", "默认",
            Color(0xFF7C6BFF), Color(0xFFA794FF), Color(0xFF35E0D0),
            Color(0xFF6350F0), Color(0xFF8D7CFF), Color(0xFF0FB3A8)
        ),
        AccentPreset(
            "ocean", "海洋蓝", "清爽",
            Color(0xFF4C8DFF), Color(0xFF8FBEFF), Color(0xFF22D3EE),
            Color(0xFF2F72E8), Color(0xFF7FA9F5), Color(0xFF0EA5C6)
        ),
        AccentPreset(
            "orange", "活力橙", "温暖",
            Color(0xFFFF9440), Color(0xFFFFBE86), Color(0xFFFFC94B),
            Color(0xFFE97A16), Color(0xFFF2A85F), Color(0xFFD99A00)
        ),
        AccentPreset(
            "green", "森林绿", "护眼",
            Color(0xFF3DD68C), Color(0xFF88E9B8), Color(0xFF33D6C0),
            Color(0xFF15A566), Color(0xFF63CE97), Color(0xFF0F9E8E)
        ),
        AccentPreset(
            "pink", "樱花粉", "柔和",
            Color(0xFFFF77A9), Color(0xFFFFAECC), Color(0xFFFFB86B),
            Color(0xFFE04E86), Color(0xFFF791B4), Color(0xFFD98F3C)
        ),
        AccentPreset(
            "teal", "青碧", "冷静",
            Color(0xFF2DD4BF), Color(0xFF7FEDE0), Color(0xFF5AA9FF),
            Color(0xFF0E9C8E), Color(0xFF5FCCC1), Color(0xFF2F7FDB)
        ),
        AccentPreset(
            "red", "热情红", "醒目",
            Color(0xFFFF5D6C), Color(0xFFFF9AA3), Color(0xFFFFB86B),
            Color(0xFFDC3A4A), Color(0xFFF5858F), Color(0xFFD98F3C)
        ),
        AccentPreset(
            "indigo", "靛青", "沉稳",
            Color(0xFF6C74FF), Color(0xFF9FA6FF), Color(0xFF22D3EE),
            Color(0xFF4B52E0), Color(0xFF848BEA), Color(0xFF0EA5C6)
        )
    )

    fun byId(id: String): AccentPreset = all.firstOrNull { it.id == id } ?: all.first()
}

/**
 * 全局外观状态。Compose 直接读这些值，改了就会重组；
 * 真正持久化在 Settings（themeAccent / themeDark）里，由 AppContainer 在启动时灌进来。
 */
object ThemeState {
    var accentId by mutableStateOf("violet")
        private set
    var dark by mutableStateOf(true)
        private set

    val preset: AccentPreset get() = Accents.byId(accentId)
    val accent: Color get() = if (dark) preset.accent else preset.accentLight
    val accentSoft: Color get() = if (dark) preset.soft else preset.softLight
    val secondary: Color get() = if (dark) preset.secondary else preset.secondaryLight

    fun apply(accentId: String, isDark: Boolean) {
        this.accentId = Accents.byId(accentId).id
        this.dark = isDark
    }
}
