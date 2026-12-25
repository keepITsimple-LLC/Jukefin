// Jukefin, 2026-12-23. GPL-2.0. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

class AllMatchingTest {
    private val base = PlaylistRecipe(UUID(0, 1), "Rotation", sources = listOf(RecipeSource.Genre("Comedy")))

    private fun all() = RecipeStoreLayout.decodeJson(
        """{"id":"${base.id}","name":"Rotation","sources":[{"type":"genre","genre":"Comedy"}],"allMatching":true}""",
    )

    private fun episodes(count: Int) = List(count) { RecipeCandidate(UUID(0, it.toLong()), "show", 0, episode = it) }

    private class Membership(var rows: List<RecipePlaylistEntry>) : RecipePlaylistGateway {
        var writes = 0
        override suspend fun entries(playlistId: UUID) = rows
        override suspend fun replace(playlistId: UUID, ids: List<UUID>) {
            writes++
            rows = ids.map { RecipePlaylistEntry(it, it.toString().replace("-", "")) }
        }
        override suspend fun create(name: String, ids: List<UUID>): UUID = error("Unexpected create")
        override suspend fun named(name: String): List<UUID> = error("Unexpected search")
        override suspend fun delete(playlistId: UUID): Unit = error("Unexpected delete")
    }

    @Test
    fun repeatedBumpersRoundTripWhenTheEntryKeyIsTheMediaId() = kotlinx.coroutines.runBlocking {
        val items = episodes(501).map { it.id }
        val bumps = (1..4).map { UUID(5, it.toLong()) }
        val ids = List(2_001) { if (it % 4 == 0) items[it / 4] else bumps[(it / 4 + it % 4) % 4] }
        val store = Membership(emptyList())
        val writer = RecipePlaylistWriter(store)
        val expected = RecipeWriteOutcome.Written(base.id, false)
        assertEquals(expected, writer.write(base.id, "List", ids))
        assertEquals(505, store.rows.map { it.entryId }.distinct().size)
        assertEquals(ids, store.rows.map { it.itemId })
        assertEquals(expected, writer.write(base.id, "List", ids))
        assertEquals(1, store.writes)
        assertEquals(expected, writer.write(base.id, "List", ids.reversed()))
        assertEquals(ids.reversed(), store.rows.map { it.itemId })
        assertEquals(2, store.writes)
    }

    @Test
    fun invalidOrConflictingEntryKeysStillPreventReplacement() = kotlinx.coroutines.runBlocking {
        val a = UUID(5, 1)
        val b = UUID(5, 2)
        val first = RecipePlaylistEntry(a, a.toString().replace("-", ""))
        for (bad in listOf(first.copy(itemId = b), first.copy(entryId = " "), first.copy(entryId = null))) {
            val store = Membership(listOf(first, bad))
            val error = runCatching { RecipePlaylistWriter(store).write(base.id, "List", listOf(b)) }.exceptionOrNull()
            assertEquals(PlaylistConflict::class.java, error?.javaClass)
            assertEquals(0, store.writes)
        }
        val opaque = RecipePlaylistEntry(a, "ambiguous")
        val store = Membership(listOf(opaque, opaque))
        val error = runCatching { RecipePlaylistWriter(store).write(base.id, "List", listOf(b)) }.exceptionOrNull()
        assertEquals(PlaylistConflict::class.java, error?.javaClass)
        assertEquals(0, store.writes)
    }

    @Test
    fun fixedLengthOffsetsCountSkippedServerRows() = kotlinx.coroutines.runBlocking {
        val offsets = mutableListOf<Int>()
        val raw = (0..500).map { if (it == 499) null else it }
        val read = readRecipePages<Int>(false) { start ->
            offsets.add(start)
            raw.size to raw.drop(start).take(500)
        }
        assertEquals(listOf(0, 500), offsets)
        assertEquals(500, read.size)
        assertEquals(raw.filterNotNull(), read)
        assertEquals(500, read.last())
        val strictOffsets = mutableListOf<Int>()
        val strict = runCatching {
            readRecipePages<Int>(true) { start ->
                strictOffsets.add(start)
                raw.size to raw.drop(start).take(500)
            }
        }.exceptionOrNull()
        assertEquals(IncompleteRecipeSource::class.java, strict?.javaClass)
        assertEquals(listOf(0), strictOffsets)
        val sparse = readRecipePages<Int>(false) { offset ->
            if (offset == 0) 502 to List(500) { null } else 502 to listOf(42, 43)
        }
        assertEquals(listOf(42, 43), sparse)
    }

