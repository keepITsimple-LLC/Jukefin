// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import java.util.UUID
import kotlin.random.Random

/**
 * One item a recipe could put into its playlist, as the order engine sees it (no Android, no network).
 *
 * @param group episodes: their show; movies and other videos: the source that found them (see [RecipeCatalog])
 * @param sourceIndex index in [PlaylistRecipe.sources] of the first source that found the item
 * @param runtimeTicks length in Jellyfin ticks (10,000 per millisecond), null if unknown
 * @param fileName the file name part of the item's path when the server returned one (fillers only)
 */
data class RecipeCandidate(
    val id: UUID,
    val group: String,
    val sourceIndex: Int,
    val season: Int? = null,
    val episode: Int? = null,
    val played: Boolean = false,
    val runtimeTicks: Long? = null,
    val name: String = "",
    val tags: List<String> = emptyList(),
    val fileName: String? = null,
)

/**
 * What the order engine made of a recipe.
 *
 * @param main the ordered main items, at most [PlaylistRecipe.maxItems]
 * @param entries the playlist: [main] with the fillers between them
 * @param matched main items that met every filter, before the length was applied
 * @param fillers fillers in [entries]
 * @param fillerPool fillers that were available after the exclusions
 * @param fillersShared [RecipeFiller.uniqueAcrossPlaylists] had to use fillers of the user's other smart playlists
 * because the rest did not cover every gap
 */
data class RecipeOrderResult(
    val main: List<RecipeCandidate>,
    val entries: List<RecipeCandidate>,
    val matched: Int,
    val fillers: Int,
    val fillerPool: Int,
    val fillersShared: Boolean = false,
)

/**
 * Orders a recipe's items (pure Kotlin; the random source is passed in so a seed gives the same result).
 *
 * Ported from the owner's earlier PC script: [RecipeOrderMode.EVEN_ROTATION] is its even pick, [RecipeOrderMode.BLOCKS]
 * its lead rotation, [RecipeOrderMode.ANCHOR] its pattern order, and [spread] its "no show twice in a row" step.
 */
object RecipeOrderEngine {
    /** Jellyfin ticks per minute */
    const val TICKS_PER_MINUTE = 600_000_000L

    /** @param usedElsewhere item ids in the user's other smart playlists, for [RecipeFiller.uniqueAcrossPlaylists] */
    fun build(
        recipe: PlaylistRecipe,
        main: List<RecipeCandidate>,
        fillers: List<RecipeCandidate>,
        random: Random,
        usedElsewhere: Set<UUID> = emptySet(),
    ): RecipeOrderResult {
        val eligible = eligible(recipe, main)
        if (recipe.allMatching) checkRecipeSize(eligible.size)
        val ordered = order(recipe, eligible, random)
        if (recipe.allMatching && ordered.size != eligible.size) throw IncompleteRotation()
        val filler = recipe.filler
        var pool = if (filler == null) emptyList() else fillerPool(filler, fillers, ordered)
        var shared = false
        if (filler != null && filler.uniqueAcrossPlaylists && usedElsewhere.isNotEmpty()) {
            val free = pool.filter { it.id !in usedElsewhere }
            if (free.size >= filler.perGap.coerceAtLeast(0) * (ordered.size - 1).coerceAtLeast(0)) {
                pool = free
            } else {
                shared = free.size < pool.size
            }
        }
        checkRecipeSize(ordered.size, filler?.perGap ?: 0, pool.size)
        val entries = insertFillers(ordered, pool, filler?.perGap ?: 0, random)
        return RecipeOrderResult(
            main = ordered,
            entries = entries,
            matched = eligible.size,
            fillers = entries.size - ordered.size,
            fillerPool = pool.size,
            fillersShared = shared,
        )
    }

    /**
     * Groups that may follow themselves although [RecipeOrder.noBackToBack] is on: the shows of
     * [RecipeSource.Show] sources with [RecipeSource.Show.allowBackToBack] (the earlier script's exempt shows).
     */
    fun backToBackGroups(recipe: PlaylistRecipe): Set<String> =
        recipe.sources
            .asSequence()
            .filterIsInstance<RecipeSource.Show>()
            .filter { it.allowBackToBack }
            .mapTo(HashSet()) { RecipeCatalog.showGroup(it.seriesId) }

