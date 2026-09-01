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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Liquid Glass palette.
 *
 * Ported 1:1 from the HTML concept (liquid-glass-config.html):
 *   --ink #1c1d21 | --ink-soft #5a5c66 | --ink-faint #9a9ca6
 *   --green #2fb26a | --purple #6b63d6 | --red #d1534a
 *   backdrop: linear-gradient(#eceef3 -> #dfe2e9)
 */
private val LightColor = lightColorScheme(
    primary = Color(0xFF2FB26A), // Glass green (main accent)
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCF2E6), // Soft green
    onPrimaryContainer = Color(0xFF0C3D26),
    secondary = Color(0xFF2FB26A), // Same accent for switches / cursors
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCF2E6),
    onSecondaryContainer = Color(0xFF0C3D26),
    tertiary = Color(0xFF6B63D6), // Concept purple (share / secondary action)
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE4E2FA),
    onTertiaryContainer = Color(0xFF241F63),
    error = Color(0xFFD1534A), // Concept red
    errorContainer = Color(0xFFFBE3E1),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFF4A1512),
    background = Color(0xFFE9ECF2), // Backdrop base
    onBackground = Color(0xFF1C1D21), // --ink
    surface = Color(0xFFF4F6FA), // Glass plate base
    onSurface = Color(0xFF1C1D21), // --ink
    surfaceVariant = Color(0xFFE4E7EE),
    onSurfaceVariant = Color(0xFF5A5C66), // --ink-soft
    outline = Color(0xFF9A9CA6), // --ink-faint
    outlineVariant = Color(0xFFDDE0E7),
    inverseSurface = Color(0xFF2A2C33),
    inverseOnSurface = Color(0xFFF2F3F7),
    inversePrimary = Color(0xFF8FE0B6),
    scrim = Color(0xFF14141E),
    surfaceTint = Color(0xFF2FB26A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F8FB),
    surfaceContainer = Color(0xFFF1F3F8),
    surfaceContainerHigh = Color(0xFFEAEDF4),
    surfaceContainerHighest = Color(0xFFE3E7EF),
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF3ECB80), // Glass green, lifted for dark glass
    onPrimary = Color(0xFF06301D),
    primaryContainer = Color(0xFF14442E),
    onPrimaryContainer = Color(0xFFBDF2D6),
    secondary = Color(0xFF3ECB80),
    onSecondary = Color(0xFF06301D),
    secondaryContainer = Color(0xFF14442E),
    onSecondaryContainer = Color(0xFFBDF2D6),
    tertiary = Color(0xFF8B84EA),
    onTertiary = Color(0xFF1B1657),
    tertiaryContainer = Color(0xFF2C2670),
    onTertiaryContainer = Color(0xFFDDDAFB),
    error = Color(0xFFE4726A),
    errorContainer = Color(0xFF5A1E1A),
    onError = Color(0xFF3A0F0C),
    onErrorContainer = Color(0xFFFBD9D6),
    background = Color(0xFF0F1117),
    onBackground = Color(0xFFE9EBF0),
    surface = Color(0xFF161A22),
    onSurface = Color(0xFFE9EBF0),
    surfaceVariant = Color(0xFF232833),
    onSurfaceVariant = Color(0xFFA2A6B2),
    outline = Color(0xFF6E7380),
    outlineVariant = Color(0xFF2A2F3A),
    inverseSurface = Color(0xFFE9EBF0),
    inverseOnSurface = Color(0xFF161A22),
    inversePrimary = Color(0xFF2FB26A),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF3ECB80),
    surfaceContainerLowest = Color(0xFF0B0D12),
    surfaceContainerLow = Color(0xFF13161D),
    surfaceContainer = Color(0xFF181C25),
    surfaceContainerHigh = Color(0xFF1F242F),
    surfaceContainerHighest = Color(0xFF262C38),
)

// Semantic Colors (Liquid Glass)
// Some of these aren't wired to a screen yet (colorPing, the FAB-inactive pair,
// the Glass swipe-action trio, the dividers, toastIconCircleBg) -- kept ready
// for upcoming features (e.g. server-row swipe actions) rather than dead code.
@Suppress("unused")
val colorPing = Color(0xFF2FB26A) // Concept green
val colorPingRed = Color(0xFFD1534A) // Concept red
val colorConfigType = Color(0xFF6B63D6) // Concept purple
val colorFabActive = Color(0xFF2FB26A) // Connect knob / accent
@Suppress("unused")
val colorFabInactiveLight = Color(0xFFB3B5BD) // Concept off knob
@Suppress("unused")
val colorFabInactiveDark = Color(0xFF585C68)
@Suppress("unused")
val colorGlassShare = Color(0xFF6B63D6) // Swipe: share
@Suppress("unused")
val colorGlassTest = Color(0xFF2FB26A) // Swipe: test
@Suppress("unused")
val colorGlassDelete = Color(0xFFD1534A) // Swipe: delete
@Suppress("unused")
val dividerColorLight = Color(0x0F14141E) // rgba(0,0,0,.06)
@Suppress("unused")
val dividerColorDark = Color(0x1AFFFFFF)

// Toast Colors 70%
val toastNormalBgLight = Color(0xB32A2C33)
val toastNormalBgDark = Color(0xB33A3E48)
val toastSuccessBg = Color(0xB32FB26A)
val toastErrorBg = Color(0xB3D1534A)
val toastInfoBg = Color(0xB36B63D6)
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
        LocalAppSnackbar provides snackbarController
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            // Persian locales render in Vazirmatn; see AppFont.kt.
            typography = appTypography()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Every screen of the app now sits on the concept backdrop.
                AppBackdrop()
                AppSnackbarBridge(controller = snackbarController)
                content()
                AppSnackbarHost(hostState = snackbarController.hostState)
            }
        }
    }
}