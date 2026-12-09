# 更新日志

版本号对应 `app/build.gradle.kts` 里的 `versionName` / `versionCode`。

Mi Duo 从 **0.1.0-miduo** 起作为独立产品线记录。以下 1.1.x 条目保留自 MIDUO 模板上游历史，便于对照玻璃底栏演进。

## 0.1.51-miduo (52)

- 裁切铺满：横屏 letterbox 加 18% 裁切上限，超限保持原生上下留边；竖屏不变。仅四周全缺不走此限幅。

## 0.1.50-miduo (51)

- 「仅裁切四周全缺」重做：独立 hooks，从裁切铺满原样复制 cover/scale/blur 路径，仅四周黑边视频生效。

## 0.1.49-miduo (50)

- 移除「视频位置优化」。
- 「仅裁切四周全缺」改为复用裁切铺满同一套 cover 逻辑，仅在四周黑边时生效；与裁切铺满二选一。

## 0.1.48-miduo (49)

- 新增「仅裁切四周全缺」：只处理四周黑边（槽内 cover + 双轴不足时 min 放大到贴边），其它比例保持原生；与裁切铺满、位置优化三选一。

## 0.1.47-miduo (48)

- 「视频位置优化」：四周黑边先等比例放大到贴边并归类；竖屏槽左对齐、空出右边（与裁切铺满互斥）。

## 0.1.46-miduo (47)

- 抖音设置新增「视频位置优化」（与「视频裁切铺满」互斥）；具体效果待接入。

## 0.1.45-miduo (46)

- 修复切视频短暂错位：不再向上关闭 ViewPager/列表的 clip；回收时重置 TextureView/SurfaceView scale，避免邻页放大层渗入。

## 0.1.44-miduo (45)

- Live/动图：钉住 TextureView/SurfaceView 的 cover scale；媒体铺满后隐藏全屏模糊底图，避免不透明烘焙模糊层盖住裁切结果。

## 0.1.43-miduo (44)

- Live 图按最窄媒体槽（SurfaceView≈892）放大全屏图并钉住 scale，避免按 TextureView 963 放大后两侧仍留模糊带。

## 0.1.42-miduo (43)

- Live 图灯箱：跟踪普通 TextureView/SurfaceView；按媒体槽位放大全屏 ImageView，裁掉两侧烘焙模糊边。

## 0.1.41-miduo (42)

- 修复 LivePhoto/详情页两侧模糊延伸：窄 TextureView 在 `setScaleX/Y` 后仍强制 cover `setTransform`，不再让抖音 fit 矩阵透出背后模糊条。

## 0.1.40-miduo (41)

- 「视频裁切铺满」覆盖图片/动图预览：强制 ImageView center-crop，视图小于窗口时再 scale 铺满（详情页四周灰边）。

## 0.1.39-miduo (40)

- 补裁「TextureView 已铺满、黑边在 fit 矩阵里」的片子（详情页/动图等）：钩住 `setTransform` 改成 cover；尺寸变化或 buffer 到位后重算，避免只修旧 scale。

## 0.1.38-miduo (39)

- 优化「视频裁切铺满」闪烁/卡顿：布局时算一次 scale 并缓存；每帧只在抖音把 scale 打回时再修；父布局黑边场景不再每帧 `setTransform` 抢矩阵。

## 0.1.37-miduo (38)

- 适配抖音 41.5.0「视频裁切铺满」：纹理工厂改为 `X.11D1`（仍兼容 41.4.0/`X.0Esm`）；工厂找不到时仍安装 KeepSurface 跟踪，避免整段裁切钩子装不上。

## 0.1.36-miduo (37)

- 「视频裁切铺满」增加 `MiDuo-Crop` 诊断日志（登记/跳过/铺满原因），KeepSurface 构造即跟踪，布局变化也重试缩放，方便 adb logcat 定位。

## 0.1.35-miduo (36)

- 修复「视频裁切铺满」在折叠宽屏上无效：抖音把 TextureView 收成 9:16、黑边在父布局，改用相对窗口 `setScaleX/Y` 铺满（并关闭父级 clip），不再只靠 `setTransform`。

## 0.1.34-miduo (35)

- 「视频裁切铺满」改为始终居中裁切铺满，竖屏看横屏片也会裁掉左右黑边（此前故意跳过导致看起来像未生效）。

## 0.1.33-miduo (34)

