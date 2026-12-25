// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import com.github.damontecres.wholphin.preferences.AppThemeColors

/**
 * Whether the DUNE look is active, i.e. the user selected [AppThemeColors.DUNE].
 *
 * DUNE-specific styling switches on this so the other themes keep the upstream look.
 */
@Composable
@ReadOnlyComposable
fun isDuneTheme(): Boolean = LocalTheme.current == AppThemeColors.DUNE
