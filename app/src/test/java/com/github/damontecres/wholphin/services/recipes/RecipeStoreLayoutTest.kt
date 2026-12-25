// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RecipeStoreLayoutTest {
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")

    private fun everySource(): List<RecipeSource> =
        listOf(
            RecipeSource.Show(UUID(1, 1), "Show one", seasons = listOf(1, 3), includeSpecials = true),
            RecipeSource.Collection(UUID(1, 2), "Box set"),
            RecipeSource.Genre("Comedy", RecipeMediaKind.SHOWS),
            RecipeSource.Tag("action", RecipeMediaKind.MOVIES, label = "Action tag"),
            RecipeSource.Studio("A Network", RecipeMediaKind.BOTH),
            RecipeSource.Person(UUID(1, 3), "An Actor"),
            RecipeSource.Library(UUID(1, 4), "Movies"),
        )

    private fun full(sources: List<RecipeSource> = everySource()) =
        PlaylistRecipe(
            id = id,
            name = "Everything \"quoted\" \u00e9",
            playlistId = UUID(9, 9),
            sources = sources,
            filters =
                RecipeFilters(
                    unwatchedOnly = false,
                    yearFrom = 1990,
                    yearTo = 1999,
                    officialRatings = listOf("PG", "PG-13"),
                    minCommunityRating = 7.5,
                    favoritesOnly = true,
                    minRuntimeMinutes = 10,
                    maxRuntimeMinutes = 200,
                ),
            order =
                RecipeOrder(
                    mode = RecipeOrderMode.BLOCKS,
                    blocks = listOf(RecipeBlock(0, 2), RecipeBlock(1, 1)),
                    anchorSource = 1,
                    anchorRun = 3,
                    noBackToBack = false,
                    episodesInOrder = true,
                ),
            filler = RecipeFiller(RecipeSource.Show(UUID(2, 2), "Bumps"), perGap = 2, excludeNameContains = listOf("x"), excludeTags = listOf("y")),
            maxItems = 321,
            watchedAfterUnwatched = true,
            lastBuiltAt = 1_765_000_000_000L,
        )

    @Test
    fun `every source type round trips`() {
        everySource().forEach { source ->
            val recipe = full(listOf(source)).copy(filler = RecipeFiller(source))
            assertEquals(recipe, RecipeStoreLayout.decodeJson(RecipeStoreLayout.encodeJson(recipe)))
        }
    }

    @Test
    fun `a full recipe round trips through the preferences`() {
        val recipe = full()
        val prefs: Map<String, String?> = mapOf("chromecastVersion" to "stable", "tvhome" to null) + RecipeStoreLayout.encode(recipe)
        assertEquals(listOf(recipe), RecipeStoreLayout.decodeAll(prefs))
    }

    @Test
    fun `defaults round trip`() {
        val recipe = PlaylistRecipe(id = id, name = "n", sources = listOf(RecipeSource.Genre("Drama")))
        assertEquals(recipe, RecipeStoreLayout.decodeJson(RecipeStoreLayout.encodeJson(recipe)))
    }

    @Test
    fun `the json names the source type`() {
        val text = RecipeStoreLayout.encodeJson(full(listOf(RecipeSource.Show(UUID(1, 1), "S"))))
        assertTrue(text, text.contains("\"type\":\"show\""))
        assertTrue(text, text.contains("\"seriesId\":\"00000000-0000-0001-0000-000000000001\""))
    }

    @Test
    fun `unknown fields from a newer version are ignored`() {
        val text =
            """
            {"id":"$id","name":"future","futureTop":{"a":[1,2]},"version":7,
             "sources":[{"type":"genre","genre":"Drama","kind":"MOVIES","label":"Drama","newField":true}],
             "filters":{"unwatchedOnly":true,"futureFilter":3},
             "order":{"mode":"ZIGZAG","noBackToBack":false,"futureOrder":"x"},
             "filler":{"source":{"type":"tag","tag":"bump"},"perGap":2,"futureFiller":1}}
            """.trimIndent()
        val recipe = RecipeStoreLayout.decodeJson(text)
        assertEquals("future", recipe.name)
        assertEquals(listOf(RecipeSource.Genre("Drama", RecipeMediaKind.MOVIES)), recipe.sources)
        assertEquals(RecipeOrderMode.SHUFFLE, recipe.order.mode)
        assertFalse(recipe.order.noBackToBack)
        assertEquals(RecipeFiller(RecipeSource.Tag("bump"), perGap = 2), recipe.filler)
        assertEquals(7, recipe.version)
    }

    @Test
    fun `sources of an unknown type are left out, the rest is kept`() {
        val text =
            """
            {"id":"$id","name":"n","sources":[{"type":"smartfolder","x":1},{"type":"tag","tag":"a"}],
             "filler":{"source":{"type":"hologram"},"perGap":1}}
            """.trimIndent()
        val recipe = RecipeStoreLayout.decodeJson(text)
        assertEquals(listOf(RecipeSource.Tag("a")), recipe.sources)
        assertNull(recipe.filler)
    }

    @Test
    fun `a 60-source recipe is split into pieces and read back`() {
        val sources = (0 until 60).map { RecipeSource.Show(UUID(5, it.toLong()), "A rather long show name number $it ".repeat(8)) }
        val recipe = full(sources).copy(order = RecipeOrder(RecipeOrderMode.EVEN_ROTATION))
        val entries = RecipeStoreLayout.encode(recipe)
        assertTrue(entries.size > 2)
        assertTrue(entries.values.all { it.length <= RecipeStoreLayout.CHUNK })
        assertEquals(listOf(recipe), RecipeStoreLayout.decodeAll(entries))
    }

    @Test
    fun `a 60-source recipe of ordinary names fits one value`() {
        val sources = (0 until 60).map { RecipeSource.Show(UUID(5, it.toLong()), "Show $it") }
        val recipe = full(sources)
        val entries = RecipeStoreLayout.encode(recipe)
        assertEquals(1, entries.size)
        assertEquals(listOf(recipe), RecipeStoreLayout.decodeAll(entries))
    }

    @Test
    fun `a broken or half-written recipe is skipped and the others are read`() {
        val good = full().copy(id = UUID(7, 7), name = "good")
        val long =
            full((0 until 60).map { RecipeSource.Show(UUID(5, it.toLong()), "Long name $it ".repeat(20)) }).copy(id = UUID(8, 8))
        val longEntries = RecipeStoreLayout.encode(long)
        val base = RecipeStoreLayout.encode(good)
        // missing piece
        assertEquals(listOf(good), RecipeStoreLayout.decodeAll(base + longEntries.filterKeys { !it.endsWith(".2") }))
        // changed piece (checksum)
        val changed = longEntries.mapValues { (k, v) -> if (k.endsWith(".1")) v.replaceFirst('L', 'M') else v }
        assertEquals(listOf(good), RecipeStoreLayout.decodeAll(base + changed))
        // bad JSON and bad header
        val bad = mapOf(RecipeStoreLayout.key(UUID(3, 3)) to "{\"id\":", RecipeStoreLayout.key(UUID(4, 4)) to "parts:x:y:z")
        assertEquals(listOf(good), RecipeStoreLayout.decodeAll(base + bad))
        // id in the value differs from the key
        val moved = mapOf(RecipeStoreLayout.key(UUID(6, 6)) to RecipeStoreLayout.encodeJson(good))
        assertEquals(listOf(good), RecipeStoreLayout.decodeAll(base + moved))
        // all pieces present
        assertEquals(setOf(good, long), RecipeStoreLayout.decodeAll(base + longEntries).toSet())
    }

    @Test
    fun `put replaces every old entry of the recipe and leaves others alone`() {
        val long = full((0 until 60).map { RecipeSource.Show(UUID(5, it.toLong()), "Long name $it ".repeat(20)) })
        val other = full().copy(id = UUID(7, 7))
        var prefs: Map<String, String?> = mapOf("skipBackLength" to "15000") + RecipeStoreLayout.encode(other)
        prefs = RecipeStoreLayout.put(prefs, long)
        val short = long.copy(sources = listOf(RecipeSource.Genre("Drama")))
        prefs = RecipeStoreLayout.put(prefs, short)
        assertEquals(1, prefs.keys.count { RecipeStoreLayout.belongsTo(it, id) })
        assertEquals("15000", prefs["skipBackLength"])
        assertEquals(setOf(short, other), RecipeStoreLayout.decodeAll(prefs).toSet())
        prefs = RecipeStoreLayout.remove(prefs, id)
        assertEquals(listOf(other), RecipeStoreLayout.decodeAll(prefs))
        assertEquals("15000", prefs["skipBackLength"])
    }
}
