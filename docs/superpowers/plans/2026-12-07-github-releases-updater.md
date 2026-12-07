# GitHub Releases Auto-Update Implementation Plan

> **For agentic workers:** Implement task-by-task. Steps use checkbox syntax.

**Goal:** Bind public repo `315346344/MiDuo` so Mi Duo settings silently downloads newer Release APKs then prompts system install.

**Architecture:** `GithubReleaseUpdater` calls GitHub Releases API on settings open (with cooldown) and on manual check; downloads APK to app files; `FileProvider` + install intent. Owner/repo via BuildConfig.

**Tech Stack:** Kotlin, HttpURLConnection (no new deps), Android PackageInstaller intent, Compose settings UI.

---

### Task 1: BuildConfig + Manifest

- Modify: `app/build.gradle.kts` — `buildConfigField` OWNER/REPO
- Modify: `app/src/main/AndroidManifest.xml` — INTERNET, REQUEST_INSTALL_PACKAGES, FileProvider
- Create: `app/src/main/res/xml/file_paths.xml`

### Task 2: Updater core

- Create: `app/.../fold/update/GithubReleaseUpdater.kt` — check, download, compare versionCode from asset name `MiDuo-{code}.apk` or tag vs versionName
- Create: `app/.../fold/update/UpdateInstaller.kt` — FileProvider install

### Task 3: Settings UI hook

- Modify: `fold/SettingsActivity.kt` — auto-check on enter; About/Home row「检查更新」+ status

### Task 4: Build + docs

- Update design spec owner/repo; assembleRelease; commit
