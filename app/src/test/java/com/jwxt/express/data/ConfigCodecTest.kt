package com.jwxt.express.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigCodecTest {

    @Test
    fun roundTripPreservesFieldsAndOrder() {
        val original = AppConfig(
            entryUrl = "https://cas.example.edu.cn/login?service=jwxt",
            autoLoginEnabled = false,
            passwordGroups = listOf(
                PasswordGroup(
                    id = "layer-1",
                    name = "统一身份认证",
                    username = "2024001",
                    password = "p@ss\"with\\chars!中文",
                    usernameSelector = "#username",
                    passwordSelector = "#password",
                    submitSelector = "button[type='submit']",
                ),
                PasswordGroup(
                    id = "layer-2",
                    name = "教务二次密码",
                    username = "",
                    password = "second-layer-password",
                ),
            ),
        )

        val encoded = ConfigCodec.encode(original)
        val decoded = ConfigCodec.decode(encoded)

        assertEquals(original, decoded)
        assertTrue(decoded.isConfigured())
        assertEquals("", decoded.passwordGroups[1].username)
        assertEquals("", decoded.passwordGroups[1].usernameSelector)
        assertEquals("", decoded.passwordGroups[1].passwordSelector)
        assertEquals("", decoded.passwordGroups[1].submitSelector)
    }

    @Test
    fun emptyUsernameAndOptionalSelectorsDecodeCleanly() {
        val json = """
            {
              "entryUrl": "http://jwxt.campus.local:8080/",
              "passwordGroups": [
                {
                  "id": "g1",
                  "name": "仅密码层",
                  "password": "secret"
                }
              ]
            }
        """.trimIndent()

        val decoded = ConfigCodec.decode(json)

        assertEquals("http://jwxt.campus.local:8080/", decoded.entryUrl)
        assertTrue(decoded.autoLoginEnabled)
        assertEquals(1, decoded.passwordGroups.size)
        val group = decoded.passwordGroups.single()
        assertEquals("g1", group.id)
        assertEquals("仅密码层", group.name)
        assertEquals("", group.username)
        assertEquals("secret", group.password)
        assertEquals("", group.usernameSelector)
        assertEquals("", group.passwordSelector)
        assertEquals("", group.submitSelector)
    }

    @Test
    fun corruptedAndPartialJsonRecoverSafely() {
        assertEquals(AppConfig(), ConfigCodec.decode(null))
        assertEquals(AppConfig(), ConfigCodec.decode(""))
        assertEquals(AppConfig(), ConfigCodec.decode("   "))
        assertEquals(AppConfig(), ConfigCodec.decode("{not-json"))
        assertEquals(AppConfig(), ConfigCodec.decode("[1, 2, 3]"))

        val partial = """
            {
              "entryUrl": "javascript:alert(1)",
              "autoLoginEnabled": "yes",
              "passwordGroups": [
                "bad-entry",
                { "name": "missing-password" },
                { "id": "valid-1", "name": null, "username": null, "password": "ok" }
              ]
            }
        """.trimIndent()

        val decoded = ConfigCodec.decode(partial)
        assertEquals("", decoded.entryUrl)
        assertTrue(decoded.autoLoginEnabled)
        assertFalse(decoded.isConfigured())
        assertEquals(1, decoded.passwordGroups.size)
        assertEquals("valid-1", decoded.passwordGroups[0].id)
        assertEquals("第1层", decoded.passwordGroups[0].name)
        assertEquals("", decoded.passwordGroups[0].username)
        assertEquals("ok", decoded.passwordGroups[0].password)
    }

    @Test
    fun moveUpMoveDownRespectBoundsAndRepositoryMutations() {
        var backing: String? = null
        val repo = ConfigRepository(readRaw = { backing }, writeRaw = { backing = it })

        val g1 = PasswordGroup(id = "1", name = "L1", username = "u1", password = "p1")
        val g2 = PasswordGroup(id = "2", name = "L2", username = "", password = "p2")
        val g3 = PasswordGroup(id = "3", name = "L3", username = "u3", password = "p3")

        assertNotNull(repo.updateEntryUrl("jwxt.edu.cn/login"))
        assertEquals("http://jwxt.edu.cn/login", repo.load().entryUrl)
        assertNull(repo.updateEntryUrl("javascript:alert(1)"))
        assertEquals("http://jwxt.edu.cn/login", repo.load().entryUrl)

        repo.addGroup(g1)
        repo.addGroup(g2)
        repo.addGroup(g3)

        // Boundary no-ops
        assertEquals(listOf("1", "2", "3"), repo.moveGroupUp("1").passwordGroups.map { it.id })
        assertEquals(listOf("1", "2", "3"), repo.moveGroupDown("3").passwordGroups.map { it.id })
        assertEquals(listOf("1", "2", "3"), repo.moveGroupUp("missing").passwordGroups.map { it.id })
        assertEquals(listOf("1", "2", "3"), repo.moveGroupDown("missing").passwordGroups.map { it.id })

        // Valid swaps
        assertEquals(listOf("2", "1", "3"), repo.moveGroupUp("2").passwordGroups.map { it.id })
        assertEquals(listOf("2", "3", "1"), repo.moveGroupDown("1").passwordGroups.map { it.id })

        // Edit & delete & toggle
        val edited = g2.copy(name = "L2-Updated", password = "p2-new")
        assertEquals("L2-Updated", repo.updateGroup(edited).passwordGroups.first().name)
        assertEquals("p2-new", repo.load().passwordGroups.first().password)
        assertEquals(listOf("2", "1"), repo.deleteGroup("3").passwordGroups.map { it.id })
        assertFalse(repo.setAutoLoginEnabled(false).autoLoginEnabled)
        assertFalse(repo.load().autoLoginEnabled)
    }

    @Test
    fun urlNormalizationAndSchemeValidation() {
        assertEquals("", AppConfig.normalizeEntryUrl(null))
        assertEquals("", AppConfig.normalizeEntryUrl(""))
        assertEquals("", AppConfig.normalizeEntryUrl("   "))

        assertEquals(
            "https://jwxt.example.edu.cn/login",
            AppConfig.normalizeEntryUrl("  HTTPS://jwxt.example.edu.cn/login  "),
        )
        assertEquals(
            "http://jwxt.example.edu.cn/login",
            AppConfig.normalizeEntryUrl("HTTP://jwxt.example.edu.cn/login"),
        )
        assertEquals(
            "http://jwxt.example.edu.cn/login",
            AppConfig.normalizeEntryUrl("jwxt.example.edu.cn/login"),
        )
        assertEquals(
            "http://10.0.2.2:8080/portal",
            AppConfig.normalizeEntryUrl("10.0.2.2:8080/portal"),
        )
        assertEquals(
            "http://localhost:8080/login",
            AppConfig.normalizeEntryUrl("localhost:8080/login"),
        )
        assertEquals(
            "http://[::1]:8080/login",
            AppConfig.normalizeEntryUrl("http://[::1]:8080/login"),
        )
        assertEquals(
            "http://jwxt.edu.cn/a",
            AppConfig.normalizeEntryUrl("//jwxt.edu.cn/a"),
        )

        // Rejected non-web schemes and malformed URLs
        assertNull(AppConfig.normalizeEntryUrl("javascript:alert(1)"))
        assertNull(AppConfig.normalizeEntryUrl("JAVASCRIPT:123"))
        assertNull(AppConfig.normalizeEntryUrl("file:///etc/passwd"))
        assertNull(AppConfig.normalizeEntryUrl("content://settings/secure"))
        assertNull(AppConfig.normalizeEntryUrl("data:text/html,<h1>hi</h1>"))
        assertNull(AppConfig.normalizeEntryUrl("about:blank"))
        assertNull(AppConfig.normalizeEntryUrl("intent://scan/#Intent;end"))
        assertNull(AppConfig.normalizeEntryUrl("ftp://files.edu.cn/pub"))
        assertNull(AppConfig.normalizeEntryUrl("tel:10086"))
        assertNull(AppConfig.normalizeEntryUrl("http:jwxt.edu.cn"))
        assertNull(AppConfig.normalizeEntryUrl("http://"))
        assertNull(AppConfig.normalizeEntryUrl("https://"))
        assertNull(AppConfig.normalizeEntryUrl("http://jwxt.edu.cn\n/bad"))
        assertNull(AppConfig.normalizeEntryUrl("localhost:99999/login"))

        val invalidConfig = AppConfig(
            entryUrl = "javascript:alert(1)",
            passwordGroups = listOf(PasswordGroup(id = "1", name = "L1", password = "pw")),
        )
        assertFalse(invalidConfig.isConfigured())
    }

    @Test
    fun autoEnterAndPopupDismissRoundTripTrimAndV1Compat() {
        val original = AppConfig(
            entryUrl = "https://webvpn.example.edu.cn/",
            autoLoginEnabled = true,
            passwordGroups = listOf(PasswordGroup(id = "g1", name = "WebVPN", username = "2024001", password = "pw1")),
            autoEnterTarget = "  新教务系统-师生端  ",
            autoDismissPopups = false,
        )

        val encoded = ConfigCodec.encode(original)
        val decoded = ConfigCodec.decode(encoded)
        assertEquals("新教务系统-师生端", decoded.autoEnterTarget)
        assertFalse(decoded.autoDismissPopups)

        var backing: String? = null
        val repo = ConfigRepository(readRaw = { backing }, writeRaw = { backing = it })
        repo.save(original)
        assertEquals("新教务系统-师生端", repo.load().autoEnterTarget)
        assertFalse(repo.load().autoDismissPopups)
        assertTrue(repo.setAutoDismissPopups(true).autoDismissPopups)
        assertTrue(repo.load().autoDismissPopups)

        // Default AppConfig uses 新教务系统-师生端.
        assertEquals(AppConfig.DEFAULT_AUTO_ENTER_TARGET, AppConfig().autoEnterTarget)

        // v1 JSON lacking autoEnterTarget migrates to DEFAULT_AUTO_ENTER_TARGET while defaulting popup dismiss to true.
        val v1Json = """
            {
              "version": 1,
              "entryUrl": "https://webvpn.example.edu.cn/",
              "autoLoginEnabled": true,
              "passwordGroups": [
                { "id": "g1", "name": "WebVPN", "username": "u", "password": "p" }
              ]
            }
        """.trimIndent()
        val v1Decoded = ConfigCodec.decode(v1Json)
        assertEquals(AppConfig.DEFAULT_AUTO_ENTER_TARGET, v1Decoded.autoEnterTarget)
        assertTrue(v1Decoded.autoDismissPopups)

        // v1 JSON with explicit blank autoEnterTarget also migrates once to DEFAULT_AUTO_ENTER_TARGET.
        val v1BlankJson = """
            {
              "version": 1,
              "entryUrl": "https://webvpn.example.edu.cn/",
              "autoLoginEnabled": true,
              "autoEnterTarget": "",
              "passwordGroups": [
                { "id": "g1", "name": "WebVPN", "username": "u", "password": "p" }
              ]
            }
        """.trimIndent()
        assertEquals(AppConfig.DEFAULT_AUTO_ENTER_TARGET, ConfigCodec.decode(v1BlankJson).autoEnterTarget)

        // v2 JSON with explicit blank autoEnterTarget is respected as disabled auto-enter.
        val v2Blank = original.copy(autoEnterTarget = "")
        val v2Encoded = ConfigCodec.encode(v2Blank)
        assertTrue(v2Encoded.contains("\"version\":2"))
        assertEquals("", ConfigCodec.decode(v2Encoded).autoEnterTarget)
    }
}
