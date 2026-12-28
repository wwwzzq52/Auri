package com.example.calmbuds.ui.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-selectable appearance mode: follows Android system Light/Dark by default, or manual override.
 */
enum class AppThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("明亮"),
    DARK("深色")
}

object ThemePreferenceStore {
    private const val PREFS = "calmbuds_prefs"
    private const val KEY = "app_theme_mode"

    private val _mode = MutableStateFlow(AppThemeMode.SYSTEM)
    val mode: StateFlow<AppThemeMode> = _mode.asStateFlow()

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY, AppThemeMode.SYSTEM.name)
        _mode.value = runCatching { AppThemeMode.valueOf(saved ?: "") }.getOrDefault(AppThemeMode.SYSTEM)
    }

    fun setMode(context: Context, mode: AppThemeMode) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, mode.name)
            .apply()
        _mode.value = mode
    }

    fun isDarkNow(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = runCatching {
            AppThemeMode.valueOf(prefs.getString(KEY, AppThemeMode.SYSTEM.name) ?: "")
        }.getOrDefault(AppThemeMode.SYSTEM)
        return when (saved) {
            AppThemeMode.LIGHT -> false
            AppThemeMode.DARK -> true
            AppThemeMode.SYSTEM -> {
                val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                uiMode == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }
}

/**
 * Clean native neutral + royal-blue palette modeled directly after the user's reference screens:
 * - Light: Pure crisp white cards (#FFFFFF) on cool light gray canvas (#F2F3F5), flat & clean
 *          (no liquid glass), royal blue accent (#2574EA), crisp white circular controls.
 * - Dark:  Deep neutral obsidian canvas (#111214) with translucent elevated dark liquid glass cards
 *          (#24272D -> #181A1F) and vibrant sky-royal blue accent (#3380F5).
 */
data class CalmPalette(
    val isDark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val topGlow: Color,

    val cardTop: Color,
    val cardMid: Color,
    val cardBottom: Color,
    val cardSurface: Color,
    val cardBorderTop: Color,
    val cardBorderBottom: Color,

    val sheetTop: Color,
    val sheetMid: Color,
    val sheetBottom: Color,
    val sheetHandle: Color,

    val pillBg: Color,
    val pillActive: Color,
    val pillBorder: Color,

    val accentBlue: Color,
    val accentGlow: Color,
    val accentSoft: Color,

    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,

    val barTrack: Color,
    val barFill: Color,
    val gridLine: Color,
    val divider: Color,
    val shadowColor: Color,
    val rimHighlight: Color,

    val accentBtnTop: Color,
    val accentBtnMid: Color,
    val accentBtnBot: Color,
    val accentBtnText: Color,

    val neutralBtnTop: Color,
    val neutralBtnMid: Color,
    val neutralBtnBot: Color,
    val neutralBtnText: Color,

    val dangerBtnTop: Color,
    val dangerBtnMid: Color,
    val dangerBtnBot: Color,
    val dangerBtnText: Color,

    val circleBtnTop: Color,
    val circleBtnBot: Color,
    val circleBtnIcon: Color,

    val chipUnselectedTop: Color,
    val chipUnselectedBot: Color,
    val chipUnselectedText: Color,
    val chipSelectedTop: Color,
    val chipSelectedBot: Color,
    val chipSelectedText: Color,

    val switchTrackOffTop: Color,
    val switchTrackOffBot: Color,
    val switchTrackOnTop: Color,
    val switchTrackOnBot: Color,
    val switchThumbOff: Color,
    val switchThumbOffBorder: Color,
    val switchThumbOn: Color,
    val switchThumbOnBorder: Color,

    val navBarTop: Color,
    val navBarMid: Color,
    val navBarBot: Color,
    val navLensTop: Color,
    val navLensBot: Color,
    val navActiveTint: Color,
    val navInactiveTint: Color,

    val starColor: Color,
    val safeGreen: Color,
    val warnAmber: Color,
    val dangerRed: Color
)

val ReferenceLightPalette = CalmPalette(
    isDark = false,
    bgTop = Color(0xFFF5F5F7),
    bgMid = Color(0xFFF5F5F7),
    bgBottom = Color(0xFFF5F5F7),
    topGlow = Color.Transparent,

    cardTop = Color(0xFFFFFFFF),
    cardMid = Color(0xFFFFFFFF),
    cardBottom = Color(0xFFFFFFFF),
    cardSurface = Color(0xFFFFFFFF),
    cardBorderTop = Color(0xFFE5E5EA),
    cardBorderBottom = Color(0xFFE5E5EA),

    sheetTop = Color(0xFFF7F7FA),
    sheetMid = Color(0xFFF5F5F7),
    sheetBottom = Color(0xFFF2F2F7),
    sheetHandle = Color(0xFFC7C7CC),

    pillBg = Color(0xCCFFFFFF),
    pillActive = Color(0x22007AFF),
    pillBorder = Color(0xFFDCE0E8),

    accentBlue = Color(0xFF007AFF),
    accentGlow = Color(0xFF3395FF),
    accentSoft = Color(0xFFE8F3FF),

    textPrimary = Color(0xFF1D1D1F),
    textSecondary = Color(0xFF6E6E73),
    textMuted = Color(0xFF8E8E93),

    barTrack = Color(0xFFEBEBF0),
    barFill = Color(0xFF007AFF),
    gridLine = Color(0xFF1D1D1F),
    divider = Color(0xFFEBEBF0),
    shadowColor = Color(0xFF101828),
    rimHighlight = Color(0xFFFFFFFF),

    // High-contrast Frosted Slate-Glass Light Mode buttons (clearly pops against #FFFFFF cards!)
    accentBtnTop = Color(0xFFE7ECF5),
    accentBtnMid = Color(0xFFDCE3EF),
    accentBtnBot = Color(0xFFD1DAE9),
    accentBtnText = Color(0xFF111315),

    neutralBtnTop = Color(0xFFE7ECF5),
    neutralBtnMid = Color(0xFFDCE3EF),
    neutralBtnBot = Color(0xFFD2DBE9),
    neutralBtnText = Color(0xFF111315),

    dangerBtnTop = Color(0xFFFDE2E2),
    dangerBtnMid = Color(0xFFFAD2D2),
    dangerBtnBot = Color(0xFFF5C2C2),
    dangerBtnText = Color(0xFFC81E1E),

    // Crisp elevated frosted floating circle button clearly distinct from #F5F5F7 canvas
    circleBtnTop = Color(0xFFF0F3F8),
    circleBtnBot = Color(0xFFE2E8F2),
    circleBtnIcon = Color(0xFF111315),

    chipUnselectedTop = Color(0xFFE8EDF5),
    chipUnselectedBot = Color(0xFFDCE3EE),
    chipUnselectedText = Color(0xFF3E444E),
    chipSelectedTop = Color(0xFF23262E),
    chipSelectedBot = Color(0xFF15171C),
    chipSelectedText = Color(0xFFFFFFFF),

    // Clean Apple iOS switch
    switchTrackOffTop = Color(0xFFD1D1D6),
    switchTrackOffBot = Color(0xFFD1D1D6),
    switchTrackOnTop = Color(0xFF24B463),
    switchTrackOnBot = Color(0xFF24B463),
    switchThumbOff = Color(0xFFFFFFFF),
    switchThumbOffBorder = Color(0xFFC7C7CC),
    switchThumbOn = Color(0xFFFFFFFF),
    switchThumbOnBorder = Color(0xFF1E9A53),

    // Reference Image 2: Milky frosted glass capsule dock + deep black selected / dark gray unselected
    navBarTop = Color(0xC4FFFFFF),
    navBarMid = Color(0xB5FFFFFF),
    navBarBot = Color(0xADFAFBFE),
    navLensTop = Color(0x9EFFFFFF),
    navLensBot = Color(0x68FFFFFF),
    navActiveTint = Color(0xFF111315),
    navInactiveTint = Color(0xFF5A606A),

    starColor = Color(0xFF007AFF),
    safeGreen = Color(0xFF24B463),
    warnAmber = Color(0xFFFF9500),
    dangerRed = Color(0xFFFF3B30)
)

val ReferenceDarkLiquidPalette = CalmPalette(
    isDark = true,
    bgTop = Color(0xFF141720),
    bgMid = Color(0xFF0D0F14),
    bgBottom = Color(0xFF090A0E),
    topGlow = Color(0xFF2A6BE0),

    cardTop = Color(0xFF222630),
    cardMid = Color(0xFF1A1D24),
    cardBottom = Color(0xFF14171D),
    cardSurface = Color(0xFF1A1D24),
    cardBorderTop = Color.White.copy(alpha = 0.13f),
    cardBorderBottom = Color.White.copy(alpha = 0.05f),

    sheetTop = Color(0xFF1F222A),
    sheetMid = Color(0xFF171A20),
    sheetBottom = Color(0xFF111318),
    sheetHandle = Color(0xFF4E535E),

    pillBg = Color(0xB821252F),
    pillActive = Color(0x363B93FF),
    pillBorder = Color.White.copy(alpha = 0.14f),

    accentBlue = Color(0xFF4DA3FF),
    accentGlow = Color(0xFF3B93FF),
    accentSoft = Color(0xFF1A2C47),

    textPrimary = Color(0xFFF5F5F7),
    textSecondary = Color(0xFF989EA8),
    textMuted = Color(0xFF686E78),

    barTrack = Color(0xFF292D36),
    barFill = Color(0xFF4DA3FF),
    gridLine = Color.White,
    divider = Color.White.copy(alpha = 0.08f),
    shadowColor = Color(0xFF000000),
    rimHighlight = Color(0xFFDCEBFF),

    accentBtnTop = Color(0xFF4B9BFF),
    accentBtnMid = Color(0xFF3385FF),
    accentBtnBot = Color(0xFF236EE0),
    accentBtnText = Color(0xFFFFFFFF),

    neutralBtnTop = Color(0xFF323742),
    neutralBtnMid = Color(0xFF292D36),
    neutralBtnBot = Color(0xFF22252D),
    neutralBtnText = Color(0xFFF5F5F7),

    dangerBtnTop = Color(0xFFE04848),
    dangerBtnMid = Color(0xFFC93434),
    dangerBtnBot = Color(0xFFA82828),
    dangerBtnText = Color(0xFFFFFFFF),

    circleBtnTop = Color(0xCC2C313B),
    circleBtnBot = Color(0xCC1E222A),
    circleBtnIcon = Color(0xFFF5F5F7),

    chipUnselectedTop = Color(0xFF2C303A),
    chipUnselectedBot = Color(0xFF22262E),
    chipUnselectedText = Color(0xFFD1D5DB),
    chipSelectedTop = Color(0x3D4DA3FF),
    chipSelectedBot = Color(0x2B3B93FF),
    chipSelectedText = Color(0xFF6AB4FF),

    switchTrackOffTop = Color(0xFF454952),
    switchTrackOffBot = Color(0xFF3D4049),
    switchTrackOnTop = Color(0xFF3B93FF),
    switchTrackOnBot = Color(0xFF2B7CEB),
    switchThumbOff = Color(0xFFFFFFFF),
    switchThumbOffBorder = Color(0xFF353840),
    switchThumbOn = Color(0xFFFFFFFF),
    switchThumbOnBorder = Color(0xFF1E5BC2),

    // Video 1 & 2 Dark Mode: Translucent dark frosted glass dock + soft translucent ice-blue lens
    navBarTop = Color(0xC9252A34),
    navBarMid = Color(0xC21B1F27),
    navBarBot = Color(0xBA14171D),
    navLensTop = Color(0x3D58A6FF),
    navLensBot = Color(0x293B93FF),
    navActiveTint = Color(0xFF6AB4FF),
    navInactiveTint = Color(0xFFD0D5DF),

    starColor = Color(0xFFDCEBFF),
    safeGreen = Color(0xFF38D97F),
    warnAmber = Color(0xFFFFB340),
    dangerRed = Color(0xFFFF6961)
)

val LocalCalmPalette = staticCompositionLocalOf { ReferenceDarkLiquidPalette }

object CalmColors {
    val palette: CalmPalette @Composable @ReadOnlyComposable get() = LocalCalmPalette.current
    val isDark: Boolean @Composable @ReadOnlyComposable get() = palette.isDark

    val BgTop: Color @Composable @ReadOnlyComposable get() = palette.bgTop
    val BgMid: Color @Composable @ReadOnlyComposable get() = palette.bgMid
    val BgBottom: Color @Composable @ReadOnlyComposable get() = palette.bgBottom
    val TopGlow: Color @Composable @ReadOnlyComposable get() = palette.topGlow

    val CardTop: Color @Composable @ReadOnlyComposable get() = palette.cardTop
    val CardMid: Color @Composable @ReadOnlyComposable get() = palette.cardMid
    val CardBottom: Color @Composable @ReadOnlyComposable get() = palette.cardBottom
    val CardSurface: Color @Composable @ReadOnlyComposable get() = palette.cardSurface
    val CardBorderTop: Color @Composable @ReadOnlyComposable get() = palette.cardBorderTop
    val CardBorderBottom: Color @Composable @ReadOnlyComposable get() = palette.cardBorderBottom

    val PillBg: Color @Composable @ReadOnlyComposable get() = palette.pillBg
    val PillActive: Color @Composable @ReadOnlyComposable get() = palette.pillActive
    val PillBorder: Color @Composable @ReadOnlyComposable get() = palette.pillBorder

    val AccentBlue: Color @Composable @ReadOnlyComposable get() = palette.accentBlue
    val AccentGlow: Color @Composable @ReadOnlyComposable get() = palette.accentGlow
    val AccentSoft: Color @Composable @ReadOnlyComposable get() = palette.accentSoft

    val TextPrimary: Color @Composable @ReadOnlyComposable get() = palette.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = palette.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = palette.textMuted

    val BarTrack: Color @Composable @ReadOnlyComposable get() = palette.barTrack
    val BarFill: Color @Composable @ReadOnlyComposable get() = palette.barFill
    val GridLine: Color @Composable @ReadOnlyComposable get() = palette.gridLine
    val Divider: Color @Composable @ReadOnlyComposable get() = palette.divider

    val SafeGreen: Color @Composable @ReadOnlyComposable get() = palette.safeGreen
    val WarnAmber: Color @Composable @ReadOnlyComposable get() = palette.warnAmber
    val DangerRed: Color @Composable @ReadOnlyComposable get() = palette.dangerRed
}

@Composable
fun CalmBudsTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val palette = if (useDark) ReferenceDarkLiquidPalette else ReferenceLightPalette
    val materialScheme = if (useDark) {
        darkColorScheme(
            primary = palette.accentBlue,
            onPrimary = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.textPrimary,
            secondary = palette.barFill,
            onSecondary = Color.White,
            background = palette.bgBottom,
            onBackground = palette.textPrimary,
            surface = palette.cardSurface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.pillBg,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.cardBorderTop,
            error = palette.dangerRed
        )
    } else {
        lightColorScheme(
            primary = palette.accentBlue,
            onPrimary = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.textPrimary,
            secondary = palette.barFill,
            onSecondary = Color.White,
            background = palette.bgTop,
            onBackground = palette.textPrimary,
            surface = palette.cardSurface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.pillBg,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.cardBorderTop,
            error = palette.dangerRed
        )
    }

    CompositionLocalProvider(LocalCalmPalette provides palette) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content
        )
    }
}
