# 保定学院教务系统快捷登录（保院教务系统）

面向校园多级认证场景（如 WebVPN + 教务统一认证）的原生 Android WebView 自动登录工具。采用 Kotlin + Jetpack Compose + Material 3 构建，配置与登录态仅保存在本机。

## 主要功能

- **多层自动登录引擎**：按配置顺序逐层识别并提交账号密码表单，支持普通 HTML、SPA 动态渲染及 React/Vue 受控输入框，遇到验证码自动跳过不误填。
- **防锁号保护与状态诊断**：内建 1 秒提交防抖与单轮重试上限，发现残留密码框即停手并提示原因；点击顶栏状态胶囊即可查看执行步骤、当前地址与 UA 信息。
- **WebVPN 自动进入目标入口**：支持配置如「新教务系统-师生端」的目标入口名称、IP 或 `css:` 选择器，登录成功后自动单次进入，并拦截 `target="_blank"` / `window.open` 到主视图。
- **自动关闭公众号二维码干扰弹窗**：检测到关注公众号二维码类弹窗时自动关闭，并保留密码输入框安全守卫。
- **GitHub Releases 应用内一键更新**：仅在手动点击设置页「检查更新」时访问 GitHub 发布通道，下载后校验 APK 文件头、体积与 SHA-256 指纹，更新前自动刷写 Cookie 并拉起系统安装界面，原地覆盖升级保留全部 Cookie 与本地配置。

## 隐私与安全

- 教务入口地址、多层密码组及 WebView Cookie 均保存在应用私有目录（`MODE_PRIVATE`，关闭云备份 `allowBackup="false"`），不上传、不遥测。
- 默认不后台联网检查更新，仅在用户主动操作时请求 GitHub Releases。
- 仓库不包含任何签名私钥（`*.keystore` / `*.jks`）或个人登录凭证。

## 本地构建与测试

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon
node tools/js-e2e-tests/run-e2e.mjs
```

## 发布新版本到 GitHub Releases

先在 `app/build.gradle.kts` 递增 `versionCode` 与 `versionName`，然后执行：

```bash
./tools/release-github.sh "更新说明"
```

脚本会自动完成构建、测试、Lint、签名证书一致性校验，将安装包与 `update-manifest.json` 推送至独立的 `updates` 分支（保持 `main` 分支仅含源码），同步创建/更新 GitHub Release 说明页，并校验公开直链可正常下载。
