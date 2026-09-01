package com.v2ray.ang.ui.compose

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.os.ConfigurationCompat
import com.v2ray.ang.R

/**
 * Vazirmatn — the Persian UI face.
 *
 * Only the Regular cut ships with the app right now; Compose synthesises the
 * heavier weights the concept asks for (SemiBold / Bold / ExtraBold). Drop
 * `vazirmatn_medium.ttf`, `vazirmatn_bold.ttf` and `vazirmatn_extrabold.ttf`
 * into `res/font/` and add them to the FontFamily below to replace the
 * synthetic weights with the real ones.
 */
val VazirmatnFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal)
)

/** True when the app is currently rendering in Persian / Dari. */
@Composable
fun isPersianLocale(): Boolean {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        val language = ConfigurationCompat.getLocales(configuration)
            .get(0)
            ?.language
            .orEmpty()
            .lowercase()
        language == "fa" || language == "per" || language == "fas" || language == "prs"
    }
}

private val BaseTypography = Typography()

/** Returns [BaseTypography] with every text style re-pointed at [family]. */
fun Typography.withFontFamily(family: FontFamily): Typography = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family)
)

/**
 * Persian gets Vazirmatn, every other locale keeps the platform default face.
 *
 * Because Material3 publishes this Typography through LocalTextStyle, every
 * Text() in the app that does not name its own fontFamily picks it up — the
 * glass screens only ever set size, weight and colour, so they all inherit it.
 */
@Composable
fun appTypography(): Typography {
    val persian = isPersianLocale()
    return remember(persian) {
        if (persian) BaseTypography.withFontFamily(VazirmatnFontFamily) else BaseTypography
    }
}
