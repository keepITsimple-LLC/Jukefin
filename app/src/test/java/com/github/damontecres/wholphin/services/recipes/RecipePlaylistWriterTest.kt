// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RecipePlaylistWriterTest {
    /** Playlists in memory; entry ids are unique per added entry, like the server's */
    private class FakeGateway(
        val dropOnAdd: Int = 0,
    ) : RecipePlaylistGateway {
        val playlists = LinkedHashMap<UUID, MutableList<RecipePlaylistEntry>>()
        val names = HashMap<UUID, String>()
        var calls = mutableListOf<String>()
        private var nextEntry = 0
        private var nextPlaylist = 1L

        override suspend fun entries(playlistId: UUID): List<RecipePlaylistEntry>? = playlists[playlistId]?.toList()

        override suspend fun create(
            name: String,
            ids: List<UUID>,
        ): UUID {
            val id = UUID(77, nextPlaylist++)
            playlists[id] = mutableListOf()
            names[id] = name
            calls.add("create ${ids.size}")
            playlists[id] = ids.drop(dropOnAdd).map { RecipePlaylistEntry(it, "e${nextEntry++}") }.toMutableList()
            return id
        }

        override suspend fun named(name: String) = names.filterValues { it == name }.keys.toList()

        override suspend fun replace(playlistId: UUID, ids: List<UUID>) {
            calls.add("replace ${ids.size}")
            playlists[playlistId] = ids.drop(dropOnAdd).map { RecipePlaylistEntry(it, "e${nextEntry++}") }.toMutableList()
        }

        override suspend fun delete(playlistId: UUID) {
            playlists.remove(playlistId)
        }
    }

    private fun ids(
        n: Int,
        salt: Long = 0,
    ) = (0 until n).map { UUID(salt, it.toLong()) }

    @Test
    fun `an existing playlist is replaced in place without a clear`() =
        runTest {
            val gateway = FakeGateway()
            val writer = RecipePlaylistWriter(gateway)
            val first = writer.write(null, "P", ids(250, 1))
            assertTrue(first is RecipeWriteOutcome.Written && first.created)
            assertEquals(listOf("create 250"), gateway.calls)
            gateway.calls.clear()
            val second = ids(130, 2) + ids(5, 1)
            val outcome = writer.write(first.playlistId, "P", second)
            assertEquals(RecipeWriteOutcome.Written(first.playlistId, created = false), outcome)
            assertEquals(second, gateway.playlists.getValue(first.playlistId).map { it.itemId })
            assertEquals(listOf("replace 135"), gateway.calls)
            assertEquals(1, gateway.playlists.size)
        }

    @Test
    fun `a playlist that no longer exists is created again`() =
        runTest {
            val gateway = FakeGateway()
            val gone = UUID(5, 5)
            val outcome = RecipePlaylistWriter(gateway).write(gone, "Name", ids(3))
            assertTrue(outcome.created)
            assertNotEquals(gone, outcome.playlistId)
            assertEquals("Name", gateway.names[outcome.playlistId])
            assertEquals(ids(3), gateway.playlists.getValue(outcome.playlistId).map { it.itemId })
        }

    @Test
    fun `a playlist that reads back differently is reported`() =
        runTest {
            val gateway = FakeGateway(dropOnAdd = 1)
            val outcome = RecipePlaylistWriter(gateway).write(null, "P", ids(25))
            assertTrue(outcome is RecipeWriteOutcome.Mismatch)
            outcome as RecipeWriteOutcome.Mismatch
            assertEquals(25, outcome.expected)
            assertEquals(24, outcome.found)
            assertEquals(0, outcome.samePrefix)
        }

    @Test
    fun `steps are reported`() =
        runTest {
            val steps = mutableListOf<RecipeWriteStep>()
            RecipePlaylistWriter(FakeGateway()).write(null, "P", ids(5)) { steps.add(it) }
            assertEquals(
                listOf(
                    RecipeWriteStep.Creating,
                    RecipeWriteStep.Checking,
                ),
                steps,
            )
        }
}

