// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForkPreferencesTest {
    private fun prefsWithThemeNumber(number: Int): AppPreferences =
        AppPreferences
            .newBuilder()
            .apply {
                interfacePreferences =
                    InterfacePreferences
                        .newBuilder()
                        .apply { appThemeColorsValue = number }
                        .build()
            }.build()

    @Test
    fun `legacy DUNE number becomes DUNE`() {
        val old = prefsWithThemeNumber(ForkPreferences.LEGACY_DUNE_THEME_NUMBER)
        assertTrue(ForkPreferences.needsThemeNumberMigration(old))

        val migrated = ForkPreferences.migrateThemeNumber(old)

        assertEquals(AppThemeColors.DUNE, migrated.interfacePreferences.appThemeColors)
        assertFalse(ForkPreferences.needsThemeNumberMigration(migrated))
    }

    @Test
    fun `stock themes keep their value`() {
        for (theme in ForkPreferences.themeOrder) {
            val migrated = ForkPreferences.migrateThemeNumber(prefsWithThemeNumber(theme.number))
            assertEquals(theme, migrated.interfacePreferences.appThemeColors)
            assertFalse(ForkPreferences.needsThemeNumberMigration(migrated))
        }
    }

    @Test
    fun `number 8 saved after the migration is left alone`() {
        val migrated = ForkPreferences.migrateThemeNumber(prefsWithThemeNumber(AppThemeColors.BLUE_VALUE))
        val later =
            migrated.updateInterfacePreferences {
                appThemeColorsValue = ForkPreferences.LEGACY_DUNE_THEME_NUMBER
            }

        assertFalse(ForkPreferences.needsThemeNumberMigration(later))
        assertEquals(
            ForkPreferences.LEGACY_DUNE_THEME_NUMBER,
            later.interfacePreferences.appThemeColorsValue,
        )
    }

    @Test
    fun `picker index maps both ways for every theme`() {
        ForkPreferences.themeOrder.forEachIndexed { index, theme ->
            assertEquals(theme, ForkPreferences.themeForIndex(index))
            assertEquals(index, ForkPreferences.indexOfTheme(theme))
        }
        assertEquals(AppThemeColors.PURPLE, ForkPreferences.themeForIndex(99))
        assertEquals(0, ForkPreferences.indexOfTheme(AppThemeColors.UNRECOGNIZED))
    }

    @Test
    fun `DUNE number is out of the upstream range`() {
        assertTrue(AppThemeColors.DUNE_VALUE >= 100)
    }

    @Test
    fun `new installs start with the fork defaults`() {
        val defaults = AppPreferencesSerializer().defaultValue

        assertEquals(AppThemeColors.DUNE, defaults.interfacePreferences.appThemeColors)
        assertEquals(0, defaults.playbackPreferences.autoPlayNextDelaySeconds)
        assertEquals(0L, defaults.playbackPreferences.passOutProtectionMs)
        assertEquals(26, defaults.interfacePreferences.subtitlesPreferences.fontSize)
        assertTrue(defaults.interfacePreferences.subtitlesPreferences.fontBold)
    }
}
