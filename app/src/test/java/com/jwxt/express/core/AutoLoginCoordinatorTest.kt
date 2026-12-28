package com.jwxt.express.core

import com.jwxt.express.data.AppConfig
import com.jwxt.express.data.PasswordGroup
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class AutoLoginCoordinatorTest {

    private val layer1 = PasswordGroup(
        id = "g1",
        name = "统一身份认证",
        username = "20240001",
        password = "SECRET_LAYER_ONE",
        usernameSelector = "#user",
        passwordSelector = "#pass",
        submitSelector = "#submit",
    )

    private val layer2 = PasswordGroup(
        id = "g2",
        name = "教务二次验证",
        username = "",
        password = "SECRET_LAYER_TWO",
    )

    private fun twoLayerConfig(enabled: Boolean = true, autoEnterTarget: String = "") = AppConfig(
        entryUrl = "http://jwxt.example.edu.cn/login",
        autoLoginEnabled = enabled,
        passwordGroups = listOf(layer1, layer2),
        autoEnterTarget = autoEnterTarget,
    )

    @Test
    fun twoLayerHappyPathAndCredentialIsolation() {
        val now = AtomicLong(1_000L)
        val coordinator = AutoLoginCoordinator(twoLayerConfig(), clockMs = { now.get() }, debounceMs = 1_000L)

        assertEquals(AutoLoginStatus.Idle, coordinator.status.value)
        assertEquals(listOf(StepState.PENDING, StepState.PENDING), coordinator.steps.value.map { it.state })

        // Step 0 exposes ONLY layer 1 credential
        val state0 = JSONObject(coordinator.getStateJson())
        assertTrue(state0.getBoolean("active"))
        assertEquals(0, state0.getInt("currentStep"))
        assertEquals(2, state0.getInt("totalSteps"))
        assertEquals(0L, state0.getLong("retryDelayMs"))
        val group0 = state0.getJSONObject("group")
        assertEquals("统一身份认证", group0.getString("name"))
        assertEquals("20240001", group0.getString("username"))
        assertEquals("SECRET_LAYER_ONE", group0.getString("password"))
        assertEquals("#user", group0.getString("usernameSelector"))
        assertFalse(state0.toString().contains("SECRET_LAYER_TWO"))

        // Claim step 0
        assertFalse(coordinator.claimStep(1)) // wrong expectedStep
        assertTrue(coordinator.claimStep(0))
        assertEquals(AutoLoginStatus.Running(1, 2, "统一身份认证"), coordinator.status.value)
        assertEquals(listOf(StepState.ACTIVE, StepState.PENDING), coordinator.steps.value.map { it.state })

        // Intermediate settle without password input must not terminate before layer 2
        coordinator.reportPageSettled(hasVisiblePasswordInput = false)
        assertEquals(AutoLoginStatus.Running(1, 2, "统一身份认证"), coordinator.status.value)

        // Advance past debounce; step 1 exposes ONLY layer 2 credential
        now.addAndGet(1_000L)
        val state1 = JSONObject(coordinator.getStateJson())
        assertTrue(state1.getBoolean("active"))
        assertEquals(1, state1.getInt("currentStep"))
        assertEquals(0L, state1.getLong("retryDelayMs"))
        val group1 = state1.getJSONObject("group")
        assertEquals("教务二次验证", group1.getString("name"))
        assertEquals("", group1.getString("username"))
        assertEquals("SECRET_LAYER_TWO", group1.getString("password"))
        assertFalse(state1.toString().contains("SECRET_LAYER_ONE"))

        // Claim final step -> hard anti-lockout barrier deactivates immediately
        assertTrue(coordinator.claimStep(1))
        assertEquals(AutoLoginStatus.Running(2, 2, "教务二次验证"), coordinator.status.value)
        assertEquals(listOf(StepState.SUBMITTED, StepState.ACTIVE), coordinator.steps.value.map { it.state })

        val stateExhausted = JSONObject(coordinator.getStateJson())
        assertFalse(stateExhausted.getBoolean("active"))
        assertEquals(2, stateExhausted.getInt("currentStep"))
        assertTrue(stateExhausted.isNull("group"))
        assertFalse(coordinator.claimStep(2))
        assertFalse(coordinator.claimStep(1))
        assertFalse(coordinator.claimStep(0))

        // Homepage loads with no password input -> Completed
        coordinator.reportPageSettled(hasVisiblePasswordInput = false)
        assertEquals(AutoLoginStatus.Completed(2), coordinator.status.value)
        assertEquals(listOf(StepState.SUBMITTED, StepState.SUBMITTED), coordinator.steps.value.map { it.state })
    }

    @Test
    fun wrongPasswordAfterAllStepsTriggersStoppedAntiLockout() {
        val now = AtomicLong(5_000L)
        val coordinator = AutoLoginCoordinator(twoLayerConfig(), clockMs = { now.get() }, debounceMs = 1_000L)

        assertTrue(coordinator.claimStep(0))
        now.addAndGet(1_200L)
        assertTrue(coordinator.claimStep(1))

        coordinator.reportPageSettled(hasVisiblePasswordInput = true)

        assertEquals(
            AutoLoginStatus.StoppedAntiLockout(totalSteps = 2, lastGroupName = "教务二次验证"),
            coordinator.status.value,
        )
        assertEquals(listOf(StepState.SUBMITTED, StepState.STOPPED), coordinator.steps.value.map { it.state })
        assertFalse(coordinator.claimStep(0))
        assertFalse(coordinator.claimStep(1))
        assertFalse(coordinator.claimStep(2))

        val stateJson = JSONObject(coordinator.getStateJson())
        assertFalse(stateJson.getBoolean("active"))
        assertTrue(stateJson.isNull("group"))
    }

    @Test
    fun debounceRejectsRapidSecondStepAndReportsRemainingDelay() {
        val now = AtomicLong(0L)
        val coordinator = AutoLoginCoordinator(twoLayerConfig(), clockMs = { now.get() }, debounceMs = 1_000L)

        assertEquals(0L, coordinator.getRemainingDebounceMs())
        assertTrue(coordinator.claimStep(0))

        // t = 0: full cooldown
        assertEquals(1_000L, coordinator.getRemainingDebounceMs())
        assertFalse(coordinator.claimStep(1))

        // t = 250: 750ms remaining
        now.set(250L)
        assertEquals(750L, coordinator.getRemainingDebounceMs())
        assertEquals(750L, JSONObject(coordinator.getStateJson()).getLong("retryDelayMs"))
        assertFalse(coordinator.claimStep(1))

        // t = 999: 1ms remaining
        now.set(999L)
        assertEquals(1L, coordinator.getRemainingDebounceMs())
        assertFalse(coordinator.claimStep(1))

        // Clock moves slightly backward: still debounced, capped at debounceMs
        now.set(-50L)
        assertEquals(1_000L, coordinator.getRemainingDebounceMs())
        assertFalse(coordinator.claimStep(1))

        // t = 1000: ready
        now.set(1_000L)
        assertEquals(0L, coordinator.getRemainingDebounceMs())
        assertTrue(coordinator.claimStep(1))
    }

    @Test
    fun concurrentClaimStepAllowsOnlyOneWinner() {
        val coordinator = AutoLoginCoordinator(
            twoLayerConfig(),
            clockMs = { 10_000L },
            debounceMs = 1_000L,
        )

        val threadCount = 16
        val pool = Executors.newFixedThreadPool(threadCount)
        val ready = CountDownLatch(threadCount)
        val go = CountDownLatch(1)
        val done = CountDownLatch(threadCount)
        val winners = AtomicInteger(0)

        try {
            repeat(threadCount) {
                pool.execute {
                    ready.countDown()
                    go.await()
                    if (coordinator.claimStep(0)) {
                        winners.incrementAndGet()
                    }
                    done.countDown()
                }
            }
            ready.await()
            go.countDown()
            done.await()
        } finally {
            pool.shutdownNow()
        }

        assertEquals(1, winners.get())
        assertEquals(1, coordinator.snapshot().currentStep)
        assertEquals(AutoLoginStatus.Running(1, 2, "统一身份认证"), coordinator.status.value)
    }

    @Test
    fun manualRerunResetsEvenWhenMasterSwitchIsDisabled() {
        val now = AtomicLong(1_000L)
        val coordinator = AutoLoginCoordinator(twoLayerConfig(enabled = false), clockMs = { now.get() })

        assertEquals(AutoLoginStatus.Disabled, coordinator.status.value)
        assertFalse(JSONObject(coordinator.getStateJson()).getBoolean("active"))
        assertTrue(JSONObject(coordinator.getStateJson()).isNull("group"))
        assertFalse(coordinator.claimStep(0))

        // Normal reset respects disabled switch
        coordinator.resetForAutoLogin()
        assertEquals(AutoLoginStatus.Disabled, coordinator.status.value)
        assertFalse(coordinator.claimStep(0))

        // Manual rerun arms engine without mutating config.autoLoginEnabled
        coordinator.onManualRerun()
        assertFalse(coordinator.getCurrentConfig().autoLoginEnabled)
        assertEquals(AutoLoginStatus.Idle, coordinator.status.value)
        assertTrue(JSONObject(coordinator.getStateJson()).getBoolean("active"))
        assertTrue(coordinator.claimStep(0))
        now.addAndGet(1_000L)
        assertTrue(coordinator.claimStep(1))
        coordinator.reportPageSettled(hasVisiblePasswordInput = true)
        assertTrue(coordinator.status.value is AutoLoginStatus.StoppedAntiLockout)

        // Manual rerun again recovers cleanly back to step 0
        coordinator.onManualRerun()
        assertEquals(0, coordinator.snapshot().currentStep)
        assertTrue(coordinator.snapshot().active)
        assertEquals(listOf(StepState.PENDING, StepState.PENDING), coordinator.steps.value.map { it.state })
    }

    @Test
    fun validCookieHomepageStaysIdleAndNeedsConfigHandled() {
        val coordinator = AutoLoginCoordinator(twoLayerConfig())
        coordinator.reportPageSettled(hasVisiblePasswordInput = false)
        assertEquals(AutoLoginStatus.Idle, coordinator.status.value)
        assertTrue(coordinator.snapshot().active)

        val emptyCoordinator = AutoLoginCoordinator(AppConfig(entryUrl = "http://jwxt.edu.cn"))
        assertEquals(AutoLoginStatus.NeedsConfig, emptyCoordinator.status.value)
        val emptyState = JSONObject(emptyCoordinator.getStateJson())
        assertFalse(emptyState.getBoolean("active"))
        assertEquals(0, emptyState.getInt("totalSteps"))
        assertTrue(emptyState.isNull("group"))
        assertFalse(emptyCoordinator.claimStep(0))
        emptyCoordinator.reportPageSettled(hasVisiblePasswordInput = true)
        assertEquals(AutoLoginStatus.NeedsConfig, emptyCoordinator.status.value)
    }

    @Test
    fun autoEnterIsSingleShotIndependentOfDebounceAndTracksPopups() {
        val now = AtomicLong(1_000L)
        val config = twoLayerConfig().copy(
            autoEnterTarget = "  新教务系统-师生端  ",
            autoDismissPopups = true,
        )
        val coordinator = AutoLoginCoordinator(config, clockMs = { now.get() }, debounceMs = 1_000L)

        val state0 = JSONObject(coordinator.getStateJson())
        assertEquals("新教务系统-师生端", state0.getString("autoEnterTarget"))
        assertTrue(state0.getBoolean("autoEnterPending"))
        assertTrue(state0.getBoolean("autoDismissPopups"))

        // Step 0 claimed at t=1000; auto-enter works immediately without waiting for debounceMs.
        assertTrue(coordinator.autoEnterPending.value)
        assertFalse(coordinator.autoEnterClaimed.value)
        assertTrue(coordinator.claimStep(0))
        assertEquals(1_000L, coordinator.getRemainingDebounceMs())
        assertTrue(coordinator.claimAutoEnter())
        assertFalse(coordinator.autoEnterPending.value)
        assertTrue(coordinator.autoEnterClaimed.value)
        assertEquals(AutoLoginStatus.EnteringTarget("新教务系统-师生端"), coordinator.status.value)
        assertFalse(coordinator.claimAutoEnter()) // single-shot guard
        assertFalse(JSONObject(coordinator.getStateJson()).getBoolean("autoEnterPending"))

        // Does NOT mutate currentStep or lastClaimTimestampMs.
        assertEquals(1, coordinator.snapshot().currentStep)
        assertEquals(1_000L, coordinator.getRemainingDebounceMs())

        // Layer 2 proceeds right after debounce expires.
        now.addAndGet(1_000L)
        assertTrue(coordinator.claimStep(1))
        coordinator.reportPageSettled(hasVisiblePasswordInput = false)
        assertEquals(AutoLoginStatus.Completed(2), coordinator.status.value)

        // Popup dismissal counter increments and resets on manual rerun.
        coordinator.reportPopupDismissed()
        coordinator.reportPopupDismissed()
        assertEquals(2, coordinator.popupDismissCount.value)
        assertEquals(2, coordinator.snapshot().popupDismissCount)

        coordinator.onManualRerun()
        assertEquals(0, coordinator.popupDismissCount.value)
        assertTrue(coordinator.snapshot().autoEnterPending)
        assertFalse(coordinator.snapshot().autoEnterClaimed)
        assertTrue(coordinator.autoEnterPending.value)
        assertFalse(coordinator.autoEnterClaimed.value)
    }

    @Test
    fun autoEnterDisabledWhenTargetBlankOrMasterSwitchOff() {
        val noTarget = AutoLoginCoordinator(twoLayerConfig())
        assertFalse(JSONObject(noTarget.getStateJson()).getBoolean("autoEnterPending"))
        assertFalse(noTarget.claimAutoEnter())

        val switchOff = AutoLoginCoordinator(
            twoLayerConfig(enabled = false).copy(autoEnterTarget = "新教务系统-师生端"),
        )
        assertFalse(JSONObject(switchOff.getStateJson()).getBoolean("autoEnterPending"))
        assertFalse(switchOff.claimAutoEnter())

        // Manual rerun arms auto-enter even when master switch is off.
        switchOff.onManualRerun()
        assertTrue(JSONObject(switchOff.getStateJson()).getBoolean("autoEnterPending"))
        assertTrue(switchOff.claimAutoEnter())
        assertEquals(AutoLoginStatus.EnteringTarget("新教务系统-师生端"), switchOff.status.value)

        // Settling valid-cookie page after auto-enter transitions back to Idle cleanly.
        switchOff.reportPageSettled(hasVisiblePasswordInput = false)
        assertEquals(AutoLoginStatus.Idle, switchOff.status.value)
    }
}
