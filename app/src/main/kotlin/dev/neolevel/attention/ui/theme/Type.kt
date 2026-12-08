@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package dev.neolevel.attention.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.neolevel.attention.R

// Manrope variable font (SIL OFL 1.1, см. assets/licenses/manrope_OFL.txt). Сетевая загрузка не используется.
private val manrope = FontFamily(
    Font(
        R.font.manrope,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        R.font.manrope,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        R.font.manrope,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(800)),
    ),
)

// Шкала из контракта: display 34/40 w800, screen_title 28/34 w800, card_title 17/22 w600,
// body 16/24 w400, label 12/16 w600. Остальные слоты наследуют семейство через copy ниже.
private val baseline = Typography()

val AttentionTypography = baseline.copy(
    displaySmall = baseline.displaySmall.copy(
        fontFamily = manrope,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
    ),
    headlineLarge = baseline.headlineLarge.copy(
        fontFamily = manrope,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    headlineMedium = baseline.headlineMedium.copy(fontFamily = manrope),
    headlineSmall = baseline.headlineSmall.copy(fontFamily = manrope),
    titleLarge = baseline.titleLarge.copy(fontFamily = manrope, fontWeight = FontWeight.ExtraBold),
    titleMedium = baseline.titleMedium.copy(
        fontFamily = manrope,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = baseline.titleSmall.copy(fontFamily = manrope),
    bodyLarge = baseline.bodyLarge.copy(
        fontFamily = manrope,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = baseline.bodyMedium.copy(fontFamily = manrope),
    bodySmall = baseline.bodySmall.copy(fontFamily = manrope),
    labelLarge = baseline.labelLarge.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    labelMedium = baseline.labelMedium.copy(
        fontFamily = manrope,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = baseline.labelSmall.copy(fontFamily = manrope),
)
