(function () {
  'use strict';

  var HOST_NAME = 'AndroidAutoLogin';
  var MUTATION_THROTTLE_MS = 120;
  var SUBMIT_DELAY_MS = 120;
  var MAX_DEBOUNCE_WAIT_MS = 2000;
  var POST_SUBMIT_SETTLE_DELAY_MS = 2500;

  var CAPTCHA_RE = /(captcha|verify|vcode|yzm|checkcode|authcode|valicode|验证码|校验码|图形码)/i;
  var SEARCH_RE = /(search|搜索|查找)/i;
  var POSITIVE_BTN_RE = /(登录|登陆|确定|提交|进入|login|log\s*in|sign\s*in|submit)/i;
  var NEGATIVE_BTN_RE = /(取消|重置|注册|忘记|找回|cancel|reset|register|forgot|help|帮助|验证码|发送|获取)/i;
  var USERNAME_INPUT_TYPES = {
    '': true,
    'text': true,
    'email': true,
    'tel': true,
    'number': true,
    'search': true,
    'url': true
  };
  var MODAL_CONTAINER_SELECTOR = '[role="dialog"], [aria-modal="true"], .modal, .dialog, .el-dialog, .ant-modal, .van-dialog';
  var POPUP_CONTAINER_SELECTOR = '[role="dialog"], [aria-modal="true"], .modal, .dialog, .el-dialog__wrapper, .el-dialog, .el-overlay, .ant-modal-wrap, .ant-modal, .layui-layer, .van-dialog, .van-popup';
  var POPUP_CLOSE_SELECTOR = '[data-dismiss="modal"], [data-bs-dismiss="modal"], .close, .btn-close';
  var POPUP_BACKDROP_SELECTOR = '.modal-backdrop, .v-modal, .el-overlay';
  var NUISANCE_POPUP_RE = /(关注微信公众号|微信公众号|扫码关注|专属二维码|微信获取动态密码|绑定微信|公众号二维码|微信绑定)/i;
  var POPUP_CLOSE_TEXT_RE = /^(关闭|我知道了|暂不关注|以后再说|下次再说|不再提示|跳过|×|✕|✖|x|close)$/i;
  var POPUP_DISMISS_OBSERVE_MS = 15000;
  var POPUP_FALLBACK_HIDE_DELAY_MS = 250;
  var AUTO_ENTER_CLICKABLE_SELECTOR = 'a[href], button, [onclick], [role="button"], [data-url], [data-href], [data-redirect], [data-link], .vpn-content-block-panel, .vpn-content-block-panel__content, .vpn-content-block-panel__title, .block-group__item, .resource-item, .card, .list-group-item';
  var AUTO_ENTER_LEAF_SELECTOR = 'p, span, div, h1, h2, h3, h4, h5, li, td, a';
  var AUTO_ENTER_RETRY_DELAYS_MS = [400, 1000, 2000];
  var AUTO_ENTER_DATA_ATTRS = ['data-url', 'data-href', 'data-redirect', 'data-link'];
  var AUTO_ENTER_FALLBACK_NAV_DELAY_MS = 600;
  var WINDOW_OPEN_INTERCEPT_MS = 3000;
  var DASH_RE = /[‐‑‒–—―－]/g;

  // Idempotent installation: repeated onPageFinished calls just re-trigger evaluation.
  if (window.__jwxtAutoLoginInstalled) {
    if (typeof window.__jwxtAutoLoginRun === 'function') {
      window.__jwxtAutoLoginRun();
    }
    return;
  }
  window.__jwxtAutoLoginInstalled = true;

  var filledPasswordElements = new WeakSet();
  var dismissedPopups = new WeakSet();
  var observer = null;
  var mutationTimer = null;
  var debounceTimer = null;
  var submitTimer = null;
  var postSubmitSettleTimer = null;
  var popupObserveStopTimer = null;
  var autoEnterRetryTimers = [];
  var autoEnterRetryArmed = false;
  var autoEnterFallbackTimer = null;
  var origWindowOpen = null;
  var windowOpenRestoreTimer = null;
  var popupObserveDeadline = Date.now() + POPUP_DISMISS_OBSERVE_MS;
  var isSubmitting = false;
  var submittedOnThisDocument = false;
  var lastSettledKey = null;

  function getHost() {
    var host = window[HOST_NAME];
    if (!host) return null;
    if (
      typeof host.getStateJson !== 'function' ||
      typeof host.claimStep !== 'function' ||
      typeof host.getRemainingDebounceMs !== 'function' ||
      typeof host.reportPageSettled !== 'function'
    ) {
      return null;
    }
    return host;
  }

  function readState(host) {
    try {
      var raw = host.getStateJson();
      if (typeof raw !== 'string' || !raw) return null;
      var parsed = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object') return null;
      if (typeof parsed.active !== 'boolean') return null;
      if (typeof parsed.currentStep !== 'number') return null;
      return parsed;
    } catch (_) {
      return null;
    }
  }

  function safeGetRemainingDebounceMs(host) {
    try {
      var val = Number(host.getRemainingDebounceMs());
      return Number.isFinite(val) && val > 0 ? val : 0;
    } catch (_) {
      return 0;
    }
  }

  function safeClaimStep(host, expectedStep) {
    try {
      return Boolean(host.claimStep(expectedStep));
    } catch (_) {
      return false;
    }
  }

  function safeReportPageSettled(host, hasVisiblePassword) {
    try {
      host.reportPageSettled(Boolean(hasVisiblePassword));
    } catch (_) {
      // Never break page scripts on bridge errors.
    }
  }

  function safeClaimAutoEnter(host) {
    try {
      if (typeof host.claimAutoEnter !== 'function') return false;
      return Boolean(host.claimAutoEnter());
    } catch (_) {
      return false;
    }
  }

  function safeReportPopupDismissed(host) {
    try {
      if (typeof host.reportPopupDismissed === 'function') {
        host.reportPopupDismissed();
      }
    } catch (_) {
      // Never break page scripts on bridge errors.
    }
  }

  function clearTimer(timerId) {
    if (timerId !== null) {
      clearTimeout(timerId);
    }
    return null;
  }

  function getAccessibleDocuments() {
    var docs = [document];
    try {
      var frames = document.querySelectorAll('iframe');
      for (var i = 0; i < frames.length; i++) {
        try {
          var childDoc = frames[i].contentDocument;
          if (childDoc && childDoc.documentElement && docs.indexOf(childDoc) === -1) {
            docs.push(childDoc);
          }
        } catch (_) {
          // Cross-origin iframe; ignore safely.
        }
      }
    } catch (_) {
      // Ignore iframe query failures.
    }
    return docs;
  }

  function getView(el) {
    return (el && el.ownerDocument && el.ownerDocument.defaultView) || window;
  }

  function safeQuerySelectorAll(doc, selector) {
    var trimmed = typeof selector === 'string' ? selector.trim() : '';
    if (!trimmed) return [];
    try {
      return Array.prototype.slice.call(doc.querySelectorAll(trimmed));
    } catch (_) {
      return [];
    }
  }

  function isElementVisible(el, checkEditable) {
    if (!el || el.nodeType !== 1 || !el.isConnected) return false;

    var tag = el.tagName ? el.tagName.toLowerCase() : '';
    if (tag === 'input') {
      var inputType = (el.getAttribute('type') || '').toLowerCase();
      if (inputType === 'hidden') return false;
      if (el.disabled) return false;
      if (checkEditable && el.readOnly) return false;
    } else if (tag === 'button' || tag === 'select' || tag === 'textarea') {
      if (el.disabled) return false;
      if (checkEditable && el.readOnly) return false;
    }

    if (el.getAttribute('aria-disabled') === 'true' && !checkEditable) {
      return false;
    }

    var view = getView(el);
    var docEl = el.ownerDocument ? el.ownerDocument.documentElement : null;
    var node = el;
    while (node && node.nodeType === 1) {
      if (node.hidden) return false;
      try {
        var style = view.getComputedStyle(node);
        if (style) {
          if (style.display === 'none') return false;
          if (style.visibility === 'hidden' || style.visibility === 'collapse') return false;
          var opacity = parseFloat(style.opacity);
          if (Number.isFinite(opacity) && opacity <= 0) return false;
        }
      } catch (_) {
        // Fallback to rect check if computed style fails.
      }
      if (node === docEl) break;
      node = node.parentElement;
    }

    try {
      var rect = el.getBoundingClientRect();
      if (!rect || rect.width <= 0 || rect.height <= 0) return false;
    } catch (_) {
      return false;
    }

    return true;
  }

  function isPasswordInputFilledByUs(el) {
    return filledPasswordElements.has(el) && typeof el.value === 'string' && el.value.length > 0;
  }

  function getAllVisiblePasswordInputs(docs) {
    var result = [];
    for (var d = 0; d < docs.length; d++) {
      var doc = docs[d];
      var inputs = safeQuerySelectorAll(doc, 'input[type="password"]');
      for (var i = 0; i < inputs.length; i++) {
        if (isElementVisible(inputs[i], true)) {
          result.push(inputs[i]);
        }
      }
    }
    return result;
  }

  function getLogicalPasswordContainer(pwInput) {
    if (pwInput.form) return pwInput.form;
    var form = pwInput.closest('form');
    if (form) return form;
    var modal = pwInput.closest(MODAL_CONTAINER_SELECTOR);
    if (modal) return modal;
    return pwInput.ownerDocument ? pwInput.ownerDocument.body || pwInput.ownerDocument.documentElement : null;
  }

  function countVisiblePasswordsInContainer(container) {
    if (!container) return 0;
    var inputs = safeQuerySelectorAll(container, 'input[type="password"]');
    var count = 0;
    for (var i = 0; i < inputs.length; i++) {
      if (isElementVisible(inputs[i], true)) {
        count++;
      }
    }
    return count;
  }

  function getAssociatedLabelText(el) {
    var texts = [];
    var doc = el.ownerDocument;
    if (!doc) return '';

    var id = el.id;
    if (id) {
      var escaped = id;
      try {
        if (window.CSS && typeof window.CSS.escape === 'function') {
          escaped = window.CSS.escape(id);
        } else {
          escaped = id.replace(/([^\w-])/g, '\\$1');
        }
        var labels = doc.querySelectorAll('label[for="' + escaped + '"]');
        for (var i = 0; i < labels.length; i++) {
          texts.push(labels[i].textContent || '');
        }
      } catch (_) {
        // Fallback manual label scan.
        var allLabels = doc.getElementsByTagName('label');
        for (var j = 0; j < allLabels.length; j++) {
          if (allLabels[j].htmlFor === id) {
            texts.push(allLabels[j].textContent || '');
          }
        }
      }
    }

    var wrappingLabel = el.closest('label');
    if (wrappingLabel) {
      texts.push(wrappingLabel.textContent || '');
    }

    var labelledBy = el.getAttribute('aria-labelledby');
    if (labelledBy) {
      var ids = labelledBy.trim().split(/\s+/);
      for (var k = 0; k < ids.length; k++) {
        var refEl = doc.getElementById(ids[k]);
        if (refEl) texts.push(refEl.textContent || '');
      }
    }

    var prev = el.previousElementSibling;
    if (prev && prev.tagName && prev.tagName.toLowerCase() !== 'input') {
      var prevText = (prev.textContent || '').trim();
      if (prevText.length > 0 && prevText.length <= 24) {
        texts.push(prevText);
      }
    }

    return texts.join(' ');
  }

  function isExcludedUsernameCandidate(el) {
    if (!el || !el.tagName || el.tagName.toLowerCase() !== 'input') return true;
    var type = (el.getAttribute('type') || '').trim().toLowerCase();
    if (!USERNAME_INPUT_TYPES[type]) return true;
    if (!isElementVisible(el, true)) return true;

    try {
      if (el.closest('.captcha, .vcode, .verify-code, .yzm, .checkcode, .authcode, [data-captcha]')) {
        return true;
      }
    } catch (_) {
      // Ignore closest errors.
    }

    var attrText = [
      el.name || '',
      el.id || '',
      el.placeholder || '',
      el.getAttribute('aria-label') || '',
      el.getAttribute('autocomplete') || '',
      el.getAttribute('title') || ''
    ].join(' ');

    if (CAPTCHA_RE.test(attrText)) return true;

    var labelText = getAssociatedLabelText(el);
    if (CAPTCHA_RE.test(labelText)) return true;

    return false;
  }

  function isSearchLikeInput(el) {
    var type = (el.getAttribute('type') || '').trim().toLowerCase();
    if (type === 'search') return true;
    var meta = [
      el.name || '',
      el.id || '',
      el.placeholder || '',
      el.getAttribute('aria-label') || '',
      el.getAttribute('title') || ''
    ].join(' ');
    return SEARCH_RE.test(meta);
  }

  function findUsernameInputBefore(pwInput) {
    var doc = pwInput.ownerDocument;
    if (!doc) return null;

    var scopes = [];
    var form = pwInput.form || pwInput.closest('form');
    if (form) scopes.push(form);

    var modal = pwInput.closest(MODAL_CONTAINER_SELECTOR);
    if (modal && scopes.indexOf(modal) === -1) scopes.push(modal);

    if (scopes.indexOf(doc) === -1) scopes.push(doc);

    for (var s = 0; s < scopes.length; s++) {
      var scope = scopes[s];
      var inputs = safeQuerySelectorAll(scope, 'input');
      var candidates = [];
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (el === pwInput) continue;
        // Must strictly precede pwInput in DOM order.
        var pos = el.compareDocumentPosition(pwInput);
        if (!(pos & Node.DOCUMENT_POSITION_FOLLOWING)) continue;
        if (isExcludedUsernameCandidate(el)) continue;
        candidates.push(el);
      }

      if (candidates.length > 0) {
        var nonSearch = candidates.filter(function (c) {
          return !isSearchLikeInput(c);
        });
        var pool = nonSearch.length > 0 ? nonSearch : candidates;
        // Nearest qualifying visible input strictly before password field.
        return pool[pool.length - 1];
      }
    }

    return null;
  }

  function findCandidatePair(docs, group) {
    var pwSelector = typeof group.passwordSelector === 'string' ? group.passwordSelector.trim() : '';
    var userSelector = typeof group.usernameSelector === 'string' ? group.usernameSelector.trim() : '';
    var needsUsername = typeof group.username === 'string' && group.username.trim().length > 0;

    var pwInput = null;
    if (pwSelector) {
      for (var d = 0; d < docs.length; d++) {
        var matches = safeQuerySelectorAll(docs[d], pwSelector);
        for (var m = 0; m < matches.length; m++) {
          var cand = matches[m];
          if (isElementVisible(cand, true) && !isPasswordInputFilledByUs(cand)) {
            pwInput = cand;
            break;
          }
        }
        if (pwInput) break;
      }
      if (!pwInput) return null;
    } else {
      var allVisiblePasswords = getAllVisiblePasswordInputs(docs);
      for (var i = 0; i < allVisiblePasswords.length; i++) {
        var p = allVisiblePasswords[i];
        if (isPasswordInputFilledByUs(p)) continue;
        var container = getLogicalPasswordContainer(p);
        // Skip change-password / registration forms with 2+ visible password inputs.
        if (countVisiblePasswordsInContainer(container) >= 2) continue;
        pwInput = p;
        break;
      }
      if (!pwInput) return null;
    }

    var userInput = null;
    if (needsUsername) {
      if (userSelector) {
        var uMatches = safeQuerySelectorAll(pwInput.ownerDocument, userSelector);
        for (var u = 0; u < uMatches.length; u++) {
          if (isElementVisible(uMatches[u], true)) {
            userInput = uMatches[u];
            break;
          }
        }
        if (!userInput) {
          // Allow selector matching across other accessible docs just in case.
          for (var d2 = 0; d2 < docs.length; d2++) {
            var uMatches2 = safeQuerySelectorAll(docs[d2], userSelector);
            for (var u2 = 0; u2 < uMatches2.length; u2++) {
              if (isElementVisible(uMatches2[u2], true)) {
                userInput = uMatches2[u2];
                break;
              }
            }
            if (userInput) break;
          }
        }
        if (!userInput) return null;
      } else {
        userInput = findUsernameInputBefore(pwInput);
        if (!userInput) return null;
      }
    }

    return { pwInput: pwInput, userInput: userInput };
  }

  function setNativeValue(el, value) {
    var view = getView(el);
    var proto = (view.HTMLInputElement && view.HTMLInputElement.prototype) || window.HTMLInputElement.prototype;
    var descriptor = Object.getOwnPropertyDescriptor(proto, 'value');
    var prevValue = '';
    try {
      prevValue = descriptor && descriptor.get ? String(descriptor.get.call(el)) : String(el.value || '');
    } catch (_) {
      prevValue = '';
    }

    try {
      el.focus();
    } catch (_) {
      // Ignore focus errors in background tabs / WebViews.
    }

    if (descriptor && typeof descriptor.set === 'function') {
      descriptor.set.call(el, value);
    } else {
      el.value = value;
    }

    // Notify React 16-19 valueTracker so synthetic onChange sees a diff.
    try {
      var tracker = el._valueTracker;
      if (tracker && typeof tracker.setValue === 'function') {
        tracker.setValue(prevValue === value ? '' : prevValue);
      }
    } catch (_) {
      // Ignore tracker errors.
    }

    var EventCtor = view.Event || Event;
    el.dispatchEvent(new EventCtor('input', { bubbles: true }));
    el.dispatchEvent(new EventCtor('change', { bubbles: true }));
    el.dispatchEvent(new EventCtor('blur', { bubbles: true }));
  }

  function getClickableLabel(el) {
    var raw = '';
    var tag = el.tagName ? el.tagName.toLowerCase() : '';
    if (tag === 'input') {
      raw = el.value || el.getAttribute('aria-label') || el.getAttribute('title') || '';
    } else {
      raw = el.innerText || el.textContent || el.getAttribute('aria-label') || el.getAttribute('title') || '';
    }
    return String(raw).replace(/\s+/g, ' ').trim();
  }

  function isNegativeButton(el) {
    var label = getClickableLabel(el);
    return label.length > 0 && NEGATIVE_BTN_RE.test(label);
  }

  function scorePositiveButton(el) {
    var label = getClickableLabel(el);
    if (!label) return -1;
    if (NEGATIVE_BTN_RE.test(label)) return -1;
    if (!POSITIVE_BTN_RE.test(label)) return -1;

    var score = 10;
    var tag = el.tagName ? el.tagName.toLowerCase() : '';
    if (tag === 'button' || tag === 'input') score += 5;
    if (/^(登录|登陆|确定|提交|进入|login|log\s*in|sign\s*in|submit)$/i.test(label)) score += 4;
    if (label.length <= 12) score += 2;
    return score;
  }

  function findSubmitButton(pwInput, docs, group) {
    var submitSelector = typeof group.submitSelector === 'string' ? group.submitSelector.trim() : '';
    // Priority 1: explicit custom CSS selector.
    if (submitSelector) {
      var customMatches = safeQuerySelectorAll(pwInput.ownerDocument, submitSelector);
      for (var c = 0; c < customMatches.length; c++) {
        if (isElementVisible(customMatches[c], false)) {
          return customMatches[c];
        }
      }
      for (var d = 0; d < docs.length; d++) {
        var customMatches2 = safeQuerySelectorAll(docs[d], submitSelector);
        for (var c2 = 0; c2 < customMatches2.length; c2++) {
          if (isElementVisible(customMatches2[c2], false)) {
            return customMatches2[c2];
          }
        }
      }
    }

    var form = pwInput.form || pwInput.closest('form');

    // Priority 2: standard submit button inside same <form>.
    if (form) {
      var formButtons = safeQuerySelectorAll(form, 'button, input[type="submit"]');
      for (var f = 0; f < formButtons.length; f++) {
        var btn = formButtons[f];
        if (!isElementVisible(btn, false)) continue;
        if (isNegativeButton(btn)) continue;
        var tag = btn.tagName.toLowerCase();
        var btnType = (btn.getAttribute('type') || '').trim().toLowerCase();
        if (tag === 'input' && btnType === 'submit') return btn;
        if (tag === 'button' && (btnType === 'submit' || btnType === '')) return btn;
      }
    }

    // Priority 3: text/aria-label match on clickable elements inside form, modal, local box, or document.
    var searchScopes = [];
    if (form) searchScopes.push(form);
    var modal = pwInput.closest(MODAL_CONTAINER_SELECTOR);
    if (modal && searchScopes.indexOf(modal) === -1) searchScopes.push(modal);

    // Walk up a few ancestors for div-based login cards without <form>.
    var ancestor = pwInput.parentElement;
    for (var depth = 0; depth < 5 && ancestor && ancestor !== pwInput.ownerDocument.body; depth++) {
      if (searchScopes.indexOf(ancestor) === -1) {
        var ancestorPwCount = countVisiblePasswordsInContainer(ancestor);
        if (ancestorPwCount <= 1) {
          searchScopes.push(ancestor);
        }
      }
      ancestor = ancestor.parentElement;
    }

    if (pwInput.ownerDocument && searchScopes.indexOf(pwInput.ownerDocument) === -1) {
      searchScopes.push(pwInput.ownerDocument);
    }

    var clickableSelector = 'button, input[type="button"], input[type="submit"], a, [role="button"], [onclick]';
    for (var s = 0; s < searchScopes.length; s++) {
      var clickables = safeQuerySelectorAll(searchScopes[s], clickableSelector);
      var bestEl = null;
      var bestScore = -1;
      for (var k = 0; k < clickables.length; k++) {
        var cand = clickables[k];
        if (!isElementVisible(cand, false)) continue;
        var sc = scorePositiveButton(cand);
        if (sc > bestScore) {
          bestScore = sc;
          bestEl = cand;
        }
      }
      if (bestEl) return bestEl;
    }

    return null;
  }

  function triggerSubmit(pwInput, docs, group) {
    var button = findSubmitButton(pwInput, docs, group);
    if (button) {
      try {
        button.focus();
      } catch (_) {}
      try {
        button.click();
        return 'button';
      } catch (_) {}
    }

    // Priority 4: form.requestSubmit() or form.submit().
    var form = pwInput.form || pwInput.closest('form');
    if (form) {
      try {
        if (typeof form.requestSubmit === 'function') {
          form.requestSubmit();
          return 'requestSubmit';
        }
      } catch (_) {}
      try {
        if (typeof form.submit === 'function') {
          form.submit();
          return 'form.submit';
        }
      } catch (_) {}
    }

    // Priority 5: Enter key events on password input.
    var view = getView(pwInput);
    var KeyboardEventCtor = view.KeyboardEvent || KeyboardEvent;
    var keyTypes = ['keydown', 'keypress', 'keyup'];
    for (var i = 0; i < keyTypes.length; i++) {
      try {
        pwInput.dispatchEvent(
          new KeyboardEventCtor(keyTypes[i], {
            key: 'Enter',
            code: 'Enter',
            keyCode: 13,
            which: 13,
            bubbles: true,
            cancelable: true
          })
        );
      } catch (_) {}
    }
    return 'enter';
  }

  function normalizeText(raw) {
    return String(raw || '').replace(/\s+/g, ' ').trim();
  }

  function hasVisibleFormField(container) {
    var fields = safeQuerySelectorAll(container, 'input, textarea');
    for (var i = 0; i < fields.length; i++) {
      var el = fields[i];
      var tag = el.tagName ? el.tagName.toLowerCase() : '';
      if (tag === 'input') {
        var t = (el.getAttribute('type') || '').trim().toLowerCase();
        if (t === 'button' || t === 'hidden' || t === 'image') continue;
      }
      if (isElementVisible(el, false)) return true;
    }
    return false;
  }

  function collectPopupCandidates(doc) {
    var candidates = [];
    var seen = [];
    function pushUnique(el) {
      if (!el || seen.indexOf(el) !== -1) return;
      if (!isElementVisible(el, false)) return;
      seen.push(el);
      candidates.push(el);
    }

    var matched = safeQuerySelectorAll(doc, POPUP_CONTAINER_SELECTOR);
    for (var i = 0; i < matched.length; i++) {
      pushUnique(matched[i]);
    }

    var fixedCandidates = safeQuerySelectorAll(doc, 'div, section, aside');
    var view = getView(doc.documentElement || doc.body);
    for (var j = 0; j < fixedCandidates.length; j++) {
      var node = fixedCandidates[j];
      if (seen.indexOf(node) !== -1) continue;
      try {
        var style = view.getComputedStyle(node);
        if (!style || style.position !== 'fixed') continue;
        var z = parseInt(style.zIndex, 10);
        if (!Number.isFinite(z) || z < 100) continue;
      } catch (_) {
        continue;
      }
      pushUnique(node);
    }

    // Prefer innermost matching containers first so we close the dialog directly.
    candidates.sort(function (a, b) {
      if (a === b) return 0;
      if (a.contains(b)) return 1;
      if (b.contains(a)) return -1;
      return 0;
    });
    return candidates;
  }

  function findOutermostPopupWrapper(el) {
    var top = el;
    var parent = el.parentElement;
    while (parent && parent !== el.ownerDocument.body && parent !== el.ownerDocument.documentElement) {
      try {
        if (parent.matches(POPUP_CONTAINER_SELECTOR)) {
          top = parent;
        }
      } catch (_) {}
      parent = parent.parentElement;
    }
    return top;
  }

  function markRelatedPopupsDismissed(innerEl, wrapperEl) {
    dismissedPopups.add(innerEl);
    if (wrapperEl) dismissedPopups.add(wrapperEl);
    var node = innerEl.parentElement;
    while (node && node.nodeType === 1) {
      dismissedPopups.add(node);
      if (node === wrapperEl) break;
      node = node.parentElement;
    }
    var nested = safeQuerySelectorAll(wrapperEl || innerEl, POPUP_CONTAINER_SELECTOR);
    for (var i = 0; i < nested.length; i++) {
      dismissedPopups.add(nested[i]);
    }
  }

  function findPopupCloseButton(container) {
    var preferred = safeQuerySelectorAll(container, POPUP_CLOSE_SELECTOR);
    for (var i = 0; i < preferred.length; i++) {
      if (isElementVisible(preferred[i], false)) return preferred[i];
    }

    var textButtons = safeQuerySelectorAll(container, 'button, a, input[type="button"], [role="button"], span');
    for (var j = 0; j < textButtons.length; j++) {
      var cand = textButtons[j];
      if (!isElementVisible(cand, false)) continue;
      var label = getClickableLabel(cand);
      if (label && POPUP_CLOSE_TEXT_RE.test(label)) {
        return cand;
      }
    }
    return null;
  }

  function hasAnyOtherVisibleModal(doc, excludedWrapper) {
    var modals = safeQuerySelectorAll(doc, POPUP_CONTAINER_SELECTOR);
    for (var i = 0; i < modals.length; i++) {
      var m = modals[i];
      if (m === excludedWrapper) continue;
      if (excludedWrapper && (excludedWrapper.contains(m) || m.contains(excludedWrapper))) continue;
      if (m.classList && m.classList.contains('el-overlay')) continue;
      if (isElementVisible(m, false)) return true;
    }
    return false;
  }

  function forceHidePopup(doc, wrapperEl) {
    try {
      wrapperEl.style.setProperty('display', 'none', 'important');
      wrapperEl.style.setProperty('visibility', 'hidden', 'important');
      wrapperEl.classList.remove('in', 'show');
    } catch (_) {}

    if (!hasAnyOtherVisibleModal(doc, wrapperEl)) {
      var backdrops = safeQuerySelectorAll(doc, POPUP_BACKDROP_SELECTOR);
      for (var i = 0; i < backdrops.length; i++) {
        try {
          if (backdrops[i] === wrapperEl || isElementVisible(backdrops[i], false)) {
            backdrops[i].style.setProperty('display', 'none', 'important');
            backdrops[i].style.setProperty('visibility', 'hidden', 'important');
            if (backdrops[i].classList && backdrops[i].classList.contains('modal-backdrop')) {
              if (backdrops[i].parentNode) backdrops[i].parentNode.removeChild(backdrops[i]);
            }
          }
        } catch (_) {}
      }
      try {
        if (doc.body) {
          doc.body.classList.remove('modal-open');
          doc.body.style.overflow = '';
          doc.body.style.paddingRight = '';
        }
      } catch (_) {}
    }
  }

  function dismissNuisancePopups(docs, host) {
    var dismissedAny = false;
    for (var d = 0; d < docs.length; d++) {
      var doc = docs[d];
      var candidates = collectPopupCandidates(doc);
      for (var i = 0; i < candidates.length; i++) {
        var modal = candidates[i];
        if (dismissedPopups.has(modal)) continue;
        // Safety guard: never dismiss a modal that holds visible form fields (e.g. Layer 2 login).
        if (hasVisibleFormField(modal)) continue;
        var text = normalizeText(modal.innerText || modal.textContent || '');
        if (!text || !NUISANCE_POPUP_RE.test(text)) continue;

        var wrapper = findOutermostPopupWrapper(modal);
        // Double-check wrapper too so we never accidentally hide a container wrapping a login form.
        if (hasVisibleFormField(wrapper)) continue;

        markRelatedPopupsDismissed(modal, wrapper);
        dismissedAny = true;

        var closeBtn = findPopupCloseButton(modal) || findPopupCloseButton(wrapper);
        if (closeBtn) {
          try {
            closeBtn.click();
          } catch (_) {}
        }

        safeReportPopupDismissed(host);

        (function (targetDoc, targetWrapper) {
          setTimeout(function () {
            if (isElementVisible(targetWrapper, false)) {
              forceHidePopup(targetDoc, targetWrapper);
            }
          }, POPUP_FALLBACK_HIDE_DELAY_MS);
        })(doc, wrapper);
      }
    }
    return dismissedAny;
  }

  function hasRealHref(el) {
    if (!el || !el.tagName || el.tagName.toLowerCase() !== 'a') return false;
    var href = (el.getAttribute('href') || '').trim();
    if (!href) return false;
    if (href === '#' || /^javascript:/i.test(href)) return false;
    return true;
  }

  function isPointerCursor(el) {
    try {
      var style = getView(el).getComputedStyle(el);
      return Boolean(style && style.cursor === 'pointer');
    } catch (_) {
      return false;
    }
  }

  function normalizeForMatch(raw) {
    return normalizeText(raw).replace(DASH_RE, '-').toLowerCase();
  }

  function getElementLabelText(el) {
    if (!el) return '';
    return normalizeText(
      el.innerText ||
      el.textContent ||
      (el.getAttribute && el.getAttribute('aria-label')) ||
      (el.getAttribute && el.getAttribute('title')) ||
      (el.getAttribute && el.getAttribute('data-title')) ||
      (el.getAttribute && el.getAttribute('data-name')) ||
      ''
    );
  }

  function matchesTargetKeyword(rawText, keywordNorm, keywordCompact) {
    var textNorm = normalizeForMatch(rawText);
    if (!textNorm) return 0;
    var textCompact = textNorm.replace(/\s+/g, '');
    if (textNorm === keywordNorm || textCompact === keywordCompact) {
      return 30;
    }
    if (textNorm.indexOf(keywordNorm) !== -1 || textCompact.indexOf(keywordCompact) !== -1) {
      return 10;
    }
    return 0;
  }

  function findAutoEnterTarget(docs, targetSpec) {
    var spec = String(targetSpec || '').trim();
    if (!spec) return null;

    if (/^css:/i.test(spec)) {
      var cssSelector = spec.replace(/^css:/i, '').trim();
      if (!cssSelector) return null;
      for (var d = 0; d < docs.length; d++) {
        var matches = safeQuerySelectorAll(docs[d], cssSelector);
        for (var m = 0; m < matches.length; m++) {
          if (isElementVisible(matches[m], false)) {
            return matches[m];
          }
        }
      }
      return null;
    }

    var keywordNorm = normalizeForMatch(spec);
    var keywordCompact = keywordNorm.replace(/\s+/g, '');
    if (!keywordNorm) return null;

    var bestEl = null;
    var bestScore = -1;

    for (var d2 = 0; d2 < docs.length; d2++) {
      var doc = docs[d2];
      var clickables = safeQuerySelectorAll(doc, AUTO_ENTER_CLICKABLE_SELECTOR);
      for (var i = 0; i < clickables.length; i++) {
        var el = clickables[i];
        if (!isElementVisible(el, false)) continue;
        var text = getElementLabelText(el);
        if (!text || text.length > 240) continue;
        var matchBonus = matchesTargetKeyword(text, keywordNorm, keywordCompact);
        if (matchBonus <= 0) continue;

        var score = matchBonus + Math.max(0, 200 - text.length);
        if (hasRealHref(el) || (el.querySelector && hasRealHref(el.querySelector('a[href]')))) {
          score += 25;
        }
        if (
          el.hasAttribute('onclick') ||
          el.hasAttribute('data-url') ||
          el.hasAttribute('data-href') ||
          el.hasAttribute('data-redirect') ||
          el.hasAttribute('data-link') ||
          isPointerCursor(el)
        ) {
          score += 15;
        }
        if (
          score > bestScore ||
          (bestEl && bestEl !== el && bestEl.contains(el) && score >= bestScore - 10)
        ) {
          bestScore = score;
          bestEl = el;
        }
      }
    }

    if (bestEl) return bestEl;

    // Fallback for jQuery/Vue-delegated <div> cards without explicit onclick/href attributes.
    for (var d3 = 0; d3 < docs.length; d3++) {
      var doc3 = docs[d3];
      var leaves = safeQuerySelectorAll(doc3, AUTO_ENTER_LEAF_SELECTOR);
      for (var j = 0; j < leaves.length; j++) {
        var leaf = leaves[j];
        if (!isElementVisible(leaf, false)) continue;
        var leafText = getElementLabelText(leaf);
        if (!leafText || leafText.length > 80) continue;
        var leafBonus = matchesTargetKeyword(leafText, keywordNorm, keywordCompact);
        if (leafBonus <= 0) continue;

        // Avoid matching broad wrapper divs containing other matching children.
        var chosen = leaf;
        var curr = leaf.parentElement;
        for (var depth = 0; depth < 4 && curr && curr !== doc3.body && curr !== doc3.documentElement; depth++) {
          var currText = normalizeText(curr.innerText || curr.textContent || '');
          if (currText.length > 240) break;
          if (
            curr.matches('a[href], button, [onclick], [role="button"], [data-url], [data-href], [data-redirect], [data-link], .vpn-content-block-panel, .block-group__item, .resource-item, .card, .list-group-item') ||
            isPointerCursor(curr)
          ) {
            chosen = curr;
            break;
          }
          chosen = curr;
          curr = curr.parentElement;
        }

        var chosenText = getElementLabelText(chosen);
        var chosenScore = leafBonus + Math.max(0, 200 - chosenText.length);
        if (isPointerCursor(chosen)) chosenScore += 15;
        if (
          chosenScore > bestScore ||
          (bestEl && bestEl !== chosen && bestEl.contains(chosen) && chosenScore >= bestScore - 10)
        ) {
          bestScore = chosenScore;
          bestEl = chosen;
        }
      }
    }

    return bestEl;
  }

  function installWindowOpenInterceptor() {
    if (origWindowOpen === null && typeof window.open === 'function') {
      origWindowOpen = window.open;
      window.open = function (url) {
        var strUrl = url === undefined || url === null ? '' : String(url).trim();
        if (strUrl && !/^about:blank$/i.test(strUrl) && !/^javascript:/i.test(strUrl)) {
          try {
            var resolved = new URL(strUrl, window.location.href).href;
            if (/^https?:\/\//i.test(resolved)) {
              window.location.assign(resolved);
              return window;
            }
          } catch (_) {}
        }
        return origWindowOpen.apply(window, arguments);
      };
    }
    windowOpenRestoreTimer = clearTimer(windowOpenRestoreTimer);
    windowOpenRestoreTimer = setTimeout(function () {
      windowOpenRestoreTimer = null;
      if (origWindowOpen !== null) {
        window.open = origWindowOpen;
        origWindowOpen = null;
      }
    }, WINDOW_OPEN_INTERCEPT_MS);
  }

  function findInnermostMatchingDescendant(root, targetSpec) {
    var spec = String(targetSpec || '').trim();
    if (!spec || /^css:/i.test(spec)) return root;
    var keywordNorm = normalizeForMatch(spec);
    var keywordCompact = keywordNorm.replace(/\s+/g, '');
    if (!keywordNorm) return root;

    var descendants = safeQuerySelectorAll(root, AUTO_ENTER_LEAF_SELECTOR);
    var deepest = root;
    var deepestDepth = -1;
    for (var i = 0; i < descendants.length; i++) {
      var cand = descendants[i];
      if (!isElementVisible(cand, false)) continue;
      var text = getElementLabelText(cand);
      if (!text || text.length > 160) continue;
      if (matchesTargetKeyword(text, keywordNorm, keywordCompact) <= 0) continue;
      var depth = 0;
      var node = cand;
      while (node && node !== root) {
        depth++;
        node = node.parentElement;
      }
      if (depth > deepestDepth) {
        deepestDepth = depth;
        deepest = cand;
      }
    }
    return deepest;
  }

  function findSameOriginDataUrl(target) {
    var scope = [];
    if (target) scope.push(target);
    var parent = target ? target.parentElement : null;
    for (var depth = 0; depth < 3 && parent && parent !== document.body && parent !== document.documentElement; depth++) {
      var parentText = normalizeText(parent.innerText || parent.textContent || '');
      if (parentText.length > 240) break;
      scope.push(parent);
      parent = parent.parentElement;
    }
    if (target) {
      var inner = safeQuerySelectorAll(target, '[data-url], [data-href], [data-redirect], [data-link]');
      for (var i = 0; i < inner.length; i++) {
        scope.push(inner[i]);
      }
    }

    var currentOrigin = window.location.origin;
    var currentHref = window.location.href;
    for (var s = 0; s < scope.length; s++) {
      var el = scope[s];
      if (!el || typeof el.getAttribute !== 'function') continue;
      for (var a = 0; a < AUTO_ENTER_DATA_ATTRS.length; a++) {
        var raw = (el.getAttribute(AUTO_ENTER_DATA_ATTRS[a]) || '').trim();
        if (!raw || /^javascript:/i.test(raw) || raw === '#') continue;
        try {
          var parsed = new URL(raw, currentHref);
          if ((parsed.protocol === 'http:' || parsed.protocol === 'https:') &&
              parsed.origin === currentOrigin &&
              parsed.href !== currentHref) {
            return parsed.href;
          }
        } catch (_) {}
      }
    }
    return null;
  }

  function clearAutoEnterRetries() {
    for (var i = 0; i < autoEnterRetryTimers.length; i++) {
      clearTimeout(autoEnterRetryTimers[i]);
    }
    autoEnterRetryTimers = [];
    autoEnterRetryArmed = false;
  }

  function scheduleAutoEnterRetries() {
    if (autoEnterRetryArmed) return;
    autoEnterRetryArmed = true;
    for (var i = 0; i < AUTO_ENTER_RETRY_DELAYS_MS.length; i++) {
      (function (delayMs) {
        var timerId = setTimeout(function () {
          var host = getHost();
          var state = host ? readState(host) : null;
          if (state && state.autoEnterPending) {
            evaluate();
          }
        }, delayMs);
        autoEnterRetryTimers.push(timerId);
      })(AUTO_ENTER_RETRY_DELAYS_MS[i]);
    }
  }

  function activateAutoEnterTarget(target, targetSpec) {
    if (!target) return false;
    var beforeHref = window.location.href;
    installWindowOpenInterceptor();

    var linkEl = null;
    try {
      if (target.matches && target.matches('a[href]')) {
        linkEl = target;
      } else {
        var closestLink = target.closest ? target.closest('a[href]') : null;
        if (closestLink && hasRealHref(closestLink)) {
          linkEl = closestLink;
        } else if (target.querySelector) {
          var innerLink = target.querySelector('a[href]');
          if (innerLink && hasRealHref(innerLink)) {
            linkEl = innerLink;
          }
        }
      }
    } catch (_) {}

    if (linkEl && hasRealHref(linkEl)) {
      try {
        linkEl.removeAttribute('target');
      } catch (_) {}
      try {
        linkEl.click();
      } catch (_) {}
    } else {
      var clickEl = findInnermostMatchingDescendant(target, targetSpec) || target;
      try {
        if (typeof clickEl.scrollIntoView === 'function') {
          clickEl.scrollIntoView({ block: 'center' });
        }
      } catch (_) {}
      try {
        clickEl.click();
      } catch (_) {
        return false;
      }
    }

    autoEnterFallbackTimer = clearTimer(autoEnterFallbackTimer);
    autoEnterFallbackTimer = setTimeout(function () {
      autoEnterFallbackTimer = null;
      if (window.location.href !== beforeHref) return;
      var fallbackUrl = findSameOriginDataUrl(target);
      if (fallbackUrl) {
        try {
          window.location.assign(fallbackUrl);
        } catch (_) {}
      }
    }, AUTO_ENTER_FALLBACK_NAV_DELAY_MS);
    return true;
  }

  function shouldKeepPopupObserverAlive(state) {
    return Boolean(state && state.autoDismissPopups && Date.now() < popupObserveDeadline);
  }

  function ensurePopupObserveStopTimer() {
    popupObserveStopTimer = clearTimer(popupObserveStopTimer);
    var remaining = popupObserveDeadline - Date.now();
    if (remaining <= 0) {
      disconnectObserver();
      return;
    }
    popupObserveStopTimer = setTimeout(function () {
      popupObserveStopTimer = null;
      var host = getHost();
      var state = host ? readState(host) : null;
      if (!state || (!state.active && !state.autoEnterPending)) {
        disconnectObserver();
      }
    }, remaining + 50);
  }

  function reportSettledOnce(host, state, hasVisiblePassword) {
    var key =
      String(location.href) +
      '|' +
      String(state.currentStep) +
      '|' +
      String(state.active) +
      '|' +
      String(Boolean(state.autoEnterPending)) +
      '|' +
      (hasVisiblePassword ? '1' : '0');
    if (lastSettledKey === key) return;
    lastSettledKey = key;
    safeReportPageSettled(host, hasVisiblePassword);
  }

  function disconnectObserver() {
    if (observer) {
      try {
        observer.disconnect();
      } catch (_) {}
      observer = null;
    }
    mutationTimer = clearTimer(mutationTimer);
    popupObserveStopTimer = clearTimer(popupObserveStopTimer);
  }

  function ensureObserver() {
    if (observer || typeof MutationObserver !== 'function') return;
    var target = document.documentElement || document;
    if (!target) return;

    observer = new MutationObserver(function () {
      if (mutationTimer !== null) return;
      mutationTimer = setTimeout(function () {
        mutationTimer = null;
        evaluate();
      }, MUTATION_THROTTLE_MS);
    });

    try {
      observer.observe(target, {
        childList: true,
        subtree: true,
        characterData: true,
        attributes: true,
        attributeFilter: ['style', 'class', 'hidden', 'type', 'disabled', 'readonly']
      });
    } catch (_) {
      observer = null;
    }
  }

  function scheduleDebounceRetry(host, remainingMs) {
    if (debounceTimer !== null) return;
    var delay = Math.min(Math.max(remainingMs + 40, 60), MAX_DEBOUNCE_WAIT_MS);
    debounceTimer = setTimeout(function () {
      debounceTimer = null;
      evaluate();
    }, delay);
  }

  function schedulePostSubmitSettleCheck() {
    postSubmitSettleTimer = clearTimer(postSubmitSettleTimer);
    postSubmitSettleTimer = setTimeout(function () {
      postSubmitSettleTimer = null;
      if (isSubmitting) return;
      var host = getHost();
      if (!host) return;
      var state = readState(host);
      if (!state || state.active) return;
      var hasVisiblePassword = getAllVisiblePasswordInputs(getAccessibleDocuments()).length > 0;
      reportSettledOnce(host, state, hasVisiblePassword);
      if (!hasVisiblePassword && !state.autoEnterPending) {
        if (shouldKeepPopupObserverAlive(state)) {
          ensureObserver();
          ensurePopupObserveStopTimer();
        } else {
          disconnectObserver();
        }
      }
    }, POST_SUBMIT_SETTLE_DELAY_MS);
  }

  function evaluate() {
    var host = getHost();
    if (!host) return;

    var state = readState(host);
    if (!state) return;

    if (isSubmitting) return;

    var docs = getAccessibleDocuments();
    var hasVisiblePassword = getAllVisiblePasswordInputs(docs).length > 0;

    // Step 1: Dismiss intrusive QR / WeChat follow popups before attempting login or auto-enter.
    if (state.autoDismissPopups) {
      dismissNuisancePopups(docs, host);
    }

    // Step 2: Active password login step takes precedence over auto-enter.
    if (state.active) {
      ensureObserver();
      var group = state.group;
      if (group && typeof group === 'object') {
        var pair = findCandidatePair(docs, group);
        if (pair) {
          var remaining = safeGetRemainingDebounceMs(host);
          if (remaining > 0) {
            scheduleDebounceRetry(host, remaining);
            return;
          }

          debounceTimer = clearTimer(debounceTimer);

          var stepToClaim = state.currentStep;
          if (!safeClaimStep(host, stepToClaim)) {
            return;
          }

          var pwInput = pair.pwInput;
          var userInput = pair.userInput;

          filledPasswordElements.add(pwInput);
          try {
            pwInput.setAttribute('data-jwxt-filled-step', String(stepToClaim));
          } catch (_) {}

          isSubmitting = true;
          submittedOnThisDocument = true;
          postSubmitSettleTimer = clearTimer(postSubmitSettleTimer);

          try {
            if (userInput && typeof group.username === 'string' && group.username.length > 0) {
              setNativeValue(userInput, group.username);
            }
            setNativeValue(pwInput, typeof group.password === 'string' ? group.password : '');
          } catch (_) {
            isSubmitting = false;
            return;
          }

          submitTimer = clearTimer(submitTimer);
          submitTimer = setTimeout(function () {
            submitTimer = null;
            try {
              triggerSubmit(pwInput, getAccessibleDocuments(), group);
            } finally {
              isSubmitting = false;
              var postState = readState(host);
              if (postState && (postState.active || postState.autoEnterPending)) {
                ensureObserver();
                if (postState.active) {
                  var rem = safeGetRemainingDebounceMs(host);
                  if (rem > 0) {
                    scheduleDebounceRetry(host, rem);
                  }
                }
              } else if (postState && !postState.active) {
                ensureObserver();
                schedulePostSubmitSettleCheck();
              }
            }
          }, SUBMIT_DELAY_MS);
          return;
        }
      }
    }

    // Step 3: Auto-enter configured target entry (e.g. WebVPN resource card) once no login form is shown.
    var autoEnterTarget = typeof state.autoEnterTarget === 'string' ? state.autoEnterTarget.trim() : '';
    if (state.autoEnterPending && autoEnterTarget && !hasVisiblePassword) {
      ensureObserver();
      var targetEl = findAutoEnterTarget(docs, autoEnterTarget);
      if (targetEl) {
        clearAutoEnterRetries();
        if (safeClaimAutoEnter(host)) {
          activateAutoEnterTarget(targetEl, autoEnterTarget);
        }
        return;
      }
      scheduleAutoEnterRetries();
    } else if (!state.autoEnterPending) {
      clearAutoEnterRetries();
    }

    // Step 4: Idle / exhausted settling & bounded popup observation.
    if (!state.active) {
      debounceTimer = clearTimer(debounceTimer);
      if (submittedOnThisDocument) {
        if (!hasVisiblePassword) {
          postSubmitSettleTimer = clearTimer(postSubmitSettleTimer);
          reportSettledOnce(host, state, false);
          if (!state.autoEnterPending) {
            if (shouldKeepPopupObserverAlive(state)) {
              ensureObserver();
              ensurePopupObserveStopTimer();
            } else {
              disconnectObserver();
            }
          }
        }
        return;
      }

      if (!state.autoEnterPending) {
        reportSettledOnce(host, state, hasVisiblePassword);
        if (shouldKeepPopupObserverAlive(state)) {
          ensureObserver();
          ensurePopupObserveStopTimer();
        } else {
          disconnectObserver();
        }
      } else if (state.currentStep === 0 && !hasVisiblePassword) {
        reportSettledOnce(host, state, false);
      }
      return;
    }

    if (state.currentStep === 0 && !hasVisiblePassword) {
      reportSettledOnce(host, state, false);
    }
  }

  window.__jwxtAutoLoginRun = function () {
    var host = getHost();
    if (!host) return;
    var state = readState(host);
    if (state && (state.active || state.autoEnterPending || shouldKeepPopupObserverAlive(state))) {
      ensureObserver();
    }
    evaluate();
  };

  window.__jwxtAutoLoginResetAndRun = function () {
    filledPasswordElements = new WeakSet();
    dismissedPopups = new WeakSet();
    popupObserveDeadline = Date.now() + POPUP_DISMISS_OBSERVE_MS;
    lastSettledKey = null;
    isSubmitting = false;
    submittedOnThisDocument = false;
    mutationTimer = clearTimer(mutationTimer);
    debounceTimer = clearTimer(debounceTimer);
    submitTimer = clearTimer(submitTimer);
    postSubmitSettleTimer = clearTimer(postSubmitSettleTimer);
    popupObserveStopTimer = clearTimer(popupObserveStopTimer);
    autoEnterFallbackTimer = clearTimer(autoEnterFallbackTimer);
    clearAutoEnterRetries();
    windowOpenRestoreTimer = clearTimer(windowOpenRestoreTimer);
    if (origWindowOpen !== null) {
      window.open = origWindowOpen;
      origWindowOpen = null;
    }
    ensureObserver();
    evaluate();
  };

  if (document.documentElement) {
    ensureObserver();
    evaluate();
  } else {
    document.addEventListener('DOMContentLoaded', function () {
      ensureObserver();
      evaluate();
    }, { once: true });
  }
})();
