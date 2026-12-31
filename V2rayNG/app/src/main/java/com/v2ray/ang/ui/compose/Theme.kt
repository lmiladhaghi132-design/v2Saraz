package com.v2ray.ang.ui.compose

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import com.v2ray.ang.ui.glass.GlassTokens
import com.v2ray.ang.ui.glass.liquidGlassSource
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Color schemes built from the Liquid Glass palette (see ui/glass/GlassPalette.kt):
 * flat solid backgrounds, one green accent, no decorative colors.
 *   dark : background #0C0E14, card #181B25, text #F4F6FC, muted #969DB2
 *   light: background #F2F3F7, card #FFFFFF, text #15171F
 */
private val LightColor = lightColorScheme(
    primary = GlassTokens.Accent,
    onPrimary = GlassTokens.OnAccent,
    primaryContainer = Color(0xFFDDF5E8),
    onPrimaryContainer = Color(0xFF0C3D26),
    secondary = GlassTokens.Accent,
    onSecondary = GlassTokens.OnAccent,
    secondaryContainer = Color(0xFFDDF5E8),
    onSecondaryContainer = Color(0xFF0C3D26),
    tertiary = GlassTokens.Accent,
    onTertiary = GlassTokens.OnAccent,
    tertiaryContainer = Color(0xFFDDF5E8),
    onTertiaryContainer = Color(0xFF0C3D26),
    error = Color(0xFFD64540),
    errorContainer = Color(0xFFFBE3E1),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFF4A1512),
    background = Color(0xFFF2F3F7),
    onBackground = Color(0xFF15171F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF15171F),
    surfaceVariant = Color(0xFFEBEDF3),
    onSurfaceVariant = Color(0xFF5A5F70),
    outline = Color(0xFF8A8FA0),
    outlineVariant = Color(0xFFE2E4EB),
    inverseSurface = Color(0xFF2A2C33),
    inverseOnSurface = Color(0xFFF2F3F7),
    inversePrimary = Color(0xFF8FE0B6),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF34C778),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF7F8FB),
    surfaceContainerHighest = Color(0xFFEBEDF3),
)

private val DarkColor = darkColorScheme(
    primary = GlassTokens.Accent,
    onPrimary = GlassTokens.OnAccent,
    primaryContainer = Color(0xFF14442E),
    onPrimaryContainer = Color(0xFFBDF2D6),
    secondary = GlassTokens.Accent,
    onSecondary = GlassTokens.OnAccent,
    secondaryContainer = Color(0xFF14442E),
    onSecondaryContainer = Color(0xFFBDF2D6),
    tertiary = GlassTokens.Accent,
    onTertiary = GlassTokens.OnAccent,
    tertiaryContainer = Color(0xFF14442E),
    onTertiaryContainer = Color(0xFFBDF2D6),
    error = Color(0xFFE0584F),
    errorContainer = Color(0xFF5A1E1A),
    onError = Color(0xFF3A0F0C),
    onErrorContainer = Color(0xFFFBD9D6),
    background = Color(0xFF0C0E14),
    onBackground = Color(0xFFF4F6FC),
    surface = Color(0xFF181B25),
    onSurface = Color(0xFFF4F6FC),
    surfaceVariant = Color(0xFF222633),
    onSurfaceVariant = Color(0xFF969DB2),
    outline = Color(0xFF6E7488),
    outlineVariant = Color(0xFF262A37),
    inverseSurface = Color(0xFFF4F6FC),
    inverseOnSurface = Color(0xFF181B25),
    inversePrimary = Color(0xFF1E8F55),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF34C778),
    surfaceContainerLowest = Color(0xFF0C0E14),
    surfaceContainerLow = Color(0xFF181B25),
    surfaceContainer = Color(0xFF181B25),
    surfaceContainerHigh = Color(0xFF1F2330),
    surfaceContainerHighest = Color(0xFF262A37),
)

// Semantic colors. One accent (green); amber/red only for ping and danger.
@Suppress("unused")
val colorPing = Color(0xFF34C778)
val colorPingRed = Color(0xFFE0584F)
val colorConfigType = Color(0xFF969DB2) // muted, no decorative color
val colorFabActive = Color(0xFF34C778)
@Suppress("unused")
val colorFabInactiveLight = Color(0xFFB3B5BD)
@Suppress("unused")
val colorFabInactiveDark = Color(0xFF585C68)
@Suppress("unused")
val colorGlassShare = Color(0xFF969DB2)
@Suppress("unused")
val colorGlassTest = Color(0xFF34C778)
@Suppress("unused")
val colorGlassDelete = Color(0xFFE0584F)
@Suppress("unused")
val dividerColorLight = Color(0x14000000) // hairline black 8%
@Suppress("unused")
val dividerColorDark = Color(0x14FFFFFF) // hairline white 8%

// Toast colors 70%
val toastNormalBgLight = Color(0xB32A2C33)
val toastNormalBgDark = Color(0xB33A3E48)
val toastSuccessBg = Color(0xB334C778)
val toastErrorBg = Color(0xB3E0584F)
val toastInfoBg = Color(0xB3393D4A)
@Suppress("unused")
val toastIconCircleBg = Color(0x33FFFFFF)
val toastTextColor = Color.White

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColor else LightColor
    val snackbarController = rememberAppSnackbarController()
    val glassState = com.v2ray.ang.ui.glass.rememberLiquidGlassState()
    val sheetHost = remember { com.v2ray.ang.ui.glass.GlassSheetHost() }
    // Whole-screen backdrop for glass sheets (background + screen content). Recorded only while a sheet is open.
    val sheetBackdrop = com.v2ray.ang.ui.glass.rememberLiquidGlassState()
    val sheetOpen = sheetHost.entries.isNotEmpty()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAppSnackbar provides snackbarController,
        com.v2ray.ang.ui.glass.LocalLiquidGlass provides glassState,
        com.v2ray.ang.ui.glass.LocalGlassSheetHost provides sheetHost,
        com.v2ray.ang.ui.glass.LocalGlassSheetBackdrop provides sheetBackdrop,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            // Persian locales render in Vazirmatn; see AppFont.kt.
            typography = appTypography()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Every screen sits on the flat palette background. It is also the glass source.
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (sheetOpen) Modifier.liquidGlassSource(sheetBackdrop) else Modifier)
                        // Modal sheet: background leaves the accessibility tree while a
                        // sheet is open, so TalkBack/keyboard cannot reach behind it.
                        .then(if (sheetOpen) Modifier.clearAndSetSemantics { } else Modifier)
                ) {
                    AppBackdrop(Modifier.liquidGlassSource(glassState))
                    AppSnackbarBridge(controller = snackbarController)
                    content()
                }
                com.v2ray.ang.ui.glass.GlassSheetHostLayer(sheetHost)
                AppSnackbarHost(hostState = snackbarController.hostState)
            }
        }
    }
}