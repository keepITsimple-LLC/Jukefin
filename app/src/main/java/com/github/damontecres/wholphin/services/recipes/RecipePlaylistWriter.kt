// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import java.util.UUID

/** What [RecipePlaylistWriter] is doing, for progress sentences */
sealed interface RecipeWriteStep {
    data object Replacing : RecipeWriteStep

    data object Creating : RecipeWriteStep

    data object Checking : RecipeWriteStep
}

sealed interface RecipeWriteOutcome {
    val playlistId: UUID
    val created: Boolean

    data class Written(
        override val playlistId: UUID,
        override val created: Boolean,
    ) : RecipeWriteOutcome

    /**
     * The playlist reads back differently from what was written.
     *
     * @param found entries the playlist holds now
     * @param samePrefix leading entries that match
     */
    data class Mismatch(
        override val playlistId: UUID,
        override val created: Boolean,
        val expected: Int,
        val found: Int,
        val samePrefix: Int,
    ) : RecipeWriteOutcome
}

/** One durable intent per server/user/recipe. Retain it until the recipe link has also been verified. */
data class WriteIntent(
    val name: String,
    val target: UUID?,
    val original: List<UUID>,
    val desired: List<UUID>,
    val creating: Boolean,
    val requested: UUID? = target,
)

interface WriteJournal {
    fun read(): WriteIntent?
    fun save(value: WriteIntent)
    fun finish()
}

class PlaylistConflict(message: String) : IllegalStateException(message)

/** Replace the full membership in one request. Never fall back to emptying the original. */
class RecipePlaylistWriter(
    private val gateway: RecipePlaylistGateway,
    private val journal: WriteJournal? = null,
    private val beforeWrite: suspend () -> Unit = {},
) {
    private suspend fun read(id: UUID): List<UUID>? {
        val rows = gateway.entries(id) ?: return null
        val keys = rows.mapNotNull { it.entryId?.takeIf(String::isNotBlank) }
        // Jellyfin can return the compact media UUID as PlaylistItemId for every row.
        // In that format a repeated bumper has a repeated key. Retain every position;
        // the full ordered media list is compared before replacement and on readback.
        if (keys.toSet().size != rows.size && rows.any { it.entryId != it.itemId.toString().replace("-", "") }) {
            throw PlaylistConflict("Incomplete playlist entry IDs")
        }
        return rows.map { it.itemId }
    }

    suspend fun write(
        playlistId: UUID?,
        name: String,
        ids: List<UUID>,
        onStep: (RecipeWriteStep) -> Unit = {},
    ): RecipeWriteOutcome {
        require(ids.isNotEmpty()) { "Nothing to write" }
        checkRecipeSize(ids.size) // Jukefin 2026-12-23: before accessing a journal or server.
        val pending = journal?.read()
        if (pending != null && (pending.name != name ||
                (playlistId != pending.requested && (pending.target == null || playlistId != pending.target)))) {
            throw PlaylistConflict("An unfinished write belongs to a different target")
        }
        if (pending?.creating == true && pending.requested != null && pending.requested != pending.target && read(pending.requested) != null) {
            throw PlaylistConflict("Original playlist reappeared during recovery")
        }
        val target = if (pending == null) playlistId else pending.target
        val existing = target?.let { read(it) }
        if (pending != null && target != null) {
            if (existing == pending.desired) return RecipeWriteOutcome.Written(target, pending.creating)
            if (existing != pending.original || pending.creating) throw PlaylistConflict("Playlist changed during recovery")
        }
        val desired = if (pending?.creating == true) pending.desired else ids
        val creating = existing == null
        val written: UUID
        if (target != null && existing != null) {
            written = target
            if (existing != desired) {
                onStep(RecipeWriteStep.Replacing)
                beforeWrite()
                if (read(target) != existing) throw PlaylistConflict("Playlist changed before replacement")
                journal?.save(WriteIntent(name, target, existing, desired, false))
                try {
                    gateway.replace(target, desired)
                } catch (ex: kotlinx.coroutines.CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    if (read(target) != desired) throw ex
                }
            }
        } else {
            onStep(RecipeWriteStep.Creating)
            beforeWrite()
            val matches = gateway.named(name)
            val intent = WriteIntent(name, null, emptyList(), desired, true, playlistId)
            written = when {
                matches.isEmpty() -> {
                    journal?.save(intent)
                    gateway.create(name, desired)
                }
                pending?.creating == true && matches.size == 1 && read(matches.single()) == desired -> matches.single()
                else -> throw PlaylistConflict("A playlist with this name already exists")
            }
            journal?.save(intent.copy(target = written))
        }
        onStep(RecipeWriteStep.Checking)
        val back = read(written).orEmpty()
        if (back == desired) return RecipeWriteOutcome.Written(written, creating)
        return RecipeWriteOutcome.Mismatch(written, creating, desired.size, back.size, back.zip(desired).takeWhile { it.first == it.second }.size)
    }
}
