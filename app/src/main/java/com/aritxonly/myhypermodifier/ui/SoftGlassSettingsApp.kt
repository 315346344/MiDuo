package com.aritxonly.myhypermodifier.ui

import android.content.Intent
import android.content.pm.PackageManager
import com.aritxonly.myhypermodifier.ModuleScopePackage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aritxonly.myhypermodifier.GestureHandlePresets
import com.aritxonly.myhypermodifier.GestureHandleRules
import com.aritxonly.myhypermodifier.GestureHandleTouchArea
import com.aritxonly.myhypermodifier.ModifierSettings
import com.aritxonly.myhypermodifier.ModifierSettingsStore
import com.aritxonly.myhypermodifier.ModuleFrameworkState
import kotlin.math.roundToInt

private enum class Page(val title: String) {
    HOME("柔光底栏"),
    DOUYIN("抖音"),
    GESTURE("手势提示线"),
    GESTURE_APPS("按应用分配"),
}

private data class LaunchableApp(
    val packageName: String,
    val label: String,
)

@Composable
fun SoftGlassSettingsApp() {
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) darkColorScheme() else lightColorScheme(),
    ) {
        SoftGlassSettingsContent(embedded = false)
    }
}

/**
 * Dock / adaptation list content for embedding inside the main Mi Duo shell
 * (right-rail layout). Skips its own status-bar chrome and activity finish row.
 */
@Composable
fun SoftGlassSettingsEmbedded(modifier: Modifier = Modifier) {
    SoftGlassSettingsContent(embedded = true, modifier = modifier)
}

@Composable
private fun SoftGlassSettingsContent(
    embedded: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(ModifierSettingsStore.load(context)) }
    var pageName by rememberSaveable { mutableStateOf(Page.HOME.name) }
    val page = Page.entries.firstOrNull { it.name == pageName } ?: Page.HOME
    val framework by ModuleFrameworkState.snapshot

    fun update(next: ModifierSettings) {
        settings = next
        ModifierSettingsStore.save(context, next)
    }

    fun navigateBack() {
        pageName = when (page) {
            Page.GESTURE_APPS -> Page.GESTURE.name
            Page.HOME -> Page.HOME.name
            else -> Page.HOME.name
        }
    }

    BackHandler(enabled = page != Page.HOME) { navigateBack() }

    // When embedded in FoldSettingsApp, the outer shell already owns verticalScroll.
    // Nesting another verticalScroll here gets infinite max height and crashes on launch.
    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (embedded) Modifier else Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
                .padding(horizontal = if (embedded) 0.dp else 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (embedded && page != Page.HOME) {
                Text(
                    text = "← ${page.title}",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { navigateBack() }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                )
            }
            when (page) {
                Page.HOME -> HomePage(
                    settings = settings,
                    connected = framework.connected && framework.apiVersion >= ModuleFrameworkState.MIN_SUPPORTED_API,
                    scope = framework.scope,
                    embedded = embedded,
                    onNavigate = { target: Page -> pageName = target.name },
                    onUpdate = { update(it) },
                )
                Page.DOUYIN -> DouyinPage(settings) { update(it) }
                Page.GESTURE -> GestureHandlePage(
                    settings = settings,
                    onUpdate = { update(it) },
                    onOpenApps = { pageName = Page.GESTURE_APPS.name },
                )
                Page.GESTURE_APPS -> GestureHandleAppsPage(settings) { update(it) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (embedded) {
        Box(modifier = modifier.fillMaxWidth()) { body() }
    } else {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars),
            ) {
                Header(
                    title = page.title,
                    onBack = if (page == Page.HOME) null else ({ navigateBack() }),
                )
                body()
            }
        }
    }
}

