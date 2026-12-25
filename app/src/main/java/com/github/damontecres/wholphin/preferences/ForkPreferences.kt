// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.preferences

import androidx.datastore.core.DataMigration

/**
 * Settings logic that exists only in this fork, kept out of the upstream files so they merge cleanly
 */
object ForkPreferences {
    /**
     * Number the DUNE theme had in fork builds up to 1.1.2-29. It was the next free upstream number,
     * so the theme moved to a high number that upstream will not reach.
     */
    const val LEGACY_DUNE_THEME_NUMBER = 8

    /**
     * Order of the entries in the theme picker (R.array.app_theme_colors_dune). The picker maps by
     * position in this list, not by enum number.
     */
    val themeOrder: List<AppThemeColors> =
        listOf(
            AppThemeColors.PURPLE,
            AppThemeColors.BLUE,
            AppThemeColors.GREEN,
            AppThemeColors.ORANGE,
            AppThemeColors.BOLD_BLUE,
            AppThemeColors.OLED_BLACK,
            AppThemeColors.RED,
            AppThemeColors.BROWN,
            AppThemeColors.DUNE,
        )

    fun themeForIndex(index: Int): AppThemeColors = themeOrder.getOrElse(index) { AppThemeColors.PURPLE }

    fun indexOfTheme(theme: AppThemeColors): Int = themeOrder.indexOf(theme).coerceAtLeast(0)

    fun needsThemeNumberMigration(prefs: AppPreferences): Boolean = !prefs.interfacePreferences.duneThemeNumberMigrated

    /**
     * Moves a saved legacy DUNE theme number to [AppThemeColors.DUNE] and marks the settings as migrated.
     * Runs once per install: after that a saved 8 means whatever upstream assigns to it.
     */
    fun migrateThemeNumber(prefs: AppPreferences): AppPreferences =
        prefs.updateInterfacePreferences {
            if (appThemeColorsValue == LEGACY_DUNE_THEME_NUMBER) {
                appThemeColors = AppThemeColors.DUNE
            }
            duneThemeNumberMigrated = true
        }

    val themeNumberMigration: DataMigration<AppPreferences> =
        object : DataMigration<AppPreferences> {
            override suspend fun shouldMigrate(currentData: AppPreferences): Boolean = needsThemeNumberMigration(currentData)

            override suspend fun migrate(currentData: AppPreferences): AppPreferences = migrateThemeNumber(currentData)

            override suspend fun cleanUp() {}
        }

    /**
     * The owner's settings as defaults for a new install: next up starts immediately, no
     * "still watching" pause, subtitles size 26 and bold. Existing installs keep what they saved.
     */
    fun withForkDefaults(prefs: AppPreferences): AppPreferences =
        prefs
            .updatePlaybackPreferences {
                autoPlayNextDelaySeconds = 0
                passOutProtectionMs = 0
            }.updateInterfacePreferences {
                subtitlesPreferences =
                    subtitlesPreferences
                        .toBuilder()
                        .apply {
                            fontSize = DEFAULT_SUBTITLE_SIZE
                            fontBold = true
                        }.build()
                hdrSubtitlesPreferences =
                    hdrSubtitlesPreferences
                        .toBuilder()
                        .apply {
                            fontSize = DEFAULT_SUBTITLE_SIZE
                            fontBold = true
                        }.build()
            }

    const val DEFAULT_SUBTITLE_SIZE = 26
}