    @Test
    fun completeSourcePagesMustNotEndAtTheFirstShortPage() = kotlinx.coroutines.runBlocking {
        val offsets = mutableListOf<Int>()
        val read = readRecipePages<Int>(true) { offset ->
            offsets.add(offset)
            601 to (offset until minOf(601, offset + 300)).toList()
        }
        assertEquals(listOf(0, 300, 600), offsets)
        assertEquals((0..600).toList(), read)
        val stalled = runCatching { readRecipePages<Int>(true) { 700 to emptyList() } }.exceptionOrNull()
        assertEquals(IncompleteRecipeSource::class.java, stalled?.javaClass)
        val changed = runCatching { readRecipePages<Int>(true) { (if (it == 0) 3 else 2) to listOf(it) } }.exceptionOrNull()
        assertEquals(IncompleteRecipeSource::class.java, changed?.javaClass)
        val tooLarge = runCatching { readRecipePages<Int>(true) { 20_001 to listOf(it) } }.exceptionOrNull()
        assertEquals(IncompleteRecipeSource::class.java, tooLarge?.javaClass)
    }

    @Test
    fun anchorKeepsThePartialRunAndAllTheTail() {
        val recipe = all().copy(
            sources = listOf(RecipeSource.Genre("A"), RecipeSource.Genre("B")),
            order = RecipeOrder(mode = RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 2, episodesInOrder = true),
        )
        val a = episodes(701)
        val b = episodes(4).map { it.copy(id = UUID(1, it.id.leastSignificantBits), group = "B", sourceIndex = 1) }
        val result = RecipeOrderEngine.build(recipe, a + b, emptyList(), Random(3))
        assertEquals(a + b, result.main.partition { it.sourceIndex == 0 }.let { it.first + it.second })
        assertEquals(listOf(0, 0, 1, 0, 0, 1), result.main.take(6).map { it.sourceIndex })
    }

