package dev.neolevel.attention.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Специальные роли контракта, которых нет в MaterialTheme.colorScheme.
data class AttentionExtras(
    val surfaceLine: Color,
    val textSecondaryAccessible: Color,
    val focusAccent: Color,
    val onFocusAccent: Color,
    val softErrorGraphic: Color,
    val planBlock: Color,
    val planBlockText: Color,
    val pinnedBlock: Color,
    val pinnedText: Color,
)

private val LightExtras = AttentionExtras(
    surfaceLine = SurfaceLineLight,
    textSecondaryAccessible = TextSecondaryAccessibleLight,
    focusAccent = FocusAccent,
    onFocusAccent = OnFocusAccent,
    softErrorGraphic = SoftErrorGraphic,
    planBlock = PlanBlock,
    planBlockText = PlanBlockText,
    pinnedBlock = PinnedBlock,
    pinnedText = PinnedText,
)

private val DarkExtras = LightExtras.copy(
    surfaceLine = SurfaceLineDark,
    textSecondaryAccessible = TextSecondaryDark,
)

val LocalAttentionExtras = staticCompositionLocalOf { LightExtras }

private val LightColors = lightColorScheme(
    primary = PrimaryLight,
    onPrimary = OnPrimaryLight,
    background = SandBackgroundLight,
    onBackground = TextPrimaryLight,
    surface = SurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = SandBackgroundLight,
    onSurfaceVariant = TextSecondaryAccessibleLight,
    outline = TextSecondaryLight,
    outlineVariant = SurfaceLineLight,
    error = ErrorTextLight,
    onError = OnPrimaryLight,
)

private val DarkColors = darkColorScheme(
    primary = PrimaryDark,
    onPrimary = OnPrimaryDark,
    background = SandBackgroundDark,
    onBackground = TextPrimaryDark,
    surface = SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = SurfaceDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = TextSecondaryDark,
    outlineVariant = SurfaceLineDark,
    error = ErrorTextDark,
    onError = OnPrimaryDark,
)

@Composable
fun AttentionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val extras = if (darkTheme) DarkExtras else LightExtras
    androidx.compose.runtime.CompositionLocalProvider(LocalAttentionExtras provides extras) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AttentionTypography,
            content = content,
        )
    }
}
