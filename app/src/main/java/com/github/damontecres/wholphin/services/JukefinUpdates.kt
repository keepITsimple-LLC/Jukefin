// Jukefin fork: added 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.util.Version
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest

// Release information is ephemeral, never stored as a trusted installation request.
data class Release(
    val version: Version,
    val downloadUrl: String,
    val body: String?,
    val size: Long,
    val digest: String,
)

object JukefinUpdates {
    private const val REPOSITORY = "keepITsimple-LLC/Jukefin"
    const val LATEST = "https://api.github.com/repos/$REPOSITORY/releases/latest"
    const val APPLICATION_ID = "llc.keepitsimple.jukefin"
    private const val MAX_BYTES = 256L * 1024 * 1024
    private val stable = Regex("v(0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})")
    private val checksum = Regex("sha256:[0-9a-f]{64}")
    private val platforms = setOf("armeabi-v7a", "arm64-v8a", "x86_64")

    fun due(last: Long, now: Long) = last <= 0 || now < last || now - last >= 43_200_000L
    fun newer(release: Release, installed: Version) = release.version.isGreaterThan(installed)

    private fun urls(tag: String, abis: List<String>): List<Pair<String, String>> {
        val supported = abis.filter { it in platforms }.distinct()
        if (supported.isEmpty() || !stable.matches(tag)) return emptyList()
        return (supported.map { "-$it" } + "").map { suffix ->
            val name = "Jukefin-${tag.drop(1)}$suffix.apk"
            name to "https://github.com/$REPOSITORY/releases/download/$tag/$name"
        }
    }

    fun allowed(release: Release, abis: List<String>) =
        urls(release.version.toString(), abis).any { it.second == release.downloadUrl }

    fun cdn(location: String): Boolean = runCatching {
        val u = URI(location)
        u.scheme == "https" && u.rawAuthority == "release-assets.githubusercontent.com" &&
            u.rawFragment == null && u.rawPath.startsWith("/github-production-release-asset/")
    }.getOrDefault(false)

    fun parse(text: String, abis: List<String>): Release? {
        val info = Json.parseToJsonElement(text).jsonObject
        if (info["draft"]?.jsonPrimitive?.booleanOrNull != false ||
            info["prerelease"]?.jsonPrimitive?.booleanOrNull != false
        ) return null
        val tag = info["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
        val assets = info["assets"] as? JsonArray ?: return null
        for ((name, url) in urls(tag, abis)) {
            val candidates = assets.filterIsInstance<JsonObject>().filter { it["name"]?.jsonPrimitive?.contentOrNull == name }
            if (candidates.isEmpty()) continue
            val file = candidates.singleOrNull() ?: return null
            if (file["state"]?.jsonPrimitive?.contentOrNull != "uploaded" ||
                file["browser_download_url"]?.jsonPrimitive?.contentOrNull != url
            ) return null
            val bytes = file["size"]?.jsonPrimitive?.longOrNull ?: return null
            val sha = file["digest"]?.jsonPrimitive?.contentOrNull ?: return null
            if (bytes !in 1..MAX_BYTES || !checksum.matches(sha)) return null
            return Release(Version.fromString(tag), url, info["body"]?.jsonPrimitive?.contentOrNull?.take(10000), bytes, sha.removePrefix("sha256:"))
        }
        return null
    }

    fun transfer(release: Release, input: InputStream, out: OutputStream, progress: (Long) -> Unit) {
        require(release.size in 1..MAX_BYTES)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n == -1) break
            total += n
            check(total <= release.size) { "Download exceeds the published size." }
            digest.update(buffer, 0, n)
            out.write(buffer, 0, n)
            progress(total)
        }
        check(total == release.size && digest.digest().joinToString("") { "%02x".format(it) } == release.digest) {
            "The downloaded file does not match the published APK."
        }
    }

    fun acceptArchive(
        release: Release,
        packageName: String?,
        versionName: String?,
        versionCode: Long,
        installedCode: Long,
        downloadedSigners: Set<String>,
        currentSigners: Set<String>,
    ): Boolean = packageName == APPLICATION_ID && versionName == release.version.toString().removePrefix("v") &&
        versionCode > installedCode && currentSigners.isNotEmpty() && downloadedSigners == currentSigners
}