    @Test
    fun blocksCannotSilentlyDiscardAMatchingSource() {
        val recipe = all().copy(
            sources = listOf(RecipeSource.Genre("A"), RecipeSource.Genre("B")),
            order = RecipeOrder(mode = RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 1))),
        )
        val items = episodes(4) + RecipeCandidate(UUID(1, 44), "B", 1)
        val problem = runCatching { RecipeOrderEngine.build(recipe, items, emptyList(), Random(4)) }.exceptionOrNull()
        assertEquals("IncompleteRotation", problem?.javaClass?.simpleName)
        val cycle = recipe.order.copy(blocks = recipe.order.blocks + RecipeBlock(1, 1))
        assertEquals(items.toSet(), RecipeOrderEngine.build(recipe.copy(order = cycle), items, emptyList(), Random(4)).main.toSet())
    }

    @Test
    fun optInIsNeverReadAsAnOrdinaryCappedRecipeByOldClients() {
        val r = all().copy(maxItems = 37, playlistId = UUID(7, 5))
        val text = RecipeStoreLayout.encodeJson(r)
        // 1.2.3 reads a numeric maxItems and ignores unknown keys. It must skip this entry, not truncate it.
        assertEquals(true, runCatching { RecipeStoreLayout.json.decodeFromString(PlaylistRecipe.serializer(), text) }.isFailure)
        assertEquals(listOf(r), RecipeStoreLayout.decodeAll(RecipeStoreLayout.encode(r)))
        val fixed = r.copy(allMatching = false)
        assertEquals(fixed, RecipeStoreLayout.json.decodeFromString(PlaylistRecipe.serializer(), RecipeStoreLayout.encodeJson(fixed)))
        assertEquals(37, RecipeOrderEngine.build(fixed, episodes(700), emptyList(), Random(1)).main.size)
    }

    @Test
    fun watchedLastAndShortBumperDeckWorkWithAllMatches() {
        val r = all().copy(
            filters = RecipeFilters(unwatchedOnly = false),
            watchedAfterUnwatched = true,
            order = RecipeOrder(mode = RecipeOrderMode.EVEN_ROTATION),
            filler = RecipeFiller(RecipeSource.Genre("Breaks"), perGap = 3, unwatchedOnly = true),
        )
        val items = episodes(650).mapIndexed { i, e -> e.copy(played = i % 2 == 0) }
        val bumps = (1..4).map { RecipeCandidate(UUID(5, it.toLong()), "clip", -1, played = it == 4) }
        val result = RecipeOrderEngine.build(r, items, bumps, Random(6), setOf(bumps.first().id))
        assertEquals(650, result.main.size)
        assertEquals(items.sortedBy { it.played }.map { it.played }, result.main.map { it.played })
        assertEquals(true, result.fillersShared)
        assertEquals(1_947, result.fillers)
        assertEquals(3, result.fillerPool)
        result.entries.chunked(4).dropLast(1).forEach { assertEquals(bumps.take(3).toSet(), it.drop(1).toSet()) }
    }

    @Test
    fun singleDeckFitsTheOldRecipeAndCrossesTheOldCapOnlyOnRequest() {
        val fixed = base.copy(filler = RecipeFiller(RecipeSource.Genre("clips")))
        val pool = List(1_600) { RecipeCandidate(UUID(4, it.toLong()), "bump", -1) }
        val short = RecipeOrderEngine.build(fixed, episodes(501), pool, Random(9))
        assertEquals(597, short.entries.size)
        val full = RecipeOrderEngine.build(fixed.copy(allMatching = true), episodes(501), pool, Random(9))
        assertEquals(2_001, full.entries.size)
        assertEquals(2_001, full.entries.map { it.id }.distinct().size)
        assertEquals(0, RecipeOrderEngine.build(all(), emptyList(), pool, Random(9)).entries.size)
        val none = RecipeOrderEngine.build(fixed.copy(allMatching = true), episodes(1), pool, Random(9))
        assertEquals(1, none.entries.size)
    }

    @Test
    fun limitCountsActualFillersAndNeverTruncates() {
        val main = episodes(5_001)
        val filler = RecipeFiller(RecipeSource.Genre("Bumps"))
        val recipe = all().copy(filler = filler)
        val bumps = List(3) { RecipeCandidate(UUID(1, it.toLong()), "bumps", -1) }
        val problem = runCatching { RecipeOrderEngine.build(recipe, main, bumps, Random(1)) }.exceptionOrNull()
        assertEquals("RecipeTooLarge", problem?.javaClass?.simpleName)
        val short = RecipeOrderEngine.build(recipe, main, bumps.take(2), Random(1))
        assertEquals(5_001, short.main.size)
        assertEquals(15_001, short.entries.size)
        assertEquals(main.size, RecipeOrderEngine.build(recipe, main, emptyList(), Random(1)).entries.size)
        val exact = RecipeOrderEngine.build(all(), episodes(20_000), emptyList(), Random(1))
        assertEquals(20_000, exact.entries.size)
    }

    @Test
    fun optInUsesEveryEligibleIdBeyondTheNumericMaximum() {
        val items = episodes(1_301)
        val recipe = all().copy(filters = RecipeFilters(unwatchedOnly = true))
        val actual = RecipeOrderEngine.build(recipe, items + items.first() + items.first().copy(id = UUID(2, 4), played = true), emptyList(), Random(1))
        assertEquals(1_301, actual.main.size)
        assertEquals(items.toSet(), actual.entries.toSet())
        assertEquals(150, RecipeOrderEngine.build(base, items, emptyList(), Random(2)).main.size)
    }
}
