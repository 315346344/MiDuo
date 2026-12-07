# MIDUO + HyperPlus（仅小米 18 Fold）一体化模块设计

日期：2026-12-07  
状态：已确认；实现计划见 `docs/superpowers/plans/2026-12-07-mi-duo-fold18.md`  
产品形态：方案 A（单 APK 合并）+ 功能保留 C1（MIDUO 全功能）+ 实现路径「移植 HyperPlus 代码进 MIDUO」  
显示名：`Mi Duo`  
applicationId：`com.insis.miduo.fold18`

## 1. 目标

做一个**只给小米 18 Fold 使用**的 LSPosed 模块 APK：

1. 以 [wuchen170/MIDUO-Complete-the-plan](https://github.com/wuchen170/MIDUO-Complete-the-plan) 为工程模板与功能底座（柔光玻璃底栏多 App 适配 + 桌面 / 相机 / 壁纸相关能力）。
2. 合入 [213DEE/HyperPlus](https://github.com/213DEE/HyperPlus) 中用户选定的**旋转 / 分屏**能力（移植其 SystemUI 侧实现，而非只抄交互文案）。
3. 对外表现为**一个安装包、一个设置入口、一个 LSPosed 模块**。

非目标（本规格明确不做）：

- 人脸转屏
- 控制中心磁贴（可作为 P4 可选，默认不做）
- 内外屏 DPI 调节、分屏数量提到 8、过热保护等 HyperPlus 其它能力（未列入本期需求）
- 其它机型 / 其它折叠屏的兼容承诺

## 2. 已确认需求

### 2.1 旋转

| 项 | 行为 |
| --- | --- |
| 半自动 | 转动手机后右下角弹出按钮，点击后转屏；不使用摄像头 |
| 全局 / 按 App 模式 | 三态：`半自动` / `开启系统自动旋转` / `关闭系统自动旋转` |
| 不干预列表 | 名单内 App 不套用模块转屏逻辑；默认含常见游戏包名，可增删 |
| 按钮停留 | 1–60 秒可配 |

说明：按 App 覆盖未设置时跟随全局三态；「不干预列表」优先于按 App 覆盖与全局。

### 2.2 分屏

| 项 | 行为 |
| --- | --- |
| 轻折加分屏 | 轻折机身：当前应用缩为半屏，并新增一格分屏 |
| 左右偏好 | 分屏展开时，当前应用位于左半屏或右半屏（用户可选） |
| 不分屏列表 | 名单内 App 不触发轻折分屏；默认与游戏列表同源或可共用默认表，设置里分开展示 |

### 2.3 MIDUO 底座（C1）

完整保留模板能力：多 App 柔光玻璃悬浮底栏、桌面 / 相机 / 壁纸相关页与 hook、原有设置页结构（在其上扩展）。

### 2.4 机型

仅小米 18 Fold（参考公开信息：型号 `2608BPX34C`，产品代号 `lhasa`）。非此机型：旋转 / 分屏 hook 不安装；产品策略为**整体仅服务 18 Fold**（设置页与 README 写明）。默认降级策略：**折叠相关功能禁用；玻璃底栏仍按原 MIDUO 逻辑运行**（避免调试误伤）。正式对外文案统一写「仅 18 Fold」。

> 若实现时发现玻璃路径也强依赖 18 Fold 特有桌面 / 外屏实现，再改为「非 18 Fold 整模块空跑」。此条实现阶段用真机 / 属性检测验证后写死。

## 3. 架构

### 3.1 单 APK、双路径

```text
┌─────────────────────────────────────────────┐
│  模块 APK（applicationId 自有，基于 MIDUO）   │
│  设置 UI：桌面/底栏/相机/壁纸/旋转/分屏/关于   │
└─────────────────────────────────────────────┘
          │                        │
          ▼                        ▼
   各目标 App 进程            com.android.systemui
   MIDUO 玻璃底栏等           半自动转屏 + 轻折分屏
   （home/camera/wallpaper）  （移植自 HyperPlus）
```

### 3.2 进程职责

| 进程 | 职责 | 来源 |
| --- | --- | --- |
| 目标 App 列表 | 玻璃悬浮底栏 | MIDUO |
| `com.miui.home` 等 | 桌面 / 相机 / 壁纸 | MIDUO |
| `com.android.systemui` | 转屏按钮、轻折分屏、读旋转/分屏设置 | HyperPlus 移植 |
| 模块 App 进程 | 设置与偏好写入 | MIDUO 壳 + 新页 |

硬约定：

- 旋转 / 分屏 **只** 进入 SystemUI，不进入普通 App 进程。
- 玻璃底栏 **不** 修改显示方向或分屏任务栈。
- `scope.list` = MIDUO 原有作用域 ∪ `com.android.systemui`。
- SystemUI 入口最前做 18 Fold 检测：失败则不注册旋转 / 分屏 hook。

### 3.3 实现路径与许可

- 工程派生：按 MIDUO `TEMPLATE.md` 改 `applicationId`、显示名、`jni/shim.c`、`-repackageclasses`、README。
- 功能合并：从 HyperPlus 移植旋转 / 分屏相关源码与资源，适配进本模块包名与设置存储。
- **许可结果：整体按 AGPL-3.0 合规**（HyperPlus 为 AGPL-3.0；MIDUO 为 GPL-3.0，合并分发取更严的 AGPL 义务）。保留双方版权与 `THIRD_PARTY_NOTICES`，提供对应源码。

## 4. 设置信息架构

在 MIDUO 现有页基础上新增：

### 4.1 「旋转」页

- 全局模式：半自动 / 开启系统自动旋转 / 关闭系统自动旋转
- 按钮停留时长：1–60 秒
- 按应用覆盖：列表 + 每项三态
- 不干预应用：列表管理；预置游戏可恢复默认

### 4.2 「分屏」页

- 轻折加分屏：总开关
- 当前应用位置：左半屏 / 右半屏
- 不分屏应用：列表管理；预置游戏可恢复默认

### 4.3 原有页

桌面 / 底栏 / 相机 / 壁纸 / 关于：行为与 MIDUO 一致；关于页补充 HyperPlus 致谢、AGPL 说明、18 Fold only。

## 5. 数据存储

| Key 域 | 写入方 | 读取方 | 通道 |
| --- | --- | --- | --- |
| `rotation.*`（全局模式、按钮秒数、不干预集、按 App 覆盖） | 设置页 | SystemUI | LSPosed remote preferences（或与 MIDUO 底栏同构的 Java 桥 + 镜像） |
| `split.*`（轻折开关、左右、不分屏集） | 设置页 | SystemUI | 同上 |
| 底栏 / 材质等 | 现有 | 各 App | MIDUO 现有 |
| 桌面 / 相机 / 壁纸 | 现有 Prefs | 桌面等 | MIDUO `/data/local/tmp` 掩码文件通道 |

规则：

- 旋转 / 分屏 key **不得** 与底栏开关 key 同名。
- SystemUI 侧启动时 `load()` 快照；设置变更后默认 **立即通知 SystemUI 热更新**（若框架限制则退化为「下次 SystemUI 重载」并在 UI 提示）。
- 默认游戏包名表一份数据源，旋转「不干预」与分屏「不分屏」设置项分列，允许用户改成两套不同名单。

## 6. 错误处理与安全

- SystemUI / 主线程回调内：旋转与分屏逻辑必须 `try/catch`，异常写诊断日志，**不得**拖垮 SystemUI。
- 与 MIDUO 一致：宿主主线程路径失败只影响本功能。
- 半自动按钮：超时自动消失；横竖切换或进入不干预 App 时收起。
- 轻折分屏：温度 / 系统拒绝分屏时静默失败或短提示，不循环重试打爆 SystemUI。
- 与其它模块：README 写明勿与旧 HyperGlassFOLD / SoftGlassNav / 独立 HyperPlus **同时勾选同一作用域进程**。
- Root：本期所选旋转 / 分屏项以 HyperPlus 文档中「不需要 root」的能力为准；若移植代码发现某子路径必需 root，在设置项旁标注，无 root 时禁用该项而不是崩溃。

## 7. 分阶段交付与验收

| 阶段 | 交付 | 验收标准 |
| --- | --- | --- |
| P0 | 模板派生 + 包名/署名 + 18 Fold 检测桩 + 可安装启用 | 18 Fold 上模块可启用；检测 API 有明确 true/false |
| P1 | 半自动 + 全局三态 + 按钮时长 + 不干预列表 | 转动出按钮、点击转屏、时长生效、名单内不弹 |
| P2 | 按 App 覆盖三态 | 指定 App 强制开/关自动旋转；其它跟随全局 |
| P3 | 轻折分屏 + 左右 + 不分屏列表 | 轻折加格；左右偏好正确；名单内不分 |
| P4 | 设置页整合、关于/许可/第三方声明、README | 单入口可配全部；AGPL 与致谢齐全；冲突说明清楚 |

回归：每阶段结束在 18 Fold + HyperOS 4 上抽测至少 1 个玻璃底栏 App，确认旋转 / 分屏改动未导致底栏闪退。

## 8. 工程落点（实现时）

派生仓库后预期主要落点（名称以克隆后实际树为准）：

- MIDUO：`TEMPLATE.md` 五处改名；`scope.list`；设置 `SettingsActivity` / 导航增加旋转、分屏页
- 新增：`runtime` 或平行包下的 `rotation/`、`split/`（SystemUI 入口注册）
- 移植：HyperPlus 中与半自动转屏、轻折分屏、名单、按钮 UI 相关的类与资源
- 文档：`README`、`CHANGELOG`、`THIRD_PARTY_NOTICES`、`LICENSE`（AGPL）
- 合规：分发 APK 时提供完整对应源码（含 jni 与移植代码）

不在 P0–P3 做：无关重构、替换玻璃渲染引擎、扩充新 App 底栏适配（除非回归需要）。

## 9. 风险

| 风险 | 缓解 |
| --- | --- |
| HyperOS / SystemUI 版本差异导致 hook 失效 | 锁 18 Fold + 记录验证过的系统版本；失败降级 |
| AGPL 义务被忽略 | P4 清单强制 LICENSE / 源码 / 致谢 |
| 双来源设置双通道搞乱 | 旋转分屏独立 key 域；禁止复用底栏 store 字段 |
| 与独立 HyperPlus 双开 | README + 关于页警告 |
| `libhgshim.so` / 包名漏改 | 严格按 MIDUO TEMPLATE 与 jni README 改完重编 |

## 10. 开放实现细节（不阻塞规格，实现计划里写死）

- 18 Fold 检测用哪些 `Build` / `getprop` 字段（`lhasa` / `2608BPX34C` 等）以 HyperPlus 现有检测为准，移植时对齐。
- 半自动「转动」阈值阈值（角度阈值、防抖）沿用 HyperPlus，不重新发明。
- 「轻折」手势阈值沿用 HyperPlus，不在规格中另定数值。

---

## 决策摘要

| 决策 | 选择 |
| --- | --- |
| 产品形态 | A：单模块合并 |
| MIDUO 功能 | C1：全留 |
| 旋转模式 | 半自动 + 开/关系统自动旋转（无人脸） |
| 分屏 | 轻折加分屏 + 左右 + 不分屏名单 |
| 机型 | 仅小米 18 Fold |
| 技术路线 | 移植 HyperPlus 代码进 MIDUO 模板 |
| 许可 | 合并后按 AGPL-3.0 合规 |
| 显示名 | Mi Duo |
| applicationId | `com.insis.miduo.fold18` |