    /** The main items that meet the filters the app checks itself (played state, runtime); each item once */
    fun eligible(
        recipe: PlaylistRecipe,
        items: List<RecipeCandidate>,
    ): List<RecipeCandidate> {
        val filters = recipe.filters
        val seen = HashSet<UUID>()
        return items.filter { item ->
            seen.add(item.id) &&
                !(filters.unwatchedOnly && item.played) &&
                runtimeAllowed(item.runtimeTicks, filters.minRuntimeMinutes, filters.maxRuntimeMinutes)
        }
    }

    fun runtimeAllowed(
        runtimeTicks: Long?,
        minMinutes: Int?,
        maxMinutes: Int?,
    ): Boolean {
        if (minMinutes == null && maxMinutes == null) return true
        val ticks = runtimeTicks ?: return false
        if (minMinutes != null && ticks < minMinutes * TICKS_PER_MINUTE) return false
        if (maxMinutes != null && ticks > maxMinutes * TICKS_PER_MINUTE) return false
        return true
    }

    /**
     * The main items in the recipe's order, cut to its length. With [PlaylistRecipe.watchedAfterUnwatched] (and
     * the unwatched filter off) the unwatched items are ordered first and the watched ones fill the rest.
     */
    fun order(
        recipe: PlaylistRecipe,
        items: List<RecipeCandidate>,
        random: Random,
    ): List<RecipeCandidate> {
        // Jukefin 2026-12-23: a real count, not an unbounded allocation or sentinel.
        val limit = if (recipe.allMatching) items.size else recipe.maxItems.coerceIn(1, PlaylistRecipe.MAX_MAX_ITEMS)
        return if (!recipe.filters.unwatchedOnly && recipe.watchedAfterUnwatched) {
            val first = orderMode(recipe, items.filter { !it.played }, limit, random)
            first + orderMode(recipe, items.filter { it.played }, limit - first.size, random)
        } else {
            orderMode(recipe, items, limit, random)
        }
    }

    private fun orderMode(
        recipe: PlaylistRecipe,
        items: List<RecipeCandidate>,
        limit: Int,
        random: Random,
    ): List<RecipeCandidate> {
        if (items.isEmpty() || limit <= 0) return emptyList()
        val order = recipe.order
        val exempt = if (order.noBackToBack) backToBackGroups(recipe) else emptySet()
        val anchorIndex = order.anchorSource
        if (recipe.allMatching && order.mode == RecipeOrderMode.ANCHOR && anchorIndex != null) {
            // Keep the rhythm while both sides have candidates, including the final partial run.
            val (anchors, others) = items.partition { it.sourceIndex == anchorIndex }
            val anchor = SourceRotator(groupQueues(anchors, order.episodesInOrder, random), random).drain()
            val rest = shuffle(others, others.size, order, random, exempt)
            val run = order.anchorRun.coerceIn(1, items.size)
            return buildList(items.size) {
                var next = 0
                for (clip in rest) {
                    val end = minOf(anchor.size, next + run)
                    addAll(anchor.subList(next, end))
                    next = end
                    add(clip)
                }
                addAll(anchor.subList(next, anchor.size))
            }
        }
        return when (order.mode) {
            RecipeOrderMode.SHUFFLE -> shuffle(items, limit, order, random, exempt)
            RecipeOrderMode.EVEN_ROTATION -> evenRotation(items, limit, order, random, exempt)
            RecipeOrderMode.BLOCKS -> blocks(items, limit, order, random)
            RecipeOrderMode.ANCHOR -> anchor(items, limit, order, random, exempt)
        }
    }

