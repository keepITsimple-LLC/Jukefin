// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import android.content.Context
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Synchronous writes on the build IO dispatcher. No server URLs, tokens or media paths. */
class LocalWriteJournal(context: Context, server: UUID, user: UUID, recipe: UUID) : WriteJournal {
    private val prefs = context.getSharedPreferences("playlist_writes", Context.MODE_PRIVATE)
    private val key = "$server:$user:$recipe"

    override fun read(): WriteIntent? = prefs.getString(key, null)?.let { encoded ->
        val fields = Json.decodeFromString<List<String>>(encoded)
        check(fields.size == 6)
        fun ids(value: String) = if (value.isEmpty()) emptyList() else value.split(',').map(UUID::fromString)
        WriteIntent(fields[0], fields[1].takeIf { it.isNotEmpty() }?.let(UUID::fromString), ids(fields[2]), ids(fields[3]), fields[4].toBooleanStrict(),
            fields[5].takeIf { it.isNotEmpty() }?.let(UUID::fromString))
    }

    override fun save(value: WriteIntent) {
        val encoded = Json.encodeToString(listOf(value.name, value.target?.toString().orEmpty(),
            value.original.joinToString(","), value.desired.joinToString(","), value.creating.toString(),
            value.requested?.toString().orEmpty()))
        check(prefs.edit().putString(key, encoded).commit()) { "Could not record playlist change" }
    }

    override fun finish() {
        check(prefs.edit().remove(key).commit()) { "Could not finalize playlist change" }
    }
}