@Composable
private fun Header(title: String, onBack: (() -> Unit)?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF7A5AF8), Color(0xFF4B9BFF)),
                ),
            )
            .padding(horizontal = 20.dp, vertical = 22.dp),
    ) {
        Column {
            if (onBack != null) {
                Text(
                    text = "← 返回",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onBack)
                        .padding(vertical = 2.dp, horizontal = 2.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = title,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "18duo 补全计划 · 底栏细节",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun HomePage(
    settings: ModifierSettings,
    connected: Boolean,
    scope: Set<String>,
    embedded: Boolean,
    onNavigate: (Page) -> Unit,
    onUpdate: (ModifierSettings) -> Unit,
) {
    val context = LocalContext.current
    if (!connected) {
        Card {
            Text(
                text = "未连接到 LSPosed。设置可以保存，但只有连接后才会同步到目标应用；" +
                    "请在 LSPosed 中启用本模块并勾选作用域。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    Card {
        SwitchRow(
            title = "启用模块功能",
            subtitle = "总开关，关闭后所有 Hook 停止生效",
            checked = settings.moduleHooksEnabled,
            onCheckedChange = { onUpdate(settings.copy(moduleHooksEnabled = it)) },
        )
    }

    if (!embedded) {
        SectionLabel("导航")
        Card {
            NavigationRow(
                title = "返回主界面",
                subtitle = "播放页 · 旋转",
                active = false,
                inScope = true,
                onClick = { (context as? android.app.Activity)?.finish() },
            )
        }
    }

    SectionLabel("目标应用")
    Card {
        NavigationRow(
            title = "抖音",
            subtitle = if ("com.ss.android.ugc.aweme" in scope) "播放页适配" else "未授权作用域",
            active = "com.ss.android.ugc.aweme" in scope,
            inScope = "com.ss.android.ugc.aweme" in scope,
            onClick = { onNavigate(Page.DOUYIN) },
        )
    }

    SectionLabel("系统")
    Card {
        NavigationRow(
            title = "手势提示线",
            subtitle = when {
                "com.android.systemui" !in scope -> "未授权 SystemUI 作用域"
                !settings.gestureHandleEnabled -> "已关闭"
                settings.gestureHandlePreset == GestureHandlePresets.HIDE -> "全部隐藏"
                settings.gestureHandlePreset == GestureHandlePresets.SHOW -> "全部显示"
                settings.gestureHandlePreset == GestureHandlePresets.IMMERSIVE -> "全部沉浸"
                else -> "已接管底部小横条"
            },
            active = settings.gestureHandleEnabled && "com.android.systemui" in scope,
            inScope = "com.android.systemui" in scope,
            onClick = { onNavigate(Page.GESTURE) },
        )
    }

    val leftoverScope = scope.filterNot(ModuleScopePackage::isRecommendedScope)
    val leftoverLabels = leftoverScope.map(ModuleScopePackage::labelFor)
    Card {
        Text(
            text = if (leftoverScope.isEmpty()) {
                "修改设置后需要重启对应应用（或在 LSPosed 中重启作用域）才会重新注入。" +
                    "半自动旋转在右侧「旋转」页。推荐作用域仅 SystemUI + 抖音。"
            } else {
                "LSPosed 仍勾着已删除注入的应用（" +
                    leftoverLabels.take(6).joinToString("、") +
                    (if (leftoverLabels.size > 6) " 等 ${leftoverLabels.size} 个" else "") +
                    "）。模块会尽量把顶部时间栏拉回来，但仍建议取消勾选只留系统界面与抖音，然后强停这些应用或重启一次。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DouyinPage(settings: ModifierSettings, onUpdate: (ModifierSettings) -> Unit) {
    Card {
        SwitchRow(
            title = "三秒自动清屏",
            subtitle = "3 秒无触摸后临时清屏，再触摸恢复；不跨视频保持。与「连续清屏」二选一",
            checked = settings.douyinIdleAutoHideEnabled,
            onCheckedChange = { enabled ->
                onUpdate(
                    settings.copy(
                        douyinIdleAutoHideEnabled = enabled,
                        douyinPinchClearEnabled = if (enabled) false else settings.douyinPinchClearEnabled,
                    ),
                )
            },
        )
        HorizontalDivider()
        SwitchRow(
            title = "连续清屏",
            subtitle = "双指外滑进入抖音原生清屏后，上下滑到下一条仍保持清屏；双指内捏、返回或点关闭退出",
            checked = settings.douyinPinchClearEnabled,
            onCheckedChange = { enabled ->
                onUpdate(
                    settings.copy(
                        douyinPinchClearEnabled = enabled,
                        douyinIdleAutoHideEnabled = if (enabled) false else settings.douyinIdleAutoHideEnabled,
                    ),
                )
            },
        )
        HorizontalDivider()
        SwitchRow(
            title = "清屏时收起弹幕",
            subtitle = "三秒自动清屏或连续清屏打开时生效",
            checked = settings.douyinCollapseDanmakuEnabled,
            enabled = settings.douyinIdleAutoHideEnabled || settings.douyinPinchClearEnabled,
            onCheckedChange = { onUpdate(settings.copy(douyinCollapseDanmakuEnabled = it)) },
        )
        HorizontalDivider()
        SwitchRow(
            title = "视频裁切铺满",
            subtitle = "画面和屏幕同为竖屏或同为横屏时，居中裁切铺满",
            checked = settings.douyinVideoCropFillEnabled,
            onCheckedChange = { onUpdate(settings.copy(douyinVideoCropFillEnabled = it)) },
        )
        HorizontalDivider()
        SwitchRow(
            title = "隐藏系统状态栏",
            subtitle = "从顶部边缘滑下可以临时呼出",
            checked = settings.douyinHideStatusBarEnabled,
            onCheckedChange = { onUpdate(settings.copy(douyinHideStatusBarEnabled = it)) },
        )
    }
    Hint("改完后重启抖音。两模式二选一：「三秒自动清屏」临时收起、触摸即恢复；「连续清屏」打开抖音自带的清屏连播，双指外滑进清屏后上下滑保持，双指内捏退出（按抖音 41.4.0 适配，其它版本找不到入口时改为模块收起顶栏/底栏/互动层）。弹幕收起只认类名里带 Danmaku 或 Barrage 的视图，原生清屏连播时由抖音自己处理。")
}

@Composable
private fun GestureHandlePage(
    settings: ModifierSettings,
    onUpdate: (ModifierSettings) -> Unit,
    onOpenApps: () -> Unit,
) {
    Card {
        SwitchRow(
            title = "接管手势提示线",
            subtitle = "控制底部小横条的显示、动画与触摸唤醒；首次打开默认全部隐藏",
            checked = settings.gestureHandleEnabled,
            onCheckedChange = { enabled ->
                val promoteHide = enabled
                    && settings.gestureHandleAppModes.isEmpty()
                    && (settings.gestureHandlePreset == GestureHandlePresets.STOCK
                        || settings.gestureHandlePreset == GestureHandlePresets.SHOW)
                onUpdate(
                    settings.copy(
                        gestureHandleEnabled = enabled,
                        gestureHandlePreset = if (promoteHide) {
                            GestureHandlePresets.HIDE
                        } else {
                            settings.gestureHandlePreset
                        },
                    ),
                )
            },
        )
    }

    SectionLabel("应用预设")
    Card {
        PresetRow(
            label = "跟随模块推荐",
            detail = "仅对已勾选作用域与系统应用隐藏，其余沉浸",
            selected = settings.gestureHandlePreset == GestureHandlePresets.MODULE,
            enabled = settings.gestureHandleEnabled,
        ) { onUpdate(settings.copy(gestureHandlePreset = GestureHandlePresets.MODULE)) }
        HorizontalDivider()
        PresetRow(
            label = "全部显示",
            detail = "所有应用都显示系统手势条",
            selected = settings.gestureHandlePreset == GestureHandlePresets.SHOW,
            enabled = settings.gestureHandleEnabled,
        ) { onUpdate(settings.copy(gestureHandlePreset = GestureHandlePresets.SHOW)) }
        HorizontalDivider()
        PresetRow(
            label = "全部隐藏",
            detail = "所有应用都不显示手势条",
            selected = settings.gestureHandlePreset == GestureHandlePresets.HIDE,
            enabled = settings.gestureHandleEnabled,
        ) { onUpdate(settings.copy(gestureHandlePreset = GestureHandlePresets.HIDE)) }
        HorizontalDivider()
        PresetRow(
            label = "全部沉浸",
            detail = "切换应用/任务后显示 3 秒，随后淡出",
            selected = settings.gestureHandlePreset == GestureHandlePresets.IMMERSIVE,
            enabled = settings.gestureHandleEnabled,
        ) { onUpdate(settings.copy(gestureHandlePreset = GestureHandlePresets.IMMERSIVE)) }
    }

    SectionLabel("按应用单独分配")
    Card {
        NavigationRow(
            title = "选择本机应用",
            subtitle = if (settings.gestureHandleAppModes.isEmpty()) {
                "未单独分配，全部跟随上方预设"
            } else {
                "已单独分配 ${settings.gestureHandleAppModes.size} 个应用"
            },
            active = settings.gestureHandleEnabled && settings.gestureHandleAppModes.isNotEmpty(),
            inScope = true,
            onClick = onOpenApps,
        )
    }
    Hint("单独分配优先于上方预设。需勾选 LSPosed → SystemUI；改完后切一下应用即可，无变化时强停系统界面或重启。折叠外屏也会生效。")

    SectionLabel("交互")
    Card {
        SwitchRow(
            title = "触摸时保持可见",
            subtitle = "触摸底部手势区域时显示，松开 3 秒后淡出",
            checked = settings.gestureHandleTouchReveal,
            enabled = settings.gestureHandleEnabled,
            onCheckedChange = { onUpdate(settings.copy(gestureHandleTouchReveal = it)) },
        )
        HorizontalDivider()
        SwitchRow(
            title = "滑动动效",
            subtitle = "横条跟随四方向滑动并带阻尼回弹",
            checked = settings.gestureHandleSwipeMotion,
            enabled = settings.gestureHandleEnabled,
            onCheckedChange = { onUpdate(settings.copy(gestureHandleSwipeMotion = it)) },
        )
    }

    SectionLabel("底部触控带")
    Card {
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("感应高度", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${settings.gestureHandleTouchAreaDp.roundToInt()} dp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = settings.gestureHandleTouchAreaDp,
                onValueChange = {
                    onUpdate(settings.copy(gestureHandleTouchAreaDp = it))
                },
                valueRange = 0f..GestureHandleTouchArea.MAX_DP,
                enabled = settings.gestureHandleEnabled,
            )
            Text(
                text = "屏幕最底部用于唤醒横条的高度，0 dp 表示关闭触摸唤醒。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionLabel("布局")
    Card {
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("隐藏系统导航栏时的悬浮底栏抬升", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${settings.hyperGlassifyHiddenNavigationLift.roundToInt()} dp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = settings.hyperGlassifyHiddenNavigationLift,
                onValueChange = {
                    onUpdate(settings.copy(hyperGlassifyHiddenNavigationLift = it))
                },
                valueRange = 0f..48f,
            )
            Text(
                text = "手势条处于沉浸态时，避免悬浮底栏与手势条重叠。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GestureHandleAppsPage(
    settings: ModifierSettings,
    onUpdate: (ModifierSettings) -> Unit,
) {
    val context = LocalContext.current
    val apps = remember(context) { loadLaunchableApps(context) }
    var query by rememberSaveable { mutableStateOf("") }
    val overrides = settings.gestureHandleAppModes
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    val filtered = remember(apps, query) {
        val needle = query.trim()
        if (needle.isEmpty()) apps
        else apps.filter {
            it.label.contains(needle, ignoreCase = true) ||
                it.packageName.contains(needle, ignoreCase = true)
        }
    }

    fun setMode(packageName: String, mode: String?) {
        val next = settings.gestureHandleAppModes.toMutableMap()
        if (mode == null) next.remove(packageName) else next[packageName] = mode
        onUpdate(settings.copy(gestureHandleAppModes = next))
    }

    Hint("点选「显示 / 隐藏 / 沉浸」为该应用单独指定手势条；点「默认」则改回跟随全局预设。")

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = settings.gestureHandleEnabled,
        label = { Text("搜索应用名或包名") },
        placeholder = { Text("例如 微信 / com.tencent.mm") },
    )

    if (overrides.isNotEmpty()) {
        SectionLabel("已单独分配（${overrides.size}）")
        Card {
            val rows = overrides.entries.sortedBy { labels[it.key] ?: it.key }
            rows.forEachIndexed { index, (pkg, mode) ->
                if (index > 0) HorizontalDivider()
                GestureAppModeRow(
                    title = labels[pkg] ?: pkg,
                    subtitle = pkg,
                    selectedMode = mode,
                    enabled = settings.gestureHandleEnabled,
                    onSelect = { setMode(pkg, it) },
                )
            }
        }
    }

    SectionLabel("本机应用")
    Card {
        if (filtered.isEmpty()) {
            Text(
                text = if (apps.isEmpty()) "未读到可启动应用列表" else "没有匹配的应用",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            filtered.forEachIndexed { index, app ->
                if (index > 0) HorizontalDivider()
                GestureAppModeRow(
                    title = app.label,
                    subtitle = app.packageName,
                    selectedMode = overrides[app.packageName],
                    enabled = settings.gestureHandleEnabled,
                    onSelect = { setMode(app.packageName, it) },
                )
            }
        }
    }
}

@Composable
private fun GestureAppModeRow(
    title: String,
    subtitle: String,
    selectedMode: String?,
    enabled: Boolean,
    onSelect: (String?) -> Unit,
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GestureModeChip(
                label = "默认",
                selected = selectedMode == null,
                enabled = enabled,
                onClick = { onSelect(null) },
                modifier = Modifier.weight(1f),
            )
            GestureModeChip(
                label = "显示",
                selected = selectedMode == GestureHandleRules.SHOW,
                enabled = enabled,
                onClick = { onSelect(GestureHandleRules.SHOW) },
                modifier = Modifier.weight(1f),
            )
            GestureModeChip(
                label = "隐藏",
                selected = selectedMode == GestureHandleRules.HIDE,
                enabled = enabled,
                onClick = { onSelect(GestureHandleRules.HIDE) },
                modifier = Modifier.weight(1f),
            )
            GestureModeChip(
                label = "沉浸",
                selected = selectedMode == GestureHandleRules.IMMERSIVE,
                enabled = enabled,
                onClick = { onSelect(GestureHandleRules.IMMERSIVE) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun GestureModeChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

private fun loadLaunchableApps(context: android.content.Context): List<LaunchableApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val flags = PackageManager.ResolveInfoFlags.of(0L)
    return pm.queryIntentActivities(intent, flags)
        .mapNotNull { info ->
            val activity = info.activityInfo ?: return@mapNotNull null
            val packageName = activity.packageName ?: return@mapNotNull null
            val label = runCatching { activity.loadLabel(pm).toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: packageName
            LaunchableApp(packageName, label)
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

@Composable
private fun PresetRow(
    label: String,
    detail: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            modifier = Modifier
                .width(20.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant,
                ),
        ) {
            if (selected) {
                Text(
                    text = "✓",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            content = content,
        )
    }
}

@Composable
private fun NavigationRow(
    title: String,
    subtitle: String,
    active: Boolean,
    inScope: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!inScope) {
            StatusChip("未授权作用域")
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = "›",
            fontSize = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusChip(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}