- 修复「视频裁切铺满」在 41.4.0 上常不生效：回收复用的播放器也会登记 TextureView；用 `setDefaultBufferSize` 记录真实分辨率；去掉过严的 MainActivity 上下文限制。竖屏看横屏片仍不裁切。

## 0.1.32-miduo (33)

- 抖音新增「隐藏系统状态栏（清屏）」：只在原生清屏 / 模块清屏时隐藏状态栏，正常界面仍显示；可与全程隐藏并存（全程隐藏优先）。

## 0.1.31-miduo (32)

- 移除「手势提示线」全部功能（设置页、SystemUI 绘制/触摸钩子、按应用分配与相关偏好）。系统本身即可关闭手势条，模块不再接管。
- LSPosed 的 SystemUI 作用域仍保留给折叠旋转；抖音功能不变。

## 0.1.30-miduo (31)

- 按抖音 41.4.0 重定位「视频裁切铺满」纹理工厂（`X.0Esm`，仍兼容 40.7.0 的 `X.0GO1`）。
- 原生底栏触摸拦截改钩稳定类名 `MainBottomTabContainer` + `BottomTab` 基类（不再依赖已失效的 `X.0gnN`），失败时不影响其它导航钩子。

## 0.1.29-miduo (30)

- 连续清屏改走抖音自带的「清屏连播」（方案 1，按抖音 41.4.0 适配）：放开 `X.06L5` 列表白名单，实验未开时在进/出清屏（`PinchComponent.handleStableViewEvent`）补调 `updatePinchContinuousPlay`；翻页、退出全由抖音处理，模块不再遍历藏层。
- 其它抖音版本找不到入口时自动退回 0.1.25 的藏层逻辑。回档：`v0.1.28-miduo` / tag `rollback-continuous-clear-0.1.25`。

## 0.1.28-miduo (29)

- 连续清屏逻辑纯回退到 0.1.25（去掉 0.1.26 注入与 0.1.27 早藏）。
- 方案 1 仅调研未接入：锚点见抖柚 `FeedKeepCleanModeHooker` / `PinchViewModel`。

## 0.1.27-miduo (28)

- 曾叠加方案 2 早藏（已由 0.1.28 撤回）。
- 方案 1 调研备忘：抖柚拦截 `PinchViewModel.dismissWindow` 与滑动退出事件。

## 0.1.26-miduo (27)

- 连续清屏曾试「页到位后注入原生清屏」（体验时机不稳，已弃用）。回档：`v0.1.25-miduo` / tag `rollback-continuous-clear-0.1.25`。

## 0.1.25-miduo (26)

- 手势提示线：首次打开默认「全部隐藏」；折叠外屏也会隐藏；修复总开关曾跳过安装导致永不生效。

## 0.1.24-miduo (25)

- 手势提示线增加「选择本机应用」按应用单独分配显示/隐藏/沉浸，优先于全局预设。

## 0.1.23-miduo (24)

- 连续清屏滑到下一条时不再整页盲藏；只藏已知互动层，并每帧释放误藏的原生清屏控件（进度/暂停/倍速等）。

## 0.1.22-miduo (23)

- 连续清屏不再误藏原生清屏保留的进度条、暂停、倍速、关闭等控件；只收互动层与顶栏底栏。

## 0.1.21-miduo (22)

- 连续清屏跨视频时继续隐藏顶栏（热点/推荐）与底栏（首页/朋友），对齐原生清屏观感。

## 0.1.20-miduo (21)

- 「三秒自动清屏」改回临时清屏：触摸即恢复，不跨视频保持。
- 「连续清屏」与三秒二选一；识别到双指外滑即锁定（不再因找不到画面而丢掉），并加强页内遮罩隐藏。

## 0.1.19-miduo (20)

- 删除原「三秒清屏」全收起逻辑；改为「三秒自动清屏」= 无触摸 3 秒后自动进入连续清屏。
- 「三秒自动清屏」与「连续清屏」二选一；退出均为双指内捏。

## 0.1.18-miduo (19)

- 修复连续清屏失效：触摸改为在抖音处理前识别双指外滑，并在滑动中达到阈值即锁定，避免原生清屏 CANCEL 掉手势。

## 0.1.17-miduo (18)

- 连续清屏改为贴近原生：只收页内互动层，保留顶栏、底栏和进度条。

## 0.1.16-miduo (17)

- 加强遗留作用域状态栏恢复：持续拦截全屏/沉浸标志与 InsetsController.hide，并松开 HyperOS immersive stub。
- 设置页右侧轨道选中态改为图标/文字换色，不再使用黑圆底。

