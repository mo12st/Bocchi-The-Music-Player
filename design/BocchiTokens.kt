package com.bocchi.design.tokens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design tokens taken from the Bocchi UI mockups (design/Bocchi-UI.zip).
 * Self-contained: no project dependencies beyond Compose UI.
 */
enum class BocchiThemeId(val label: String, val isDark: Boolean) {
    Cyberpunk("Cyberpunk", true),
    Monochrome("Monochrome", true),
    Aurora("Aurora", true),
    RetroAnalog("Retro Analog", true),
    AmoledNeon("AMOLED Neon", true),
    DreamyPastel("Dreamy Pastel", false),
    Editorial("Editorial", false),
    LiquidGlass("Liquid Glass", true),
}

data class BocchiPalette(
    val id: BocchiThemeId,
    val gradientStart: Color,
    val gradientEnd: Color,
    val accent: Color,
    val onAccent: Color,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val onBackground: Color,
    val onBackgroundSecondary: Color,
    val divider: Color,
)

object BocchiTokens {

    private val white = Color(0xFFFFFFFF)
    private val offWhite = Color(0xFFA8A8A8)
    private val nearBlack = Color(0xFF111111)
    private val nearBlackDeep = Color(0xFF000000)

    val palettes: List<BocchiPalette> = listOf(
        BocchiPalette(
            id = BocchiThemeId.Cyberpunk,
            gradientStart = Color(0xFF0D0221),
            gradientEnd = Color(0xFFFF2A6D),
            accent = Color(0xFFFCEE0A),
            onAccent = nearBlack,
            background = Color(0xFF0D0221),
            surface = Color(0xFF17102B),
            surfaceElevated = Color(0xFF221639),
            onBackground = white,
            onBackgroundSecondary = offWhite,
            divider = Color(0x29292929),
        ),
        BocchiPalette(
            id = BocchiThemeId.Monochrome,
            gradientStart = Color(0xFF111111),
            gradientEnd = Color(0xFF8A8A8A),
            accent = white,
            onAccent = nearBlack,
            background = nearBlack,
            surface = Color(0xFF1A1A1A),
            surfaceElevated = Color(0xFF262626),
            onBackground = white,
            onBackgroundSecondary = offWhite,
            divider = Color(0x29FFFFFF),
        ),
        BocchiPalette(
            id = BocchiThemeId.Aurora,
            gradientStart = Color(0xFF07142B),
            gradientEnd = Color(0xFF8A5CFF),
            accent = Color(0xFFFFB84D),
            onAccent = nearBlack,
            background = Color(0xFF07142B),
            surface = Color(0xFF0E1C38),
            surfaceElevated = Color(0xFF16294C),
            onBackground = white,
            onBackgroundSecondary = offWhite,
            divider = Color(0x293A4B6B),
        ),
        BocchiPalette(
            id = BocchiThemeId.RetroAnalog,
            gradientStart = Color(0xFF2B1D12),
            gradientEnd = Color(0xFFC4552B),
            accent = Color(0xFFE8A33D),
            onAccent = nearBlack,
            background = Color(0xFF2B1D12),
            surface = Color(0xFF362419),
            surfaceElevated = Color(0xFF452F20),
            onBackground = white,
            onBackgroundSecondary = offWhite,
            divider = Color(0x294D3828),
        ),
        BocchiPalette(
            id = BocchiThemeId.AmoledNeon,
            gradientStart = nearBlackDeep,
            gradientEnd = Color(0xFFFF00E5),
            accent = Color(0xFF00F0FF),
            onAccent = nearBlackDeep,
            background = nearBlackDeep,
            surface = Color(0xFF0A0A0A),
            surfaceElevated = Color(0xFF141414),
            onBackground = white,
            onBackgroundSecondary = offWhite,
            divider = Color(0x29FFFFFF),
        ),
        BocchiPalette(
            id = BocchiThemeId.DreamyPastel,
            gradientStart = Color(0xFFFFF4FA),
            gradientEnd = Color(0xFFB7C8FF),
            accent = Color(0xFFFFB7D5),
            onAccent = nearBlack,
            background = Color(0xFFFFF4FA),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFF3EEFF),
            onBackground = Color(0xFF222222),
            onBackgroundSecondary = Color(0xFF5F5F5F),
            divider = Color(0x1A000000),
        ),
        BocchiPalette(
            id = BocchiThemeId.Editorial,
            gradientStart = Color(0xFFF6F1E7),
            gradientEnd = Color(0xFF1A1A1A),
            accent = Color(0xFFE4372A),
            onAccent = white,
            background = Color(0xFFF6F1E7),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFEFE9DD),
            onBackground = Color(0xFF1A1A1A),
            onBackgroundSecondary = Color(0xFF6B6B6B),
            divider = Color(0x1A000000),
        ),
        BocchiPalette(
            id = BocchiThemeId.LiquidGlass,
            gradientStart = Color(0xFF2A1A66),
            gradientEnd = Color(0xFFFF5E62),
            accent = Color(0xFF4C8DFF),
            onAccent = white,
            background = Color(0xFF2A1A66),
            surface = Color(0xFF342180),
            surfaceElevated = Color(0xFF402A99),
            onBackground = white,
            onBackgroundSecondary = offWhite,
            divider = Color(0x29FFFFFF),
        ),
    )

    fun palette(id: BocchiThemeId): BocchiPalette = palettes.first { it.id == id }

    // Type scale
    val titleSize: TextUnit = 26.sp
    val titleWeight: Int = 700
    val sectionLabelSize: TextUnit = 12.sp
    val sectionLabelTracking: TextUnit = 1.5.sp
    val bodySize: TextUnit = 15.sp
    val captionSize: TextUnit = 12.5.sp
    val themeCardLabelSize: TextUnit = 10.5.sp

    // Shape and spacing
    val cardRadius = 14.dp
    val sheetRadius = 24.dp
    val screenPadding = 20.dp
    val blockGap = 12.dp
}
