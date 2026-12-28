/**
 * Exact JavaScript mirror of `com.jwxt.express.core.AutoLoginCoordinator`
 * for verifying `app/src/main/assets/autologin.js` in real Chromium.
 */
export class CoordinatorSim {
  constructor(config = {}, { debounceMs = 1000, nowFn = () => Date.now() } = {}) {
    this.debounceMs = debounceMs;
    this.nowFn = nowFn;
    this.trace = [];
    this.configure(config);
  }

  configure(config = {}) {
    this.config = {
      entryUrl: config.entryUrl ?? '',
      autoLoginEnabled: config.autoLoginEnabled ?? true,
      autoEnterTarget: (config.autoEnterTarget ?? '').trim(),
      autoDismissPopups: config.autoDismissPopups ?? true,
      passwordGroups: (config.passwordGroups ?? []).map((g) => ({
        name: g.name ?? '',
        username: g.username ?? '',
        password: g.password ?? '',
        usernameSelector: g.usernameSelector ?? '',
        passwordSelector: g.passwordSelector ?? '',
        submitSelector: g.submitSelector ?? '',
      })),
    };
    this.resetForAutoLogin();
  }

  isConfigured() {
    return this.config.entryUrl.trim().length > 0 && this.config.passwordGroups.length > 0;
  }

  resetForAutoLogin() {
    this.currentStep = 0;
    this.lastClaimTimestampMs = -this.debounceMs;
    this.active = this.isConfigured() && this.config.autoLoginEnabled;
    this.autoEnterClaimed = false;
    this.autoEnterPending =
      this.isConfigured() && this.config.autoLoginEnabled && this.config.autoEnterTarget.length > 0;
    this.popupDismissCount = 0;
    if (!this.isConfigured()) {
      this.status = { type: 'NeedsConfig' };
    } else if (!this.config.autoLoginEnabled) {
      this.status = { type: 'Disabled' };
    } else {
      this.status = { type: 'Idle' };
    }
    this.trace = [];
  }

  onManualRerun() {
    this.currentStep = 0;
    this.lastClaimTimestampMs = -this.debounceMs;
    this.active = this.isConfigured();
    this.autoEnterClaimed = false;
    this.autoEnterPending = this.isConfigured() && this.config.autoEnterTarget.length > 0;
    this.popupDismissCount = 0;
    this.status = this.isConfigured() ? { type: 'Idle' } : { type: 'NeedsConfig' };
  }

  getRemainingDebounceMs() {
    if (!this.active) return 0;
    const elapsed = this.nowFn() - this.lastClaimTimestampMs;
    const remaining = Math.max(0, this.debounceMs - elapsed);
    this.trace.push({ op: 'getRemainingDebounceMs', remaining, step: this.currentStep, t: this.nowFn() });
    return remaining;
  }

  getStateJson() {
    const groups = this.config.passwordGroups;
    const exposeGroup = this.active && this.currentStep < groups.length;
    const state = {
      active: this.active,
      currentStep: this.currentStep,
      totalSteps: groups.length,
      retryDelayMs: exposeGroup ? Math.max(0, this.debounceMs - (this.nowFn() - this.lastClaimTimestampMs)) : 0,
      autoEnterTarget: this.config.autoEnterTarget,
      autoEnterPending: this.autoEnterPending,
      autoDismissPopups: this.config.autoDismissPopups,
      group: exposeGroup ? { ...groups[this.currentStep] } : null,
    };
    this.trace.push({
      op: 'getStateJson',
      active: state.active,
      currentStep: state.currentStep,
      autoEnterPending: state.autoEnterPending,
      exposedPassword: state.group ? state.group.password : null,
      t: this.nowFn(),
    });
    return JSON.stringify(state);
  }

  claimStep(expectedStep) {
    const now = this.nowFn();
    const groups = this.config.passwordGroups;
    const elapsed = now - this.lastClaimTimestampMs;
    const granted =
      this.active &&
      expectedStep === this.currentStep &&
      this.currentStep < groups.length &&
      elapsed >= this.debounceMs;

    this.trace.push({ op: 'claimStep', expectedStep, currentStep: this.currentStep, elapsed, granted, t: now });
    if (!granted) return false;

    const group = groups[this.currentStep];
    this.lastClaimTimestampMs = now;
    this.currentStep += 1;
    this.status = {
      type: 'Running',
      stepNumber: expectedStep + 1,
      totalSteps: groups.length,
      groupName: group.name,
    };

    // Hard anti-lockout barrier: immediately disarm after claiming the final step.
    if (this.currentStep >= groups.length) {
      this.active = false;
    }
    return true;
  }

  claimAutoEnter() {
    const targetName = this.config.autoEnterTarget;
    const granted = this.autoEnterPending && !this.autoEnterClaimed && targetName.length > 0;
    this.trace.push({ op: 'claimAutoEnter', targetName, granted, t: this.nowFn() });
    if (!granted) return false;
    this.autoEnterClaimed = true;
    this.autoEnterPending = false;
    this.status = { type: 'EnteringTarget', targetName };
    return true;
  }

  reportPopupDismissed() {
    this.popupDismissCount += 1;
    this.trace.push({ op: 'reportPopupDismissed', count: this.popupDismissCount, t: this.nowFn() });
  }

  reportPageSettled(hasVisiblePasswordInput) {
    const groups = this.config.passwordGroups;
    this.trace.push({
      op: 'reportPageSettled',
      hasVisiblePasswordInput,
      currentStep: this.currentStep,
      active: this.active,
      t: this.nowFn(),
    });

    if (!this.isConfigured()) {
      this.status = { type: 'NeedsConfig' };
      return;
    }
    if (!this.config.autoLoginEnabled && this.currentStep === 0 && !this.autoEnterClaimed) {
      this.status = { type: 'Disabled' };
      return;
    }
    if (this.currentStep === 0 && !hasVisiblePasswordInput) {
      this.status = { type: 'Idle' };
      return;
    }
    if (!this.active && this.currentStep >= groups.length && groups.length > 0) {
      if (hasVisiblePasswordInput) {
        this.status = {
          type: 'StoppedAntiLockout',
          totalSteps: groups.length,
          lastGroupName: groups[groups.length - 1].name,
        };
      } else {
        this.status = {
          type: 'Completed',
          totalSteps: groups.length,
        };
      }
    }
  }
}
