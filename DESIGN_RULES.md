# DESIGN_RULES.md — 教务直通车 (Jwxt Express)

> Design system contract for `com.jwxt.express`. Read this document and inspect `app/src/main/java/com/jwxt/express/ui/theme/*` before creating or editing any Compose screen or component.

---

## 1. Aesthetic Anchor & Fetched Web Sources

**Direction**: **Campus Precision × Material 3 Expressive (Restrained)**  
Calm academic utility styling built on Prussian Academic Blue-Teal accents, Warm Paper Stone light surfaces, Deep Slate Obsidian dark surfaces, and warm terracotta active-step signaling. Expressive levers are reserved strictly for the active auto-login status pill, tabular step indices (`01`, `02`, `1/2`), and clear CTA emphasis; settings lists, dialogs, and the WebView chrome stay quiet and high-contrast.

**Web-sourced skill references distilled into this contract** (all 8 returned HTTP 200 OK):
1. `skydashnet/material-design-3-ui-skill` — `SKILL.md` (semantic system workflow, self-audit rubric, platform Compose rules)
2. `skydashnet/material-design-3-ui-skill` — `references/color-system.md` (role pairing, dynamic color restraint, non-color state rule)
3. `skydashnet/material-design-3-ui-skill` — `references/m3-expressive.md` (expressive restraint test, few strong focal moments)
4. `skydashnet/material-design-3-ui-skill` — `references/forms-and-input.md` (persistent labels, password fields, transactional vs immediate settings, IME visibility)
5. `skydashnet/material-design-3-ui-skill` — `references/anti-patterns.md` (reject fake-Material card wrapping, pills everywhere, competing filled buttons)
6. `skydashnet/material-design-3-ui-skill` — `references/accessibility.md` (48dp touch targets, WCAG AA contrast, TalkBack semantics, scaling, reduced motion)
7. `rshzrh/ui-design-skills` — `skills/ui-android/SKILL.md` (token discipline, no scattered literals, no buzzwords, dark theme parity, edge-to-edge)
8. `davila7/claude-code-templates` — `mobile-design/platform-android.md` (Android 8dp baseline grid, M3 type roles, ripples, predictive back, `ANIMATOR_DURATION_SCALE`)

---

## 2. Theme Entry Points (`com.jwxt.express.ui.theme`)

| File | Public API |
|------|------------|
| `Color.kt` | `JwxtLightColorScheme`, `JwxtDarkColorScheme`, `JwxtSemanticColors`, `LightJwxtSemanticColors`, `DarkJwxtSemanticColors` |
| `Type.kt` | `JwxtTypography`, `JwxtTextStyleSet`, `JwxtTextStyles`, `TextStyle.tabular()` |
| `Shape.kt` | `JwxtShapes`, `JwxtCornerShapes` (`stepBadge`, `codeBlock`, `field`, `container`, `card`, `dialog`, `sheetTop`, `pill`) |
| `Spacing.kt` | `JwxtSpacing`, `LocalJwxtSpacing`, `MaterialTheme.spacing`, `JwxtMotion`, `LocalReducedMotion`, `rememberReducedMotion()` |
| `Theme.kt` | `JwxtExpressTheme(darkTheme, dynamicColor = false, content)`, `LocalJwxtSemanticColors`, `MaterialTheme.semanticColors`, `MaterialTheme.jwxtTextStyles` |

`dynamicColor` defaults to `false` so the Prussian Blue-Teal brand palette remains predictable across devices; opt-in callers keep `JwxtSemanticColors` intact.

---

## 3. Verified Color Palette & WCAG 2.1 AA Contrast Ratios

> Light `tertiary`/`warning` was deepened from `#B85D19` (4.21:1 on `#F7F6F2`, failed AA) to `#8E400C`. Light `error` (`#B3261E` -> `#A31F18`), `success` (`#1E6F50` -> `#186145`), and `secondary` (`#3B5E73` -> `#34566A`) were slightly darkened so **every single foreground/background pair passes AA even on `surfaceContainerHighest` (`#D4CEC2`)**.

### Surface Hierarchy