    /**
     * Each group's items in the order they are taken: season and episode order with [RecipeOrder.episodesInOrder]
     * (groups whose items carry episode numbers), otherwise random. Groups keep the order they first appear in.
     */
    internal fun groupQueues(
        items: List<RecipeCandidate>,
        inOrder: Boolean,
        random: Random,
    ): LinkedHashMap<String, ArrayDeque<RecipeCandidate>> {
        val byGroup = LinkedHashMap<String, MutableList<RecipeCandidate>>()
        items.forEach { byGroup.getOrPut(it.group) { mutableListOf() }.add(it) }
        val queues = LinkedHashMap<String, ArrayDeque<RecipeCandidate>>(byGroup.size)
        byGroup.forEach { (group, list) ->
            val sorted =
                if (inOrder && list.any { it.season != null || it.episode != null }) {
                    list.sortedWith(EPISODE_ORDER)
                } else {
                    list.shuffled(random)
                }
            queues[group] = ArrayDeque(sorted)
        }
        return queues
    }

    private val EPISODE_ORDER =
        compareBy<RecipeCandidate>({ it.season ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }, { it.name })

    /**
     * Random order that keeps each group's queue order (a random interleave). With random queues this is a plain
     * shuffle; with episodes in order each show still plays in order.
     */
    internal fun interleave(
        queues: Map<String, ArrayDeque<RecipeCandidate>>,
        random: Random,
    ): List<RecipeCandidate> {
        val live = queues.values.filter { it.isNotEmpty() }.map { ArrayDeque(it) }.toMutableList()
        var total = live.sumOf { it.size }
        val out = ArrayList<RecipeCandidate>(total)
        while (total > 0) {
            var pick = random.nextInt(total)
            var index = 0
            while (pick >= live[index].size) {
                pick -= live[index].size
                index++
            }
            out.add(live[index].removeFirst())
            if (live[index].isEmpty()) live.removeAt(index)
            total--
        }
        return out
    }

    private fun shuffle(
        items: List<RecipeCandidate>,
        limit: Int,
        order: RecipeOrder,
        random: Random,
        exempt: Set<String>,
    ): List<RecipeCandidate> {
        val queues = groupQueues(items, order.episodesInOrder, random)
        val all = interleave(queues, random)
        val picked = everyGroupOnce(all.take(limit).toMutableList(), all.drop(limit), queues.keys.toList())
        return if (order.noBackToBack) spread(picked, random, exempt) else picked
    }

    /**
     * When the length leaves groups out, every group gets at least one item: the first left-out item of a missing
     * group replaces the last item of the best-represented group (the earlier script's rule, so a small show does
     * not vanish from a long rotation). Stops when there are more groups than places.
     */
    internal fun everyGroupOnce(
        picked: MutableList<RecipeCandidate>,
        rest: List<RecipeCandidate>,
        groups: List<String>,
    ): List<RecipeCandidate> {
        if (rest.isEmpty() || picked.isEmpty()) return picked
        val counts = HashMap<String, Int>()
        picked.forEach { counts[it.group] = (counts[it.group] ?: 0) + 1 }
        for (group in groups) {
            if (counts.containsKey(group)) continue
            val candidate = rest.firstOrNull { it.group == group } ?: continue
            val (big, bigCount) = counts.maxByOrNull { it.value } ?: break
            if (bigCount < 2) break
            val position = picked.indexOfLast { it.group == big }
            picked[position] = candidate
            counts[big] = bigCount - 1
            counts[group] = 1
        }
        return picked
    }

    /** Round robin over the groups (a new random group order every pass) until [limit]; a group that runs out drops out */
    internal fun rotationPick(
        queues: Map<String, ArrayDeque<RecipeCandidate>>,
        limit: Int,
        random: Random,
    ): Map<String, ArrayDeque<RecipeCandidate>> {
        val live = LinkedHashMap<String, ArrayDeque<RecipeCandidate>>()
        queues.forEach { (group, queue) -> if (queue.isNotEmpty()) live[group] = ArrayDeque(queue) }
        val picked = LinkedHashMap<String, ArrayDeque<RecipeCandidate>>()
        var count = 0
        while (count < limit && live.isNotEmpty()) {
            for (group in live.keys.shuffled(random)) {
                if (count >= limit) break
                val queue = live.getValue(group)
                picked.getOrPut(group) { ArrayDeque() }.add(queue.removeFirst())
                count++
                if (queue.isEmpty()) live.remove(group)
            }
        }
        return picked
    }

