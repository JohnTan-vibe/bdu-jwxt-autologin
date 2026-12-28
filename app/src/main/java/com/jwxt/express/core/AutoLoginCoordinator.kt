package com.jwxt.express.core

import com.jwxt.express.data.AppConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Thread-safe multi-layer auto-login state machine implementing [AutoLoginBridgeHost].
 *
 * Anti-lockout guarantees:
 * - Only the current step's credential is returned from [getStateJson].
 * - [claimStep] enforces exact step matching and [debounceMs] spacing across threads.
 * - Immediately upon claiming the final step (`currentStep >= passwordGroups.size`),
 *   `autoLoginActive` is forced to `false` so wrong passwords never trigger a retry loop.
 */
class AutoLoginCoordinator(
    initialConfig: AppConfig = AppConfig(),
    private val clockMs: () -> Long = System::currentTimeMillis,
    val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
) : AutoLoginBridgeHost {

    private val lock = Any()

    private var config: AppConfig = initialConfig
    private var autoLoginActive: Boolean = false
    private var autoEnterPendingFlag: Boolean = false
    private var autoEnterClaimedFlag: Boolean = false
    private var currentStep: Int = 0
    private var lastClaimTimestampMs: Long = -debounceMs
    private val claimedTimestamps = mutableMapOf<Int, Long>()

    private val _status = MutableStateFlow<AutoLoginStatus>(AutoLoginStatus.NeedsConfig)
    val status: StateFlow<AutoLoginStatus> = _status.asStateFlow()

    private val _steps = MutableStateFlow<List<StepSnapshot>>(emptyList())
    val steps: StateFlow<List<StepSnapshot>> = _steps.asStateFlow()

    private val _popupDismissCount = MutableStateFlow(0)
    val popupDismissCount: StateFlow<Int> = _popupDismissCount.asStateFlow()

    private val _autoEnterPending = MutableStateFlow(false)
    val autoEnterPending: StateFlow<Boolean> = _autoEnterPending.asStateFlow()

    private val _autoEnterClaimed = MutableStateFlow(false)
    val autoEnterClaimed: StateFlow<Boolean> = _autoEnterClaimed.asStateFlow()

    init {
        require(debounceMs >= 0L) { "debounceMs must be non-negative" }
        synchronized(lock) {
            configureLocked(initialConfig)
        }
    }

    /**
     * Updates configuration and re-arms (or disables) auto-login state accordingly.
     */
    fun configure(config: AppConfig) {
        synchronized(lock) {
            configureLocked(config)
        }
    }

    /**
     * Resets progress to step 0 according to current configuration and master switch.
     */
    fun resetForAutoLogin() {
        synchronized(lock) {
            resetLocked(forceEnableWhenConfigured = false)
        }
    }

    /**
     * Resets progress to step 0 and arms auto-login for a user-initiated manual rerun,
     * even when `config.autoLoginEnabled` is currently `false` (provided config is complete).
     */
    fun onManualRerun() {
        synchronized(lock) {
            resetLocked(forceEnableWhenConfigured = true)
        }
    }

    fun getCurrentConfig(): AppConfig = synchronized(lock) { config }

    fun snapshot(): CoordinatorSnapshot = synchronized(lock) {
        val now = clockMs()
        CoordinatorSnapshot(
            status = _status.value,
            active = autoLoginActive,
            currentStep = currentStep,
            totalSteps = config.passwordGroups.size,
            lastClaimTimestampMs = lastClaimTimestampMs,
            remainingDebounceMs = remainingDebounceMsLocked(now),
            steps = buildStepsLocked(_status.value),
            autoEnterPending = autoEnterPendingFlag,
            autoEnterClaimed = autoEnterClaimedFlag,
            popupDismissCount = _popupDismissCount.value,
        )
    }

    override fun getStateJson(): String {
        synchronized(lock) {
            val groups = config.passwordGroups
            val now = clockMs()
            val canExposeGroup = autoLoginActive && currentStep in groups.indices
            val retryDelayMs = if (canExposeGroup) remainingDebounceMsLocked(now) else 0L

            val root = JSONObject().apply {
                put("active", autoLoginActive)
                put("currentStep", currentStep)
                put("totalSteps", groups.size)
                put("retryDelayMs", retryDelayMs)
                put("autoEnterTarget", config.autoEnterTarget.trim())
                put("autoEnterPending", autoEnterPendingFlag)
                put("autoDismissPopups", config.autoDismissPopups)
                if (canExposeGroup) {
                    val group = groups[currentStep]
                    put(
                        "group",
                        JSONObject().apply {
                            put("name", group.name)
                            put("username", group.username)
                            put("password", group.password)
                            put("usernameSelector", group.usernameSelector)
                            put("passwordSelector", group.passwordSelector)
                            put("submitSelector", group.submitSelector)
                        },
                    )
                } else {
                    put("group", JSONObject.NULL)
                }
            }
            return root.toString()
        }
    }

    override fun claimStep(expectedStep: Int): Boolean {
        synchronized(lock) {
            val groups = config.passwordGroups
            val now = clockMs()
            if (!autoLoginActive) return false
            if (expectedStep != currentStep) return false
            if (currentStep !in groups.indices) return false
            if (remainingDebounceMsLocked(now) > 0L) return false

            val claimedGroup = groups[currentStep]
            lastClaimTimestampMs = now
            claimedTimestamps[currentStep] = now
            currentStep += 1

            val newStatus = AutoLoginStatus.Running(
                stepNumber = expectedStep + 1,
                totalSteps = groups.size,
                groupName = claimedGroup.name,
            )

            // Hard anti-lockout barrier: deactivate immediately once the final layer is claimed.
            if (currentStep >= groups.size) {
                autoLoginActive = false
            }

            publishLocked(newStatus)
            return true
        }
    }

    override fun claimAutoEnter(): Boolean {
        synchronized(lock) {
            val targetName = config.autoEnterTarget.trim()
            if (!autoEnterPendingFlag || autoEnterClaimedFlag || targetName.isEmpty()) return false
            autoEnterClaimedFlag = true
            autoEnterPendingFlag = false
            publishLocked(AutoLoginStatus.EnteringTarget(targetName = targetName))
            return true
        }
    }

    override fun reportPopupDismissed() {
        synchronized(lock) {
            _popupDismissCount.value += 1
        }
    }

    override fun getRemainingDebounceMs(): Long = synchronized(lock) {
        remainingDebounceMsLocked(clockMs())
    }

    override fun reportPageSettled(hasVisiblePasswordInput: Boolean) {
        synchronized(lock) {
            val groups = config.passwordGroups
            if (!config.isConfigured()) {
                publishLocked(AutoLoginStatus.NeedsConfig)
                return
            }

            val totalSteps = groups.size
            when {
                // Valid-cookie homepage or fresh login page before step 0 runs.
                currentStep == 0 -> {
                    val baseStatus = if (autoLoginActive || config.autoLoginEnabled || autoEnterClaimedFlag) {
                        AutoLoginStatus.Idle
                    } else {
                        AutoLoginStatus.Disabled
                    }
                    publishLocked(baseStatus)
                }

                // All configured layers have already been attempted.
                currentStep >= totalSteps -> {
                    val lastGroupName = groups.last().name
                    val settledStatus = if (hasVisiblePasswordInput) {
                        AutoLoginStatus.StoppedAntiLockout(
                            totalSteps = totalSteps,
                            lastGroupName = lastGroupName,
                        )
                    } else {
                        AutoLoginStatus.Completed(totalSteps = totalSteps)
                    }
                    publishLocked(settledStatus)
                }

                // Intermediate layers (0 < currentStep < totalSteps): keep Running/EnteringTarget
                // state so SSO trampoline redirects do not prematurely stop subsequent layers.
                else -> Unit
            }
        }
    }

    private fun configureLocked(newConfig: AppConfig) {
        config = newConfig
        resetLocked(forceEnableWhenConfigured = false)
    }

    private fun resetLocked(forceEnableWhenConfigured: Boolean) {
        currentStep = 0
        lastClaimTimestampMs = -debounceMs
        claimedTimestamps.clear()
        autoEnterClaimedFlag = false
        _popupDismissCount.value = 0

        val hasAutoEnterTarget = config.autoEnterTarget.trim().isNotEmpty()
        autoEnterPendingFlag = hasAutoEnterTarget && (forceEnableWhenConfigured || config.autoLoginEnabled)

        when {
            !config.isConfigured() -> {
                autoLoginActive = false
                autoEnterPendingFlag = false
                publishLocked(AutoLoginStatus.NeedsConfig)
            }

            forceEnableWhenConfigured || config.autoLoginEnabled -> {
                autoLoginActive = true
                publishLocked(AutoLoginStatus.Idle)
            }

            else -> {
                autoLoginActive = false
                publishLocked(AutoLoginStatus.Disabled)
            }
        }
    }

    private fun remainingDebounceMsLocked(now: Long): Long {
        if (claimedTimestamps.isEmpty()) return 0L
        val elapsed = now - lastClaimTimestampMs
        return when {
            elapsed >= debounceMs -> 0L
            elapsed < 0L -> debounceMs
            else -> debounceMs - elapsed
        }
    }

    private fun publishLocked(newStatus: AutoLoginStatus) {
        _status.value = newStatus
        _steps.value = buildStepsLocked(newStatus)
        _autoEnterPending.value = autoEnterPendingFlag
        _autoEnterClaimed.value = autoEnterClaimedFlag
    }

    private fun buildStepsLocked(currentStatus: AutoLoginStatus): List<StepSnapshot> {
        return config.passwordGroups.mapIndexed { index, group ->
            val state = when {
                index < currentStep - 1 -> StepState.SUBMITTED
                index == currentStep - 1 -> when (currentStatus) {
                    is AutoLoginStatus.Completed -> StepState.SUBMITTED
                    is AutoLoginStatus.StoppedAntiLockout -> StepState.STOPPED
                    else -> StepState.ACTIVE
                }
                else -> StepState.PENDING
            }
            StepSnapshot(
                stepNumber = index + 1,
                groupId = group.id,
                groupName = group.name,
                state = state,
                claimedAtMs = claimedTimestamps[index],
            )
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 1000L
    }
}
