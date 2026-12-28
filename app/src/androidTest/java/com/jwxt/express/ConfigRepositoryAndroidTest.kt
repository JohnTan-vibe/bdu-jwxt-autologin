package com.jwxt.express

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwxt.express.data.AppConfig
import com.jwxt.express.data.ConfigRepository
import com.jwxt.express.data.PasswordGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConfigRepositoryAndroidTest {

    private lateinit var context: Context
    private lateinit var repository: ConfigRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(ConfigRepository.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        repository = ConfigRepository(context)
    }

    @Test
    fun emptyPrefs_returnsSafeUnconfiguredDefaults() {
        val config = repository.load()
        assertEquals("", config.entryUrl)
        assertTrue(config.autoLoginEnabled)
        assertTrue(config.passwordGroups.isEmpty())
        assertFalse(config.isConfigured())
    }

    @Test
    fun saveAndLoad_roundTripsFullConfigAndSelectors() {
        val g1 = PasswordGroup(
            id = "g1",
            name = "网关",
            username = "2024001",
            password = "pass1!@#",
            usernameSelector = "#l1-user",
            passwordSelector = "#l1-pass",
            submitSelector = "#l1-submit",
        )
        val g2 = PasswordGroup(
            id = "g2",
            name = "口令",
            username = "",
            password = "pin2",
        )
        repository.save(
            AppConfig(
                entryUrl = "http://10.0.2.2:18080/",
                autoLoginEnabled = false,
                passwordGroups = listOf(g1, g2),
            ),
        )

        val reloaded = ConfigRepository(context).load()
        assertTrue(reloaded.isConfigured())
        assertEquals("http://10.0.2.2:18080/", reloaded.entryUrl)
        assertFalse(reloaded.autoLoginEnabled)
        assertEquals(listOf(g1, g2), reloaded.passwordGroups)
    }

    @Test
    fun mutators_persistUrlValidationToggleAndReordering() {
        assertNull(repository.updateEntryUrl("javascript:alert(1)"))
        assertEquals("http://10.0.2.2:18080/", repository.updateEntryUrl("10.0.2.2:18080/")?.entryUrl)

        val first = PasswordGroup(id = "a", name = "第一层", username = "u1", password = "p1")
        val second = PasswordGroup(id = "b", name = "第二层", username = "u2", password = "p2")
        repository.addGroup(first)
        repository.addGroup(second)
        repository.moveGroupUp("b")
        assertEquals(listOf("b", "a"), repository.load().passwordGroups.map { it.id })

        repository.moveGroupDown("b")
        assertEquals(listOf("a", "b"), repository.load().passwordGroups.map { it.id })

        repository.updateGroup(second.copy(password = "p2-updated"))
        assertEquals("p2-updated", repository.load().passwordGroups[1].password)

        repository.setAutoLoginEnabled(false)
        assertFalse(repository.load().autoLoginEnabled)

        repository.deleteGroup("a")
        assertEquals(listOf("b"), repository.load().passwordGroups.map { it.id })
    }

    @Test
    fun corruptedJson_recoversGracefullyWithoutThrowing() {
        context.getSharedPreferences(ConfigRepository.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(ConfigRepository.KEY_CONFIG_JSON, "{not-valid-json")
            .commit()

        val recovered = ConfigRepository(context).load()
        assertFalse(recovered.isConfigured())
        assertEquals("", recovered.entryUrl)
        assertTrue(recovered.passwordGroups.isEmpty())
    }
}