    private fun evenRotation(
        items: List<RecipeCandidate>,
        limit: Int,
        order: RecipeOrder,
        random: Random,
        exempt: Set<String>,
    ): List<RecipeCandidate> {
        val picked = interleave(rotationPick(groupQueues(items, order.episodesInOrder, random), limit, random), random)
        return if (order.noBackToBack) spread(picked, random, exempt) else picked
    }

    /**
     * Items of one source in turn: its groups rotate (random group order every pass), each group in its queue order.
     */
    internal class SourceRotator(
        queues: Map<String, ArrayDeque<RecipeCandidate>>,
        private val random: Random,
    ) {
        private val live = LinkedHashMap<String, ArrayDeque<RecipeCandidate>>()
        private val pass = ArrayDeque<String>()

        init {
            queues.forEach { (group, queue) -> if (queue.isNotEmpty()) live[group] = ArrayDeque(queue) }
        }

        fun hasNext(): Boolean = live.isNotEmpty()

        fun next(): RecipeCandidate? {
            while (live.isNotEmpty()) {
                if (pass.isEmpty()) pass.addAll(live.keys.shuffled(random))
                val group = pass.removeFirst()
                val queue = live[group] ?: continue
                val item = queue.removeFirst()
                if (queue.isEmpty()) live.remove(group)
                return item
            }
            return null
        }

        fun drain(): List<RecipeCandidate> = generateSequence { next() }.toList()
    }

    private fun rotators(
        items: List<RecipeCandidate>,
        order: RecipeOrder,
        random: Random,
    ): Map<Int, SourceRotator> =
        items
            .groupBy { it.sourceIndex }
            .mapValues { (_, list) -> SourceRotator(groupQueues(list, order.episodesInOrder, random), random) }

    /**
     * [RecipeOrder.leadBlocks] once (the opening), then the cycle of [RecipeOrder.blocks] repeated: count items from
     * the block's source, then the next block. A source that runs out is skipped, in the opening as in the cycle;
     * items of sources no block names are not used.
     */
    private fun blocks(
        items: List<RecipeCandidate>,
        limit: Int,
        order: RecipeOrder,
        random: Random,
    ): List<RecipeCandidate> {
        val lead = order.leadBlocks.filter { it.count > 0 }
        val cycle = order.blocks.filter { it.count > 0 }
        if (cycle.isEmpty() && lead.isEmpty()) return emptyList()
        val bySource = rotators(items, order, random)
        val out = ArrayList<RecipeCandidate>()

        /** Plays [round] once; true if it added anything */
        fun play(round: List<RecipeBlock>): Boolean {
            var progress = false
            for (block in round) {
                if (out.size >= limit) break
                val rotator = bySource[block.sourceIndex] ?: continue
                repeat(block.count) {
                    if (out.size < limit) {
                        rotator.next()?.let {
                            out.add(it)
                            progress = true
                        }
                    }
                }
            }
            return progress
        }
        play(lead)
        if (cycle.isNotEmpty()) {
            while (out.size < limit && play(cycle)) Unit
        }
        return out
    }

    /** Source indices a Blocks order uses (opening and cycle) */
    fun blockSources(order: RecipeOrder): Set<Int> = (order.leadBlocks + order.blocks).filter { it.count > 0 }.map { it.sourceIndex }.toSet()

