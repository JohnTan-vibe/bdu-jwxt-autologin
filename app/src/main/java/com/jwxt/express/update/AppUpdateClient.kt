package com.jwxt.express.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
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
import java.util.concurrent.atomic.AtomicReference

data class UpdateEndpoint(
    val label: String,
    val url: String,
    val isRealtime: Boolean = true,
)

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val sourceLabel: String = "",
    val latencyMs: Long? = null,
    val probing: Boolean = false,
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
    data class UpToDate(
        val latestVersionName: String,
        val sourceLabel: String = "",
        val latencyMs: Long? = null,
    ) : UpdateCheckResult
}

class UpdateException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * User-triggered HTTP client that races GitHub origin and verified mainland-friendly mirrors
 * concurrently to pick the fastest healthy endpoint for both manifest checks and APK downloads.
 * Validates HTTPS and host allowlist across every redirect hop, verifies APK magic bytes,
 * exact file size (when specified), and SHA-256 digest before accepting a download.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateClient(
    private val manifestEndpoints: List<UpdateEndpoint>,
    private val apiFallbackUrl: String?,
    val releasesPageUrl: String,
    private val apkMirrorBuilder: (UpdateManifest) -> List<UpdateEndpoint> = { emptyList() },
    private val allowedHosts: Set<String> = DEFAULT_ALLOWED_HOSTS,
    private val requireHttps: Boolean = true,
    private val checkConnectTimeoutMs: Int = 6_000,
    private val checkReadTimeoutMs: Int = 8_000,
    private val downloadConnectTimeoutMs: Int = 10_000,
    private val downloadReadTimeoutMs: Int = 30_000,
    private val probeTimeoutMs: Int = 4_000,
    private val probeGraceWindowMs: Long = 350L,
    private val realtimeFreshnessGraceMs: Long = 1_500L,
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
        manifestEndpoints = listOf(UpdateEndpoint(label = "GitHub 直连", url = manifestUrl, isRealtime = true)),
        apiFallbackUrl = apiFallbackUrl,
        releasesPageUrl = releasesPageUrl,
        apkMirrorBuilder = { emptyList() },
        allowedHosts = allowedHosts,
        requireHttps = requireHttps,
        checkConnectTimeoutMs = connectTimeoutMs,
        checkReadTimeoutMs = readTimeoutMs,
        downloadConnectTimeoutMs = connectTimeoutMs,
        downloadReadTimeoutMs = readTimeoutMs,
        probeTimeoutMs = minOf(connectTimeoutMs, 4_000),
        userAgent = userAgent,
    )

    suspend fun checkForUpdate(
        currentVersionCode: Int,
        currentVersionName: String,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val winner: ManifestOutcome.Success?
        var lastError: Throwable? = null
        var lastMessage: String? = null

        if (manifestEndpoints.size <= 1) {
            val single = manifestEndpoints.firstOrNull()
            if (single != null) {
                when (val outcome = fetchManifestEndpoint(single, currentVersionCode, currentVersionName)) {
                    is ManifestOutcome.Success -> winner = outcome
                    is ManifestOutcome.Failure -> {
                        if (outcome.error is UpdateException &&
                            outcome.error.message.orEmpty().contains("已拦截")
                        ) {
                            throw outcome.error
                        }
                        winner = null
                        lastError = outcome.error
                        lastMessage = outcome.message
                    }
                }
            } else {
                winner = null
            }
        } else {
            val raceResult = raceManifestEndpoints(currentVersionCode, currentVersionName)
            winner = raceResult.winner
            lastError = raceResult.lastError
            lastMessage = raceResult.lastMessage
        }

        val resolved = if (winner != null) {
            winner
        } else if (!apiFallbackUrl.isNullOrBlank()) {
            currentCoroutineContext().ensureActive()
            val startNs = System.nanoTime()
            try {
                val rawRelease = fetchText(
                    url = apiFallbackUrl,
                    acceptHeader = "application/vnd.github+json",
                    connectTimeoutMs = checkConnectTimeoutMs,
                    readTimeoutMs = checkReadTimeoutMs,
                )
                val parsed = UpdateManifestParser.parseGitHubReleaseJson(rawRelease, releasesPageUrl)
                val latency = elapsedMs(startNs)
                ManifestOutcome.Success(
                    endpoint = UpdateEndpoint("GitHub API", apiFallbackUrl, isRealtime = true),
                    manifest = parsed,
                    latencyMs = latency,
                    isNewer = UpdateManifestParser.isNewerVersion(parsed, currentVersionCode, currentVersionName),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                lastError = e
                lastMessage = mapHttpError(e.code, e).message
                null
            } catch (e: SocketTimeoutException) {
                lastError = e
                lastMessage = "连接 GitHub API 超时"
                null
            } catch (e: UnknownHostException) {
                lastError = e
                lastMessage = "无法解析 GitHub API 域名"
                null
            } catch (e: UpdateException) {
                lastError = e
                lastMessage = e.message
                null
            } catch (e: IOException) {
                lastError = e
                lastMessage = e.message ?: "网络异常"
                null
            } catch (e: Exception) {
                lastError = e
                lastMessage = e.message ?: "解析发布信息失败"
                null
            }
        } else {
            null
        }

        if (resolved == null) {
            val detail = lastMessage?.takeIf { it.isNotBlank() } ?: "网络异常"
            val summary = if (manifestEndpoints.size > 1) {
                "GitHub 本源与国内镜像均连接失败（$detail），请检查网络或前往发布页下载"
            } else {
                detail
            }
            throw UpdateException(summary, lastError)
        }

        val manifest = resolved.manifest.copy(
            sourceLabel = resolved.endpoint.label,
            sourceLatencyMs = resolved.latencyMs,
        )
        if (UpdateManifestParser.isNewerVersion(manifest, currentVersionCode, currentVersionName)) {
            UpdateCheckResult.UpdateAvailable(manifest)
        } else {
            UpdateCheckResult.UpToDate(
                latestVersionName = manifest.versionName,
                sourceLabel = resolved.endpoint.label,
                latencyMs = resolved.latencyMs,
            )
        }
    }

    private suspend fun raceManifestEndpoints(
        currentVersionCode: Int,
        currentVersionName: String,
    ): ManifestRaceResult {
        val channel = Channel<ManifestOutcome>(capacity = manifestEndpoints.size)
        val parentJob = currentCoroutineContext()[kotlinx.coroutines.Job]
        val raceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val cancelLink = parentJob?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                raceScope.cancel()
            }
        }
        var remainingTotal = manifestEndpoints.size
        var remainingRealtime = manifestEndpoints.count { it.isRealtime }
        var bestRealtime: ManifestOutcome.Success? = null
        var bestNewer: ManifestOutcome.Success? = null
        var bestAny: ManifestOutcome.Success? = null
        var lastError: Throwable? = null
        var lastMessage: String? = null
        var graceDeadlineNs: Long? = null

        try {
            for (endpoint in manifestEndpoints) {
                val activeConn = AtomicReference<HttpURLConnection?>(null)
                val job = raceScope.launch {
                    val outcome = fetchManifestEndpoint(
                        endpoint = endpoint,
                        currentVersionCode = currentVersionCode,
                        currentVersionName = currentVersionName,
                        connRef = activeConn,
                    )
                    channel.trySend(outcome)
                }
                job.invokeOnCompletion { cause ->
                    if (cause is CancellationException) {
                        runCatching { activeConn.getAndSet(null)?.disconnect() }
                    }
                }
            }

            while (remainingTotal > 0) {
                currentCoroutineContext().ensureActive()
                val outcome = if (graceDeadlineNs != null) {
                    val waitMs = ((graceDeadlineNs - System.nanoTime()) / 1_000_000L)
                    if (waitMs <= 0L) break
                    select<ManifestOutcome?> {
                        channel.onReceive { it }
                        onTimeout(waitMs) { null }
                    } ?: break
                } else {
                    channel.receive()
                }

                remainingTotal -= 1
                when (outcome) {
                    is ManifestOutcome.Success -> {
                        if (outcome.endpoint.isRealtime) {
                            remainingRealtime -= 1
                            if (bestRealtime == null || isBetterManifest(outcome, bestRealtime)) {
                                bestRealtime = outcome
                            }
                            // Any realtime source gives fresh truth immediately: pick fastest and cancel peers.
                            break
                        } else {
                            if (bestAny == null || isBetterManifest(outcome, bestAny)) {
                                bestAny = outcome
                            }
                            if (outcome.isNewer && (bestNewer == null || isBetterManifest(outcome, bestNewer))) {
                                bestNewer = outcome
                            }
                            if (remainingRealtime <= 0) {
                                break
                            }
                            val targetGraceMs = if (outcome.isNewer) 300L else realtimeFreshnessGraceMs
                            val proposedDeadline = System.nanoTime() + targetGraceMs * 1_000_000L
                            graceDeadlineNs = if (graceDeadlineNs == null) {
                                proposedDeadline
                            } else {
                                minOf(graceDeadlineNs, proposedDeadline)
                            }
                        }
                    }
                    is ManifestOutcome.Failure -> {
                        if (outcome.endpoint.isRealtime) {
                            remainingRealtime -= 1
                        }
                        lastError = outcome.error
                        lastMessage = outcome.message
                        if (bestAny != null && remainingRealtime <= 0) {
                            break
                        }
                    }
                }
            }
        } finally {
            cancelLink?.dispose()
            raceScope.cancel()
            channel.close()
        }

        val chosen = bestRealtime ?: bestNewer ?: bestAny
        return ManifestRaceResult(chosen, lastError, lastMessage)
    }

    private fun isBetterManifest(a: ManifestOutcome.Success, b: ManifestOutcome.Success): Boolean {
        if (a.manifest.versionCode != b.manifest.versionCode &&
            a.manifest.versionCode > 0 && b.manifest.versionCode > 0
        ) {
            return a.manifest.versionCode > b.manifest.versionCode
        }
        if (a.isNewer != b.isNewer) return a.isNewer
        return a.latencyMs < b.latencyMs
    }

    private fun fetchManifestEndpoint(
        endpoint: UpdateEndpoint,
        currentVersionCode: Int,
        currentVersionName: String,
        connRef: AtomicReference<HttpURLConnection?>? = null,
    ): ManifestOutcome {
        val startNs = System.nanoTime()
        return try {
            val rawManifest = fetchText(
                url = endpoint.url,
                acceptHeader = "application/json",
                connectTimeoutMs = checkConnectTimeoutMs,
                readTimeoutMs = checkReadTimeoutMs,
                connRef = connRef,
            )
            val parsed = UpdateManifestParser.parseManifestJson(rawManifest, releasesPageUrl)
            ManifestOutcome.Success(
                endpoint = endpoint,
                manifest = parsed,
                latencyMs = elapsedMs(startNs),
                isNewer = UpdateManifestParser.isNewerVersion(parsed, currentVersionCode, currentVersionName),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateException) {
            ManifestOutcome.Failure(endpoint, e, e.message ?: "连接异常")
        } catch (e: HttpStatusException) {
            val mapped = mapHttpError(e.code, e)
            ManifestOutcome.Failure(endpoint, mapped, mapped.message ?: "HTTP ${e.code}")
        } catch (e: SocketTimeoutException) {
            ManifestOutcome.Failure(endpoint, e, "连接 ${endpoint.label} 超时")
        } catch (e: UnknownHostException) {
            ManifestOutcome.Failure(endpoint, e, "无法解析 ${endpoint.label} 域名")
        } catch (e: IOException) {
            ManifestOutcome.Failure(endpoint, e, e.message ?: "网络异常")
        } catch (e: Exception) {
            ManifestOutcome.Failure(endpoint, e, "解析更新清单失败：${e.message ?: "格式异常"}")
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

        val rankedCandidates = if (candidates.size > 1) {
            onProgress(
                DownloadProgress(
                    downloadedBytes = 0L,
                    totalBytes = manifest.sizeBytes,
                    sourceLabel = "正在并发测速选源…",
                    probing = true,
                ),
            )
            probeAndRankEndpoints(candidates)
        } else {
            candidates.map { RankedEndpoint(it, latencyMs = null) }
        }

        val partFile = File(updatesDir, PART_FILE_NAME)
        val safeVersion = manifest.versionName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "latest" }
        val targetFile = File(updatesDir, "BduJwxt-$safeVersion.apk")

        var lastError: Throwable? = null
        var lastMessage: String? = null

        for (ranked in rankedCandidates) {
            currentCoroutineContext().ensureActive()
            try {
                return@withContext downloadSingleAttempt(
                    ranked = ranked,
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
                lastMessage = "连接 ${ranked.endpoint.label} 下载超时"
            } catch (e: UnknownHostException) {
                partFile.delete()
                lastError = e
                lastMessage = "无法解析 ${ranked.endpoint.label} 域名"
            } catch (e: IOException) {
                partFile.delete()
                lastError = e
                lastMessage = "下载失败：${e.message ?: "读写异常"}"
            }
        }

        val detail = lastMessage?.takeIf { it.isNotBlank() } ?: "网络异常"
        val summary = if (candidates.size > 1) {
            "所有更新源下载均失败（$detail），请稍后重试或前往发布页下载"
        } else {
            detail
        }
        throw UpdateException(summary, lastError)
    }

    private suspend fun probeAndRankEndpoints(candidates: List<UpdateEndpoint>): List<RankedEndpoint> {
        val channel = Channel<ProbeResult>(capacity = candidates.size)
        val parentJob = currentCoroutineContext()[kotlinx.coroutines.Job]
        val probeScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val cancelLink = parentJob?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                probeScope.cancel()
            }
        }
        var remaining = candidates.size
        val healthy = mutableListOf<RankedEndpoint>()
        val failedEndpoints = mutableSetOf<String>()
        var graceDeadlineNs: Long? = null

        try {
            for (endpoint in candidates) {
                val activeConn = AtomicReference<HttpURLConnection?>(null)
                val job = probeScope.launch {
                    val result = probeSingleEndpoint(endpoint, activeConn)
                    channel.trySend(result)
                }
                job.invokeOnCompletion { cause ->
                    if (cause is CancellationException) {
                        runCatching { activeConn.getAndSet(null)?.disconnect() }
                    }
                }
            }

            while (remaining > 0) {
                currentCoroutineContext().ensureActive()
                val res = if (graceDeadlineNs != null) {
                    val waitMs = ((graceDeadlineNs - System.nanoTime()) / 1_000_000L)
                    if (waitMs <= 0L) break
                    select<ProbeResult?> {
                        channel.onReceive { it }
                        onTimeout(waitMs) { null }
                    } ?: break
                } else {
                    channel.receive()
                }
                remaining -= 1
                if (res.latencyMs != null) {
                    healthy.add(RankedEndpoint(res.endpoint, res.latencyMs))
                    if (graceDeadlineNs == null) {
                        graceDeadlineNs = System.nanoTime() + probeGraceWindowMs * 1_000_000L
                    }
                } else {
                    failedEndpoints.add(res.endpoint.url)
                }
            }
        } finally {
            cancelLink?.dispose()
            probeScope.cancel()
            channel.close()
        }

        if (healthy.isEmpty()) {
            return candidates.map { RankedEndpoint(it, latencyMs = null) }
        }
        val sortedHealthy = healthy.sortedBy { it.latencyMs ?: Long.MAX_VALUE }
        val healthyUrls = sortedHealthy.mapTo(HashSet()) { it.endpoint.url }
        val unprobed = candidates
            .filter { it.url !in healthyUrls && it.url !in failedEndpoints }
            .map { RankedEndpoint(it, latencyMs = null) }
        return sortedHealthy + unprobed
    }

    private fun probeSingleEndpoint(
        endpoint: UpdateEndpoint,
        connRef: AtomicReference<HttpURLConnection?>,
    ): ProbeResult {
        val startNs = System.nanoTime()
        var connection: HttpURLConnection? = null
        return try {
            validateUrl(endpoint.url)
            connection = openValidatedConnection(
                initialUrl = endpoint.url,
                acceptHeader = "application/octet-stream",
                connectTimeoutMs = probeTimeoutMs,
                readTimeoutMs = probeTimeoutMs,
                extraHeaders = mapOf("Range" to "bytes=0-3"),
                connRef = connRef,
            )
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_PARTIAL && code != HttpURLConnection.HTTP_OK) {
                return ProbeResult(endpoint, latencyMs = null)
            }
            val magic = ByteArray(ZIP_MAGIC.size)
            var captured = 0
            connection.inputStream.use { input ->
                while (captured < ZIP_MAGIC.size) {
                    val read = input.read(magic, captured, ZIP_MAGIC.size - captured)
                    if (read == -1) break
                    if (read > 0) captured += read
                }
            }
            if (captured < ZIP_MAGIC.size || !magic.contentEquals(ZIP_MAGIC)) {
                return ProbeResult(endpoint, latencyMs = null)
            }
            ProbeResult(endpoint, latencyMs = elapsedMs(startNs))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ProbeResult(endpoint, latencyMs = null)
        } finally {
            connRef.set(null)
            runCatching { connection?.disconnect() }
        }
    }

    private fun buildApkCandidates(manifest: UpdateManifest): List<UpdateEndpoint> {
        val result = ArrayList<UpdateEndpoint>()
        val seenUrls = HashSet<String>()

        fun addUnique(label: String, url: String, isRealtime: Boolean) {
            val trimmed = url.trim()
            if (trimmed.isNotEmpty() && seenUrls.add(trimmed)) {
                result.add(UpdateEndpoint(label = label, url = trimmed, isRealtime = isRealtime))
            }
        }

        apkMirrorBuilder(manifest).forEach { ep -> addUnique(ep.label, ep.url, ep.isRealtime) }
        manifest.apkMirrors.forEach { mirrorUrl ->
            addUnique(labelForHost(mirrorUrl), mirrorUrl, isRealtimeHost(mirrorUrl))
        }
        addUnique(labelForHost(manifest.apkUrl), manifest.apkUrl, isRealtimeHost(manifest.apkUrl))
        return result
    }

    private fun isRealtimeHost(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        return host == "raw.githubusercontent.com" ||
            host == "github.com" ||
            host == "gh-proxy.com" ||
            host == "ghproxy.net"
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
        ranked: RankedEndpoint,
        manifest: UpdateManifest,
        partFile: File,
        targetFile: File,
        onProgress: (DownloadProgress) -> Unit,
    ): File {
        val endpoint = ranked.endpoint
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

            onProgress(
                DownloadProgress(
                    downloadedBytes = 0L,
                    totalBytes = expectedTotal,
                    sourceLabel = endpoint.label,
                    latencyMs = ranked.latencyMs,
                    probing = false,
                ),
            )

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
                            onProgress(
                                DownloadProgress(
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = expectedTotal,
                                    sourceLabel = endpoint.label,
                                    latencyMs = ranked.latencyMs,
                                    probing = false,
                                ),
                            )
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
                    latencyMs = ranked.latencyMs,
                    probing = false,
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
        connRef: AtomicReference<HttpURLConnection?>? = null,
    ): String {
        val connection = openValidatedConnection(
            initialUrl = url,
            acceptHeader = acceptHeader,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            connRef = connRef,
        )
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw HttpStatusException(code)
            }
            return connection.inputStream.use { readBoundedUtf8(it, MAX_MANIFEST_BYTES) }
        } finally {
            connRef?.set(null)
            connection.disconnect()
        }
    }

    private fun openValidatedConnection(
        initialUrl: String,
        acceptHeader: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        extraHeaders: Map<String, String> = emptyMap(),
        connRef: AtomicReference<HttpURLConnection?>? = null,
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
                for ((key, value) in extraHeaders) {
                    setRequestProperty(key, value)
                }
            }
            connRef?.set(connection)
            val statusCode = connection.responseCode
            if (statusCode in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")?.trim().orEmpty()
                connRef?.set(null)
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

    private fun elapsedMs(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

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

    private sealed interface ManifestOutcome {
        data class Success(
            val endpoint: UpdateEndpoint,
            val manifest: UpdateManifest,
            val latencyMs: Long,
            val isNewer: Boolean,
        ) : ManifestOutcome

        data class Failure(
            val endpoint: UpdateEndpoint,
            val error: Throwable,
            val message: String,
        ) : ManifestOutcome
    }

    private data class ManifestRaceResult(
        val winner: ManifestOutcome.Success?,
        val lastError: Throwable?,
        val lastMessage: String?,
    )

    private data class ProbeResult(
        val endpoint: UpdateEndpoint,
        val latencyMs: Long?,
    )

    private data class RankedEndpoint(
        val endpoint: UpdateEndpoint,
        val latencyMs: Long?,
    )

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
                UpdateEndpoint("GitHub 直连", rawManifestUrl, isRealtime = true),
                UpdateEndpoint("国内加速 gh-proxy", "https://gh-proxy.com/$rawManifestUrl", isRealtime = true),
                UpdateEndpoint("国内加速 ghproxy.net", "https://ghproxy.net/$rawManifestUrl", isRealtime = true),
                UpdateEndpoint(
                    "国内镜像 jsdmirror",
                    "https://cdn.jsdmirror.com/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$MANIFEST_FILE",
                    isRealtime = false,
                ),
                UpdateEndpoint(
                    "jsDelivr Fastly",
                    "https://fastly.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$MANIFEST_FILE",
                    isRealtime = false,
                ),
                UpdateEndpoint(
                    "jsDelivr CF",
                    "https://testingcf.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$MANIFEST_FILE",
                    isRealtime = false,
                ),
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
                        add(UpdateEndpoint("GitHub 直连", rawApkUrl, isRealtime = true))
                        if (rawApkUrl.startsWith("https://raw.githubusercontent.com/", ignoreCase = true)) {
                            add(UpdateEndpoint("国内加速 gh-proxy", "https://gh-proxy.com/$rawApkUrl", isRealtime = true))
                            add(UpdateEndpoint("国内加速 ghproxy.net", "https://ghproxy.net/$rawApkUrl", isRealtime = true))
                        }
                        if (fileName.isNotEmpty()) {
                            add(
                                UpdateEndpoint(
                                    "国内镜像 jsdmirror",
                                    "https://cdn.jsdmirror.com/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$fileName",
                                    isRealtime = false,
                                ),
                            )
                            add(
                                UpdateEndpoint(
                                    "jsDelivr Fastly",
                                    "https://fastly.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$fileName",
                                    isRealtime = false,
                                ),
                            )
                            add(
                                UpdateEndpoint(
                                    "jsDelivr CF",
                                    "https://testingcf.jsdelivr.net/gh/$trimmedOwner/$trimmedRepo@$UPDATES_BRANCH/$fileName",
                                    isRealtime = false,
                                ),
                            )
                        }
                    }
                },
            )
        }
    }
}
