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

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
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
    data class UpToDate(val latestVersionName: String) : UpdateCheckResult
}

class UpdateException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * User-triggered HTTP client for checking and downloading APK releases from GitHub Releases.
 * Validates HTTPS and host allowlist across every redirect hop, verifies APK magic bytes,
 * exact file size (when specified), and SHA-256 digest before accepting a download.
 */
class AppUpdateClient(
    private val manifestUrl: String,
    private val apiFallbackUrl: String?,
    val releasesPageUrl: String,
    private val allowedHosts: Set<String> = DEFAULT_ALLOWED_HOSTS,
    private val requireHttps: Boolean = true,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
    private val userAgent: String = "BduJwxtExpress-Updater",
) {
    suspend fun checkForUpdate(
        currentVersionCode: Int,
        currentVersionName: String,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val manifest = try {
            val rawManifest = fetchText(manifestUrl, acceptHeader = "application/json")
            UpdateManifestParser.parseManifestJson(rawManifest, releasesPageUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpStatusException) {
            if (e.code == HttpURLConnection.HTTP_NOT_FOUND && !apiFallbackUrl.isNullOrBlank()) {
                val rawRelease = fetchText(
                    apiFallbackUrl,
                    acceptHeader = "application/vnd.github+json",
                )
                try {
                    UpdateManifestParser.parseGitHubReleaseJson(rawRelease, releasesPageUrl)
                } catch (parseError: Exception) {
                    throw UpdateException(parseError.message ?: "解析发布信息失败", parseError)
                }
            } else {
                throw mapHttpError(e.code, e)
            }
        } catch (e: UpdateException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw UpdateException("连接 GitHub 超时，请检查网络后重试", e)
        } catch (e: UnknownHostException) {
            throw UpdateException("无法解析 GitHub 域名，请检查网络连接", e)
        } catch (e: IOException) {
            throw UpdateException("检查更新失败：${e.message ?: "网络异常"}", e)
        } catch (e: Exception) {
            throw UpdateException("解析更新清单失败：${e.message ?: "格式异常"}", e)
        }

        if (UpdateManifestParser.isNewerVersion(manifest, currentVersionCode, currentVersionName)) {
            UpdateCheckResult.UpdateAvailable(manifest)
        } else {
            UpdateCheckResult.UpToDate(manifest.versionName)
        }
    }

    suspend fun downloadApk(
        manifest: UpdateManifest,
        updatesDir: File,
        onProgress: (DownloadProgress) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        validateUrl(manifest.apkUrl)

        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            throw UpdateException("无法创建更新缓存目录")
        }
        cleanupUpdatesDir(updatesDir)

        val partFile = File(updatesDir, PART_FILE_NAME)
        val safeVersion = manifest.versionName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "latest" }
        val targetFile = File(updatesDir, "BduJwxt-$safeVersion.apk")

        val connection = try {
            openValidatedConnection(manifest.apkUrl, acceptHeader = "application/octet-stream")
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpStatusException) {
            throw mapHttpError(e.code, e)
        } catch (e: UpdateException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw UpdateException("下载连接超时，请稍后重试", e)
        } catch (e: UnknownHostException) {
            throw UpdateException("无法连接下载服务器，请检查网络", e)
        } catch (e: IOException) {
            throw UpdateException("下载失败：${e.message ?: "网络异常"}", e)
        }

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

            onProgress(DownloadProgress(0L, expectedTotal))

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
                            onProgress(DownloadProgress(downloadedBytes, expectedTotal))
                        }
                    }
                    output.flush()
                }
            }

            onProgress(DownloadProgress(downloadedBytes, expectedTotal.takeIf { it > 0L } ?: downloadedBytes))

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
            targetFile
        } catch (e: CancellationException) {
            partFile.delete()
            throw e
        } catch (e: UpdateException) {
            partFile.delete()
            throw e
        } catch (e: SocketTimeoutException) {
            partFile.delete()
            throw UpdateException("下载过程中连接超时，请重试", e)
        } catch (e: IOException) {
            partFile.delete()
            throw UpdateException("下载失败：${e.message ?: "读写异常"}", e)
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchText(url: String, acceptHeader: String): String {
        val connection = openValidatedConnection(url, acceptHeader)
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

    private fun openValidatedConnection(initialUrl: String, acceptHeader: String): HttpURLConnection {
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
        HttpURLConnection.HTTP_NOT_FOUND -> UpdateException("暂未在 GitHub Releases 找到已发布的安装包", cause)
        HttpURLConnection.HTTP_FORBIDDEN, 429 -> UpdateException("GitHub 请求频率受限，请稍后重试或前往发布页下载", cause)
        in 500..599 -> UpdateException("GitHub 服务暂时异常（HTTP $code），请稍后重试", cause)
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
        )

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
            return AppUpdateClient(
                manifestUrl = "https://raw.githubusercontent.com/$trimmedOwner/$trimmedRepo/updates/update-manifest.json",
                apiFallbackUrl = "https://api.github.com/repos/$trimmedOwner/$trimmedRepo/releases/latest",
                releasesPageUrl = "https://github.com/$trimmedOwner/$trimmedRepo/releases/latest",
            )
        }
    }
}