class RecipeSuggestTest {
    private val a = UUID(1, 1)
    private val b = UUID(1, 2)
    private val bumps = UUID(1, 3)
    private val minute = RecipeOrderEngine.TICKS_PER_MINUTE

    private fun ep(series: UUID) = RecipeSuggestEntry(series, "Show ${series.leastSignificantBits}", 22 * minute)

    private fun bump() = RecipeSuggestEntry(bumps, "Bumps", minute / 2)

    @Test
    fun `shows most episodes first and the bump show as filler`() {
        val entries =
            listOf(ep(a), bump(), bump(), bump(), ep(b), bump(), bump(), bump(), ep(a), bump(), bump(), bump(), ep(a))
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Mix", entries)!!
        assertEquals(listOf(a, b), recipe.sources.map { (it as RecipeSource.Show).seriesId })
        assertEquals("Show 1", recipe.sources.first().label)
        assertEquals(bumps, (recipe.filler!!.source as RecipeSource.Show).seriesId)
        assertEquals(3, recipe.filler!!.perGap)
        assertEquals(UUID(8, 8), recipe.playlistId)
        assertEquals("Mix", recipe.name)
        assertEquals(4, recipe.maxItems)
        assertEquals(RecipeOrderMode.EVEN_ROTATION, recipe.order.mode)
        assertNull(RecipeRules.problem(recipe))
    }

    @Test
    fun `one show without fillers is a shuffle`() {
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "One", List(5) { ep(a) })!!
        assertEquals(1, recipe.sources.size)
        assertNull(recipe.filler)
        assertEquals(RecipeOrderMode.SHUFFLE, recipe.order.mode)
    }

    @Test
    fun `short clips at the start are not a filler`() {
        val entries = listOf(bump(), bump(), ep(a), ep(b), ep(a))
        val recipe = RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "X", entries)!!
        assertNull(recipe.filler)
        assertEquals(3, recipe.sources.size)
    }

    @Test
    fun `a playlist without episodes gives nothing`() {
        assertNull(RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Movies", List(3) { RecipeSuggestEntry(null, null, 90 * minute) }))
        assertNull(RecipeSuggest.fromEntries(UUID(9, 9), UUID(8, 8), "Empty", emptyList()))
    }
}

class RecipeRulesTest {
    private val ok =
        PlaylistRecipe(id = UUID(0, 1), name = "ok", sources = listOf(RecipeSource.Genre("Drama"), RecipeSource.Tag("x")))

    @Test
    fun `a good recipe has no problem`() {
        assertNull(RecipeRules.problem(ok))
        assertNull(RecipeRules.problem(ok.copy(order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(1, 2))))))
        assertNull(RecipeRules.problem(ok.copy(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 1))))
        assertNull(RecipeRules.problem(ok.copy(filler = RecipeFiller(RecipeSource.Tag("b"), perGap = 5), maxItems = 500)))
    }

    @Test
    fun `every problem is named`() {
        val bad =
            listOf(
                ok.copy(name = " "),
                ok.copy(sources = emptyList()),
                ok.copy(sources = List(61) { RecipeSource.Genre("g$it") }),
                ok.copy(maxItems = 0),
                ok.copy(maxItems = 501),
                ok.copy(filler = RecipeFiller(RecipeSource.Tag("b"), perGap = 0)),
                ok.copy(filler = RecipeFiller(RecipeSource.Tag("b"), perGap = 6)),
                ok.copy(filters = RecipeFilters(yearFrom = 2000, yearTo = 1999)),
                ok.copy(order = RecipeOrder(RecipeOrderMode.BLOCKS)),
                ok.copy(order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(2, 1)))),
                ok.copy(order = RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 0)))),
                ok.copy(order = RecipeOrder(RecipeOrderMode.ANCHOR)),
                ok.copy(order = RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 0)),
            )
        bad.forEachIndexed { index, recipe -> assertTrue("case $index", RecipeRules.problem(recipe) != null) }
    }
}
