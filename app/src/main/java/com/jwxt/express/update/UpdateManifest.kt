package com.jwxt.express.update

import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Parsed metadata describing a published APK release from GitHub Releases.
 */
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkFileName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val changelog: String,
    val publishedAt: String,
    val releaseUrl: String,
    val apkMirrors: List<String> = emptyList(),
    val sourceLabel: String = "",
    val sourceLatencyMs: Long? = null,
)

/**
 * Pure-JVM parser and comparator for release manifests and GitHub Releases REST responses.
 */
object UpdateManifestParser {
    const val HEX_SHA256_LENGTH = 64

    private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{$HEX_SHA256_LENGTH}$")
    private val ALLOWED_URL_SCHEMES = setOf("http", "https")

    /**
     * Strips an optional `sha256:` prefix, trims, lowercases, and returns empty string if invalid.
     */
    fun normalizeSha256(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val withoutPrefix = if (trimmed.startsWith("sha256:", ignoreCase = true)) {
            trimmed.substring(7).trim()
        } else {
            trimmed
        }
        val lowered = withoutPrefix.lowercase(Locale.ROOT)
        return if (SHA256_HEX_REGEX.matches(lowered)) lowered else ""
    }

    /**
     * Parses `update-manifest.json` uploaded alongside a GitHub Release.
     */
    fun parseManifestJson(rawJson: String, fallbackReleaseUrl: String): UpdateManifest {
        val root = JSONObject(rawJson)
        val versionName = stripVersionPrefix(root.optString("versionName").trim())
        require(versionName.isNotBlank()) { "清单缺少有效的 versionName" }

        val versionCode = if (root.has("versionCode") && !root.isNull("versionCode")) {
            root.getInt("versionCode")
        } else {
            0
        }
        require(versionCode >= 0) { "清单中的 versionCode 无效" }

        val apkUrl = root.optString("apkUrl").trim()
        require(isValidHttpUrl(apkUrl)) { "清单中的 apkUrl 无效" }

        val rawSha256 = if (root.has("sha256") && !root.isNull("sha256")) {
            root.optString("sha256").trim()
        } else {
            ""
        }
        val sha256 = if (rawSha256.isEmpty()) {
            ""
        } else {
            normalizeSha256(rawSha256).also { normalized ->
                require(normalized.isNotEmpty()) { "清单中的 sha256 格式无效" }
            }
        }

        val sizeBytes = if (root.has("sizeBytes") && !root.isNull("sizeBytes")) {
            root.getLong("sizeBytes")
        } else {
            0L
        }
        require(sizeBytes >= 0L) { "清单中的 sizeBytes 无效" }

        val apkFileName = root.optString("apkFileName").trim()
            .ifBlank { extractFileNameFromUrl(apkUrl, "BduJwxt-$versionName.apk") }
        val changelog = root.optString("changelog").trim()
        val publishedAt = root.optString("publishedAt").trim()
        val releaseUrl = root.optString("releaseUrl").trim()
            .takeIf { isValidHttpUrl(it) }
            ?: fallbackReleaseUrl

        val apkMirrors = buildList {
            val mirrorsArray = root.optJSONArray("apkMirrors")
            if (mirrorsArray != null) {
                for (i in 0 until mirrorsArray.length()) {
                    val candidate = mirrorsArray.optString(i).trim()
                    if (isValidHttpUrl(candidate) && candidate !in this) {
                        add(candidate)
                    }
                }
            }
        }

        return UpdateManifest(
            versionCode = versionCode,
            versionName = versionName,
            apkFileName = apkFileName,
            apkUrl = apkUrl,
            sha256 = sha256,
            sizeBytes = sizeBytes,
            changelog = changelog,
            publishedAt = publishedAt,
            releaseUrl = releaseUrl,
            apkMirrors = apkMirrors,
        )
    }

