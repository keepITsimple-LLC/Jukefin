// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.recipes

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import timber.log.Timber
import java.util.UUID
import java.util.zip.CRC32

/**
 * How recipes are kept in the user's Jellyfin display preferences (id [PREFERENCES_ID], client [CLIENT]): one
 * recipe per `CustomPrefs` entry, pure Kotlin so it is unit tested.
 *
 * Key layout (measured on Jellyfin 12.4 as a normal user: single values of 4 MB and 1,000 entries round-trip, and
 * one POST replaces the whole map, so a recipe is always written in one request):
 * - `recipe.<id>` holds the recipe's JSON when it is at most [CHUNK] characters (a 60-source recipe of shows is
 *   about 8 KB, so it fits one value).
 * - A longer recipe is split: `recipe.<id>` holds `parts:<n>:<length>:<crc32>` and `recipe.<id>.1` ... `recipe.<id>.<n>`
 *   hold the pieces. The small chunk keeps every value far below any limit another server version might have.
 * - Other keys (the server adds a few of its own) are left alone. A broken or half-written recipe (bad JSON,
 *   missing piece, wrong length or checksum) is skipped and logged.
 */
object RecipeStoreLayout {
    const val PREFERENCES_ID = "playlist-recipes"
    const val CLIENT = "jukefin-recipes"
    const val KEY_PREFIX = "recipe."
    const val CHUNK = 16_000
    private const val PARTS = "parts:"

    val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
            coerceInputValues = true
            classDiscriminator = "type"
        }

    private val sourceTypes = setOf("show", "collection", "genre", "tag", "studio", "person", "library")

    fun key(recipeId: UUID): String = KEY_PREFIX + recipeId

    /** Whether [key] belongs to the recipe [recipeId] (its main key or one of its pieces) */
    fun belongsTo(
        key: String,
        recipeId: UUID,
    ): Boolean {
        val main = key(recipeId)
        return key == main || key.startsWith("$main.")
    }

    // Jukefin 2026-12-23. Older clients ignore unknown flags and would overwrite a long
    // playlist with a fixed-length one. A structured limit makes them skip only this recipe.
    fun encodeJson(recipe: PlaylistRecipe): String {
        val fields = json.encodeToJsonElement(PlaylistRecipe.serializer(), recipe).jsonObject.toMutableMap()
        fields.remove("allMatching")
        if (recipe.allMatching) {
            fields["maxItems"] = JsonObject(mapOf("all" to JsonPrimitive(true), "fixed" to JsonPrimitive(recipe.maxItems)))
        }
        return JsonObject(fields).toString()
    }

    /** The entries that store [recipe] */
    fun encode(recipe: PlaylistRecipe): Map<String, String> {
        val text = encodeJson(recipe)
        val main = key(recipe.id)
        if (text.length <= CHUNK) return mapOf(main to text)
        val pieces = text.chunked(CHUNK)
        val out = LinkedHashMap<String, String>()
        out[main] = "$PARTS${pieces.size}:${text.length}:${crc(text)}"
        pieces.forEachIndexed { index, piece -> out["$main.${index + 1}"] = piece }
        return out
    }

    /** [prefs] with [recipe] put in (replacing all its old entries) */
    fun put(
        prefs: Map<String, String?>,
        recipe: PlaylistRecipe,
    ): Map<String, String?> = remove(prefs, recipe.id) + encode(recipe)

    /** [prefs] without the entries of [recipeId] */
    fun remove(
        prefs: Map<String, String?>,
        recipeId: UUID,
    ): Map<String, String?> = prefs.filterKeys { !belongsTo(it, recipeId) }

    /** Every readable recipe in [prefs]; broken ones are skipped and logged */
    fun decodeAll(prefs: Map<String, String?>): List<PlaylistRecipe> =
        prefs.keys
            .filter { it.startsWith(KEY_PREFIX) && it.length == KEY_PREFIX.length + 36 }
            .mapNotNull { key -> decode(prefs, key) }

    private fun decode(
        prefs: Map<String, String?>,
        key: String,
    ): PlaylistRecipe? {
        val value = prefs[key] ?: return null
        val text =
            if (value.startsWith(PARTS)) {
                join(prefs, key, value) ?: return null
            } else {
                value
            }
        return try {
            decodeJson(text).takeIf { it.id.toString() == key.removePrefix(KEY_PREFIX) }
                ?: run {
                    Timber.w("Recipe %s: id in the value does not match the key; skipped", key)
                    null
                }
        } catch (ex: Exception) {
            Timber.w("Recipe %s unreadable, skipped: %s", key, ex.message)
            null
        }
    }

    private fun join(
        prefs: Map<String, String?>,
        key: String,
        header: String,
    ): String? {
        val parts = header.removePrefix(PARTS).split(':')
        val count = parts.getOrNull(0)?.toIntOrNull()
        val length = parts.getOrNull(1)?.toIntOrNull()
        val checksum = parts.getOrNull(2)
        if (count == null || length == null || checksum == null || count !in 1..10_000 || length !in 1..(count * CHUNK)) {
            Timber.w("Recipe %s: bad header, skipped", key)
            return null
        }
        val builder = StringBuilder(minOf(length, CHUNK))
        for (i in 1..count) {
            val piece = prefs["$key.$i"]
            if (piece == null) {
                Timber.w("Recipe %s: piece %s of %s missing, skipped", key, i, count)
                return null
            }
            if (piece.length > CHUNK || piece.length > length - builder.length) return null
            builder.append(piece)
        }
        val text = builder.toString()
        if (text.length != length || crc(text) != checksum) {
            Timber.w("Recipe %s: pieces do not match the header (half written?), skipped", key)
            return null
        }
        return text
    }

    /**
     * Reads one recipe's JSON. Unknown fields are ignored; sources of a type this version does not know (written by
     * a newer version) are left out, and so is a filler whose source is unknown.
     */
    fun decodeJson(text: String): PlaylistRecipe {
        val element = json.parseToJsonElement(text).jsonObject
        val cleaned =
            buildMap {
                putAll(element)
                (element["maxItems"] as? JsonObject)?.let { length ->
                    require(length["all"] == JsonPrimitive(true))
                    val fixed = (length["fixed"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                    require(fixed != null && fixed in 1..PlaylistRecipe.MAX_MAX_ITEMS)
                    put("maxItems", JsonPrimitive(fixed))
                    put("allMatching", JsonPrimitive(true))
                }
                (element["sources"] as? JsonArray)?.let { sources ->
                    val known = sources.filter { knownSource(it) }
                    if (known.size != sources.size) {
                        Timber.w("Recipe: %s source(s) of an unknown type left out", sources.size - known.size)
                    }
                    put("sources", JsonArray(known))
                }
                (element["filler"] as? JsonObject)?.let { filler ->
                    if (!knownSource(filler["source"])) remove("filler")
                }
            }
        return json.decodeFromJsonElement(PlaylistRecipe.serializer(), JsonObject(cleaned))
    }

    private fun knownSource(element: kotlinx.serialization.json.JsonElement?): Boolean {
        val type = ((element as? JsonObject)?.get("type") as? JsonPrimitive)?.contentOrNull
        return type in sourceTypes
    }

    private fun crc(text: String): String = CRC32().apply { update(text.toByteArray(Charsets.UTF_8)) }.value.toString(16)
}