| Role | Light | Dark | Usage |
|------|-------|------|-------|
| `surface` | `#F7F6F2` | `#111417` | Screen canvas (Warm Paper Stone / Deep Slate Obsidian) |
| `surfaceContainerLowest` | `#FFFFFF` | `#0C0F12` | High-clarity recessed wells, WebView fallback canvas |
| `surfaceContainerLow` | `#EFECE6` | `#181C20` | Top nav bar, quiet grouped sections |
| `surfaceContainer` | `#E6E2DA` | `#20262C` | Tonal diagnostic panels, modal sheet interior blocks |
| `surfaceContainerHigh` | `#DDD8CE` | `#2B333B` | Bottom sheets, dialogs, neutral chips |
| `surfaceContainerHighest` | `#D4CEC2` | `#353F49` | Pressed/selected subtle fills, step badge neutral well |
| `onSurface` | `#191C1E` | `#E6E9EC` | Primary text (15.84:1 Light / 15.16:1 Dark on `surface`) |
| `onSurfaceVariant` | `#434C54` | `#B8C1C9` | Secondary labels, hints (8.09:1 / 5.59:1 Light; 10.13:1 / 5.88:1 Dark) |
| `outline` | `#646E77` | `#8A96A1` | Focused borders, active outlines (4.81:1 / 3.32:1 Light; 6.12:1 / 3.55:1 Dark) |
| `outlineVariant` | `#C5C1B8` | `#3E4954` | Hairline dividers between rows (non-essential decoration) |

### Brand & Semantic Roles

| Role | Light (hex) | Dark (hex) | Verified Contrast (`on*`/role · role/`surface` · role/`highest`) |
|------|-------------|------------|----------------------------------------------------------------|
| `primary` / `onPrimary` | `#1B4D6E` / `#FFFFFF` | `#8CC8EE` / `#0A2D45` | Light 9.00 · 8.32 · 5.75 / Dark 7.88 · 10.22 · 5.93 |
| `primaryContainer` / `onPrimaryContainer` | `#CFE6F5` / `#0A2C44` | `#16425E` / `#CFE6F5` | Light 11.18 / Dark 8.25 |
| `secondary` / `onSecondary` | `#34566A` / `#FFFFFF` | `#ADC9DC` / `#163345` | Light 7.82 · 7.23 · 4.99 / Dark 7.63 |
| `secondaryContainer` / `onSecondaryContainer` | `#D9E7F0` / `#163142` | `#2C4759` / `#D6E8F5` | Light 10.72 / Dark 7.77 |
| `tertiary` / `onTertiary` | `#8E400C` / `#FFFFFF` | `#F4B860` / `#432800` | Light 7.27 · 6.72 · 4.64 / Dark 7.70 · 10.45 · 6.06 |
| `tertiaryContainer` / `onTertiaryContainer` | `#FCE2CD` / `#4A1F03` | `#623C05` / `#FFE0B2` | Light 11.35 / Dark 7.64 |
| `error` / `onError` | `#A31F18` / `#FFFFFF` | `#F2B8B5` / `#601410` | Light 7.59 · 7.02 · 4.85 / Dark 7.66 · 10.82 · 6.28 |
| `errorContainer` / `onErrorContainer` | `#F9DEDC` / `#410E0B` | `#7A1E18` / `#F9DEDC` | Light 12.77 / Dark 8.15 |
| `semanticColors.success` / `onSuccess` | `#186145` / `#FFFFFF` | `#6ED6A6` / `#053823` | Light 7.41 · 6.85 · 4.73 / Dark 7.41 · 10.41 · 6.04 |
| `semanticColors.successContainer` / `on` | `#CBEFE0` / `#093826` | `#124D35` / `#B7F2D4` | Light 10.57 / Dark 7.79 |
| `semanticColors.warning` / `onWarning` | `#8E400C` / `#FFFFFF` | `#F4B860` / `#432800` | Light 7.27 · 6.72 · 4.64 / Dark 7.70 · 10.45 · 6.06 |
| `semanticColors.warningContainer` / `on` | `#FCE2CD` / `#4A1F03` | `#5E3A08` / `#FFE0B2` | Light 11.35 / Dark 7.94 |
| `semanticColors.neutralContainer` / `on` | `#E6E2DA` / `#394249` | `#2B333B` / `#CBD3DA` | Light 7.93 / Dark 8.46 |
| `inverseSurface` / `inverseOnSurface` | `#252B31` / `#F0EFEA` | `#E6E9EC` / `#191C1E` | Light 12.42 / Dark 14.05 |

Verification result: **48/48 Light pairs PASS**, **48/48 Dark pairs PASS** (`>= 4.5:1` text, `>= 3.0:1` UI borders).

---

## 4. Typography, Spacing, Shape & Motion Tokens

