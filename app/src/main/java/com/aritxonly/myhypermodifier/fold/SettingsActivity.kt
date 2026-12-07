package com.aritxonly.myhypermodifier.fold

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.aritxonly.myhypermodifier.SettingsActivity as DockDetailSettingsActivity
import com.aritxonly.myhypermodifier.fold18.DeviceGate
import com.aritxonly.myhypermodifier.fold.update.GithubReleaseUpdater
import com.aritxonly.myhypermodifier.fold.update.UpdateInstaller
import java.io.File

private enum class FoldPage(val title: String) {
    HOME("Mi Duo"),
    DESKTOP("桌面"),
    CAMERA("相机"),
    WALLPAPER("壁纸"),
    ROTATION("旋转"),
    SPLIT("分屏"),
    ABOUT("关于"),
}

/**
 * Primary module settings entry (LSPosed gear / optional launcher alias).
 * Hosts「旋转」「分屏」and entries for dock detail / placeholders matching the MIDUO nav shape.
 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val darkMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkMode
            isAppearanceLightNavigationBars = !darkMode
        }
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                FoldSettingsApp()
            }
        }
    }
}

@Composable
private fun FoldSettingsApp() {
    var pageName by rememberSaveable { mutableStateOf(FoldPage.HOME.name) }
    val page = FoldPage.entries.firstOrNull { it.name == pageName } ?: FoldPage.HOME
    val context = LocalContext.current
    var updateStatus by remember { mutableStateOf<GithubReleaseUpdater.Status>(GithubReleaseUpdater.Status.Idle) }
    var pendingApk by remember { mutableStateOf<File?>(null) }

    fun runUpdateCheck(force: Boolean) {
        GithubReleaseUpdater.checkAsync(context, force) { status ->
            updateStatus = status
            if (status is GithubReleaseUpdater.Status.ReadyToInstall) {
                pendingApk = status.file
            }
        }
    }

    LaunchedEffect(Unit) {
        runUpdateCheck(force = false)
    }

    BackHandler(enabled = page != FoldPage.HOME) { pageName = FoldPage.HOME.name }

    // Shared scroll host: reset to top on every page change (otherwise entering a
    // shorter/taller secondary page keeps the previous offset and lands at the bottom).
    val scrollState = rememberScrollState()
    LaunchedEffect(pageName) {
        scrollState.scrollTo(0)
    }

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
                onBack = if (page == FoldPage.HOME) null else ({ pageName = FoldPage.HOME.name }),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (page) {
                    FoldPage.HOME -> HomePage(
                        updateStatus = updateStatus,
                        pendingApk = pendingApk,
                        onCheckUpdate = { runUpdateCheck(force = true) },
                        onOpenDesktop = { pageName = FoldPage.DESKTOP.name },
                        onOpenCamera = { pageName = FoldPage.CAMERA.name },
                        onOpenWallpaper = { pageName = FoldPage.WALLPAPER.name },
                        onOpenRotation = { pageName = FoldPage.ROTATION.name },
                        onOpenSplit = { pageName = FoldPage.SPLIT.name },
                        onOpenAbout = { pageName = FoldPage.ABOUT.name },
                        onOpenDockDetail = {
                            context.startActivity(
                                Intent(context, DockDetailSettingsActivity::class.java),
                            )
                        },
                    )
                    FoldPage.DESKTOP -> DesktopSettingsPage()
                    FoldPage.CAMERA -> CameraSettingsPage()
                    FoldPage.WALLPAPER -> WallpaperSettingsPage()
                    FoldPage.ROTATION -> RotationSettingsPage()
                    FoldPage.SPLIT -> SplitSettingsPage()
                    FoldPage.ABOUT -> AboutPage(
                        updateStatus = updateStatus,
                        pendingApk = pendingApk,
                        onCheckUpdate = { runUpdateCheck(force = true) },
                    )
                }
                Spacer(Modifier.height(24.dp))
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
                    listOf(ComposeColor(0xFF1F6FEB), ComposeColor(0xFF58A6FF)),
                ),
            )
            .padding(horizontal = 20.dp, vertical = 22.dp),
    ) {
        Column {
            if (onBack != null) {
                Text(
                    text = "← 返回",
                    color = ComposeColor.White.copy(alpha = 0.9f),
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
                color = ComposeColor.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "桌面 · 底栏 · 相机 · 壁纸 · 旋转 · 分屏",
                color = ComposeColor.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun HomePage(
    updateStatus: GithubReleaseUpdater.Status,
    pendingApk: File?,
    onCheckUpdate: () -> Unit,
    onOpenDesktop: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenWallpaper: () -> Unit,
    onOpenRotation: () -> Unit,
    onOpenSplit: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDockDetail: () -> Unit,
) {
    SectionLabel("功能")
    Card {
        NavRow(
            title = "桌面",
            subtitle = "柔光玻璃图标 / MAML / 小组件",
            onClick = onOpenDesktop,
        )
        HorizontalDivider()
        NavRow(
            title = "底栏",
            subtitle = "柔光玻璃底栏细节设置",
            onClick = onOpenDockDetail,
        )
        HorizontalDivider()
        NavRow(
            title = "相机",
            subtitle = "外屏视频替换取景",
            onClick = onOpenCamera,
        )
        HorizontalDivider()
        NavRow(
            title = "壁纸",
            subtitle = "图片壁纸右对齐",
            onClick = onOpenWallpaper,
        )
        HorizontalDivider()
        NavRow(
            title = "旋转",
            subtitle = "半自动 / 系统自动旋转 / 不干预名单",
            onClick = onOpenRotation,
        )
        HorizontalDivider()
        NavRow(
            title = "分屏",
            subtitle = "轻折分屏 / 应用位置 / 不分屏名单",
            onClick = onOpenSplit,
        )
    }

    SectionLabel("其他")
    Card {
        DesktopIconRow()
        HorizontalDivider()
        UpdateCheckRow(
            status = updateStatus,
            pendingApk = pendingApk,
            onCheckUpdate = onCheckUpdate,
        )
        HorizontalDivider()
        NavRow(
            title = "关于",
            subtitle = "版本与说明",
            onClick = onOpenAbout,
        )
    }
}

@Composable
private fun UpdateCheckRow(
    status: GithubReleaseUpdater.Status,
    pendingApk: File?,
    onCheckUpdate: () -> Unit,
) {
    val context = LocalContext.current
    val subtitle = when (status) {
        is GithubReleaseUpdater.Status.Idle -> "绑定 ${GithubReleaseUpdater.repoSlug()}"
        is GithubReleaseUpdater.Status.Checking -> "正在检查…"
        is GithubReleaseUpdater.Status.UpToDate -> "已是最新"
        is GithubReleaseUpdater.Status.Downloading -> "静默下载中 ${status.progress}%"
        is GithubReleaseUpdater.Status.ReadyToInstall -> "已下载 ${status.tag}，点此安装"
        is GithubReleaseUpdater.Status.Message -> status.text
        is GithubReleaseUpdater.Status.Error -> status.text
    }
    NavRow(
        title = "检查更新",
        subtitle = subtitle,
        onClick = {
            val ready = status as? GithubReleaseUpdater.Status.ReadyToInstall
            val file = ready?.file ?: pendingApk
            if (file != null && file.exists()) {
                if (!UpdateInstaller.canInstallPackages(context)) {
                    UpdateInstaller.openUnknownSourcesSettings(context)
                } else {
                    UpdateInstaller.installApk(context, file)
                }
            } else {
                onCheckUpdate()
            }
        },
    )
}

@Composable
private fun DesktopIconRow() {
    val context = LocalContext.current
    val launcher = remember {
        ComponentName(context, "com.aritxonly.myhypermodifier.fold.Launcher")
    }
    fun readEnabled(): Boolean {
        return try {
            val state = context.packageManager.getComponentEnabledSetting(launcher)
            when (state) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                else -> true // manifest default is enabled=true
            }
        } catch (_: Throwable) {
            true
        }
    }
    var enabled by remember { mutableStateOf(readEnabled()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("显示桌面图标", style = MaterialTheme.typography.titleMedium)
            Text(
                "关闭后桌面找不到 Mi Duo，仍可从 LSPosed 齿轮进入",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = { next ->
                val newState = if (next) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                runCatching {
                    context.packageManager.setComponentEnabledSetting(
                        launcher,
                        newState,
                        PackageManager.DONT_KILL_APP,
                    )
                    enabled = next
                }
            },
        )
    }
}

@Composable
private fun AboutPage(
    updateStatus: GithubReleaseUpdater.Status,
    pendingApk: File?,
    onCheckUpdate: () -> Unit,
) {
    val context = LocalContext.current
    val packageInfo = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }.getOrNull()
    val versionName = packageInfo?.versionName ?: "—"
    val versionCode = packageInfo?.longVersionCode?.toString() ?: "—"
    val gatePass = DeviceGate.isXiaomi18Fold()
    val gateLabel = if (gatePass) "通过（小米 18 Fold）" else "未通过（非 18 Fold）"
    val modelHint = listOfNotNull(
        Build.MODEL?.takeIf { it.isNotBlank() }?.let { "MODEL=$it" },
        Build.DEVICE?.takeIf { it.isNotBlank() }?.let { "DEVICE=$it" },
        Build.PRODUCT?.takeIf { it.isNotBlank() }?.let { "PRODUCT=$it" },
    ).joinToString(" · ").ifBlank { "—" }

    SectionLabel("版本")
    Card {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mi Duo", style = MaterialTheme.typography.titleMedium)
            Text(
                "versionName $versionName  ·  versionCode $versionCode",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "applicationId com.insis.miduo.fold18",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "更新源 github.com/${GithubReleaseUpdater.repoSlug()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "面向小米 18 Fold：柔光玻璃底栏 + 半自动旋转 + 轻折分屏。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionLabel("更新")
    Card {
        UpdateCheckRow(
            status = updateStatus,
            pendingApk = pendingApk,
            onCheckUpdate = onCheckUpdate,
        )
    }

    SectionLabel("设备门控")
    Card {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "isXiaomi18Fold：$gateLabel",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                modelHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "旋转 / 分屏仅在门控通过后于 SystemUI 安装；玻璃底栏不受此门控禁用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionLabel("致谢与许可")
    Card {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "MIDUO（GPL-3.0）· HyperPlus（AGPL-3.0，旋转/分屏移植）· HyperModifier（GPL-3.0）· Deadliner（MIT）",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "合并工程按 AGPL-3.0 分发；详情见仓库 LICENSE 与 THIRD_PARTY_NOTICES.md。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "勿与独立 HyperPlus / SoftGlassNav / HyperGlassFOLD 在同一作用域同时启用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "›",
            fontSize = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}
