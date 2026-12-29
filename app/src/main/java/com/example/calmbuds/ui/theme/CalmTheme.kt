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
 * Authentic Apple iOS 26 HIG & Cupertino palette:
 * - Light: Official iOS systemGroupedBackground (#F2F2F7), pure white grouped surfaces (#FFFFFF),
 *          high-contrast frosted slate capsule buttons, iOS Blue (#007AFF), iOS Spring Green (#34C759).
 * - Dark:  Pure OLED obsidian grouped canvas (#07090E -> #0A0C12, no engineering grid!), elevated
 *          translucent obsidian cards (#161922), cool ice-blue highlights (#64C5FF), iOS Blue (#0A84FF),
 *          and iOS Dark Spring Green (#30D158).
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
    val iceBlue: Color,
    val blueGray: Color,
    val indigo: Color,
    val cyan: Color,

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
    bgTop = Color(0xFFF2F2F7),
    bgMid = Color(0xFFF2F2F7),
    bgBottom = Color(0xFFF2F2F7),
    topGlow = Color.Transparent,

    cardTop = Color(0xFFFFFFFF),
    cardMid = Color(0xFFFFFFFF),
    cardBottom = Color(0xFFFFFFFF),
    cardSurface = Color(0xFFFFFFFF),
    cardBorderTop = Color(0xFFDCDFE8),
    cardBorderBottom = Color(0xFFDCDFE8),

    sheetTop = Color(0xFFF5F5FA),
    sheetMid = Color(0xFFF2F2F7),
    sheetBottom = Color(0xFFEFEFF4),
    sheetHandle = Color(0xFFC7C7CC),

    pillBg = Color(0xEBFFFFFF),
    pillActive = Color(0x20007AFF),
    pillBorder = Color(0xFFD4D9E3),

    accentBlue = Color(0xFF007AFF),
    accentGlow = Color(0xFF3395FF),
    accentSoft = Color(0xFFE8F3FF),
    iceBlue = Color(0xFF2B99F2),
    blueGray = Color(0xFF6B83A3),
    indigo = Color(0xFF5856D6),
    cyan = Color(0xFF32ADE6),

    textPrimary = Color(0xFF1C1C1E),
    textSecondary = Color(0xFF6C6C70),
    textMuted = Color(0xFF8E8E93),

    barTrack = Color(0xFFE5E5EA),
    barFill = Color(0xFF007AFF),
    gridLine = Color(0xFF1C1C1E),
    divider = Color(0xFFE5E5EA),
    shadowColor = Color(0xFF101828),
    rimHighlight = Color(0xFFFFFFFF),

    // Crisp high-contrast frosted slate capsule buttons (distinct against pure #FFFFFF cards!)
    accentBtnTop = Color(0xFFE6ECF6),
    accentBtnMid = Color(0xFFDCE4F2),
    accentBtnBot = Color(0xFFD0DBEC),
    accentBtnText = Color(0xFF111315),

    neutralBtnTop = Color(0xFFE7ECF5),
    neutralBtnMid = Color(0xFFDDE4F0),
    neutralBtnBot = Color(0xFFD2DCEB),
    neutralBtnText = Color(0xFF111315),

    dangerBtnTop = Color(0xFFFEE2E2),
    dangerBtnMid = Color(0xFFFBD2D2),
    dangerBtnBot = Color(0xFFF6C2C2),
    dangerBtnText = Color(0xFFD92D20),

    // Elevated crisp frosted iOS toolbar circle button
    circleBtnTop = Color(0xFFFFFFFF),
    circleBtnBot = Color(0xFFECEFF5),
    circleBtnIcon = Color(0xFF1C1C1E),

    chipUnselectedTop = Color(0xFFE8EDF5),
    chipUnselectedBot = Color(0xFFDCE3EE),
    chipUnselectedText = Color(0xFF3A404A),
    chipSelectedTop = Color(0xFF1C1C1E),
    chipSelectedBot = Color(0xFF111215),
    chipSelectedText = Color(0xFFFFFFFF),

    // Authentic Apple iOS Spring Green toggle switch
    switchTrackOffTop = Color(0xFFD1D1D6),
    switchTrackOffBot = Color(0xFFD1D1D6),
    switchTrackOnTop = Color(0xFF34C759),
    switchTrackOnBot = Color(0xFF34C759),
    switchThumbOff = Color(0xFFFFFFFF),
    switchThumbOffBorder = Color(0xFFC7C7CC),
    switchThumbOn = Color(0xFFFFFFFF),
    switchThumbOnBorder = Color(0xFF28A745),

    // iOS 26 Milky Liquid Glass Capsule Tab Bar
    navBarTop = Color(0xCCFFFFFF),
    navBarMid = Color(0xBDFFFFFF),
    navBarBot = Color(0xB5F7F9FC),
    navLensTop = Color(0x9EFFFFFF),
    navLensBot = Color(0x68FFFFFF),
    navActiveTint = Color(0xFF111315),
    navInactiveTint = Color(0xFF5A606A),

    starColor = Color(0xFF2B99F2),
    safeGreen = Color(0xFF34C759),
    warnAmber = Color(0xFFFF9500),
    dangerRed = Color(0xFFFF3B30)
)

val ReferenceDarkLiquidPalette = CalmPalette(
    isDark = true,
    bgTop = Color(0xFF0C1018),
    bgMid = Color(0xFF080A10),
    bgBottom = Color(0xFF05070B),
    topGlow = Color(0xFF2874E8),

    cardTop = Color(0xFF1B1F2A),
    cardMid = Color(0xFF161922),
    cardBottom = Color(0xFF12151D),
    cardSurface = Color(0xFF161922),
    cardBorderTop = Color(0xFFDCEBFF).copy(alpha = 0.12f),
    cardBorderBottom = Color.White.copy(alpha = 0.04f),

    sheetTop = Color(0xFF1C202B),
    sheetMid = Color(0xFF151820),
    sheetBottom = Color(0xFF101218),
    sheetHandle = Color(0xFF4C5260),

    pillBg = Color(0xCC1B202C),
    pillActive = Color(0x360A84FF),
    pillBorder = Color(0xFFDCEBFF).copy(alpha = 0.13f),

    accentBlue = Color(0xFF0A84FF),
    accentGlow = Color(0xFF409CFF),
    accentSoft = Color(0xFF15253E),
    iceBlue = Color(0xFF64C5FF),
    blueGray = Color(0xFF7CA6D0),
    indigo = Color(0xFF5E5CE6),
    cyan = Color(0xFF64D2FF),

    textPrimary = Color(0xFFF5F7FA),
    textSecondary = Color(0xFF98A0AE),
    textMuted = Color(0xFF646C7A),

    barTrack = Color(0xFF252A36),
    barFill = Color(0xFF0A84FF),
    gridLine = Color.White,
    divider = Color.White.copy(alpha = 0.08f),
    shadowColor = Color(0xFF000000),
    rimHighlight = Color(0xFFDCEBFF),

    accentBtnTop = Color(0xFF248CFF),
    accentBtnMid = Color(0xFF0A84FF),
    accentBtnBot = Color(0xFF006EE6),
    accentBtnText = Color(0xFFFFFFFF),

    neutralBtnTop = Color(0xFF272C38),
    neutralBtnMid = Color(0xFF202530),
    neutralBtnBot = Color(0xFF1A1E28),
    neutralBtnText = Color(0xFFF5F7FA),

    dangerBtnTop = Color(0xFFFF5147),
    dangerBtnMid = Color(0xFFFF453A),
    dangerBtnBot = Color(0xFFD93026),
    dangerBtnText = Color(0xFFFFFFFF),

    circleBtnTop = Color(0xD8242936),
    circleBtnBot = Color(0xD8191D27),
    circleBtnIcon = Color(0xFFF5F7FA),

    chipUnselectedTop = Color(0xFF242936),
    chipUnselectedBot = Color(0xFF1C202B),
    chipUnselectedText = Color(0xFFD0D6E2),
    chipSelectedTop = Color(0x3D64C5FF),
    chipSelectedBot = Color(0x280A84FF),
    chipSelectedText = Color(0xFF64C5FF),

    // Authentic Apple Dark Mode Spring Green toggle switch
    switchTrackOffTop = Color(0xFF393E4A),
    switchTrackOffBot = Color(0xFF323642),
    switchTrackOnTop = Color(0xFF30D158),
    switchTrackOnBot = Color(0xFF28BE4E),
    switchThumbOff = Color(0xFFFFFFFF),
    switchThumbOffBorder = Color(0xFF2C303A),
    switchThumbOn = Color(0xFFFFFFFF),
    switchThumbOnBorder = Color(0xFF209E3F),

    // iOS 26 Dark Liquid Glass Capsule Tab Bar
    navBarTop = Color(0xCC1E232E),
    navBarMid = Color(0xC4161A23),
    navBarBot = Color(0xBD10131B),
    navLensTop = Color(0x3664C5FF),
    navLensBot = Color(0x220A84FF),
    navActiveTint = Color(0xFF64C5FF),
    navInactiveTint = Color(0xFF9AA3B2),

    starColor = Color(0xFF64C5FF),
    safeGreen = Color(0xFF30D158),
    warnAmber = Color(0xFFFF9F0A),
    dangerRed = Color(0xFFFF453A)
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
    val IceBlue: Color @Composable @ReadOnlyComposable get() = palette.iceBlue
    val BlueGray: Color @Composable @ReadOnlyComposable get() = palette.blueGray
    val Indigo: Color @Composable @ReadOnlyComposable get() = palette.indigo
    val Cyan: Color @Composable @ReadOnlyComposable get() = palette.cyan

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
            secondary = palette.iceBlue,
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
            secondary = palette.iceBlue,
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
