// Jukefin fork: modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.test

import com.github.damontecres.wholphin.services.JukefinUpdates as Policy
import com.github.damontecres.wholphin.util.Version
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class TestUpdateChecker {
    private val tag = "v1.3.0"
    private val base = "https://github.com/keepITsimple-LLC/Jukefin/releases/download/$tag/"
    private val arm = listOf("arm64-v8a", "armeabi-v7a")
    private val installed = Version.fromString("1.2.0")
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private fun asset(suffix: String = ""): String {
        val name = "Jukefin-1.3.0$suffix.apk"
        return """{"name":"$name","state":"uploaded","size":3,"browser_download_url":"$base$name","digest":"sha256:$hash"}"""
    }
    private fun feed(assets: String = asset()) =
        """{"name":"A release title, not a version","tag_name":"$tag","draft":false,"prerelease":false,"body":"Notes","assets":[$assets]}"""
    private fun select(json: String) = Policy.parse(json, arm)
    @Test fun onlyThisFork() = assertEquals("https://api.github.com/repos/keepITsimple-LLC/Jukefin/releases/latest", Policy.LATEST)
    @Test fun usesTagAndShowsNotes() {
        val release = select(feed())!!
        assertEquals("Notes", release.body)
        assertEquals("v1.3.0", release.version.toString())
    }
    @Test fun preferFirstSupportedSplitThenUniversal() {
        val json = feed(listOf(asset(), asset("-armeabi-v7a"), asset("-arm64-v8a")).joinToString(","))
        assertEquals(base + "Jukefin-1.3.0-arm64-v8a.apk", select(json)!!.downloadUrl)
        assertEquals(base + "Jukefin-1.3.0-armeabi-v7a.apk", Policy.parse(json, arm.drop(1))!!.downloadUrl)
        assertEquals(base + "Jukefin-1.3.0.apk", Policy.parse(json, listOf("x86_64"))!!.downloadUrl)
        assertNull(Policy.parse(json, listOf("x86")))
    }
    @Test fun rejectOtherRepositoriesAndUnexpectedNames() {
        listOf("damontecres/Wholphin", "keepITsimple-LLC/Jukefin-old", "other/Jukefin").forEach {
            assertNull(select(feed().replace("keepITsimple-LLC/Jukefin", it)))
        }
        assertNull(select(feed(asset("-debug"))))
        assertNull(select(feed().replace("https://", "http://")))
        assertNull(select(feed().replace("github.com/", "github.com.example.org/")))
    }
    @Test fun rejectIncompleteAndAmbiguousAssets() {
        assertNull(select(feed("")))
        assertNull(select(feed().replace("uploaded", "starter")))
        assertNull(select(feed().replace(hash,"bad")))
        assertNull(select(feed().replace("\"size\":3", "\"size\":3000000000")))
        assertNull(select(feed(asset() + "," + asset())))
        assertNull(select(feed(asset("-x86_64"))))
    }
    @Test fun rejectUnstableOrMalformedTags() {
        for (v in listOf("v1.3.0-rc1", "1.3.0", "v1.3.0/other", "v01.3.0", "v99.100000000000.0")) assertNull(select(feed().replace(tag,v)))
        assertNull(select(feed().replace("false", "true")))
        assertNull(select(feed().replace("\"prerelease\":false", "\"prerelease\":true")))
    }
    @Test fun neverOfferEqualOrOlderVersions() {
        val incoming = select(feed())!!
        assertTrue(Policy.newer(incoming, installed))
        assertFalse(Policy.newer(incoming, incoming.version))
        assertFalse(Policy.newer(incoming,Version.fromString("2.0.0")))
    }
    @Test fun restrictRedirects() {
        assertTrue(Policy.cdn("https://release-assets.githubusercontent.com/github-production-release-asset/1/abc?example=1"))
        for (s in listOf("http://release-assets.githubusercontent.com/a", "https://evil.invalid/a", "https://release-assets.githubusercontent.com@evil.invalid/a", "https://release-assets.githubusercontent.com:8080/a")) assertFalse(Policy.cdn(s))
    }
    @Test fun digestAndSizeMustBothMatch() {
        val r = select(feed())!!
        val to = ByteArrayOutputStream()
        Policy.transfer(r, ByteArrayInputStream("abc".toByteArray()), to) {}
        assertEquals("abc",to.toString("UTF-8"))
        for (s in listOf("ab","abcd","xyz")) assertTrue(runCatching {
            Policy.transfer(r, ByteArrayInputStream(s.toByteArray()), ByteArrayOutputStream()) {}
        }.isFailure)
    }
    @Test fun requireAppIdSignatureVersionAndIncreasingCode() {
        val r=select(feed())!!
        fun ok(id:String="llc.keepitsimple.jukefin", signer:Set<String> = setOf("a"), code:Long=2, name:String="1.3.0") =
            Policy.acceptArchive(r, id, name, code, 1L, signer, setOf("a"))
        assertTrue(ok()); assertFalse(ok(id="com.github.damontecres.wholphin")); assertFalse(ok(signer=setOf("b")))
        assertFalse(ok(signer=emptySet())); assertFalse(ok(code=1)); assertFalse(ok(name="1.4.0"))
    }
    @Test fun automaticChecksAreThrottled() {
        assertTrue(Policy.due(0, 1))
        assertFalse(Policy.due(100, 100+43_199_999L))
        assertTrue(Policy.due(100, 100+43_200_000L))
    }
}
