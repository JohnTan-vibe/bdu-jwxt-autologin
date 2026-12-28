package com.jwxt.express.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale

data class UpdateEndpoint(
    val label: String,
    val url: String,
)

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val sourceLabel: String = "",
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val manifest: UpdateManifest) : UpdateCheckResult
    data class UpToDate(val latestVersionName: String, val sourceLabel: String = "") : UpdateCheckResult
}

class UpdateException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * User-triggered HTTP client for checking and downloading APK releases across direct
 * mainland-friendly GitHub mirrors with automatic failover to GitHub itself.
 * Validates HTTPS and host allowlist across every redirect hop, verifies APK magic bytes,
 * exact file size (when specified), and SHA-256 digest before accepting a download.
 */
class AppUpdateClient(
    private val manifestEndpoints: List<UpdateEndpoint>,
    private val apiFallbackUrl: String?,
    val releasesPageUrl: String,
    private val apkMirrorBuilder: (UpdateManifest) -> List<UpdateEndpoint> = { emptyList() },
    private val allowedHosts: Set<String> = DEFAULT_ALLOWED_HOSTS,
    private val requireHttps: Boolean = true,
    private val checkConnectTimeoutMs: Int = 8_000,
    private val checkReadTimeoutMs: Int = 10_000,
    private val downloadConnectTimeoutMs: Int = 10_000,
    private val downloadReadTimeoutMs: Int = 30_000,
    private val userAgent: String = "BduJwxtExpress-Updater",
) {
    constructor(
        manifestUrl: String,
        apiFallbackUrl: String?,
        releasesPageUrl: String,
        allowedHosts: Set<String> = DEFAULT_ALLOWED_HOSTS,
        requireHttps: Boolean = true,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000,
        userAgent: String = "BduJwxtExpress-Updater",
    ) : this(
        manifestEndpoints = listOf(UpdateEndpoint(label = "GitHub 直连", url = manifestUrl)),
        apiFallbackUrl = apiFallbackUrl,
        releasesPageUrl = releasesPageUrl,
        apkMirrorBuilder = { emptyList() },
        allowedHosts = allowedHosts,
        requireHttps = requireHttps,
        checkConnectTimeoutMs = connectTimeoutMs,
        checkReadTimeoutMs = readTimeoutMs,
        downloadConnectTimeoutMs = connectTimeoutMs,
        downloadReadTimeoutMs = readTimeoutMs,
        userAgent = userAgent,
    )

    suspend fun checkForUpdate(
        currentVersionCode: Int,
        currentVersionName: String,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        var lastMessage: String? = null
        var winningManifest: UpdateManifest? = null
        var winningLabel = ""

        for (endpoint in manifestEndpoints) {
            currentCoroutineContext().ensureActive()
            try {
                val rawManifest = fetchText(
                    url = endpoint.url,
                    acceptHeader = "application/json",
                    connectTimeoutMs = checkConnectTimeoutMs,
                    readTimeoutMs = checkReadTimeoutMs,
                )
                winningManifest = UpdateManifestParser.parseManifestJson(rawManifest, releasesPageUrl)
                winningLabel = endpoint.label
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateException) {
                if (manifestEndpoints.size == 1 && e.message.orEmpty().contains("已拦截")) {
                    throw e
                }
                lastError = e
                lastMessage = e.message
            } catch (e: HttpStatusException) {
                lastError = e
                lastMessage = mapHttpError(e.code, e).message
            } catch (e: SocketTimeoutException) {
                lastError = e
                lastMessage = "连接 ${endpoint.label} 超时"
            } catch (e: UnknownHostException) {
                lastError = e
                lastMessage = "无法解析 ${endpoint.label} 域名"
            } catch (e: IOException) {
                lastError = e
                lastMessage = e.message ?: "网络异常"
            } catch (e: Exception) {
                lastError = e
                lastMessage = "解析更新清单失败：${e.message ?: "格式异常"}"
            }
        }

        if (winningManifest == null && !apiFallbackUrl.isNullOrBlank()) {
            currentCoroutineContext().ensureActive()
            try {
                val rawRelease = fetchText(
                    url = apiFallbackUrl,
                    acceptHeader = "application/vnd.github+json",
                    connectTimeoutMs = checkConnectTimeoutMs,
                    readTimeoutMs = checkReadTimeoutMs,
                )
                winningManifest = UpdateManifestParser.parseGitHubReleaseJson(rawRelease, releasesPageUrl)
                winningLabel = "GitHub API"
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                lastError = e
                lastMessage = mapHttpError(e.code, e).message
            } catch (e: SocketTimeoutException) {
                lastError = e
                lastMessage = "连接 GitHub API 超时"
            } catch (e: UnknownHostException) {
                lastError = e
                lastMessage = "无法解析 GitHub API 域名"
            } catch (e: UpdateException) {
                lastError = e
                lastMessage = e.message
            } catch (e: IOException) {
                lastError = e
                lastMessage = e.message ?: "网络异常"
            } catch (e: Exception) {
                lastError = e
                lastMessage = e.message ?: "解析发布信息失败"
            }
        }

        val manifest = winningManifest ?: run {
            val detail = lastMessage?.takeIf { it.isNotBlank() } ?: "网络异常"
            val summary = if (manifestEndpoints.size > 1) {
                "国内镜像与 GitHub 均连接失败（$detail），请检查网络或前往发布页下载"
            } else {
                detail
            }
            throw UpdateException(summary, lastError)
        }

        if (UpdateManifestParser.isNewerVersion(manifest, currentVersionCode, currentVersionName)) {
            UpdateCheckResult.UpdateAvailable(manifest.copy(sourceLabel = winningLabel))
        } else {
            UpdateCheckResult.UpToDate(manifest.versionName, sourceLabel = winningLabel)
        }
    }

    suspend fun downloadApk(
        manifest: UpdateManifest,
        updatesDir: File,
        onProgress: (DownloadProgress) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            throw UpdateException("无法创建更新缓存目录")
        }
        cleanupUpdatesDir(updatesDir)

        val candidates = buildApkCandidates(manifest)
        if (candidates.isEmpty()) {
            throw UpdateException("未找到可用的安装包下载地址")
        }

        val partFile = File(updatesDir, PART_FILE_NAME)
        val safeVersion = manifest.versionName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "latest" }
        val targetFile = File(updatesDir, "BduJwxt-$safeVersion.apk")

        var lastError: Throwable? = null
        var lastMessage: String? = null

        for (endpoint in candidates) {
            currentCoroutineContext().ensureActive()
            try {
                return@withContext downloadSingleAttempt(
                    endpoint = endpoint,
                    manifest = manifest,
                    partFile = partFile,
                    targetFile = targetFile,
                    onProgress = onProgress,
                )
            } catch (e: CancellationException) {
                partFile.delete()
                throw e
            } catch (e: UpdateException) {
                partFile.delete()
                if (candidates.size == 1) {
                    throw e
                }
                lastError = e
                lastMessage = e.message
            } catch (e: HttpStatusException) {
                partFile.delete()
                val mapped = mapHttpError(e.code, e)
                if (candidates.size == 1) {
                    throw mapped
                }
                lastError = mapped
                lastMessage = mapped.message
            } catch (e: SocketTimeoutException) {
                partFile.delete()
                lastError = e
                lastMessage = "连接 ${endpoint.label} 下载超时"
            } catch (e: UnknownHostException) {
                partFile.delete()
                lastError = e
                lastMessage = "无法解析 ${endpoint.label} 域名"
            } catch (e: IOException) {
                partFile.delete()
                lastError = e
                lastMessage = "下载失败：${e.message ?: "读写异常"}"
            }
        }

        val detail = lastMessage?.takeIf { it.isNotBlank() } ?: "网络异常"
        val summary = if (candidates.size > 1) {
            "所有国内镜像与 GitHub 下载均失败（$detail），请稍后重试或前往发布页下载"
        } else {
            detail
        }
        throw UpdateException(summary, lastError)
    }

    private fun buildApkCandidates(manifest: UpdateManifest): List<UpdateEndpoint> {
        val result = ArrayList<UpdateEndpoint>()
        val seenUrls = HashSet<String>()

        fun addUnique(label: String, url: String) {
            val trimmed = url.trim()
            if (trimmed.isNotEmpty() && seenUrls.add(trimmed)) {
                result.add(UpdateEndpoint(label = label, url = trimmed))
            }
        }

        apkMirrorBuilder(manifest).forEach { ep -> addUnique(ep.label, ep.url) }
        manifest.apkMirrors.forEach { mirrorUrl -> addUnique(labelForHost(mirrorUrl), mirrorUrl) }
        addUnique(labelForHost(manifest.apkUrl), manifest.apkUrl)
        return result
    }

    private fun labelForHost(rawUrl: String): String {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        return when {
            host == "cdn.jsdmirror.com" -> "国内镜像 jsdmirror"
            host == "gh-proxy.com" -> "国内加速 gh-proxy"
            host == "ghproxy.net" -> "国内加速 ghproxy.net"
            host == "fastly.jsdelivr.net" -> "jsDelivr Fastly"
            host == "testingcf.jsdelivr.net" -> "jsDelivr CF"
            host == "gcore.jsdelivr.net" -> "jsDelivr Gcore"
            host == "cdn.jsdelivr.net" -> "jsDelivr CDN"
            host == "raw.githubusercontent.com" || host == "github.com" -> "GitHub 直连"
            host.isNotBlank() -> host
            else -> "镜像源"
        }
    }

    private suspend fun downloadSingleAttempt(
        endpoint: UpdateEndpoint,
        manifest: UpdateManifest,
        partFile: File,
        targetFile: File,
        onProgress: (DownloadProgress) -> Unit,
    ): File {
        validateUrl(endpoint.url)
        val connection = openValidatedConnection(
            initialUrl = endpoint.url,
            acceptHeader = "application/octet-stream",
            connectTimeoutMs = downloadConnectTimeoutMs,
            readTimeoutMs = downloadReadTimeoutMs,
        )

        try {
            val statusCode = connection.responseCode
            if (statusCode != HttpURLConnection.HTTP_OK) {
                throw mapHttpError(statusCode, null)
            }

            val contentLength = connection.contentLengthLong
            val expectedTotal = when {
                manifest.sizeBytes > 0L -> manifest.sizeBytes
                contentLength > 0L -> contentLength
                else -> -1L
            }

            val digest = MessageDigest.getInstance("SHA-256")
            val headerBytes = ByteArray(ZIP_MAGIC.size)
            var headerCaptured = 0
            var downloadedBytes = 0L
            var lastEmittedBytes = 0L
            var lastEmitTimeMs = 0L

            onProgress(DownloadProgress(0L, expectedTotal, endpoint.label))

            connection.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        if (read == 0) continue

                        if (headerCaptured < ZIP_MAGIC.size) {
                            val toCopy = minOf(ZIP_MAGIC.size - headerCaptured, read)
                            System.arraycopy(buffer, 0, headerBytes, headerCaptured, toCopy)
                            headerCaptured += toCopy
                        }

                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloadedBytes += read

                        val nowMs = System.currentTimeMillis()
                        if (downloadedBytes - lastEmittedBytes >= PROGRESS_BYTE_INTERVAL ||
                            nowMs - lastEmitTimeMs >= PROGRESS_TIME_INTERVAL_MS
                        ) {
                            lastEmittedBytes = downloadedBytes
                            lastEmitTimeMs = nowMs
                            onProgress(DownloadProgress(downloadedBytes, expectedTotal, endpoint.label))
                        }
                    }
                    output.flush()
                }
            }

            onProgress(
                DownloadProgress(
                    downloadedBytes = downloadedBytes,
                    totalBytes = expectedTotal.takeIf { it > 0L } ?: downloadedBytes,
                    sourceLabel = endpoint.label,
                ),
            )

            if (headerCaptured < ZIP_MAGIC.size || !headerBytes.contentEquals(ZIP_MAGIC)) {
                throw UpdateException("下载的文件不是有效的 APK 安装包，可能被网络页面拦截")
            }

            if (manifest.sizeBytes > 0L && downloadedBytes != manifest.sizeBytes) {
                throw UpdateException(
                    "安装包大小校验失败（预期 ${manifest.sizeBytes} 字节，实际 $downloadedBytes 字节）",
                )
            }

            val expectedSha = UpdateManifestParser.normalizeSha256(manifest.sha256)
            if (expectedSha.isNotEmpty()) {
                val actualSha = digest.digest().toHexLower()
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    throw UpdateException("安装包 SHA-256 校验未通过，已放弃安装")
                }
            }

            if (targetFile.exists() && !targetFile.delete()) {
                throw UpdateException("无法覆盖旧的更新缓存文件")
            }
            if (!partFile.renameTo(targetFile)) {
                throw UpdateException("保存已校验的安装包失败")
            }
            return targetFile
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchText(
        url: String,
        acceptHeader: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): String {
        val connection = openValidatedConnection(url, acceptHeader, connectTimeoutMs, readTimeoutMs)
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw HttpStatusException(code)
            }
            return connection.inputStream.use { readBoundedUtf8(it, MAX_MANIFEST_BYTES) }
        } finally {
            connection.disconnect()
        }
    }

    private fun openValidatedConnection(
        initialUrl: String,
        acceptHeader: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECT_HOPS) {
            validateUrl(currentUrl)
            val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", userAgent)
            }
            val statusCode = connection.responseCode
            if (statusCode in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")?.trim().orEmpty()
                connection.disconnect()
                if (location.isBlank()) {
                    throw UpdateException("更新地址重定向缺少目标位置")
                }
                if (hop == MAX_REDIRECT_HOPS) {
                    throw UpdateException("更新地址重定向次数过多")
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
                continue
            }
            return connection
        }
        throw UpdateException("更新地址重定向次数过多")
    }

    private fun validateUrl(rawUrl: String) {
        val uri = try {
            URI(rawUrl.trim())
        } catch (e: Exception) {
            throw UpdateException("更新地址格式无效", e)
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (requireHttps) {
            if (scheme != "https") {
                throw UpdateException("已拦截非 HTTPS 的更新地址")
            }
        } else {
            if (scheme != "https" && scheme != "http") {
                throw UpdateException("不支持的更新地址协议")
            }
        }

        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (host.isBlank() || allowedHosts.none { allowed -> host == allowed || host.endsWith(".$allowed") }) {
            throw UpdateException("已拦截未授权的更新域名：$host")
        }
    }

    private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw UpdateException("更新清单体积超出限制")
            }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun cleanupUpdatesDir(updatesDir: File) {
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".apk", ignoreCase = true) ||
                    file.name.endsWith(".part", ignoreCase = true))
            ) {
                file.delete()
            }
        }
    }

    private fun mapHttpError(code: Int, cause: Throwable?): UpdateException = when (code) {
        HttpURLConnection.HTTP_NOT_FOUND -> UpdateException("暂未找到已发布的安装包", cause)
        HttpURLConnection.HTTP_FORBIDDEN, 429 -> UpdateException("请求频率受限（HTTP $code），请稍后重试", cause)
        in 500..599 -> UpdateException("更新源暂时异常（HTTP $code）", cause)
        else -> UpdateException("服务器返回异常状态码（HTTP $code）", cause)
    }

    private fun ByteArray.toHexLower(): String {
        val chars = CharArray(size * 2)
        val hexDigits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hexDigits[v ushr 4]
            chars[i * 2 + 1] = hexDigits[v and 0x0F]
        }
        return String(chars)
    }

    private class HttpStatusException(val code: Int) : IOException("HTTP $code")

    companion object {
        val DEFAULT_ALLOWED_HOSTS: Set<String> = setOf(
            "github.com",
            "api.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "raw.githubusercontent.com",
            "codeload.github.com",
            "cdn.jsdmirror.com",
            "fastly.jsdelivr.net",
            "testingcf.jsdelivr.net",
            "gcore.jsdelivr.net",
            "cdn.jsdelivr.net",
            "gh-proxy.com",
            "ghproxy.net",
        )

        private const val UPDATES_BRANCH = "updates"
        private const val MANIFEST_FILE = "update-manifest.json"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

        private const val MAX_REDIRECT_HOPS = 8
        private const val MAX_MANIFEST_BYTES = 256 * 1024
        private const val DOWNLOAD_BUFFER_BYTES = 16 * 1024
        private const val PROGRESS_BYTE_INTERVAL = 64 * 1024L
        private const val PROGRESS_TIME_INTERVAL_MS = 80L
        private const val PART_FILE_NAME = "download.apk.part"

        fun forGitHubRepo(owner: String, repo: String): AppUpdateClient {
            val trimmedOwner = owner.trim()
            val trimmedRepo = repo.trim()
            val rawManifestUrl =
                "https://raw.githubusercontent.com/$trimmedOwner/$trimmedRepo/$UPDATES_BRANCH/$MANIFEST_FILE"
            val manifestEndpoints = listOf(
                UpdateEndpoint("国内加速 gh-proxy", "https://gh-proxy.com/$rawManifestUrl"),
                UpdateEndpoint("国内加速 ghproxy.net", "https://ghproxy.net/$rawManifestUrl"),
                UpdateEndpoint(
                    "国内镜像 jsdmirror",
                    "https://cdn.jsdmirror.com/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$MANIFEST_FILE",
                ),
                UpdateEndpoint(
                    "jsDelivr Fastly",
                    "https://fastly.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$MANIFEST_FILE",
                ),
                UpdateEndpoint(
                    "jsDelivr CF",
                    "https://testingcf.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$MANIFEST_FILE",
                ),
                UpdateEndpoint("GitHub 直连", rawManifestUrl),
            )
            return AppUpdateClient(
                manifestEndpoints = manifestEndpoints,
                apiFallbackUrl = "https://api.github.com/repos/$trimmedOwner/$trimmedRepo/releases/latest",
                releasesPageUrl = "https://github.com/$trimmedOwner/$trimmedRepo/releases/latest",
                apkMirrorBuilder = { manifest ->
                    val fileName = manifest.apkFileName.trim()
                    val rawApkUrl = if (fileName.isNotEmpty()) {
                        "https://raw.githubusercontent.com/$trimmedOwner/$trimmedRepo/$UPDATES_BRANCH/$fileName"
                    } else {
                        manifest.apkUrl
                    }
                    buildList {
                        if (fileName.isNotEmpty()) {
                            add(
                                UpdateEndpoint(
                                    "国内镜像 jsdmirror",
                                    "https://cdn.jsdmirror.com/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$fileName",
                                ),
                            )
                            add(
                                UpdateEndpoint(
                                    "jsDelivr Fastly",
                                    "https://fastly.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$fileName",
                                ),
                            )
                        }
                        if (rawApkUrl.startsWith("https://raw.githubusercontent.com/", ignoreCase = true)) {
                            add(UpdateEndpoint("国内加速 gh-proxy", "https://gh-proxy.com/$rawApkUrl"))
                            add(UpdateEndpoint("国内加速 ghproxy.net", "https://ghproxy.net/$rawApkUrl"))
                        }
                        if (fileName.isNotEmpty()) {
                            add(
                                UpdateEndpoint(
                                    "jsDelivr CF",
                                    "https://testingcf.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$fileName",
                                ),
                            )
                        }
                        add(UpdateEndpoint("GitHub 直连", rawApkUrl))
                    }
                },
            )
        }
    }
}
