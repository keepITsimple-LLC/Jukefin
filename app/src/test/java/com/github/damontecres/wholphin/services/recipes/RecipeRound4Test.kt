// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

/** Round 4: back-to-back exceptions, whole-word filler exclusion, unique fillers, rebuild all */
class RecipeRound4Test {
    private val minute = RecipeOrderEngine.TICKS_PER_MINUTE

    private fun seriesId(name: String): UUID = UUID.nameUUIDFromBytes("series/$name".toByteArray())

    private fun show(
        name: String,
        count: Int,
        source: Int,
        played: Boolean = false,
    ) = (1..count).map {
        RecipeCandidate(
            id = UUID.nameUUIDFromBytes("$name/$it/$played".toByteArray()),
            group = RecipeCatalog.showGroup(seriesId(name)),
            sourceIndex = source,
            season = 1,
            episode = it,
            played = played,
            runtimeTicks = 22 * minute,
            name = "$name $it",
        )
    }

    private fun filler(
        n: Int,
        name: String = "bump $n",
        fileName: String? = null,
        played: Boolean = false,
    ) = RecipeCandidate(
        id = UUID.nameUUIDFromBytes("filler/$n".toByteArray()),
        group = "source:-1",
        sourceIndex = RecipeCatalog.FILLER_SOURCE,
        played = played,
        runtimeTicks = minute,
        name = name,
        fileName = fileName,
    )

    private fun showSource(
        name: String,
        allowBackToBack: Boolean = false,
    ) = RecipeSource.Show(seriesId(name), name, allowBackToBack = allowBackToBack)

    private fun recipe(
        sources: List<RecipeSource>,
        order: RecipeOrder,
        maxItems: Int = 150,
        filler: RecipeFiller? = null,
        filters: RecipeFilters = RecipeFilters(),
        id: UUID = UUID(0, 4),
        playlistId: UUID? = null,
        name: String = "test",
    ) = PlaylistRecipe(
        id = id,
        name = name,
        playlistId = playlistId,
        sources = sources,
        order = order,
        maxItems = maxItems,
        filler = filler,
        filters = filters,
    )

    private fun groupOf(name: String) = RecipeCatalog.showGroup(seriesId(name))

    private fun neighbours(
        list: List<RecipeCandidate>,
        group: String,
    ) = list.zipWithNext().count { (a, b) -> a.group == group && b.group == group }

    // 1. allowBackToBack

    @Test
    fun `back to back groups are the shows that allow it`() {
        val r = recipe(listOf(showSource("A", true), showSource("B"), RecipeSource.Genre("g")), RecipeOrder())
        assertEquals(setOf(groupOf("A")), RecipeOrderEngine.backToBackGroups(r))
    }

    @Test
    fun `spread keeps the other shows apart and lets the exempt one repeat`() {
        val items = show("A", 20, 0) + show("B", 5, 1) + show("C", 5, 2)
        val exempt = setOf(groupOf("A"))
        repeat(200) { seed ->
            val out = RecipeOrderEngine.spread(items.shuffled(Random(seed)), Random(seed), exempt)
            assertEquals(items.toSet(), out.toSet())
            assertEquals(items.size, out.size)
            assertEquals(0, neighbours(out, groupOf("B")))
            assertEquals(0, neighbours(out, groupOf("C")))
        }
        assertEquals(0, RecipeOrderEngine.unavoidableRepeats(items, exempt))
        assertEquals(9, RecipeOrderEngine.unavoidableRepeats(items))
    }

    @Test
    fun `an exempt show may follow itself while the other never does`() {
        val items = show("A", 10, 0) + show("B", 10, 1)
        val exempt = setOf(groupOf("A"))
        var exemptRepeats = 0
        repeat(50) { seed ->
            val out = RecipeOrderEngine.spread(items, Random(seed), exempt)
            assertEquals(0, neighbours(out, groupOf("B")))
            exemptRepeats += neighbours(out, groupOf("A"))
            val plain = RecipeOrderEngine.spread(items, Random(seed))
            assertEquals(0, neighbours(plain, groupOf("A")) + neighbours(plain, groupOf("B")))
        }
        assertTrue(exemptRepeats > 0)
    }

