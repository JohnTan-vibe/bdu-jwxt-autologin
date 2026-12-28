package com.jwxt.express.core

/**
 * Observable high-level state of the multi-layer auto-login engine.
 */
sealed interface AutoLoginStatus {
    data object Idle : AutoLoginStatus
    data object Disabled : AutoLoginStatus
    data object NeedsConfig : AutoLoginStatus
    data class Running(
        val stepNumber: Int,
        val totalSteps: Int,
        val groupName: String,
    ) : AutoLoginStatus

    data class EnteringTarget(
        val targetName: String,
    ) : AutoLoginStatus

    data class Completed(
        val totalSteps: Int,
    ) : AutoLoginStatus

    data class StoppedAntiLockout(
        val totalSteps: Int,
        val lastGroupName: String,
    ) : AutoLoginStatus
}

enum class StepState {
    PENDING,
    ACTIVE,
    SUBMITTED,
    STOPPED,
}

/**
 * Credential-free diagnostic snapshot for a single configured layer.
 */
data class StepSnapshot(
    val stepNumber: Int,
    val groupId: String,
    val groupName: String,
    val state: StepState,
    val claimedAtMs: Long? = null,
)

/**
 * Credential-free snapshot of the coordinator's current execution state.
 */
data class CoordinatorSnapshot(
    val status: AutoLoginStatus,
    val active: Boolean,
    val currentStep: Int,
    val totalSteps: Int,
    val lastClaimTimestampMs: Long,
    val remainingDebounceMs: Long,
    val steps: List<StepSnapshot>,
    val autoEnterPending: Boolean = false,
    val autoEnterClaimed: Boolean = false,
    val popupDismissCount: Int = 0,
)
