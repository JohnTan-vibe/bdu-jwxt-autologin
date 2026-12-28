package com.jwxt.express.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestParserTest {

    private val validSha = "a".repeat(64)
    private val fallbackUrl = "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/latest"

    @Test
    fun parseManifestJson_validPayload_returnsExpectedManifest() {
        val json = """
            {
              "versionCode": 4,
              "versionName": "v1.3.0",
              "apkFileName": "BduJwxt-1.3.0.apk",
              "apkUrl": "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/download/v1.3.0/BduJwxt-1.3.0.apk",
              "sha256": "SHA256:${validSha.uppercase()}",
              "sizeBytes": 16777216,
              "changelog": "优化跳转稳定性",
              "publishedAt": "2026-12-28T15:00:00Z",
              "releaseUrl": "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/tag/v1.3.0",
              "apkMirrors": [
                "https://cdn.jsdmirror.com/gh/JohnTan-vibe/bdu-jwxt-autologin@updates/BduJwxt-1.3.0.apk",
                "https://cdn.jsdmirror.com/gh/JohnTan-vibe/bdu-jwxt-autologin@updates/BduJwxt-1.3.0.apk",
                "javascript:alert(1)",
                "https://gh-proxy.com/https://raw.githubusercontent.com/JohnTan-vibe/bdu-jwxt-autologin/updates/BduJwxt-1.3.0.apk"
              ]
            }
        """.trimIndent()

        val parsed = UpdateManifestParser.parseManifestJson(json, fallbackUrl)
        assertEquals(4, parsed.versionCode)
        assertEquals("1.3.0", parsed.versionName)
        assertEquals("BduJwxt-1.3.0.apk", parsed.apkFileName)
        assertEquals(validSha, parsed.sha256)
        assertEquals(16777216L, parsed.sizeBytes)
        assertEquals("优化跳转稳定性", parsed.changelog)
        assertEquals("2026-12-28T15:00:00Z", parsed.publishedAt)
        assertEquals(
            "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/tag/v1.3.0",
            parsed.releaseUrl,
        )
        assertEquals(
            listOf(
                "https://cdn.jsdmirror.com/gh/JohnTan-vibe/bdu-jwxt-autologin@updates/BduJwxt-1.3.0.apk",
                "https://gh-proxy.com/https://raw.githubusercontent.com/JohnTan-vibe/bdu-jwxt-autologin/updates/BduJwxt-1.3.0.apk",
            ),
            parsed.apkMirrors,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseManifestJson_malformedSha256_throws() {
        val json = """
            {
              "versionCode": 4,
              "versionName": "1.3.0",
              "apkUrl": "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/download/v1.3.0/BduJwxt-1.3.0.apk",
              "sha256": "not-a-valid-hash"
            }
        """.trimIndent()
        UpdateManifestParser.parseManifestJson(json, fallbackUrl)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseManifestJson_disallowedScheme_throws() {
        val json = """
            {
              "versionCode": 4,
              "versionName": "1.3.0",
              "apkUrl": "javascript:alert(1)"
            }
        """.trimIndent()
        UpdateManifestParser.parseManifestJson(json, fallbackUrl)
    }

    @Test
    fun parseGitHubReleaseJson_picksApkAssetAndDigest() {
        val digestHex = "0123456789abcdef".repeat(4)
        val json = """
            {
              "tag_name": "v1.4.0",
              "body": "- 修复弹窗延迟\n- 支持新入口",
              "published_at": "2026-12-29T01:00:00Z",
              "html_url": "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/tag/v1.4.0",
              "assets": [
                {
                  "name": "update-manifest.json",
                  "browser_download_url": "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/download/v1.4.0/update-manifest.json",
                  "size": 320
                },
                {
                  "name": "BduJwxt-1.4.0.apk",
                  "browser_download_url": "https://github.com/JohnTan-vibe/bdu-jwxt-autologin/releases/download/v1.4.0/BduJwxt-1.4.0.apk",
                  "size": 17000000,
                  "digest": "sha256:$digestHex"
                }
              ]
            }
        """.trimIndent()

        val parsed = UpdateManifestParser.parseGitHubReleaseJson(json, fallbackUrl)
        assertEquals(0, parsed.versionCode)
        assertEquals("1.4.0", parsed.versionName)
        assertEquals("BduJwxt-1.4.0.apk", parsed.apkFileName)
        assertEquals(digestHex, parsed.sha256)
        assertEquals(17000000L, parsed.sizeBytes)
        assertTrue(parsed.changelog.contains("修复弹窗延迟"))
    }

    @Test
    fun isNewerVersion_prefersVersionCodeAndFallsBackToSemver() {
        val newerCode = UpdateManifest(4, "1.1.0", "a.apk", "https://github.com/a.apk", "", 0L, "", "", fallbackUrl)
        val equalCode = UpdateManifest(3, "9.9.9", "a.apk", "https://github.com/a.apk", "", 0L, "", "", fallbackUrl)
        val olderCode = UpdateManifest(2, "9.9.9", "a.apk", "https://github.com/a.apk", "", 0L, "", "", fallbackUrl)
        assertTrue(UpdateManifestParser.isNewerVersion(newerCode, 3, "1.2.0"))
        assertFalse(UpdateManifestParser.isNewerVersion(equalCode, 3, "1.2.0"))
        assertFalse(UpdateManifestParser.isNewerVersion(olderCode, 3, "1.2.0"))

        val semverPatch = UpdateManifest(0, "1.2.1", "a.apk", "https://github.com/a.apk", "", 0L, "", "", fallbackUrl)
        val semverDoubleDigit = UpdateManifest(0, "1.10.0", "a.apk", "https://github.com/a.apk", "", 0L, "", "", fallbackUrl)
        val semverSame = UpdateManifest(0, "v1.2.0", "a.apk", "https://github.com/a.apk", "", 0L, "", "", fallbackUrl)
        val semverOlder = UpdateManifest(0, "1.1.9", "a.apk", "https://github.com/a.apk", "", 0L, "", "", fallbackUrl)
        assertTrue(UpdateManifestParser.isNewerVersion(semverPatch, 3, "1.2.0"))
        assertTrue(UpdateManifestParser.isNewerVersion(semverDoubleDigit, 3, "1.2.0"))
        assertFalse(UpdateManifestParser.isNewerVersion(semverSame, 3, "1.2.0"))
        assertFalse(UpdateManifestParser.isNewerVersion(semverOlder, 3, "1.2.0"))
    }

    @Test
    fun formatFileSize_formatsBytesKilobytesAndMegabytes() {
        assertEquals("0 B", UpdateManifestParser.formatFileSize(0L))
        assertEquals("512 B", UpdateManifestParser.formatFileSize(512L))
        assertEquals("1.5 KB", UpdateManifestParser.formatFileSize(1536L))
        assertEquals("15.9 MB", UpdateManifestParser.formatFileSize((15.9 * 1024 * 1024).toLong()))
    }
}
