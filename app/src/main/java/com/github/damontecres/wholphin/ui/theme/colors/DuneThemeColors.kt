// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.theme.colors

import androidx.compose.ui.graphics.Color
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import com.github.damontecres.wholphin.ui.theme.ThemeColors

/**
 * Palette of the DUNE client's default "Muted Purple" theme.
 *
 * Source: DUNE (Sam42a/DUNE, GPL-2.0) res/values/colors.xml (muted_purple_* colors) and
 * res/values/theme_mutedpurple.xml.
 */
object DuneColors {
    /** Window, status bar and backdrop fading color (muted_purple_status_bar) */
    val background = Color(0xFF121821)

    /** Preferences window background (muted_purple_background) */
    val preferencesBackground = Color(0xFF1B2332)

    /** colorPrimary (muted_purple_primary) */
    val primary = Color(0xFF0386C2)

    /** Accent, focus border and progress fill (muted_purple_accent, muted_purple_progress_fill) */
    val accent = Color(0xFF0BFFFB)

    /** Input highlight and secondary progress (muted_purple_highlight) */
    val highlight = Color(0xFF00FEAD)

    /** Card and surface color (muted_purple_card, muted_purple_surface) */
    val card = Color(0xFF2A3446)

    /** Primary text (muted_purple_text_primary) */
    val textPrimary = Color(0xFFFFFFFF)

    /** Secondary text (muted_purple_text_secondary) */
    val textSecondary = Color(0xFFB8BECA)

    /** Focused button background (muted_purple_button_highlight) */
    val buttonHighlight = Color(0xFF3A4456)

    /** Progress bar track (muted_purple_progress_bg) */
    val progressBackground = Color(0xFF1A1F2A)
}

/**
 * Colors for [com.github.damontecres.wholphin.preferences.AppThemeColors.DUNE]
 *
 * DUNE has no light variant and the app always requests the dark scheme, so the light schemes use
 * the same values as the dark schemes.
 */
val DuneThemeColors =
    object : ThemeColors {
        val primary = DuneColors.primary
        val onPrimary = DuneColors.buttonHighlight
        val primaryContainer = DuneColors.primary
        val onPrimaryContainer = DuneColors.textPrimary
        val secondary = DuneColors.textSecondary
        val onSecondary = DuneColors.background
        val secondaryContainer = DuneColors.buttonHighlight
        val onSecondaryContainer = DuneColors.textPrimary
        val tertiary = DuneColors.accent
        val onTertiary = DuneColors.background
        val tertiaryContainer = DuneColors.highlight
        val onTertiaryContainer = DuneColors.background
        val error = Color(0xFFFFB4AB)
        val onError = Color(0xFF690005)
        val errorContainer = Color(0xFF93000A)
        val onErrorContainer = Color(0xFFFFDAD6)
        val background = DuneColors.background
        val onBackground = DuneColors.textPrimary
        val surface = DuneColors.background
        val onSurface = DuneColors.textPrimary
        val surfaceVariant = DuneColors.card
        val onSurfaceVariant = DuneColors.textSecondary
        val scrim = Color(0xFF000000)
        val inverseSurface = DuneColors.textPrimary
        val inverseOnSurface = DuneColors.background
        val inversePrimary = DuneColors.accent
        val border = DuneColors.accent

        override val lightSchemeMaterial: androidx.compose.material3.ColorScheme =
            androidx.compose.material3.lightColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                error = error,
                onError = onError,
                errorContainer = errorContainer,
                onErrorContainer = onErrorContainer,
                background = background,
                onBackground = onBackground,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = onSurfaceVariant,
                scrim = scrim,
                inverseSurface = inverseSurface,
                inverseOnSurface = inverseOnSurface,
                inversePrimary = inversePrimary,
            )

        override val lightScheme =
            lightColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                error = error,
                onError = onError,
                errorContainer = errorContainer,
                onErrorContainer = onErrorContainer,
                background = background,
                onBackground = onBackground,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = onSurfaceVariant,
                scrim = scrim,
                inverseSurface = inverseSurface,
                inverseOnSurface = inverseOnSurface,
                inversePrimary = inversePrimary,
                border = border,
            )

        override val darkSchemeMaterial =
            androidx.compose.material3.darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                error = error,
                onError = onError,
                errorContainer = errorContainer,
                onErrorContainer = onErrorContainer,
                background = background,
                onBackground = onBackground,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = onSurfaceVariant,
                scrim = scrim,
                inverseSurface = inverseSurface,
                inverseOnSurface = inverseOnSurface,
                inversePrimary = inversePrimary,
            )

        override val darkScheme =
            darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                error = error,
                onError = onError,
                errorContainer = errorContainer,
                onErrorContainer = onErrorContainer,
                background = background,
                onBackground = onBackground,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = onSurfaceVariant,
                scrim = scrim,
                inverseSurface = inverseSurface,
                inverseOnSurface = inverseOnSurface,
                inversePrimary = inversePrimary,
                border = border,
            )
    }
