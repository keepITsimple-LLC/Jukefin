// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import com.github.damontecres.wholphin.ui.recipes.PickerPurpose
import com.github.damontecres.wholphin.ui.recipes.RecipePickerState
import com.github.damontecres.wholphin.ui.recipes.asSmartCopy
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class Round5InteractionTest {
    private val a = UUID(0, 1)
    private val b = UUID(0, 2)

    @Test fun sameTitleAndChangingSearchRetainBothIds() {
        val old = RecipeOption(a, "Series", "1995")
        val remake = RecipeOption(b, "Series", "2024")
        val start = RecipePickerState(PickerPurpose.SOURCES, RecipeOptionKind.SHOWS, RecipeMediaKind.BOTH,
            true, true, options = listOf(old), remaining = 2)
        val found = start.toggled(old, "full").copy(search = "2024", options = listOf(remake))
        assertFalse(found.checked(remake))
        val both = found.toggled(remake, "full")
        assertEquals(listOf(old, remake), both.selectedOptions.values.toList())
        assertEquals("full", both.toggled(RecipeOption(UUID(0, 3), "Third"), "full").notice)
        assertTrue(both.toggled(remake, "full").checked(old))
    }

    @Test fun preferStringIdentityForRatings() {
        val picker = RecipePickerState(PickerPurpose.RATINGS, RecipeOptionKind.OFFICIAL_RATINGS,
            RecipeMediaKind.BOTH, false, true, selected = setOf("PG"))
        assertTrue(picker.toggled(RecipeOption(null, "PG"), "full").selected.isEmpty())
    }

    @Test fun mixedConversionIsDetached() {
        val ep = RecipeSuggestEntry(a, "Series", 12000000000L)
        val list = RecipeSuggest.fromEntries(a, b, "P", listOf(ep, RecipeSuggestEntry(null, null, 64000000000L), ep))!!
        val draft = list.asSmartCopy("Smart P")
        assertNotEquals(list.id, draft.id)
        assertNull(draft.playlistId)
        assertEquals(b, list.playlistId)
    }

    @Test fun remoteQueueMatchesOnlyAnExactPlaylist() {
        assertTrue(PlaylistGuard.matches(a, "$a:2", emptyList()))
        assertTrue(PlaylistGuard.matches(a, "queue:2", listOf(a.toString().replace("-", "") + ":2")))
        assertFalse(PlaylistGuard.matches(a, "$b:1", listOf("queue:4")))
    }
}
