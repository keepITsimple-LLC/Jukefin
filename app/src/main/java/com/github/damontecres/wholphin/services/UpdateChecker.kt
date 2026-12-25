// Jukefin fork: replaced the updater on 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.Version
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

interface DownloadCallback {
    fun contentLength(contentLength: Long)
    fun bytesDownloaded(bytes: Long)
}

@Singleton
class UpdateChecker @Inject constructor(@param:ApplicationContext private val context: Context) {
    companion object {
        val ACTIVE = BuildConfig.UPDATING_ENABLED && !BuildConfig.DEBUG && BuildConfig.APPLICATION_ID == JukefinUpdates.APPLICATION_ID
    }

    // No Jellyfin credentials, cookies, server TLS exceptions or automatic redirects.
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES).build()
    }
    private val checkLock = Mutex()
    private val downloadLock = Mutex()
    private val abis get() = Build.SUPPORTED_ABIS.toList()
    private fun request(url: String): Response = http.newCall(
        Request.Builder().url(url).header("User-Agent", "Jukefin/${BuildConfig.VERSION_NAME}").build(),
    ).execute()

    fun getInstalledVersion() = Version.fromString(BuildConfig.VERSION_NAME)

    suspend fun maybeShowUpdateToast() = checkLock.withLock {
        if (!ACTIVE) return@withLock
        val prefs = context.getSharedPreferences("jukefin_updates", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!JukefinUpdates.due(prefs.getLong("last_attempt", 0), now)) return@withLock
        prefs.edit().putLong("last_attempt", now).apply()
        val release = getLatestRelease() ?: return@withLock
        if (JukefinUpdates.newer(release, getInstalledVersion())) {
            showToast(context, "Jukefin ${release.version} is available in Settings → About.")
        }
    }

    suspend fun getLatestRelease(): Release? = withContext(WholphinDispatchers.IO) {
        if (!ACTIVE) return@withContext null
        request(JukefinUpdates.LATEST).use { response ->
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw IOException("GitHub returned ${response.code}.")
            val source = response.body.source()
            if (source.request(1_048_577)) throw IOException("Release metadata is too large.")
            JukefinUpdates.parse(source.readUtf8(), abis)
        }
    }

    fun hasPermissions() = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallSettings() {
        if (Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val values = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return values.orEmpty().map { it.toCharsString() }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun verify(file: File, release: Release) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val next = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: throw IOException("Android cannot read the APK.")
        check(JukefinUpdates.acceptArchive(
            release, next.packageName, next.versionName, PackageInfoCompat.getLongVersionCode(next),
            PackageInfoCompat.getLongVersionCode(installed), signers(next), signers(installed),
        )) { "Wrong app, signing key or version. Nothing installed." }
    }

    private fun download(url: String): Response {
        val first = request(url)
        if (!first.isRedirect) return first
        val redirect = first.use { it.header("Location") } ?: throw IOException("Missing release URL.")
        check(JukefinUpdates.cdn(redirect)) { "Unexpected download host." }
        return request(redirect)
    }

    suspend fun installRelease(release: Release, callback: DownloadCallback) = downloadLock.withLock {
        withContext(WholphinDispatchers.IO) {
            check(ACTIVE && JukefinUpdates.newer(release, getInstalledVersion()) && JukefinUpdates.allowed(release, abis))
            check(hasPermissions()) { "Allow Jukefin to install updates first." }
            val dir = File(context.cacheDir, "updates")
            check(dir.isDirectory || dir.mkdirs())
            // Only this app's temporary APKs. Never enumerate or delete shared Downloads.
            dir.listFiles()?.filter { it.name.startsWith("candidate-") && it.extension == "apk" &&
                System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
            check(dir.usableSpace > release.size + 8_388_608L) { "Not enough free storage." }
            val file = File.createTempFile("candidate-", ".apk", dir)
            var handedOff = false
            try {
                download(release.downloadUrl).use { response ->
                    check(response.code == 200) { "APK download failed." }
                    val size = response.body.contentLength()
                    check(size < 0 || size == release.size)
                    callback.contentLength(release.size)
                    file.outputStream().use { out ->
                        JukefinUpdates.transfer(release, response.body.byteStream(), out) { total ->
                            ensureActive()
                            callback.bytesDownloaded(total)
                        }
                    }
                }
                ensureActive()
                verify(file, release)
                withContext(Dispatchers.Main.immediate) {
                    ensureActive()
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".provider", file)
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    handedOff = true
                }
            } finally {
                if (!handedOff) file.delete()
            }
        }
    }
}
