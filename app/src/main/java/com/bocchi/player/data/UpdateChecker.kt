package com.bocchi.player.data

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request

/**
 * Whether a newer build of Bocchi has been published.
 *
 * The builds live as GitHub releases on [REPOSITORY], so the releases feed is
 * the whole check: no account, no key, nothing paid. It runs at most once a
 * day, and a release the listener has already waved away is not offered again,
 * so the app mentions an update exactly once per release.
 */
object UpdateChecker {
    private const val REPOSITORY = "mo12st/bocchi-player"
    private const val FEED = "https://api.github.com/repos/$REPOSITORY/releases?per_page=10"
    private const val TAG = "UpdateChecker"

    /** A release worth telling the listener about. */
    data class Update(
        /** The release's own tag, which is what a dismissal is remembered by. */
        val tag: String,
        /** The version as people read it: 0.1.16. */
        val version: String,
        /** The release page, which always opens. */
        val pageUrl: String,
        /** The arm64 APK, when the release carries one. */
        val apkUrl: String?,
        val apkBytes: Long?,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 0.1.16 is newer than 0.1.9; anything unreadable is never newer. */
    internal fun isNewer(remote: String, local: String): Boolean {
        val a = remote.trim().removePrefix("v").split('.', '-', '+')
        val b = local.trim().removePrefix("v").split('.', '-', '+')
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrNull(i)?.toIntOrNull() ?: 0
            val y = b.getOrNull(i)?.toIntOrNull() ?: 0
            if (x != y) return x > y
        }
        return false
    }

    /**
     * The newest release newer than [currentVersion], or null when this build is
     * the newest thing published, the feed cannot be reached, or nothing in it
     * carries a version we can read.
     */
    suspend fun latest(currentVersion: String): Update? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(FEED)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Bocchi")
                .build()
            val client = Http.client.newBuilder()
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
            val body = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.string()
            } ?: return@runCatching null
            val releases = json.parseToJsonElement(body).jsonArray
            releases.asSequence()
                .mapNotNull { it as? JsonObject }
                .mapNotNull { release ->
                    val tag = release["tag_name"]?.jsonPrimitive?.contentOrNullSafe() ?: return@mapNotNull null
                    val draft = release["draft"]?.jsonPrimitive?.booleanOrNull == true
                    if (draft) return@mapNotNull null
                    val version = tag.trim().removePrefix("v").substringBefore('-')
                    val apk = release["assets"]?.jsonArray
                        ?.mapNotNull { it as? JsonObject }
                        ?.firstOrNull { asset ->
                            val name = asset["name"]?.jsonPrimitive?.contentOrNullSafe().orEmpty()
                            name.startsWith("Bocchi-") && name.endsWith(".apk") && name.contains("arm64")
                        }
                    Update(
                        tag = tag,
                        version = version,
                        pageUrl = release["html_url"]?.jsonPrimitive?.contentOrNullSafe().orEmpty(),
                        apkUrl = apk?.get("browser_download_url")?.jsonPrimitive?.contentOrNullSafe(),
                        apkBytes = apk?.get("size")?.jsonPrimitive?.longOrNull,
                    )
                }
                .filter { isNewer(it.version, currentVersion) }
                .maxByOrNull { rank(it.version) }
        }.onFailure { DebugLog.log(TAG, "update check failed: ${it.message}") }.getOrNull()
    }

    /** 0.1.16 as a number a list can be sorted by. */
    private fun rank(version: String): Long =
        version.split('.').take(4).fold(0L) { acc, part -> acc * 1000L + (part.toIntOrNull() ?: 0) }

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
        runCatching { content }.getOrNull()
}
