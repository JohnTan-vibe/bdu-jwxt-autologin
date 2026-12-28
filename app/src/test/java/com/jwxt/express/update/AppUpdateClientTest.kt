package com.jwxt.express.update

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AppUpdateClientTest {

    private class LocalHttpResponse(
        val status: Int,
        val reason: String,
        val contentType: String? = null,
        val location: String? = null,
        val body: ByteArray = ByteArray(0),
        val delayMs: Long = 0L,
    )

    private lateinit var serverSocket: ServerSocket
    private lateinit var tempDir: File
    private val running = AtomicBoolean(true)
    private val routes = ConcurrentHashMap<String, (isRange: Boolean) -> LocalHttpResponse>()
    private val fullGetPaths: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val executor = Executors.newCachedThreadPool()
    private var baseUrl: String = ""

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("jwxt_update_test").toFile()
        serverSocket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        baseUrl = "http://127.0.0.1:${serverSocket.localPort}"
        executor.execute {
            while (running.get()) {
                val client = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                executor.execute {
                    client.use { socket ->
                        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
                        val requestLine = reader.readLine() ?: return@use
                        val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?').orEmpty()
                        var isRange = false
                        while (true) {
                            val header = reader.readLine() ?: break
                            if (header.isEmpty()) break
                            if (header.startsWith("Range:", ignoreCase = true)) {
                                isRange = true
                            }
                        }
                        if (!isRange) {
                            fullGetPaths.add(path)
                        }
                        val handler = routes[path]
                        val rawResponse = handler?.invoke(isRange)
                            ?: LocalHttpResponse(404, "Not Found", "text/plain", body = ByteArray(0))
                        if (rawResponse.delayMs > 0L) {
                            try {
                                Thread.sleep(rawResponse.delayMs)
                            } catch (_: InterruptedException) {
                                return@use
                            }
                        }
                        val isPartial = isRange && rawResponse.status == 200 && rawResponse.body.size >= 4
                        val outStatus = if (isPartial) 206 else rawResponse.status
                        val outReason = if (isPartial) "Partial Content" else rawResponse.reason
                        val outBody = if (isPartial) rawResponse.body.copyOfRange(0, 4) else rawResponse.body

                        val headerBuilder = StringBuilder().apply {
                            append("HTTP/1.1 ").append(outStatus).append(' ').append(outReason).append("\r\n")
                            append("Content-Length: ").append(outBody.size).append("\r\n")
                            rawResponse.contentType?.let { append("Content-Type: ").append(it).append("\r\n") }
                            rawResponse.location?.let { append("Location: ").append(it).append("\r\n") }
                            if (isPartial) {
                                append("Content-Range: bytes 0-3/").append(rawResponse.body.size).append("\r\n")
                            }
                            append("Connection: close\r\n\r\n")
                        }
                        runCatching {
                            val out = socket.getOutputStream()
                            out.write(headerBuilder.toString().toByteArray(Charsets.ISO_8859_1))
                            if (outBody.isNotEmpty()) {
                                out.write(outBody)
                            }
                            out.flush()
                        }
                    }
                }
            }
        }
    }

    @After
    fun tearDown() {
        running.set(false)
        runCatching { serverSocket.close() }
        executor.shutdownNow()
        tempDir.deleteRecursively()
    }

    private fun newClient(
        manifestPath: String = "/manifest.json",
        apiFallbackPath: String? = null,
    ): AppUpdateClient = AppUpdateClient(
        manifestUrl = "$baseUrl$manifestPath",
        apiFallbackUrl = apiFallbackPath?.let { "$baseUrl$it" },
        releasesPageUrl = "$baseUrl/releases/latest",
        allowedHosts = setOf("127.0.0.1"),
        requireHttps = false,
        connectTimeoutMs = 5_000,
        readTimeoutMs = 5_000,
    )

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun respond(
        serverPath: String,
        status: Int,
        body: ByteArray,
        contentType: String = "application/json",
        delayMs: Long = 0L,
    ) {
        val reason = when (status) {
            200 -> "OK"
            302 -> "Found"
            404 -> "Not Found"
            503 -> "Service Unavailable"
            else -> "Status"
        }
        val resp = LocalHttpResponse(
            status = status,
            reason = reason,
            contentType = contentType,
            body = body,
            delayMs = delayMs,
        )
        routes[serverPath] = { resp }
    }

    private fun redirect(serverPath: String, location: String) {
        val resp = LocalHttpResponse(status = 302, reason = "Found", location = location)
        routes[serverPath] = { resp }
    }

    @Test
    fun checkForUpdate_returnsUpdateAvailableWhenRemoteNewer() = runTest {
        val manifest = """
            {
              "versionCode": 4,
              "versionName": "1.3.0",
              "apkUrl": "$baseUrl/BduJwxt-1.3.0.apk",
              "sha256": "${"b".repeat(64)}",
              "sizeBytes": 1024,
              "changelog": "新增功能"
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        respond("/manifest.json", 200, manifest)

        val result = newClient().checkForUpdate(currentVersionCode = 3, currentVersionName = "1.2.0")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("1.3.0", available.manifest.versionName)
        assertEquals(4, available.manifest.versionCode)
        assertNotNull(available.manifest.sourceLatencyMs)
    }

    @Test
    fun checkForUpdate_returnsUpToDateWhenVersionMatches() = runTest {
        val manifest = """
            {
              "versionCode": 3,
              "versionName": "1.2.0",
              "apkUrl": "$baseUrl/BduJwxt-1.2.0.apk"
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        respond("/manifest.json", 200, manifest)

        val result = newClient().checkForUpdate(currentVersionCode = 3, currentVersionName = "1.2.0")
        assertTrue(result is UpdateCheckResult.UpToDate)
        val upToDate = result as UpdateCheckResult.UpToDate
        assertEquals("1.2.0", upToDate.latestVersionName)
        assertEquals("GitHub 直连", upToDate.sourceLabel)
        assertNotNull(upToDate.latencyMs)
    }

    @Test
    fun checkForUpdate_followsAllowedRedirect() = runTest {
        redirect("/redirect-ok", "$baseUrl/target-manifest.json")
        val manifest = """
            {
              "versionCode": 5,
              "versionName": "1.4.0",
              "apkUrl": "$baseUrl/BduJwxt-1.4.0.apk"
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        respond("/target-manifest.json", 200, manifest)

        val result = newClient(manifestPath = "/redirect-ok")
            .checkForUpdate(currentVersionCode = 3, currentVersionName = "1.2.0")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.4.0", (result as UpdateCheckResult.UpdateAvailable).manifest.versionName)
    }

    @Test
    fun checkForUpdate_blocksRedirectToDisallowedHost() = runTest {
        redirect("/redirect-evil", "http://evil.example.com/manifest.json")

        try {
            newClient(manifestPath = "/redirect-evil")
                .checkForUpdate(currentVersionCode = 3, currentVersionName = "1.2.0")
            fail("Expected UpdateException for disallowed redirect host")
        } catch (e: UpdateException) {
            assertTrue(e.message.orEmpty().contains("evil.example.com"))
        }
    }

    @Test
    fun checkForUpdate_fallsBackToGitHubApiOn404() = runTest {
        respond("/manifest.json", 404, ByteArray(0))
        val digestHex = "c".repeat(64)
        val releaseJson = """
            {
              "tag_name": "v1.3.0",
              "body": "API 回退测试",
              "assets": [
                {
                  "name": "BduJwxt-1.3.0.apk",
                  "browser_download_url": "$baseUrl/BduJwxt-1.3.0.apk",
                  "size": 100,
                  "digest": "sha256:$digestHex"
                }
              ]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        respond("/api-latest", 200, releaseJson)

        val result = newClient(manifestPath = "/manifest.json", apiFallbackPath = "/api-latest")
            .checkForUpdate(currentVersionCode = 3, currentVersionName = "1.2.0")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.3.0", (result as UpdateCheckResult.UpdateAvailable).manifest.versionName)
        assertEquals(digestHex, result.manifest.sha256)
    }

    @Test
    fun downloadApk_validZipAndSha256_emitsProgressAndSavesFile() = runTest {
        val payload = ByteArray(160 * 1024) { idx -> (idx % 251).toByte() }
        payload[0] = 0x50
        payload[1] = 0x4B
        payload[2] = 0x03
        payload[3] = 0x04
        val digest = sha256Hex(payload)
        respond("/valid.apk", 200, payload, "application/vnd.android.package-archive")

        val manifest = UpdateManifest(
            versionCode = 4,
            versionName = "1.3.0",
            apkFileName = "BduJwxt-1.3.0.apk",
            apkUrl = "$baseUrl/valid.apk",
            sha256 = digest,
            sizeBytes = payload.size.toLong(),
            changelog = "",
            publishedAt = "",
            releaseUrl = "$baseUrl/releases/latest",
        )
        val updatesDir = File(tempDir, "updates")
        val progressEvents = mutableListOf<DownloadProgress>()

        val file = newClient().downloadApk(manifest, updatesDir) { progressEvents.add(it) }
        assertTrue(file.isFile)
        assertEquals("BduJwxt-1.3.0.apk", file.name)
        assertEquals(payload.size.toLong(), file.length())
        assertTrue(progressEvents.size >= 2)
        assertEquals(payload.size.toLong(), progressEvents.last().downloadedBytes)
        assertEquals(1, updatesDir.listFiles()?.size)
    }

    @Test
    fun downloadApk_sha256Mismatch_throwsAndDeletesPartFile() = runTest {
        val payload = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3, 4)
        respond("/tampered.apk", 200, payload, "application/octet-stream")

        val manifest = UpdateManifest(
            versionCode = 4,
            versionName = "1.3.0",
            apkFileName = "BduJwxt-1.3.0.apk",
            apkUrl = "$baseUrl/tampered.apk",
            sha256 = "f".repeat(64),
            sizeBytes = payload.size.toLong(),
            changelog = "",
            publishedAt = "",
            releaseUrl = "$baseUrl/releases/latest",
        )
        val updatesDir = File(tempDir, "updates")

        try {
            newClient().downloadApk(manifest, updatesDir) {}
            fail("Expected UpdateException on SHA-256 mismatch")
        } catch (e: UpdateException) {
            assertTrue(e.message.orEmpty().contains("SHA-256"))
            assertTrue(updatesDir.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun downloadApk_htmlErrorPage_throwsAndDeletesPartFile() = runTest {
        val html = "<html><body>Captive portal</body></html>".toByteArray(Charsets.UTF_8)
        respond("/html.apk", 200, html, "text/html")

        val manifest = UpdateManifest(
            versionCode = 4,
            versionName = "1.3.0",
            apkFileName = "BduJwxt-1.3.0.apk",
            apkUrl = "$baseUrl/html.apk",
            sha256 = sha256Hex(html),
            sizeBytes = html.size.toLong(),
            changelog = "",
            publishedAt = "",
            releaseUrl = "$baseUrl/releases/latest",
        )
        val updatesDir = File(tempDir, "updates")

        try {
            newClient().downloadApk(manifest, updatesDir) {}
            fail("Expected UpdateException on non-ZIP APK payload")
        } catch (e: UpdateException) {
            assertTrue(e.message.orEmpty().contains("APK"))
            assertTrue(updatesDir.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun downloadApk_sizeMismatch_throwsAndDeletesPartFile() = runTest {
        val payload = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 9, 9)
        respond("/short.apk", 200, payload, "application/octet-stream")

        val manifest = UpdateManifest(
            versionCode = 4,
            versionName = "1.3.0",
            apkFileName = "BduJwxt-1.3.0.apk",
            apkUrl = "$baseUrl/short.apk",
            sha256 = "",
            sizeBytes = 1024L,
            changelog = "",
            publishedAt = "",
            releaseUrl = "$baseUrl/releases/latest",
        )
        val updatesDir = File(tempDir, "updates")

        try {
            newClient().downloadApk(manifest, updatesDir) {}
            fail("Expected UpdateException on size mismatch")
        } catch (e: UpdateException) {
            assertTrue(e.message.orEmpty().contains("大小校验"))
            assertTrue(updatesDir.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun checkForUpdate_failsOverWhenFirstMirrorReturns503() = runTest {
        respond("/mirror-503.json", 503, ByteArray(0))
        val validManifest = """
            {
              "versionCode": 5,
              "versionName": "1.2.2",
              "apkUrl": "$baseUrl/BduJwxt-1.2.2.apk"
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        respond("/mirror-ok.json", 200, validManifest)

        val multiClient = AppUpdateClient(
            manifestEndpoints = listOf(
                UpdateEndpoint("国内加速 gh-proxy", "$baseUrl/mirror-503.json"),
                UpdateEndpoint("国内镜像 jsdmirror", "$baseUrl/mirror-ok.json"),
            ),
            apiFallbackUrl = null,
            releasesPageUrl = "$baseUrl/releases/latest",
            allowedHosts = setOf("127.0.0.1"),
            requireHttps = false,
            checkConnectTimeoutMs = 5_000,
            checkReadTimeoutMs = 5_000,
        )

        val result = multiClient.checkForUpdate(currentVersionCode = 4, currentVersionName = "1.2.1")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("1.2.2", available.manifest.versionName)
        assertEquals("国内镜像 jsdmirror", available.manifest.sourceLabel)
    }

    @Test
    fun checkForUpdate_racesConcurrentlyAndPicksFastestSource() = runTest {
        val slowJson = """
            { "versionCode": 7, "versionName": "1.2.4", "apkUrl": "$baseUrl/slow.apk" }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val fastJson = """
            { "versionCode": 7, "versionName": "1.2.4", "apkUrl": "$baseUrl/fast.apk" }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        respond("/slow.json", 200, slowJson, delayMs = 900L)
        respond("/fast.json", 200, fastJson, delayMs = 0L)

        val client = AppUpdateClient(
            manifestEndpoints = listOf(
                UpdateEndpoint("慢源", "$baseUrl/slow.json", isRealtime = true),
                UpdateEndpoint("快源", "$baseUrl/fast.json", isRealtime = true),
            ),
            apiFallbackUrl = null,
            releasesPageUrl = "$baseUrl/releases/latest",
            allowedHosts = setOf("127.0.0.1"),
            requireHttps = false,
        )

        val startNs = System.nanoTime()
        val result = client.checkForUpdate(currentVersionCode = 6, currentVersionName = "1.2.3")
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("快源", available.manifest.sourceLabel)
        assertTrue("Expected concurrent race to finish under 700ms, took ${elapsedMs}ms", elapsedMs < 700L)
    }

    @Test
    fun checkForUpdate_prefersFreshRealtimeOverStaleCdnCache() = runTest {
        val staleCdnJson = """
            { "versionCode": 5, "versionName": "1.2.2", "apkUrl": "$baseUrl/stale.apk" }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val freshRealtimeJson = """
            { "versionCode": 6, "versionName": "1.2.3", "apkUrl": "$baseUrl/fresh.apk" }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        respond("/stale-cdn.json", 200, staleCdnJson, delayMs = 0L)
        respond("/fresh-rt.json", 200, freshRealtimeJson, delayMs = 120L)

        val client = AppUpdateClient(
            manifestEndpoints = listOf(
                UpdateEndpoint("CDN 镜像", "$baseUrl/stale-cdn.json", isRealtime = false),
                UpdateEndpoint("GitHub 直连", "$baseUrl/fresh-rt.json", isRealtime = true),
            ),
            apiFallbackUrl = null,
            releasesPageUrl = "$baseUrl/releases/latest",
            allowedHosts = setOf("127.0.0.1"),
            requireHttps = false,
            realtimeFreshnessGraceMs = 1_000L,
        )

        val result = client.checkForUpdate(currentVersionCode = 5, currentVersionName = "1.2.2")
        assertTrue("Expected UpdateAvailable from fresh realtime source, got $result", result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals(6, available.manifest.versionCode)
        assertEquals("GitHub 直连", available.manifest.sourceLabel)
    }

    @Test
    fun downloadApk_failsOverWhenFirstMirror503OrHtmlAndSucceedsOnThird() = runTest {
        val validPayload = ByteArray(128 * 1024) { idx -> (idx % 251).toByte() }
        validPayload[0] = 0x50
        validPayload[1] = 0x4B
        validPayload[2] = 0x03
        validPayload[3] = 0x04
        val validSha = sha256Hex(validPayload)

        respond("/apk-503.apk", 503, ByteArray(0))
        respond("/apk-html.apk", 200, "<html>503 gateway</html>".toByteArray(Charsets.UTF_8), "text/html")
        respond("/apk-ok.apk", 200, validPayload, "application/octet-stream")

        val manifest = UpdateManifest(
            versionCode = 5,
            versionName = "1.2.2",
            apkFileName = "BduJwxt-1.2.2.apk",
            apkUrl = "$baseUrl/apk-ok.apk",
            sha256 = validSha,
            sizeBytes = validPayload.size.toLong(),
            changelog = "",
            publishedAt = "",
            releaseUrl = "$baseUrl/releases/latest",
            apkMirrors = listOf("$baseUrl/apk-503.apk", "$baseUrl/apk-html.apk", "$baseUrl/apk-ok.apk"),
        )
        val updatesDir = File(tempDir, "updates")
        val seenLabels = mutableSetOf<String>()

        val file = newClient().downloadApk(manifest, updatesDir) { progress ->
            if (progress.sourceLabel.isNotBlank()) seenLabels.add(progress.sourceLabel)
        }
        assertTrue(file.isFile)
        assertEquals(validPayload.size.toLong(), file.length())
        assertEquals("BduJwxt-1.2.2.apk", file.name)
        assertTrue(seenLabels.isNotEmpty())
    }

    @Test
    fun downloadApk_probesAllSourcesAndRoutesToFastest() = runTest {
        val validPayload = ByteArray(96 * 1024) { idx -> (idx % 251).toByte() }
        validPayload[0] = 0x50
        validPayload[1] = 0x4B
        validPayload[2] = 0x03
        validPayload[3] = 0x04
        val validSha = sha256Hex(validPayload)

        respond("/slow-mirror.apk", 200, validPayload, "application/octet-stream", delayMs = 700L)
        respond("/bad-mirror.apk", 503, ByteArray(0))
        respond("/fast-origin.apk", 200, validPayload, "application/octet-stream", delayMs = 0L)

        val manifest = UpdateManifest(
            versionCode = 6,
            versionName = "1.2.3",
            apkFileName = "BduJwxt-1.2.3.apk",
            apkUrl = "$baseUrl/fast-origin.apk",
            sha256 = validSha,
            sizeBytes = validPayload.size.toLong(),
            changelog = "",
            publishedAt = "",
            releaseUrl = "$baseUrl/releases/latest",
            apkMirrors = listOf("$baseUrl/slow-mirror.apk", "$baseUrl/bad-mirror.apk", "$baseUrl/fast-origin.apk"),
        )
        val updatesDir = File(tempDir, "updates")
        val client = AppUpdateClient(
            manifestEndpoints = listOf(UpdateEndpoint("test", "$baseUrl/unused.json")),
            apiFallbackUrl = null,
            releasesPageUrl = "$baseUrl/releases/latest",
            allowedHosts = setOf("127.0.0.1"),
            requireHttps = false,
            probeTimeoutMs = 2_000,
            probeGraceWindowMs = 200L,
        )

        val file = client.downloadApk(manifest, updatesDir) {}
        assertTrue(file.isFile)
        assertEquals(validPayload.size.toLong(), file.length())
        assertTrue("Expected full GET on /fast-origin.apk, got $fullGetPaths", fullGetPaths.contains("/fast-origin.apk"))
        assertFalse("Expected slow mirror to be skipped, got $fullGetPaths", fullGetPaths.contains("/slow-mirror.apk"))
        assertFalse("Expected 503 mirror to be skipped, got $fullGetPaths", fullGetPaths.contains("/bad-mirror.apk"))
    }

    @Test
    fun downloadApk_fallsBackToSecondFastestWhenFastestFailsOnFullGet() = runTest {
        val validPayload = ByteArray(96 * 1024) { idx -> (idx % 251).toByte() }
        validPayload[0] = 0x50
        validPayload[1] = 0x4B
        validPayload[2] = 0x03
        validPayload[3] = 0x04
        val validSha = sha256Hex(validPayload)

        routes["/flaky-fast.apk"] = { isRange ->
            if (isRange) {
                LocalHttpResponse(200, "OK", "application/octet-stream", body = validPayload, delayMs = 0L)
            } else {
                LocalHttpResponse(503, "Service Unavailable", "text/plain", body = ByteArray(0))
            }
        }
        respond("/steady-second.apk", 200, validPayload, "application/octet-stream", delayMs = 60L)

        val manifest = UpdateManifest(
            versionCode = 6,
            versionName = "1.2.3",
            apkFileName = "BduJwxt-1.2.3.apk",
            apkUrl = "$baseUrl/steady-second.apk",
            sha256 = validSha,
            sizeBytes = validPayload.size.toLong(),
            changelog = "",
            publishedAt = "",
            releaseUrl = "$baseUrl/releases/latest",
            apkMirrors = listOf("$baseUrl/flaky-fast.apk", "$baseUrl/steady-second.apk"),
        )
        val updatesDir = File(tempDir, "updates")
        val client = AppUpdateClient(
            manifestEndpoints = listOf(UpdateEndpoint("test", "$baseUrl/unused.json")),
            apiFallbackUrl = null,
            releasesPageUrl = "$baseUrl/releases/latest",
            allowedHosts = setOf("127.0.0.1"),
            requireHttps = false,
            probeTimeoutMs = 2_000,
            probeGraceWindowMs = 250L,
        )

        val file = client.downloadApk(manifest, updatesDir) {}
        assertTrue(file.isFile)
        assertEquals(validPayload.size.toLong(), file.length())
        assertEquals(listOf("/flaky-fast.apk", "/steady-second.apk"), fullGetPaths.toList())
    }

    @Test
    fun forGitHubRepo_usesAllowedHostsAndReleasesPage() {
        val client = AppUpdateClient.forGitHubRepo("JohnTan-vibe", "bdu-jwxt-autologin")
        assertEquals(
            "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/latest",
            client.releasesPageUrl,
        )
        val requiredHosts = listOf(
            "raw.githubusercontent.com",
            "cdn.jsdmirror.com",
            "gh-proxy.com",
            "ghproxy.net",
            "fastly.jsdelivr.net",
            "testingcf.jsdelivr.net",
        )
        for (host in requiredHosts) {
            assertTrue("Missing allowed host: $host", AppUpdateClient.DEFAULT_ALLOWED_HOSTS.contains(host))
        }
    }
}