## 0.1.15-miduo (16)

- 抖音「连续清屏」：双指外滑进入后切换视频仍保持清屏，双指内捏退出；由设置项开关控制。
- 修复遗留作用域里部分 App 顶部状态栏/时钟被旧逻辑藏掉的问题；推荐作用域只留系统界面与抖音。
- 移除 `native_init.list` 桌面 shim 入口，清理过期底栏相关偏好。

## 0.1.0-miduo (1)

- 产品改名 **Mi Duo**，`applicationId` `com.insis.miduo.fold18`；整体许可改为 **AGPL-3.0**（合并 HyperPlus 后合规）。
- 保留 MIDUO / HyperModifier / Deadliner 柔光玻璃底栏与相关能力；设置主页整合「底栏 / 旋转 / 分屏 / 关于」。
- 移植 HyperPlus：**半自动旋转**（无人脸）、**轻折分屏**；仅小米 18 Fold（`DeviceGate.isXiaomi18Fold`）在 SystemUI 安装 hook。
- 旋转 / 分屏设置：全局模式、提示秒数、不干预名单、按 App 覆盖；分屏阈值、左右位置、不分屏名单；偏好经 `modifier_settings` + LSPosed remote prefs。
- 文档：README 冲突警告（勿与独立 HyperPlus / SoftGlassNav / HyperGlassFOLD 同作用域双开）、关于页版本/门控/致谢、`THIRD_PARTY_NOTICES` 更新。
- **已知发版阻塞：** `jni/shim.c` 针串已改为新包名，但若未用 NDK 重编，预置 `libhgshim.so` 仍可能含旧 `duo18.plan`，桌面玻璃可能静默失效。

## 1.1.5 (28)

- 抖音：底栏改为「5 秒无触摸自动收起、任意触摸立即回来」，替换原来的滚动方向隐藏（视频流持续滚动时不再每划一下闪一次）。**该改动已通过编译，尚未在真机上验证。**
- 工程整理为可发布到 GitHub 的仓库：补齐 CI、Issue / PR 模板、第三方许可文本、native 源码与文档。

## 1.1.4 (27)

- 修复小红书启动即闪退（`VerifyError`）。
  - 根因：R8 把 5595 个混淆类放进了根包，类名如 `a` / `a0` / `k`；模块 dex 注入宿主后由宿主的 ClassLoader 链「父优先」解析，命中的是小红书自己的同名类，于是 `catch (AbortFlowException)` 的 handler 类型不再可赋值给 Throwable，ART 17 直接拒绝整个类。
  - 修法：加 `-repackageclasses 'duo18.plan.o'`，把所有混淆类搬进宿主不可能存在的独立包；同时保留 `-dontoptimize`。构建后 dex 中根包类数量为 0。
- 副作用：APK 从 4.14 MB 增至约 5.7 MB（换取类名不冲突）。

## 1.1.3 (26)

- 尝试通过关闭 R8 优化阶段（`-dontoptimize`）修复 `VerifyError`；验证了「非法 catch 不是优化产生」，为 1.1.4 定位到真正的类名冲突铺路。

## 1.1.2 (25)

- 修复「隐藏桌面图标」开关失效：主 Activity 之前同时带 `LAUNCHER` 和 `MODULE_SETTINGS`，绕过了别名组件；删除 `LAUNCHER` 后由 `.fold.Launcher` 独占控制。
- 给主线程绘制回调、滚动采样、attach 重试、触摸、生命周期回调加异常兜底，并限制内容铺底的全树扫描深度（12 层）。
- 新增 `ExtraCrashLog`：把未捕获异常与被兜住的异常写到目标应用私有目录的 `duo18-diag.txt`。

## 1.1.1 (24)

- 移除「底栏」页里通往原版 Compose 细节页的入口；该 Activity 仍保留但不再导出、无法从界面进入。
- `libhgshim.so` 增加 `is_desktop_process()`：只有 `com.miui.home` 才继续加载桌面玻璃载荷，避免 scope 扩到 15 个包后每个应用都 dlopen 一遍。

## 1.1.0 (23)

- 设置界面改为以 HyperGlassFOLD 为主体：5 个标签（桌面 / 底栏 / 相机 / 壁纸 / 关于），柔光底栏变成其中的「底栏」子页。
- 补齐 11 个应用的独立开关。
- 修复 `ModuleSettings.load()` 从未读取这 15 个新 key 的问题——此前界面上的开关是死代码。
