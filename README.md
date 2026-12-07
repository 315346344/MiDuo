<div align="center">

# Mi Duo

**面向小米 18 Fold 的 LSPosed 模块：MIDUO 柔光玻璃 + HyperPlus 半自动旋转 / 轻折分屏。**

![Local / unpublished](https://img.shields.io/badge/remote-local%20%2F%20unpublished-lightgrey)
[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue.svg)](LICENSE)
![Device](https://img.shields.io/badge/device-Xiaomi%2018%20Fold%20only-important)
![Platform](https://img.shields.io/badge/Android-13%2B%20%7C%20arm64--v8a-green)
![LSPosed](https://img.shields.io/badge/LSPosed-API%20102-orange)

</div>

---

## 这是什么

**Mi Duo**（`applicationId`：`com.insis.miduo.fold18`）是二次整合模块，**仅针对小米 18 Fold**（型号 `2608BPX34C` / 代号 `lhasa`）：

1. **柔光玻璃悬浮底栏与桌面相关能力**（来自 [MIDUO](https://github.com/wuchen170/MIDUO-Complete-the-plan) / HyperGlassFOLD + [HyperModifier](https://github.com/AritxOnly/HyperModifier) / [Deadliner](https://github.com/AritxOnly/Deadliner)）：多 App 底栏玻璃化、桌面 / 相机 / 壁纸相关 hook。
2. **半自动旋转**（移植自 [HyperPlus](https://github.com/213DEE/HyperPlus)，无人脸模式）：倾斜后出旋转按钮，或强制系统自动旋转开/关，含不干预名单与按 App 覆盖。
3. **轻折分屏**（移植自 HyperPlus）：铰链轻折触发分屏，含应用左右位置与不分屏名单。

旋转 / 分屏仅在通过 `DeviceGate.isXiaomi18Fold()` 后于 `com.android.systemui` 安装；非 18 Fold 上折叠相关功能不装 hook，玻璃底栏仍可按原 MIDUO 逻辑运行（调试降级）。

> 本项目**不是**上游官方版本。依赖内部类名 / 资源名，系统或目标 App 升级后可能失效。

## 冲突警告（必读）

**不要**在同一作用域进程上同时启用本模块与以下模块：

- 独立 **HyperPlus**
- **SoftGlassNav** / HyperModifier 独立包
- **HyperGlassFOLD** / 旧 `dev.hg.glass` / MIDUO 原包

同一进程双注入会导致浮层冲突、闪退或行为错乱。排障时请先关掉冲突模块并重启目标进程。

## 运行要求

- **Root** + **LSPosed（API 102）**
- 目标机型：**小米 18 Fold only**
- Android 13（API 33）以上，**arm64-v8a**
- 桌面玻璃 / SystemUI 能力依赖 HyperOS 内部实现

## 安装与启用

1. 安装本地构建的 release APK。
2. 在 LSPosed 中启用 **Mi Duo**，核对 `scope.list`（含各目标 App、`com.miui.home`、`com.android.camera`、`com.miui.miwallpaper`、`com.android.systemui` 等）。
3. 重启目标应用或整机。
4. 从 LSPosed 模块齿轮进入设置：主页可进「底栏 / 旋转 / 分屏 / 关于」。

## 构建

需要 JDK 17、Android SDK Platform **37**、Build Tools（AGP / Gradle 以 wrapper 为准）。

```bash
# macOS / Linux
./gradlew :app:assembleRelease
# Windows
gradlew.bat :app:assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`。

release 默认可用本机 debug key 签名以便覆盖安装；正式分发请换自有 keystore。
`app/proguard-rules.pro` 中的 `-repackageclasses 'com.insis.miduo.fold18.o'` 与 `-dontoptimize` 请勿随意删除。

### Native shim（桌面玻璃）

`jni/shim.c` 已按新包名使用针串 `com.insis.miduo.fold18`。改包名后必须用 NDK 重编 `libhgshim.so` 并替换 `app/src/main/jniLibs/arm64-v8a/`。

**现状（请诚实对待）：** 若本机缺少 NDK，仓库里预置的 `libhgshim.so` **仍可能内含旧针串 `duo18.plan`**。此时 Java/Kotlin 可正常构建，但**桌面玻璃可能静默失效**；对外发版前务必按 `jni/README.md` 重编 shim。

## 当前状态

版本 **0.1.0-miduo**（`versionCode` 1）。见 [CHANGELOG.md](CHANGELOG.md)。

已知限制摘要：无 root / 未装 LSPosed 不生效；非 18 Fold 无旋转/分屏 hook；目标 App 改类名会失效；`libhyperglass.so` 为上游预编译载荷、源码不在本仓。

## 许可与源码提供（AGPL）

合并工程遵循 **AGPL-3.0**，见 [LICENSE](LICENSE)。MIDUO（GPL-3.0）与 HyperPlus（AGPL-3.0）及其它第三方致谢与许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

若你收到本模块的二进制副本，有权按 AGPL 获得**对应完整源码**（本仓库即对应源码要约；网络交互部署时另须满足 AGPL 第 13 条）。再分发请保留版权与许可声明，并同样提供源码。

上游参考：
[MIDUO](https://github.com/wuchen170/MIDUO-Complete-the-plan) ·
[HyperPlus](https://github.com/213DEE/HyperPlus) ·
[HyperModifier](https://github.com/AritxOnly/HyperModifier) ·
[Deadliner](https://github.com/AritxOnly/Deadliner) ·
[HyperGlassFOLD](https://github.com/wuchen710/HyperGlassFOLD) ·
[MIUIX](https://github.com/miuix-kotlin-multiplatform/miuix) ·
[AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)

更多文档：[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) · [docs/PUBLISHING.md](docs/PUBLISHING.md) · [CONTRIBUTING.md](CONTRIBUTING.md) · [TEMPLATE.md](TEMPLATE.md)

## 隐私

模块不主动联网上传用户数据。诊断日志若开启，仅写到目标应用私有目录下的诊断文件，可随时删除。