    @Test
    fun `even rotation with an exempt show keeps the others apart`() {
        val sources = listOf(showSource("A", true), showSource("B"), showSource("C"))
        val items = show("A", 30, 0) + show("B", 30, 1) + show("C", 30, 2)
        val r = recipe(sources, RecipeOrder(RecipeOrderMode.EVEN_ROTATION), maxItems = 60)
        repeat(30) { seed ->
            val main = RecipeOrderEngine.build(r, items, emptyList(), Random(seed)).main
            assertEquals(60, main.size)
            assertEquals(listOf(20, 20, 20), listOf("A", "B", "C").map { s -> main.count { it.group == groupOf(s) } })
            assertEquals(0, neighbours(main, groupOf("B")) + neighbours(main, groupOf("C")))
        }
    }

    @Test
    fun `shuffle with a dominating exempt show still separates the rest`() {
        val sources = listOf(showSource("A", true), showSource("B"), showSource("C"))
        val items = show("A", 40, 0) + show("B", 6, 1) + show("C", 6, 2)
        val r = recipe(sources, RecipeOrder(RecipeOrderMode.SHUFFLE))
        repeat(30) { seed ->
            val main = RecipeOrderEngine.build(r, items, emptyList(), Random(seed)).main
            assertEquals(52, main.size)
            assertEquals(0, neighbours(main, groupOf("B")) + neighbours(main, groupOf("C")))
        }
    }