- **Typography (`JwxtTypography`)**: Full 15-slot M3 scale on `FontFamily.SansSerif` (system Roboto + CJK fallback), `sp` units everywhere, zero fixed-height text containers so 200% font scaling never clips.
  - Use `MaterialTheme.jwxtTextStyles.stepBadge` (`labelMedium` + `tnum` + `SemiBold`) for `01`, `02`, `03`.
  - Use `MaterialTheme.jwxtTextStyles.statusPill` (`labelMedium` + `tnum`) for status pills like `自动登录 1/2`.
  - Use `MaterialTheme.jwxtTextStyles.monoUrl` for entry URLs and current page URLs in diagnostics.
  - Use `MaterialTheme.jwxtTextStyles.monoSelector` for CSS selector inputs (`usernameSelector`, `passwordSelector`, `submitSelector`).
  - Use `TextStyle.tabular()` for counters or timestamps.
- **Spacing (`MaterialTheme.spacing`)**: 8dp baseline with 4dp half-steps (`xxs=2`, `xs=4`, `sm=8`, `md=12`, `lg=16`, `xl=20`, `xxl=24`, `xxxl=32`). `screenHorizontal = 16.dp` (compact), `24.dp` (medium/expanded), `maxReadableWidth = 680.dp`, `minTouchTarget = 48.dp`.
- **Shape (`JwxtShapes` / `JwxtCornerShapes`)**: `extraSmall=4dp`, `small=8dp`, `medium=12dp`, `large=16dp`, `extraLarge=28dp`. Reserve `JwxtCornerShapes.pill` strictly for status pills — do not make every button/card a capsule.
- **Elevation**: Prefer tonal `surfaceContainer*` contrast over drop shadows. Top bar stays flat with a `1.dp` `outlineVariant` bottom divider (`dividerThickness`).
- **Motion (`JwxtMotion` + `LocalReducedMotion`)**:
  - `Short1 = 100ms`, `Short2 = 150ms`, `Short3 = 200ms`, `Medium1 = 250ms`, `Medium2 = 300ms`, `Long1 = 400ms`.
  - Easing: `JwxtMotion.Standard`, `StandardDecelerate`, `EmphasizedDecelerate`, `EmphasizedAccelerate`.
  - Always feed `LocalReducedMotion.current` into `JwxtMotion.tweenSpec(...)` or `JwxtMotion.duration(...)`. Never rely on animation alone to convey login state.

---

## 5. Component Anatomy Rules

1. **Compact WebView Top Nav Bar (`44–46.dp` visual chrome, `surfaceContainerLow`)**:
   - Bottom hairline: `1.dp` `outlineVariant`. Thin `2.dp` linear loading progress bar (`primary` on `surfaceContainerHigh` track) directly along the bottom edge when loading (hidden when idle).
   - Actions: Back, Forward, Refresh, Settings (`IconButton` with `>= 48.dp` min touch target or `minimumInteractiveComponentSize()` + concise Chinese `contentDescription` for TalkBack). Keep icon glyphs `20.dp`–`22.dp` so visual bar stays compact while hit targets remain accessible.
   - Center slot: Tappable **Auto-Login Status Pill** (`JwxtCornerShapes.pill`, `statusPillHeight = 30.dp`, outer touch target expanded to `48.dp` vertically via `minimumInteractiveComponentSize()`), pairing an icon (`14–16.dp`) + short tabular label (never color alone):
     - `Idle` / Ready: `neutralContainer` + `onNeutralContainer` (`就绪`)
     - `Disabled`: `neutralContainer` + `onNeutralContainer` (`手动模式`)
     - `NeedsConfig`: `warningContainer` + `onWarningContainer` (`待配置`)
     - `Running(n, total)`: `tertiaryContainer` + `onTertiaryContainer` (`自动登录 1/2`)
     - `Completed`: `successContainer` + `onSuccessContainer` (`已完成 N 步`)
     - `StoppedAntiLockout`: `errorContainer` + `onErrorContainer` (`已停止 · 防锁定`)
2. **Auto-Login Diagnostics ModalBottomSheet (`surfaceContainerHigh`, `sheetTop` 28dp top corners)**:
   - Drag handle + title + current URL in `monoUrl` (single-line ellipsis or wrapped in scrollable container).
   - Vertical step timeline (NO nested cards per step): `stepBadge` square (`01`, `02`, `JwxtCornerShapes.stepBadge`) + group name + status icon/text (`等待中` / `执行中` / `已提交` / `已停止`) separated by `1.dp` `outlineVariant`.
   - Single clear primary action (`重新执行自动登录`, filled button `primary`), secondary text/outlined action (`前往设置`). Anti-lockout banner uses `errorContainer` + `onErrorContainer` + warning icon explaining why retry stopped and how to recover.
