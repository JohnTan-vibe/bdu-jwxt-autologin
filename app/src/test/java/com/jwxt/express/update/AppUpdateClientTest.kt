package com.jwxt.express.update

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
    )

    private lateinit var serverSocket: ServerSocket
    private lateinit var tempDir: File
    private val running = AtomicBoolean(true)
    private val routes = ConcurrentHashMap<String, LocalHttpResponse>()
    private val executor = Executors.newCachedThreadPool()
    private var baseUrl: String = ""

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("jwxt_update_test").toFile()
        serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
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
                        while (true) {
                            val header = reader.readLine() ?: break
                            if (header.isEmpty()) break
                        }
                        val response = routes[path]
                            ?: LocalHttpResponse(404, "Not Found", "text/plain", body = ByteArray(0))
                        val headerBuilder = StringBuilder().apply {
                            append("HTTP/1.1 ").append(response.status).append(' ').append(response.reason).append("\r\n")
                            append("Content-Length: ").append(response.body.size).append("\r\n")
                            response.contentType?.let { append("Content-Type: ").append(it).append("\r\n") }
                            response.location?.let { append("Location: ").append(it).append("\r\n") }
                            append("Connection: close\r\n\r\n")
                        }
                        val out = socket.getOutputStream()
                        out.write(headerBuilder.toString().toByteArray(Charsets.ISO_8859_1))
                        if (response.body.isNotEmpty()) {
                            out.write(response.body)
                        }
                        out.flush()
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
    ) {
        val reason = when (status) {
            200 -> "OK"
            302 -> "Found"
            404 -> "Not Found"
            else -> "Status"
        }
        routes[serverPath] = LocalHttpResponse(status = status, reason = reason, contentType = contentType, body = body)
    }

    private fun redirect(serverPath: String, location: String) {
        routes[serverPath] = LocalHttpResponse(status = 302, reason = "Found", location = location)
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
        assertEquals(UpdateCheckResult.UpToDate("1.2.0", sourceLabel = "GitHub 直连"), result)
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
