package com.bocchi.player.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.bocchi.player.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Bocchi ships as a sideloaded APK off GitHub Releases rather than through
 * a store, so there's nothing to push an update notice on its own — this
 * polls the repo's "latest release" once per launch and compares its tag
 * against the running build.
 *
 * The update itself is also handled here: the release's `.apk` asset is
 * downloaded into the app's cache and handed to the system package installer,
 * so the whole round trip stays inside the app instead of bouncing out to a
 * browser.
 */
object AppUpdateChecker {

    data class UpdateInfo(
        val version: String,
        val releaseUrl: String,
        val apkUrl: String?,
        /** SHA-256 GitHub published for the asset, without the `sha256:` prefix. */
        val apkSha256: String? = null,
        val apkSize: Long? = null,
        /** The release's own Markdown body, shown as this update's "what's new". */
        val notes: String?,
    )

    internal data class UpdateAsset(
        val name: String,
        val url: String,
        val sha256: String?,
        val size: Long?,
    )

    private const val CACHE_SUBDIR = "updates"
    private const val MAX_DOWNLOAD_ATTEMPTS = 8

    // The list, not ".../releases/latest": GitHub's "latest" never returns a
    // pre-release, and every test build is one, so a phone on 0.1.5 was told it
    // was up to date while 0.1.6 sat on the releases page.
    private const val RELEASES_URL =
        "https://api.github.com/repos/mo12st/Bocchi-The-Music-Player/releases?per_page=100"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Dedicated updater transport. GitHub asset URLs 302 to a signed CDN URL;
     * redirects must be followed explicitly, and a 38 MB APK on a weak mobile
     * link needs far longer than the shared client's 30 s read timeout between
     * chunks. No call timeout: total time is bounded by the retry loop, not by
     * an arbitrary wall clock that kills a slow-but-progressing download.
     * Uses [Http.transportClient] so no ambient WebDAV credential can ride
     * along to GitHub or its CDN.
     */
    private val updateClient: OkHttpClient by lazy {
        Http.transportClient.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun userAgent(): String =
        "Bocchi/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})"

    private fun githubRequest(url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("User-Agent", userAgent())
        .header("Accept", "application/vnd.github+json")

    /** HTTP statuses worth another attempt (throttling / transient server side). */
    internal fun isRetryableStatus(code: Int): Boolean =
        code == 408 || code == 425 || code == 429 || code in 500..599

    /** Exponential backoff with a cap; attempt is 1-based. */
    internal fun retryDelayMs(attempt: Int): Long =
        minOf(30_000L, 1_000L shl minOf(attempt - 1, 5))

    /** Start offset from a `Content-Range: bytes <start>-<end>/<total>` header. */
    internal fun contentRangeStart(header: String?): Long? =
        header?.substringAfter("bytes ", "")?.substringBefore('-')?.trim()?.toLongOrNull()

    /**
     * The single newest release carrying our APK — always the latest directly,
     * however many intermediate versions were skipped. Never the next-oldest
     * step: a phone on 1.0.50 with 1.0.58 published is offered 1.0.58.
     */
    internal fun selectLatestRelease(releases: List<JsonObject>): JsonObject? =
        releases.reduceOrNull { best, r ->
            val a = r["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix("v").orEmpty()
            val b = best["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix("v").orEmpty()
            if (isNewer(a, b)) r else best
        }

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available = _available.asStateFlow()

    /** Where this update's APK download currently stands, for the dialog's progress row. */
    sealed interface DownloadState {
        data object Idle : DownloadState
        data class Downloading(val fraction: Float) : DownloadState
        data class Ready(val file: File) : DownloadState
        data class Failed(val message: String) : DownloadState
    }

    private val _download = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val download = _download.asStateFlow()

    /** Set from the UI thread when the user cancels; polled between network reads. */
    @Volatile
    private var downloadCancelled = false

    /** What a check found, for the Settings row; the launch check ignores it. */
    sealed interface CheckResult {
        data class Newer(val version: String) : CheckResult
        data class UpToDate(val latest: String) : CheckResult
        data object Failed : CheckResult
    }

    suspend fun check(): CheckResult = withContext(Dispatchers.IO) {
        // Transient aborts (the reported "Software caused connection abort")
        // must not read as "no update": retry the metadata fetch a few times.
        var body: String? = null
        for (attempt in 1..3) {
            body = runCatching {
                updateClient.newCall(githubRequest(RELEASES_URL).build()).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }
            }.getOrNull()
            if (body != null) break
            if (attempt < 3) delay(retryDelayMs(attempt))
        }
        val text = body ?: return@withContext CheckResult.Failed
        runCatching {
            val releases = (json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { it as? JsonObject }
                ?.filter { it["draft"]?.jsonPrimitive?.contentOrNull != "true" }
                ?.filter { r ->
                    // Only releases that carry one of our APKs count.
                    selectUpdateApk(r, Build.SUPPORTED_ABIS.toList(), BuildConfig.UPDATE_APK_PREFIX) != null
                }
                .orEmpty()
            // Always the newest release directly, skipping intermediates.
            val release = selectLatestRelease(releases)
                ?: return@runCatching CheckResult.UpToDate(BuildConfig.VERSION_NAME)
            val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@runCatching CheckResult.Failed
            val url = release["html_url"]?.jsonPrimitive?.contentOrNull ?: return@runCatching CheckResult.Failed
            val asset = selectUpdateApk(release, Build.SUPPORTED_ABIS.toList(), BuildConfig.UPDATE_APK_PREFIX)
            val notes = release["body"]?.jsonPrimitive?.contentOrNull
            // "0.1.38-bocchi-test" style tags: keep the dotted version only.
            val latest = tag.removePrefix("v").substringBefore("-bocchi")
            if (isNewer(latest, BuildConfig.VERSION_NAME)) {
                _available.value = UpdateInfo(
                    version = latest,
                    releaseUrl = url,
                    apkUrl = asset?.url,
                    apkSha256 = asset?.sha256,
                    apkSize = asset?.size,
                    notes = notes,
                )
                CheckResult.Newer(latest)
            } else {
                CheckResult.UpToDate(latest)
            }
        }.getOrDefault(CheckResult.Failed)
    }

    /**
     * Wipes any APK left over from a previous run. Called once at cold start
     * so a downloaded update is only ever "Install Now" for the session that
     * downloaded it — the next launch starts clean rather than trying to work
     * out whether a leftover file is still good.
     */
    suspend fun clearCache(context: Context) = withContext(Dispatchers.IO) {
        // Finished APKs go; a .part stays so an interrupted update resumes
        // instead of restarting from zero on the next launch.
        File(context.cacheDir, CACHE_SUBDIR).listFiles()
            ?.filter { !it.name.endsWith(".part") }
            ?.forEach { it.delete() }
    }

    /**
     * One release carries the phone app and the TV app, each as a universal
     * APK plus per-ABI splits:
     *
     *     Bocchi-v1.8.apk     Bocchi-v1.8_arm64-v8a.apk     ...
     *     BocchiTV-v1.8.apk   BocchiTV-v1.8_arm64-v8a.apk   ...
     *
     * so this app's APKs are the ones named with its own
     * [BuildConfig.UPDATE_APK_PREFIX] — "Bocchi-" never matches a TV file,
     * since the prefix ends at the hyphen. The universal build (no `_ABI`
     * suffix) is taken first, as it installs anywhere; failing that, the split
     * for this device's ABI. A release with neither leaves
     * [UpdateInfo.apkUrl] null and the UI falls back to opening the releases
     * page.
     */
    /**
     * Pick this device's APK: its own ABI split first, then the universal file.
     * Every asset's published digest and size travel with it so the download
     * can be verified before the installer sees it.
     */
    internal fun selectUpdateApk(
        release: JsonObject,
        supportedAbis: List<String>,
        prefix: String,
    ): UpdateAsset? {
        val apks = release["assets"]?.jsonArray
            ?.mapNotNull { it as? JsonObject }
            ?.mapNotNull { asset ->
                val name = asset["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                // Release assets are the CI names (app-prod-arm64-v8a-release.apk)
                // as well as the older Bocchi- names; accept both, never TV/watch.
                val lower = name.lowercase()
                val ours = (name.startsWith(prefix, ignoreCase = true) ||
                    lower.startsWith("app-prod-")) &&
                    !lower.contains("tv") && !lower.contains("wear") &&
                    name.endsWith(".apk", ignoreCase = true) &&
                    asset["state"]?.jsonPrimitive?.contentOrNull == "uploaded"
                if (!ours) return@mapNotNull null
                val digest = asset["digest"]?.jsonPrimitive?.contentOrNull
                    ?.removePrefix("sha256:")
                    ?.takeIf { it.length == 64 }
                val size = asset["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                UpdateAsset(name, url, digest, size)
            }
            .orEmpty()

        supportedAbis.forEach { abi ->
            apks.firstOrNull {
                val base = it.name.substringBeforeLast('.').lowercase()
                base.endsWith("_${abi.lowercase()}") || base.contains("-${abi.lowercase()}-") ||
                    base.endsWith("-${abi.lowercase()}")
            }?.let { return it }
        }
        return apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
            ?: apks.firstOrNull { asset ->
                asset.name.substringBeforeLast('.').substringAfter(prefix).none { it == '_' }
            }
    }

    /**
     * Streams the current update's APK into the app cache, reporting progress
     * through [download]. A finished file survives a cancelled dialog: until
     * the state is reset, "Install Now" comes straight back without a second
     * download.
     */
    suspend fun downloadApk(context: Context): Unit = withContext(Dispatchers.IO) {
        val info = _available.value ?: return@withContext
        val url = info.apkUrl ?: return@withContext
        downloadCancelled = false
        _download.value = DownloadState.Downloading(0f)

        runCatching {
            val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
            val target = File(dir, "bocchi-${info.version}.apk")
            val partial = File(dir, "bocchi-${info.version}.apk.part")
            // Drop other versions' leftovers, never this version's partial:
            // resuming it is the whole point after a connection abort.
            dir.listFiles()?.forEach {
                if (it != partial && it != target) it.delete()
            }
            if (target.exists()) target.delete()
            val expectedSize = info.apkSize
            if (expectedSize != null && partial.length() > expectedSize) partial.delete()

            var lastError: Exception? = null
            var completed = expectedSize != null && partial.length() == expectedSize
            var attempt = 0
            while (!completed && attempt < MAX_DOWNLOAD_ATTEMPTS) {
                attempt++
                try {
                    val resumeFrom = partial.length()
                    val request = Request.Builder().url(url)
                        .header("User-Agent", userAgent())
                        .header("Accept", "application/octet-stream")
                        // Identity: a gzip body would make Content-Length and
                        // Range offsets disagree with the bytes on disk.
                        .header("Accept-Encoding", "identity")
                        .apply {
                            if (resumeFrom > 0) header("Range", "bytes=$resumeFrom-")
                        }
                        .build()
                    updateClient.newCall(request).execute().use { response ->
                        when {
                            response.code == 416 && expectedSize != null &&
                                partial.length() == expectedSize -> completed = true
                            response.code == 206 -> {
                                val start = contentRangeStart(response.header("Content-Range"))
                                check(start == resumeFrom) {
                                    "Resume offset mismatch: asked $resumeFrom, got $start"
                                }
                                appendBody(response, partial, append = true, expectedSize)
                            }
                            response.isSuccessful -> {
                                // Server ignored Range (or fresh download):
                                // start over rather than append a full body
                                // onto a partial and corrupt the APK.
                                appendBody(response, partial, append = false, expectedSize)
                            }
                            isRetryableStatus(response.code) ->
                                throw IOException("Download failed: HTTP ${response.code}")
                            else -> error("Download failed: HTTP ${response.code}")
                        }
                    }
                    completed = expectedSize == null || partial.length() == expectedSize
                    if (!completed) {
                        throw IOException(
                            "Connection closed at ${partial.length()} of $expectedSize bytes",
                        )
                    }
                } catch (e: Exception) {
                    if (downloadCancelled) {
                        // Keep the partial: tapping Download again resumes.
                        _download.value = DownloadState.Idle
                        return@withContext
                    }
                    lastError = e
                    // A short/corrupt resume offset will never heal by
                    // retrying the same Range; drop it and restart clean.
                    if (e.message?.contains("Resume offset mismatch") == true) partial.delete()
                    if (attempt < MAX_DOWNLOAD_ATTEMPTS) delay(retryDelayMs(attempt))
                }
            }
            if (!completed) throw lastError ?: IOException("Download failed")

            val actual = sha256(partial)
            val failure = when {
                expectedSize != null && partial.length() != expectedSize ->
                    "Downloaded APK size does not match the release"
                info.apkSha256 != null && !info.apkSha256.equals(actual, ignoreCase = true) ->
                    "Downloaded APK failed its SHA-256 check"
                else -> null
            }
            if (failure != null) {
                partial.delete()
                error(failure)
            }
            check(partial.renameTo(target)) { "Could not finalize downloaded APK" }
            _download.value = DownloadState.Ready(target)
        }.onFailure { error ->
            _download.value = if (downloadCancelled) {
                DownloadState.Idle
            } else {
                DownloadState.Failed(error.message ?: "Download failed")
            }
        }
    }

    /** Streams one response body to [partial], reporting overall progress. */
    private fun appendBody(
        response: okhttp3.Response,
        partial: File,
        append: Boolean,
        expectedSize: Long?,
    ) {
        val body = response.body ?: error("Empty download body")
        var written = if (append) partial.length() else 0L
        body.byteStream().use { input ->
            FileOutputStream(partial, append).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (downloadCancelled) throw IOException("Download cancelled")
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    written += read
                    expectedSize?.takeIf { it > 0 }?.let {
                        _download.value =
                            DownloadState.Downloading((written.toFloat() / it).coerceIn(0f, 1f))
                    }
                }
                output.flush()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    }

    /** Stops an in-flight download; the next read loop sees this and bails. */
    fun cancelDownload() {
        downloadCancelled = true
    }

    /** Back to square one after a failure, so the dialog offers Download again. */
    fun resetDownload() {
        _download.value = DownloadState.Idle
    }

    /**
     * Hands a downloaded APK to the system installer.
     *
     * Sideloaded apps need the user's blessing per app ("install unknown apps");
     * without it the installer intent silently does nothing on most ROMs, so
     * the user is sent to that one switch first and taps Install again after.
     * Some TV builds have no such settings screen; there the installer is
     * launched anyway and shows its own "not allowed" prompt with a way in.
     */
    fun installApk(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val opened = runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
            if (opened) return
        }
        // Digest and size are checked before this point; also refuse an APK
        // that is a different package, which would otherwise hand the user a
        // silent failed install after a 100 MB download.
        //
        // Reported through the download state, never thrown: both the phone
        // and TV dialogs call this straight from a click handler, so an
        // exception here would crash the app (e.g. a dev build offered the
        // release package).
        val archive = runCatching { context.packageManager.getPackageArchiveInfo(file.absolutePath, 0) }.getOrNull()
        if (!isExpectedPackage(archive?.packageName, context.packageName)) {
            file.delete()
            _download.value = DownloadState.Failed("Downloaded APK is not ${context.packageName}")
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(
            Intent(Intent.ACTION_INSTALL_PACKAGE)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                .putExtra(Intent.EXTRA_RETURN_RESULT, true)
                .addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK,
                ),
        )
    }

    /** Whether a downloaded APK's package is the one installed; an unreadable archive is not. */
    internal fun isExpectedPackage(archivePackage: String?, ownPackage: String): Boolean =
        archivePackage != null && archivePackage == ownPackage

    /** A version split into its numeric dotted parts and whether it carries a "-suffix" (e.g. "-beta2"). */
    private data class ParsedVersion(val parts: List<Int>, val isPreRelease: Boolean)

    private fun parseVersion(raw: String): ParsedVersion {
        val dash = raw.indexOf('-')
        val base = if (dash >= 0) raw.substring(0, dash) else raw
        return ParsedVersion(base.split(".").map { it.toIntOrNull() ?: 0 }, dash >= 0)
    }

    /**
     * Numeric, dot-separated comparison — "1.10" outranks "1.9" — with one
     * extra rule: a "-betaN" build (see the debug build type's
     * `versionNameSuffix` in app/build.gradle.kts) is treated as older than a
     * plain release of the same numbers, since the beta by definition predates
     * the tag it was testing toward. Without this, a beta and the release it
     * matches compare equal and testers never get nudged onto the real build.
     */
    private fun isNewer(latest: String, current: String): Boolean {
        val l = parseVersion(latest)
        val c = parseVersion(current)
        for (i in 0 until maxOf(l.parts.size, c.parts.size)) {
            val a = l.parts.getOrElse(i) { 0 }
            val b = c.parts.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return c.isPreRelease && !l.isPreRelease
    }
}