3. **Settings Screen (Calm, non-card-soup architecture)**:
   - `enableEdgeToEdge()`, `TopAppBar` with back arrow, content constrained to `maxReadableWidth = 680.dp` on wide windows with `imePadding()`.
   - Organize into clear typography sections separated by `sectionGap = 24.dp` and `1.dp` `outlineVariant` dividers — **do NOT wrap every row inside its own rounded card**:
     - **入口地址**: OutlinedTextField (`monoUrl` input, persistent label, helper text noting `http://` / `https://`, inline validation error with icon + recovery text, immediate explicit save button or debounced validated save).
     - **自动登录开关**: Immediate `Switch` row (no redundant Save button for an immediate binary setting!).
     - **多级密码组**: Plain tonal section container (`surfaceContainerLow`, `JwxtCornerShapes.container`) or flat rows divided by `outlineVariant`. Each row shows: `01` `stepBadge`, group name, masked hint (e.g. `学号 ·····` or `仅密码校验`), move-up / move-down / edit / delete icon actions with `contentDescription` and `48.dp` targets (or overflow menu if crowded at 200% font scale). Primary `+ 添加密码组` button positioned clearly.
     - **隐私与数据**: One-line local-only assurance note + destructive `清除 Cookie 与缓存` action using `error` / `errorContainer` emphasis (distinct from primary actions) with confirmation dialog.
4. **Password Group Editor ModalBottomSheet**:
   - Persistent labels above/inside `OutlinedTextField`s (`组名称`, `账号（可留空）`, `密码` with visibility toggle).
   - Collapsible `高级：自定义 CSS 选择器` section using `monoSelector` text style and clear helper examples (`#username`, `#password`, `button[type=submit]`).
   - Transactional footer: `取消` (text button) + `保存` (filled button — single dominant button in action group).
   - Proper `imePadding()` + vertical scroll so keyboard never hides focused field or Save button.
5. **SSL Warning & JS Alert/Confirm Dialogs (`AlertDialog`, `JwxtCornerShapes.dialog`, `surfaceContainerHigh`)**:
   - SSL warning: explicit warning icon (`error` or `warning`), host + error reason in readable Chinese, **safer action (`取消并停止`) emphasized as primary/default**, risky action (`仍要继续`) styled neutrally/destructively with confirmation context.
   - JS `alert()`: single `确定` action. JS `confirm()`: `取消` + `确定`. Preserve focus handling and back dismissal.
6. **Empty & Error States (WebView Unconfigured / Load Failed)**:
   - Centered inside `surface`, restrained icon + short factual title + concrete recovery sentence + single filled CTA (`配置入口与密码组` or `重新加载`). Never show blank white screen when unconfigured.

---

## 6. Active Ban List

- NO purple-pink / indigo-violet gradients (`Brush.linearGradient` AI tells).
- NO hardcoded `Color(0xFF...)` anywhere outside `app/src/main/java/com/jwxt/express/ui/theme/`.
- NO wrapping every list row or settings section in a rounded elevated card ("card soup").
- NO nested cards inside cards.
- NO drop shadows stacked across containers (use `surfaceContainer*` tonal steps).
- NO pill/capsule corner radius on every button or container (reserve for status pill).
- NO multiple competing filled primary buttons in the same immediate action row.
- NO color-only status communication (always icon + text + color).
- NO fixed-height text containers that clip at 200% font scale.
- NO decorative infinite shimmer/pulse animations ignoring `LocalReducedMotion`.
- NO filler/marketing copy ("极速流畅", "AI 赋能", "极致体验"). Write factual Chinese tool copy.
- NO buzzwords (*clean*, *modern*, *professional*, *sleek*, *premium*, *beautiful*, *elegant*) in code comments.

---

## 7. M3 Self-Audit Checklist (Score `0` / `1` / `2` in `aesthetic-verifier`)

| Category | Pass Criteria (`2` = ready) |
|----------|-----------------------------|
| Task clarity | Primary user action (view portal / diagnose step / edit layers) obvious within 1s |
| Information hierarchy | Calm section headings + tonal steps; zero card soup |
| Component semantics | Switches apply immediately, forms save transactionally, destructive actions visually distinct |
| Token discipline | Zero hardcoded `Color(0x...)` or magic dp outside `ui/theme/` |
| Adaptive behavior | Edge-to-edge, `imePadding()`, `maxReadableWidth` on wide screens |
| States & feedback | All 6 `AutoLoginStatus` states, empty unconfigured state, load error, SSL/JS dialogs covered with recovery paths |
| Accessibility | 48dp touch targets, verified AA contrast in Light & Dark, TalkBack `contentDescription`, 200% font scale safe, `LocalReducedMotion` honored |
| Expressive restraint | Expressive accents limited to status pill, step badges, and primary CTA |

Any `0` in **Component semantics**, **States & feedback**, or **Accessibility** blocks release.