    /**
     * Runs of [RecipeOrder.anchorRun] items of the anchor source with one other item between runs, starting and
     * ending on a run. When the anchor runs short, the rhythm lasts while it can and the other items fill the rest,
     * spread so no group plays twice in a row where that can be avoided (some items of a dominating group are then
     * left out, as the earlier script did). Groups in [exempt] may repeat.
     */
    private fun anchor(
        items: List<RecipeCandidate>,
        limit: Int,
        order: RecipeOrder,
        random: Random,
        exempt: Set<String>,
    ): List<RecipeCandidate> {
        val anchorIndex = order.anchorSource ?: return shuffle(items, limit, order, random, exempt)
        val run = order.anchorRun.coerceAtLeast(1)
        val anchorItems = items.filter { it.sourceIndex == anchorIndex }
        val a = SourceRotator(groupQueues(anchorItems, order.episodesInOrder, random), random).drain()
        val others = items.filter { it.sourceIndex != anchorIndex }
        if (limit < run) {
            return (a.take(limit) + interleave(groupQueues(others, order.episodesInOrder, random), random)).take(limit)
        }
        val otherSlots = (limit - run) / (run + 1)
        val runs = minOf(otherSlots + 1, a.size / run)
        val full = runs == otherSlots + 1
        val patternOthers = if (full) otherSlots else maxOf(runs - 1, 0)
        val take = if (full) otherSlots else limit - runs * run
        var picked = interleave(rotationPick(groupQueues(others, order.episodesInOrder, random), take, random), random)
        if (order.noBackToBack && picked.map { it.group }.distinct().size > 1) picked = spread(picked, random, exempt)
        val inPattern = picked.take(patternOthers)
        var tail = picked.drop(patternOthers)
        val out = ArrayList<RecipeCandidate>(limit)
        for (r in 0 until runs) {
            out.addAll(a.subList(r * run, (r + 1) * run))
            if (r < inPattern.size) out.add(inPattern[r])
        }
        if (runs == 0) out.addAll(inPattern)
        if (tail.isNotEmpty()) {
            if (order.noBackToBack) {
                tail = dropSurplus(tail, exempt)
                tail = spread(tail, random, exempt)
                val last = out.lastOrNull()
                if (last != null && last.group !in exempt && tail.first().group == last.group) {
                    val k = tail.indexOfFirst { it.group != last.group }
                    if (k > 0) tail = listOf(tail[k]) + tail.subList(0, k) + tail.subList(k + 1, tail.size)
                }
            }
            out.addAll(tail)
        }
        return out.take(limit)
    }

    /**
     * Drops the last items of the biggest group until the rest can be spread with no group twice in a row. Groups in
     * [exempt] may repeat, so they are never dropped.
     */
    internal fun dropSurplus(
        items: List<RecipeCandidate>,
        exempt: Set<String> = emptySet(),
    ): List<RecipeCandidate> {
        val list = items.toMutableList()
        while (true) {
            val counts = list.groupingBy { it.group }.eachCount()
            if (counts.size <= 1) return list
            val (big, count) = counts.filterKeys { it !in exempt }.maxByOrNull { it.value } ?: return list
            if (count * 2 - 1 <= list.size) return list
            list.removeAt(list.indexOfLast { it.group == big })
        }
    }

    /**
     * Reorders so no two neighbours share a group where that can be avoided, keeping each group's order. Random
     * greedy (weighted by what is left), but the biggest group is taken whenever it would otherwise be stranded at
     * the end. When a repeat cannot be avoided (one group has more than half), the repeats come last. Groups in
     * [exempt] may follow themselves ([RecipeSource.Show.allowBackToBack]); the others are still kept apart.
     */
    fun spread(
        items: List<RecipeCandidate>,
        random: Random,
        exempt: Set<String> = emptySet(),
    ): List<RecipeCandidate> {
        if (items.size < 3 && items.map { it.group }.distinct().size < 2) return items
        val queues = LinkedHashMap<String, ArrayDeque<RecipeCandidate>>()
        items.forEach { queues.getOrPut(it.group) { ArrayDeque() }.add(it) }
        if (queues.size < 2) return items
        val out = ArrayList<RecipeCandidate>(items.size)
        var total = items.size
        var previous: String? = null
        while (total > 0) {
            var big: String? = null
            var bigCount = -1
            for ((group, queue) in queues) {
                if (group in exempt) continue
                val better = queue.size > bigCount || (queue.size == bigCount && big == previous)
                if (better) {
                    big = group
                    bigCount = queue.size
                }
            }
            val forced = big
            val choice =
                if (forced != null && forced != previous && bigCount * 2 - 1 >= total) {
                    forced
                } else {
                    val options = queues.keys.filter { it != previous || it in exempt }
                    if (options.isEmpty()) {
                        previous!!
                    } else {
                        var pick = random.nextInt(options.sumOf { queues.getValue(it).size })
                        options.first { group ->
                            val size = queues.getValue(group).size
                            (pick < size).also { if (!it) pick -= size }
                        }
                    }
                }
            val queue = queues.getValue(choice)
            out.add(queue.removeFirst())
            if (queue.isEmpty()) queues.remove(choice)
            previous = choice
            total--
        }
        return out
    }