    /**
     * Fallback parser for GitHub REST API `/repos/{owner}/{repo}/releases/latest`.
     */
    fun parseGitHubReleaseJson(rawJson: String, fallbackReleaseUrl: String): UpdateManifest {
        val root = JSONObject(rawJson)
        val tagName = root.optString("tag_name").trim()
        val versionName = stripVersionPrefix(tagName)
        require(versionName.isNotBlank()) { "发布信息缺少有效的 tag_name" }

        val assets = root.optJSONArray("assets")
            ?: throw IllegalArgumentException("发布信息未包含安装包附件")

        var chosenAsset: JSONObject? = null
        for (i in 0 until assets.length()) {
            val candidate = assets.optJSONObject(i) ?: continue
            val name = candidate.optString("name").trim()
            if (name.endsWith(".apk", ignoreCase = true)) {
                chosenAsset = candidate
                break
            }
        }
        val apkAsset = chosenAsset ?: throw IllegalArgumentException("最新发布版本中未找到 APK 安装包")

        val apkUrl = apkAsset.optString("browser_download_url").trim()
        require(isValidHttpUrl(apkUrl)) { "APK 下载地址无效" }

        val apkFileName = apkAsset.optString("name").trim()
            .ifBlank { "BduJwxt-$versionName.apk" }
        val sizeBytes = apkAsset.optLong("size", 0L).coerceAtLeast(0L)
        val rawDigest = if (apkAsset.has("digest") && !apkAsset.isNull("digest")) {
            apkAsset.optString("digest").trim()
        } else {
            ""
        }
        val sha256 = normalizeSha256(rawDigest)
        val changelog = root.optString("body").trim()
        val publishedAt = root.optString("published_at").trim()
        val releaseUrl = root.optString("html_url").trim()
            .takeIf { isValidHttpUrl(it) }
            ?: fallbackReleaseUrl

        return UpdateManifest(
            versionCode = 0,
            versionName = versionName,
            apkFileName = apkFileName,
            apkUrl = apkUrl,
            sha256 = sha256,
            sizeBytes = sizeBytes,
            changelog = changelog,
            publishedAt = publishedAt,
            releaseUrl = releaseUrl,
        )
    }

    /**
     * Returns true when [remote] represents a newer build than the installed app.
     * Prefers integer `versionCode` when provided; otherwise compares dot-separated version segments.
     */
    fun isNewerVersion(
        remote: UpdateManifest,
        currentVersionCode: Int,
        currentVersionName: String,
    ): Boolean {
        if (remote.versionCode > 0) {
            return remote.versionCode > currentVersionCode
        }
        return compareVersionNames(remote.versionName, currentVersionName) > 0
    }

    /**
     * Human-readable byte size formatted with US decimal separator for tabular display.
     */
    fun formatFileSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        }
    }

    private fun stripVersionPrefix(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            trimmed.substring(1).trim()
        } else {
            trimmed
        }
    }

    private fun compareVersionNames(leftRaw: String, rightRaw: String): Int {
        val leftParts = parseNumericSegments(leftRaw)
        val rightParts = parseNumericSegments(rightRaw)
        val count = maxOf(leftParts.size, rightParts.size)
        for (i in 0 until count) {
            val l = leftParts.getOrElse(i) { 0 }
            val r = rightParts.getOrElse(i) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    private fun parseNumericSegments(raw: String): List<Int> {
        val core = stripVersionPrefix(raw).substringBefore('-').substringBefore('+')
        if (core.isBlank()) return emptyList()
        return core.split('.').map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    private fun isValidHttpUrl(raw: String): Boolean {
        if (raw.isBlank() || raw.any { it.isISOControl() }) return false
        return try {
            val uri = URI(raw)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
            scheme in ALLOWED_URL_SCHEMES && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    private fun extractFileNameFromUrl(url: String, fallback: String): String {
        val path = runCatching { URI(url).path }.getOrNull().orEmpty()
        val candidate = path.substringAfterLast('/').trim()
        return if (candidate.endsWith(".apk", ignoreCase = true)) candidate else fallback
    }
}
