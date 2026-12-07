# Mi Duo — GitHub Releases 自动更新（设计）

日期：2026-12-07  
状态：待用户确认后实现  
范围：`com.insis.miduo.fold18` 设置端检查更新；不改 LSPosed hook 逻辑

## 目标

绑定一个 **公开** GitHub 仓库的 **Releases**：用户打开 Mi Duo 设置时后台检测；有新版本则 **静默下载 APK**，下载完成后弹出系统安装确认（方案 B）。仓库尚未创建时，代码内使用可改占位 `owner/repo`。

## 非目标

- 私有仓库 / Token 鉴权
- 完全无感静默安装（无用户点安装）
- 改 LSPosed / SystemUI hook
- 强制依赖第三方 AppUpdater 库

## 行为

1. **触发**：`SettingsActivity` `onCreate` / 进入设置首页时启动检查；同一进程内冷却（例如 6 小时，可用 SharedPreferences 记上次成功检查时间）；设置页提供手动「检查更新」。
2. **请求**：`GET https://api.github.com/repos/{owner}/{repo}/releases/latest`（无 Token；`Accept: application/vnd.github+json`；User-Agent 固定为应用名）。
3. **比较**：优先用 Release `tag_name` 去掉可选前缀 `v` 后与本地 `versionName` 做 semver 风格比较；若 tag 无法解析则回退：在 assets 中找名字含 `versionCode` 的元数据，或仅当 `tag_name` ≠ 本地 `versionName` 且 tag 更新时提示（实现计划里固定一种主路径：`versionCode` 写入 release body 或 asset 名 `MiDuo-{versionCode}.apk`，以 asset 文件名中的 versionCode 为准更稳）。
4. **Asset 约定**：最新 Release 的 assets 中取第一个 `*.apk`（若多个，优先文件名匹配 `*miduo*.apk` / `*MiDuo*.apk`，否则取体积最大的 apk）。
5. **下载**：OkHttp 或 `HttpURLConnection` 流式写入 `context.cacheDir` / `filesDir/updates/`；可用通知「正在下载更新」。失败 Toast，不阻断设置页。
6. **安装**：`FileProvider` + `ACTION_VIEW` / `ACTION_INSTALL_PACKAGE`；需 `REQUEST_INSTALL_PACKAGES`；未授权时引导打开「安装未知应用」设置页。
7. **配置**：`BuildConfig` 字段 `GITHUB_OWNER`、`GITHUB_REPO`（占位如 `insis` / `mi-duo-releases`），可在 `app/build.gradle.kts` 一处修改；设置「关于」展示当前绑定仓库。

## 发版约定（人工）

1. 递增 `versionCode`、`versionName`。
2. `assembleRelease` 得到 APK。
3. 在 GitHub 仓库创建 Release：`tag` = `v{versionName}`（例 `v0.1.1-miduo`），上传 APK。
4. 手机端下次打开设置即可检出。

## 权限与清单

- `INTERNET`
- `REQUEST_INSTALL_PACKAGES`
- `FileProvider` paths 指向更新目录
- 可选：`POST_NOTIFICATIONS`（Android 13+ 下载通知）

## 风险

- GitHub API 未登录约 60 次/小时/IP；冷却可缓解。
- 签名不一致会导致覆盖安装失败；发版须同一签名（当前 release 用 debug signingConfig）。
- 占位仓库不存在时检查失败应静默/轻提示，不崩溃。

## 验收

- 占位仓库 404：设置页正常，检查失败有轻提示。
- 建好公开库并发布更高 `versionCode` 的 APK 后：打开设置 → 静默下载 → 弹出安装界面。
- 手动「检查更新」可立即再查（可绕过冷却或缩短冷却）。
