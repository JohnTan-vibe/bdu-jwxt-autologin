package com.jwxt.express

import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.jwxt.express.data.AppConfig
import com.jwxt.express.data.ConfigRepository
import com.jwxt.express.data.PasswordGroup
import com.jwxt.express.ui.main.MainTestTags
import com.jwxt.express.ui.settings.SettingsTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SettingsAndMainE2ETest {

    private lateinit var device: UiDevice
    private lateinit var context: Context
    private lateinit var repository: ConfigRepository

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(instrumentation)
        context = ApplicationProvider.getApplicationContext()
        repository = ConfigRepository(context)
        device.wakeUp()
        clearCookiesSync()
        context.getSharedPreferences(ConfigRepository.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        MockServerClient.reset()
    }

    @Test
    fun firstLaunch_configureAndRunTwoLayerAutoLogin() {
        launchMain()

        // First launch auto-redirects to SettingsActivity with first-launch banner.
        assertNotNull("Expected first-launch banner", waitByTextContains("首次使用配置指引"))
        val urlField = waitByRes(SettingsTestTags.INPUT_ENTRY_URL)
        assertNotNull(urlField)
        urlField!!.text = "${MockServerClient.HTTP_BASE_URL}/"

        // Clear URL button must clear field.
        clickRes(SettingsTestTags.BTN_CLEAR_URL)
        Thread.sleep(250)
        waitByRes(SettingsTestTags.INPUT_ENTRY_URL)!!.text = "${MockServerClient.HTTP_BASE_URL}/"

        // Toggle auto-login OFF then ON.
        clickRes(SettingsTestTags.SWITCH_AUTO_LOGIN)
        Thread.sleep(150)
        assertFalse(repository.load().autoLoginEnabled)
        clickRes(SettingsTestTags.SWITCH_AUTO_LOGIN)
        Thread.sleep(150)
        assertTrue(repository.load().autoLoginEnabled)

        // Add group 1 (网关).
        clickRes(SettingsTestTags.BTN_ADD_FIRST_GROUP)
        fillGroupEditor(name = "网关", username = "2024001", password = "pass1", toggleSelectors = true)
        clickRes(SettingsTestTags.BTN_SAVE_GROUP)
        assertNotNull(waitByTextContains("网关"))

        // Add group 2 (教务).
        clickRes(SettingsTestTags.BTN_ADD_GROUP)
        fillGroupEditor(name = "教务", username = "2024001", password = "pass2")
        clickRes(SettingsTestTags.BTN_SAVE_GROUP)
        assertNotNull(waitByTextContains("教务"))

        // Save and launch MainActivity -> automatic 2-layer HTTP login.
        clickRes(SettingsTestTags.BTN_SAVE_CONFIG)

        MockServerClient.waitUntil(description = "2-layer login completion") {
            MockServerClient.count("layer1_success") == 1 &&
                MockServerClient.count("layer2_success") == 1 &&
                MockServerClient.count("home_get") >= 1
        }
        assertEquals(1, MockServerClient.count("layer1_post"))
        assertEquals(1, MockServerClient.count("layer2_post"))
        assertNotNull("Expected completed pill", waitByTextContains("已完成 2/2"))

        // Verify diagnostics bottom sheet & copy URL button.
        clickRes(MainTestTags.BTN_STATUS_PILL)
        assertNotNull(waitByRes(MainTestTags.DIAGNOSTICS_SHEET))
        assertNotNull(waitByTextContains("网关"))
        assertNotNull(waitByTextContains("教务"))
        clickRes(MainTestTags.BTN_COPY_URL)
        assertNotNull(waitByTextContains("已复制当前网址"))
        device.pressBack()
    }

    @Test
    fun cookiePersistence_skipsLoginOnRelaunch_andClearCookiesForcesRelogin() {
        saveTwoLayerConfig("${MockServerClient.HTTP_BASE_URL}/", l2Password = "pass2")
        launchMain()
        MockServerClient.waitUntil(description = "initial login") {
            MockServerClient.count("home_get") >= 1
        }

        // Reset server counters only (keep WebView cookies) and relaunch MainActivity.
        MockServerClient.reset()
        launchMain(clearTask = true)
        MockServerClient.waitUntil(description = "cookie-based home GET") {
            MockServerClient.count("home_get") >= 1
        }
        Thread.sleep(1500)
        assertEquals("Should not POST layer1 with valid cookies", 0, MockServerClient.count("layer1_post"))
        assertEquals("Should not POST layer2 with valid cookies", 0, MockServerClient.count("layer2_post"))

        // Open Settings -> clear cookies -> return -> should re-run Layer 1 & Layer 2.
        MockServerClient.reset()
        clickRes(MainTestTags.BTN_SETTINGS)
        clickRes(SettingsTestTags.BTN_CLEAR_COOKIES)
        clickRes(SettingsTestTags.BTN_CONFIRM_CLEAR_COOKIES)
        assertNotNull(waitByTextContains("已清除所有 Cookie"))
        device.pressBack()

        MockServerClient.waitUntil(description = "re-login after clearing cookies") {
            MockServerClient.count("layer1_success") == 1 &&
                MockServerClient.count("layer2_success") == 1 &&
                MockServerClient.count("home_get") >= 1
        }
    }

    @Test
    fun wrongLayer2Password_stopsAfterSingleAttemptAntiLockout() {
        saveTwoLayerConfig("${MockServerClient.HTTP_BASE_URL}/", l2Password = "wrongpass")
        launchMain()

        MockServerClient.waitUntil(description = "single wrong layer2 POST") {
            MockServerClient.count("layer1_success") == 1 &&
                MockServerClient.count("layer2_post") == 1
        }

        // Wait well past mutation observer / debounce window to confirm zero retry loop.
        Thread.sleep(6000)
        assertEquals("Anti-lockout violated: layer2 POST retried", 1, MockServerClient.count("layer2_post"))
        assertEquals(0, MockServerClient.count("layer2_success"))
        assertNotNull("Expected anti-lockout pill", waitByTextContains("已停手(防锁号)"))
    }

    @Test
    fun uaCheck_stripsWvTokenInRealWebView() {
        saveTwoLayerConfig("${MockServerClient.HTTP_BASE_URL}/ua-check", l2Password = "pass2")
        launchMain()

        var observedUa: String? = null
        MockServerClient.waitUntil(description = "UA check request received") {
            observedUa = MockServerClient.findUserAgentForPath("/ua-check")
            !observedUa.isNullOrBlank()
        }
        val lower = observedUa!!.lowercase()
        assertFalse(
            "User-Agent must not contain '; wv' or ';wv': $observedUa",
            lower.contains("; wv") || lower.contains(";wv"),
        )
    }

    @Test
    fun spaDynamicModal_completesBothLayersInSamePage() {
        saveTwoLayerConfig("${MockServerClient.HTTP_BASE_URL}/spa", l2Password = "pass2")
        launchMain()

        MockServerClient.waitUntil(description = "SPA two-layer completion") {
            MockServerClient.count("spa_l1_post") == 1 &&
                MockServerClient.count("spa_l2_post") == 1
        }
        assertNotNull("Expected completed pill on SPA", waitByTextContains("已完成 2/2"))
    }

    @Test
    fun purePasswordLayer_submitsWithBlankUsername() {
        repository.save(
            AppConfig(
                entryUrl = "${MockServerClient.HTTP_BASE_URL}/pure-password",
                autoLoginEnabled = true,
                passwordGroups = listOf(
                    PasswordGroup(id = "p1", name = "口令", username = "", password = "pass1"),
                ),
            ),
        )
        launchMain()

        MockServerClient.waitUntil(description = "pure-password POST") {
            MockServerClient.count("pure_pw_post") == 1
        }
        assertNotNull(waitByTextContains("已完成 1/1"))
    }

    private fun saveTwoLayerConfig(url: String, l2Password: String) {
        repository.save(
            AppConfig(
                entryUrl = url,
                autoLoginEnabled = true,
                passwordGroups = listOf(
                    PasswordGroup(id = "g1", name = "网关", username = "2024001", password = "pass1"),
                    PasswordGroup(id = "g2", name = "教务", username = "2024001", password = l2Password),
                ),
            ),
        )
    }

    private fun launchMain(clearTask: Boolean = false) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (clearTask) addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
        device.waitForIdle(8000)
    }

    private fun fillGroupEditor(
        name: String,
        username: String,
        password: String,
        toggleSelectors: Boolean = false,
    ) {
        waitByRes(SettingsTestTags.INPUT_GROUP_NAME)!!.text = name
        Thread.sleep(200)
        waitByRes(SettingsTestTags.INPUT_GROUP_USERNAME)!!.text = username
        Thread.sleep(200)
        waitByRes(SettingsTestTags.INPUT_GROUP_PASSWORD)!!.text = password
        Thread.sleep(200)
        clickRes(SettingsTestTags.BTN_TOGGLE_PASSWORD)
        Thread.sleep(200)
        clickRes(SettingsTestTags.BTN_TOGGLE_PASSWORD)
        if (toggleSelectors) {
            clickRes(SettingsTestTags.BTN_TOGGLE_SELECTORS)
            assertNotNull(waitByRes(SettingsTestTags.INPUT_SELECTOR_USERNAME))
            clickRes(SettingsTestTags.BTN_TOGGLE_SELECTORS)
        }
    }

    private fun waitByRes(resId: String, timeoutMs: Long = 25_000): UiObject2? {
        device.wait(Until.hasObject(By.res(resId)), timeoutMs)
        return device.findObject(By.res(resId))
    }

    private fun waitByTextContains(text: String, timeoutMs: Long = 25_000): UiObject2? {
        device.wait(Until.hasObject(By.textContains(text)), timeoutMs)
        return device.findObject(By.textContains(text))
    }

    private fun clickRes(resId: String, timeoutMs: Long = 25_000) {
        val obj = waitByRes(resId, timeoutMs)
            ?: throw AssertionError("Could not find element with resource-id '$resId'")
        obj.click()
        device.waitForIdle(3000)
    }

    private fun clearCookiesSync() {
        val latch = CountDownLatch(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            CookieManager.getInstance().removeAllCookies {
                CookieManager.getInstance().flush()
                latch.countDown()
            }
            WebStorage.getInstance().deleteAllData()
        }
        latch.await(5, TimeUnit.SECONDS)
    }
}
