// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RecipeCollectionsTest {
    private fun c(
        n: Long,
        childCount: Int?,
    ) = RecipeCollectionInfo(UUID(3, n), "Collection $n", childCount)

    @Test
    fun `empty collections are left out and the rest carry their count`() =
        runTest {
            val asked = mutableListOf<UUID>()
            val options =
                RecipeCollections.options(
                    listOf(c(1, 0), c(2, 5), c(3, 0), c(4, 1)),
                    detail = { "$it items" },
                ) { id ->
                    asked.add(id)
                    0
                }
            assertEquals(listOf(UUID(3, 2), UUID(3, 4)), options.map { it.id })
            assertEquals(listOf("5 items", "1 items"), options.map { it.detail })
            assertEquals("Collection 2", options.first().name)
            assertTrue("no extra requests when the server sends ChildCount", asked.isEmpty())
        }

    @Test
    fun `collections without a ChildCount are counted, a few at a time`() =
        runTest {
            val members = mapOf(UUID(3, 1) to 0, UUID(3, 2) to 3, UUID(3, 3) to 7)
            var running = 0
            var most = 0
            val options =
                RecipeCollections.options(
                    (1L..9L).map { c(it, null) },
                    detail = { "$it items" },
                    parallel = 2,
                ) { id ->
                    running++
                    most = maxOf(most, running)
                    kotlinx.coroutines.yield()
                    running--
                    members[id] ?: 0
                }
            assertEquals(listOf(UUID(3, 2), UUID(3, 3)), options.map { it.id })
            assertEquals(listOf("3 items", "7 items"), options.map { it.detail })
            assertTrue("at most 2 at a time, was $most", most <= 2)
        }

    @Test
    fun `a server with only empty collections offers none`() =
        runTest {
            assertEquals(0, RecipeCollections.options((1L..36L).map { c(it, 0) }, detail = { "$it" }) { 0 }.size)
        }
}
