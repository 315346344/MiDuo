package com.aritxonly.myhypermodifier.ui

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
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import com.aritxonly.myhypermodifier.ModifierSettings
import com.aritxonly.myhypermodifier.ModifierSettingsStore
import com.aritxonly.myhypermodifier.ModuleFrameworkState

private enum class Page(val title: String) {
    HOME("柔光底栏"),
    DOUYIN("抖音"),
}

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
        pageName = Page.HOME.name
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

    val leftoverScope = scope.filterNot(ModuleScopePackage::isRecommendedScope)
    val leftoverLabels = leftoverScope.map(ModuleScopePackage::labelFor)
    Card {
        Text(
            text = if (leftoverScope.isEmpty()) {
                "修改设置后需要重启对应应用（或在 LSPosed 中重启作用域）才会重新注入。" +
                    "半自动旋转在右侧「旋转」页。推荐作用域：SystemUI（折叠旋转）+ 抖音。"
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
            subtitle = "视频/图片/动图居中裁切铺满，去掉四周留边。与另两项视频显示三选一",
            checked = settings.douyinVideoCropFillEnabled,
            onCheckedChange = { enabled ->
                onUpdate(
                    settings.copy(
                        douyinVideoCropFillEnabled = enabled,
                        douyinVideoPositionOptimizeEnabled =
                            if (enabled) false else settings.douyinVideoPositionOptimizeEnabled,
                        douyinVideoFourSideCropEnabled =
                            if (enabled) false else settings.douyinVideoFourSideCropEnabled,
                    ),
                )
            },
        )
        HorizontalDivider()
        SwitchRow(
            title = "视频位置优化",
            subtitle = "竖屏左右留边改为左对齐；四周黑边先放大到贴边再按竖/横处理。与另两项视频显示三选一",
            checked = settings.douyinVideoPositionOptimizeEnabled,
            onCheckedChange = { enabled ->
                onUpdate(
                    settings.copy(
                        douyinVideoPositionOptimizeEnabled = enabled,
                        douyinVideoCropFillEnabled =
                            if (enabled) false else settings.douyinVideoCropFillEnabled,
                        douyinVideoFourSideCropEnabled =
                            if (enabled) false else settings.douyinVideoFourSideCropEnabled,
                    ),
                )
            },
        )
        HorizontalDivider()
        SwitchRow(
            title = "仅裁切四周全缺",
            subtitle = "只处理四周都有黑边：槽内 cover 铺满，双轴都小于屏幕再等比放大到贴边；其它比例保持原生。与另两项三选一",
            checked = settings.douyinVideoFourSideCropEnabled,
            onCheckedChange = { enabled ->
                onUpdate(
                    settings.copy(
                        douyinVideoFourSideCropEnabled = enabled,
                        douyinVideoCropFillEnabled =
                            if (enabled) false else settings.douyinVideoCropFillEnabled,
                        douyinVideoPositionOptimizeEnabled =
                            if (enabled) false else settings.douyinVideoPositionOptimizeEnabled,
                    ),
                )
            },
        )
        HorizontalDivider()
        SwitchRow(
            title = "隐藏系统状态栏",
            subtitle = "全程隐藏；从顶部边缘滑下可以临时呼出",
            checked = settings.douyinHideStatusBarEnabled,
            onCheckedChange = { onUpdate(settings.copy(douyinHideStatusBarEnabled = it)) },
        )
        HorizontalDivider()
        SwitchRow(
            title = "隐藏系统状态栏（清屏）",
            subtitle = "仅在清屏模式隐藏，正常播放界面显示状态栏",
            checked = settings.douyinHideStatusBarOnClearEnabled,
            onCheckedChange = { onUpdate(settings.copy(douyinHideStatusBarOnClearEnabled = it)) },
        )
    }
    Hint("改完后重启抖音。「三秒自动清屏」与「连续清屏」二选一；「视频裁切铺满」「视频位置优化」「仅裁切四周全缺」三选一。弹幕收起只认类名里带 Danmaku 或 Barrage 的视图，原生清屏连播时由抖音自己处理。")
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
