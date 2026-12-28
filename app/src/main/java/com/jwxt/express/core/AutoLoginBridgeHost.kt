package com.jwxt.express.core

/**
 * Contract exposed to `AutoLoginJsBridge` so WebView JS calls stay decoupled from
 * concrete state-machine implementation details.
 */
interface AutoLoginBridgeHost {
    /**
     * Returns JSON string:
     * `{ "active": Boolean, "currentStep": Int, "totalSteps": Int, "retryDelayMs": Long, "autoEnterTarget": String, "autoEnterPending": Boolean, "autoDismissPopups": Boolean, "group": { "name": String, "username": String, "password": String, "usernameSelector": String, "passwordSelector": String, "submitSelector": String } | null }`
     *
     * Security invariant: only the CURRENT step's credential is exposed in `group`.
     * When inactive or exhausted (`currentStep >= totalSteps`), `group` MUST be `null`.
     */
    fun getStateJson(): String

    /**
     * Atomically verifies active state, step index match, bounds, and debounce cooldown,
     * then advances to the next step. Disables auto-login immediately once the final step is claimed.
     */
    fun claimStep(expectedStep: Int): Boolean

    /**
     * Returns milliseconds remaining before the next step may be claimed (0 when ready).
     */
    fun getRemainingDebounceMs(): Long

    /**
     * Reports that page/SPA rendering has settled and whether a visible password input remains.
     */
    fun reportPageSettled(hasVisiblePasswordInput: Boolean)

    /**
     * Atomically claims the single-shot auto-enter action for the configured portal target.
     * Prevents infinite navigation loops and avoids hijacking subsequent Back navigation.
     */
    fun claimAutoEnter(): Boolean

    /**
     * Reports that an intrusive popup modal (such as a WeChat QR overlay) was dismissed.
     */
    fun reportPopupDismissed()
}