    @Test
    fun `anchor tail drops no exempt items and keeps the others apart`() {
        val tail = show("A", 10, 1) + show("B", 2, 2)
        assertEquals(12, RecipeOrderEngine.dropSurplus(tail, setOf(groupOf("A"))).size)
        assertEquals(5, RecipeOrderEngine.dropSurplus(tail).size)
        // anchor X short (2 runs), others: exempt A (10) and B (3)
        val sources = listOf(showSource("X"), showSource("A", true), showSource("B"))
        val items = show("X", 4, 0) + show("A", 10, 1) + show("B", 3, 2)
        val r = recipe(sources, RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 2), maxItems = 30)
        repeat(30) { seed ->
            val main = RecipeOrderEngine.build(r, items, emptyList(), Random(seed)).main
            assertEquals(17, main.size)
            assertEquals(0, neighbours(main, groupOf("B")))
        }
    }

    // 2. excludeWords

    @Test
    fun `whole words like Python's word boundary, case-insensitive`() {
        val w = RecipeOrderEngine::containsWord
        assertTrue(w("Promo 2.0 Ad", "Promo"))
        assertTrue(w("the PROMO.mkv", "promo"))
        assertTrue(w("Promo", "Promo"))
        assertTrue(w("x-promo-y", "Promo"))
        assertTrue(w("BringBackPromo then Promo", "Promo"))
        assertFalse(w("BringBackPromo Trending", "Promo"))
        assertFalse(w("PromosBackAgain", "Promo"))
        assertFalse(w("promo_bump.mp4", "Promo"))
        assertFalse(w("Promo2", "Promo"))
        assertFalse(w("", "Promo"))
        assertFalse(w("Promo", ""))
    }

    @Test
    fun `excluded words match the name and the file name, mentions stay`() {
        val fillers =
            listOf(
                filler(1, "Promo 2.0 Ad"),
                filler(2, "Night bump", fileName = "S01E02 - Promo night.mkv"),
                filler(3, "BringBackPromo Trending", fileName = "BringBackPromo Trending.mp4"),
                filler(4, "PromosBackAgain"),
                filler(5, "Plain bump"),
            )
        val words = RecipeFiller(RecipeSource.Genre("bumps"), excludeWords = listOf(" promo "))
        assertEquals(listOf(3, 4, 5), RecipeOrderEngine.fillerPool(words, fillers, emptyList()).map { fillers.indexOf(it) + 1 })
        val names = RecipeFiller(RecipeSource.Genre("bumps"), excludeNameContains = listOf("promo"))
        assertEquals(listOf(2, 5), RecipeOrderEngine.fillerPool(names, fillers, emptyList()).map { fillers.indexOf(it) + 1 })
    }

    @Test
    fun `file name of a server path`() {
        assertEquals("Promo 01.mkv", RecipeCatalog.fileNameOf("/media/bumps/Season 1/Promo 01.mkv"))
        assertEquals("x.mp4", RecipeCatalog.fileNameOf("D:\\bumps\\x.mp4"))
        assertEquals("x.mp4", RecipeCatalog.fileNameOf("x.mp4"))
        assertNull(RecipeCatalog.fileNameOf("/media/bumps/"))
        assertNull(RecipeCatalog.fileNameOf(null))
    }

    // 3. uniqueAcrossPlaylists

    private val bumps = (1..20).map { filler(it) }

    private fun fillerRecipe(unique: Boolean = true) =
        recipe(
            listOf(showSource("A")),
            RecipeOrder(RecipeOrderMode.SHUFFLE),
            maxItems = 5,
            filler = RecipeFiller(RecipeSource.Genre("bumps"), perGap = 3, uniqueAcrossPlaylists = unique),
        )

    @Test
    fun `fillers of other playlists are left out while the rest covers every gap`() {
        val used = bumps.take(8).mapTo(HashSet()) { it.id }
        repeat(10) { seed ->
            val result = RecipeOrderEngine.build(fillerRecipe(), show("A", 5, 0), bumps, Random(seed), usedElsewhere = used)
            assertEquals(12, result.fillers)
            assertEquals(12, result.fillerPool)
            assertFalse(result.fillersShared)
            assertTrue(result.entries.none { it.id in used })
            assertEquals(12, result.entries.filter { it.sourceIndex == RecipeCatalog.FILLER_SOURCE }.distinctBy { it.id }.size)
        }
    }

    @Test
    fun `the whole pool is used when the rest is short`() {
        val used = bumps.take(9).mapTo(HashSet()) { it.id }
        val result = RecipeOrderEngine.build(fillerRecipe(), show("A", 5, 0), bumps, Random(1), usedElsewhere = used)
        assertEquals(20, result.fillerPool)
        assertTrue(result.fillersShared)
        assertEquals(12, result.fillers)
        val off = RecipeOrderEngine.build(fillerRecipe(unique = false), show("A", 5, 0), bumps, Random(1), usedElsewhere = used)
        assertEquals(20, off.fillerPool)
        assertFalse(off.fillersShared)
    }

    private class FakeGateway(
        val playlists: Map<UUID, List<UUID>>,
        val broken: Set<UUID> = emptySet(),
    ) : RecipePlaylistGateway {
        val read = ArrayList<UUID>()

        override suspend fun entries(playlistId: UUID): List<RecipePlaylistEntry>? {
            read.add(playlistId)
            if (playlistId in broken) throw IllegalStateException("unreadable")
            return playlists[playlistId]?.map { RecipePlaylistEntry(it, it.toString()) }
        }

        override suspend fun create(
            name: String,
            ids: List<UUID>,
        ): UUID = throw UnsupportedOperationException()

        override suspend fun named(name: String): List<UUID> = error("read only")

        override suspend fun replace(playlistId: UUID, ids: List<UUID>): Unit = error("read only")

        override suspend fun delete(playlistId: UUID) = throw UnsupportedOperationException()
    }

    @Test
    fun `other playlists are those of the user's other recipes with a filler`() =
        runTest {
            val p = (1..6).map { UUID(7, it.toLong()) }
            val withFiller = RecipeFiller(RecipeSource.Genre("bumps"))
            val me = recipe(listOf(showSource("A")), RecipeOrder(), filler = withFiller, id = UUID(1, 0), playlistId = p[0])
            val all =
                listOf(
                    me,
                    me.copy(id = UUID(1, 1), playlistId = p[1]),
                    me.copy(id = UUID(1, 2), playlistId = p[2], filler = null),
                    me.copy(id = UUID(1, 3), playlistId = null),
                    me.copy(id = UUID(1, 4), playlistId = p[0]),
                    me.copy(id = UUID(1, 5), playlistId = p[1]),
                    me.copy(id = UUID(1, 6), playlistId = p[3]),
                    me.copy(id = UUID(1, 7), playlistId = p[4]),
                )
            assertEquals(listOf(p[1], p[3], p[4]), RecipeFillerSharing.otherPlaylists(me, all))
            assertEquals(emptyList<UUID>(), RecipeFillerSharing.otherPlaylists(me.copy(filler = withFiller.copy(uniqueAcrossPlaylists = false)), all))
            assertEquals(emptyList<UUID>(), RecipeFillerSharing.otherPlaylists(me.copy(filler = null), all))
            // p[3] is gone (null), p[4] cannot be read: both skipped, no failure
            val gateway = FakeGateway(mapOf(p[1] to bumps.take(3).map { it.id }), broken = setOf(p[4]))
            assertEquals(bumps.take(3).mapTo(HashSet()) { it.id }, RecipeFillerSharing.usedElsewhere(me, all, gateway))
            assertEquals(listOf(p[1], p[3], p[4]), gateway.read)
        }

    /** Episodes of shows by series id; answers the unplayed filter like the server */
    private class FakeSource(
        val episodes: Map<UUID, List<RecipeItem>>,
    ) : RecipeItemSource {
        val queries = ArrayList<RecipeItemQuery>()

        override suspend fun items(query: RecipeItemQuery): List<RecipeItem> {
            queries.add(query)
            return episodes[query.parentId].orEmpty().filter { !query.unplayedOnly || !it.played }
        }
    }

    private fun items(
        name: String,
        unwatched: Int,
        watched: Int,
    ) = (1..unwatched + watched).map {
        RecipeItem(
            id = UUID.nameUUIDFromBytes("$name/item/$it".toByteArray()),
            type = RecipeItemType.EPISODE,
            name = "$name $it",
            seriesId = seriesId(name),
            season = 1,
            episode = it,
            played = it > unwatched,
            runtimeTicks = 22 * minute,
            path = "/shows/$name/$name $it.mkv",
        )
    }

    @Test
    fun `filler reads ask for the path and main reads do not`() =
        runTest {
            val server = FakeSource(mapOf(seriesId("A") to items("A", 5, 0), seriesId("F") to items("F", 9, 0)))
            val r = recipe(listOf(showSource("A")), RecipeOrder(), filler = RecipeFiller(showSource("F"), excludeWords = listOf("F")))
            val resolution = RecipeCatalog(server).resolve(r)
            assertTrue(server.queries.single { it.parentId == seriesId("F") }.withPath)
            assertFalse(server.queries.single { it.parentId == seriesId("A") }.withPath)
            assertEquals("F 1.mkv", resolution.fillers.first { it.name == "F 1" }.fileName)
        }

    // 4. rebuildAll

    @Test
    fun `rebuild all builds one after the other and lists the skipped ones with the reason`() =
        runTest {
            val recipes = (0..3).map { recipe(listOf(showSource("A")), RecipeOrder(), id = UUID(2, it.toLong()), name = "p$it") }
            val order = ArrayList<String>()
            val end =
                RecipeBuildAll.run(recipes) { index, r ->
                    order.add("$index:${r.name}")
                    when (index) {
                        1 -> RecipeBuildState.Failed(r.id, r.name, "p1 is playing in this app.")
                        3 -> RecipeBuildState.Failed(r.id, r.name, "Nothing matches.")
                        else -> RecipeBuildState.Done(r.id, r.name, UUID(3, index.toLong()), 10, 27, false)
                    }
                }
            assertEquals(listOf("0:p0", "1:p1", "2:p2", "3:p3"), order)
            assertEquals(listOf("p0", "p2"), end.built)
            assertEquals(listOf("p1" to "p1 is playing in this app.", "p3" to "Nothing matches."), end.skipped)
            assertEquals(RecipeBuildState.AllDone(emptyList(), emptyList()), RecipeBuildAll.run(emptyList()) { _, _ -> error("no build") })
        }

    // JSON

    @Test
    fun `a recipe written by 1_1_2-66 reads with the round 4 defaults`() {
        val old =
            """{"id":"00000000-0000-0004-0000-000000000001","name":"old","playlistId":null,""" +
                """"sources":[{"type":"show","seriesId":"00000000-0000-0005-0000-000000000001","label":"A","seasons":[],"includeSpecials":false}],""" +
                """"filters":{"unwatchedOnly":true},""" +
                """"order":{"mode":"ANCHOR","blocks":[],"leadBlocks":[],"anchorSource":0,"anchorRun":2,"noBackToBack":true,"episodesInOrder":false},""" +
                """"filler":{"source":{"type":"genre","genre":"bumps","kind":"BOTH","label":"bumps"},"perGap":3,""" +
                """"excludeNameContains":[],"excludeTags":["t"],"unwatchedOnly":true},"maxItems":150,"version":1}"""
        val recipe = RecipeStoreLayout.decodeJson(old)
        val show = recipe.sources.single() as RecipeSource.Show
        assertFalse(show.allowBackToBack)
        assertEquals(emptyList<String>(), recipe.filler!!.excludeWords)
        assertTrue(recipe.filler!!.uniqueAcrossPlaylists)
        assertEquals(listOf("t"), recipe.filler!!.excludeTags)
        assertEquals(RecipeOrderMode.ANCHOR, recipe.order.mode)
    }

    @Test
    fun `a recipe with every round 4 field round-trips equal`() {
        val recipe =
            recipe(
                listOf(showSource("A", true), showSource("B")),
                RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 1, anchorRun = 3),
                filler =
                    RecipeFiller(
                        showSource("F"),
                        perGap = 2,
                        excludeTags = listOf("t"),
                        unwatchedOnly = true,
                        excludeWords = listOf("Promo", "Spot"),
                        uniqueAcrossPlaylists = false,
                    ),
                playlistId = UUID(9, 9),
            )
        val back = RecipeStoreLayout.decodeJson(RecipeStoreLayout.encodeJson(recipe))
        assertEquals(recipe, back)
        assertTrue((back.sources[0] as RecipeSource.Show).allowBackToBack)
        assertEquals(RecipeStoreLayout.decodeAll(RecipeStoreLayout.encode(recipe)), listOf(recipe))
    }

    // Unchanged behaviour

    @Test
    fun `recipes without the round 4 fields order exactly as 1_1_2-66`() {
        val shows = listOf("A", "B", "C", "D")
        val sources = shows.map { showSource(it) }
        val main = show("A", 40, 0) + show("B", 12, 1) + show("C", 7, 2) + show("D", 3, 3) + show("A", 5, 0, played = true)
        val bumpsWithTags = bumps.mapIndexed { i, b -> if (i % 5 == 0) b.copy(tags = listOf("T")) else b }
        val filler = RecipeFiller(RecipeSource.Genre("bumps"), perGap = 3, excludeTags = listOf("t"), excludeNameContains = listOf("bump 1"))
        val orders =
            listOf(
                RecipeOrder(RecipeOrderMode.SHUFFLE),
                RecipeOrder(RecipeOrderMode.SHUFFLE, noBackToBack = false),
                RecipeOrder(RecipeOrderMode.EVEN_ROTATION),
                RecipeOrder(RecipeOrderMode.EVEN_ROTATION, episodesInOrder = true),
                RecipeOrder(RecipeOrderMode.BLOCKS, blocks = listOf(RecipeBlock(0, 1), RecipeBlock(1, 1)), leadBlocks = listOf(RecipeBlock(0, 2), RecipeBlock(1, 2))),
                RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 1, anchorRun = 2),
                RecipeOrder(RecipeOrderMode.ANCHOR, anchorSource = 0, anchorRun = 3),
            )
        var compared = 0
        for (order in orders) {
            for (withFiller in listOf(false, true)) {
                for (maxItems in listOf(10, 30, 150)) {
                    val r = recipe(sources, order, maxItems = maxItems, filler = if (withFiller) filler else null)
                    repeat(15) { seed ->
                        val now = RecipeOrderEngine.build(r, main, bumpsWithTags, Random(seed))
                        val before = RecipeOrderEngine66.build(r, main, bumpsWithTags, Random(seed))
                        assertEquals("$order $withFiller $maxItems $seed", before.entries.map { it.id }, now.entries.map { it.id })
                        assertEquals(before.matched, now.matched)
                        assertEquals(before.fillerPool, now.fillerPool)
                        assertFalse(now.fillersShared)
                        compared++
                    }
                }
            }
        }
        assertEquals(7 * 2 * 3 * 15, compared)
    }
}