    /** Smallest number of same-group neighbours of groups not in [exempt] any order of [items] must have */
    fun unavoidableRepeats(
        items: List<RecipeCandidate>,
        exempt: Set<String> = emptySet(),
    ): Int {
        if (items.isEmpty()) return 0
        val max = items.groupingBy { it.group }.eachCount().filterKeys { it !in exempt }.values.maxOrNull() ?: return 0
        return maxOf(0, 2 * max - items.size - 1)
    }

    /**
     * Fillers that may be used: not a main item, each once, not excluded by name, tag or whole word
     * ([RecipeFiller.excludeWords], in the name and in the file name when there is one; case-insensitive). With
     * [RecipeFiller.unwatchedOnly] only the unwatched ones, unless fewer than [RecipeFiller.perGap] unwatched ones
     * are left: then the watched ones are used again (the whole pool), so every gap still gets its fillers.
     */
    fun fillerPool(
        filler: RecipeFiller,
        fillers: List<RecipeCandidate>,
        main: List<RecipeCandidate>,
    ): List<RecipeCandidate> {
        val mainIds = main.mapTo(HashSet()) { it.id }
        val seen = HashSet<UUID>()
        val names = filler.excludeNameContains.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val tags = filler.excludeTags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val words = filler.excludeWords.map { it.trim() }.filter { it.isNotEmpty() }
        val pool =
            fillers.filter { item ->
                item.id !in mainIds &&
                    seen.add(item.id) &&
                    names.none { item.name.lowercase().contains(it) } &&
                    item.tags.none { it.lowercase() in tags } &&
                    words.none { word -> containsWord(item.name, word) || item.fileName?.let { containsWord(it, word) } == true }
            }
        if (!filler.unwatchedOnly) return pool
        val unwatched = pool.filter { !it.played }
        return if (unwatched.size >= filler.perGap.coerceAtLeast(1)) unwatched else pool
    }

    /**
     * Whether [text] contains [word] as a whole word, case-insensitive: the same as Python's `\bword\b` with
     * `re.IGNORECASE` (a word character is a letter, a digit or `_`). "Promo" is found in "Promo 2.0 Ad" and
     * "the PROMO.mkv", but not in "promo_bump.mp4" (`_` joins words) or "BringBackPromo".
     */
    fun containsWord(
        text: String,
        word: String,
    ): Boolean {
        if (word.isEmpty()) return false
        var from = 0
        while (from <= text.length - word.length) {
            val at = text.indexOf(word, from, ignoreCase = true)
            if (at < 0) return false
            if (wordBoundary(text, at) && wordBoundary(text, at + word.length)) return true
            from = at + 1
        }
        return false
    }

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    private fun wordBoundary(
        text: String,
        position: Int,
    ): Boolean {
        val before = position > 0 && isWordChar(text[position - 1])
        val after = position < text.length && isWordChar(text[position])
        return before != after
    }

    /**
     * Puts [perGap] fillers between every two main items (none before the first or after the last). Fillers are
     * drawn at random without repeats until the pool is used up, then the pool is shuffled again. One gap never
     * holds the same filler twice, so a pool smaller than [perGap] gives each gap the whole pool.
     */
    fun insertFillers(
        main: List<RecipeCandidate>,
        pool: List<RecipeCandidate>,
        perGap: Int,
        random: Random,
    ): List<RecipeCandidate> {
        if (perGap <= 0 || pool.isEmpty() || main.size < 2) return main
        val perGapUsed = minOf(perGap, pool.size)
        val deck = ArrayDeque<RecipeCandidate>()
        val out = ArrayList<RecipeCandidate>(main.size + (main.size - 1) * perGapUsed)
        main.forEachIndexed { index, item ->
            out.add(item)
            if (index < main.size - 1) {
                val inGap = HashSet<UUID>()
                repeat(perGapUsed) {
                    var position = deck.indexOfFirst { it.id !in inGap }
                    if (position < 0) {
                        deck.addAll(pool.shuffled(random))
                        position = deck.indexOfFirst { it.id !in inGap }
                    }
                    val filler = deck.removeAt(position)
                    inGap.add(filler.id)
                    out.add(filler)
                }
            }
        }
        return out
    }
}
