package com.aritxonly.myhypermodifier.fold

import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.aritxonly.myhypermodifier.fold18.DeviceGate
import com.aritxonly.myhypermodifier.fold.update.GithubReleaseUpdater
import com.aritxonly.myhypermodifier.fold.update.UpdateInstaller
import com.aritxonly.myhypermodifier.ui.SoftGlassSettingsEmbedded
import java.io.File

private enum class FoldPage(
    val title: String,
    val railLabel: String,
    val glyph: String,
) {
    DOCK("DUO 适配列表", "底栏", "▦"),
    DESKTOP("桌面", "桌面", "▣"),
    CAMERA("相机", "相机", "◎"),
    WALLPAPER("壁纸", "壁纸", "◫"),
    ROTATION("旋转", "旋转", "↻"),
    SPLIT("分屏", "分屏", "⧉"),
    ABOUT("关于", "关于", "ⓘ"),
}

private val DuoAccent = ComposeColor(0xFF5B8FF9)
private val DuoBgLight = ComposeColor(0xFFF3F5F9)
private val DuoBgDark = ComposeColor(0xFF121418)
private val DuoRailStroke = ComposeColor(0xFFD5DBE6)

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
    var pageName by rememberSaveable { mutableStateOf(FoldPage.DOCK.name) }
    val page = FoldPage.entries.firstOrNull { it.name == pageName } ?: FoldPage.DOCK
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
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

    val scrollState = rememberScrollState()
    LaunchedEffect(pageName) {
        scrollState.scrollTo(0)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = if (dark) DuoBgDark else DuoBgLight,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(scrollState)
                    .padding(end = 10.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = page.title,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                when (page) {
                    FoldPage.DOCK -> SoftGlassSettingsEmbedded()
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
            RightRail(
                selected = page,
                onSelect = { pageName = it.name },
            )
        }
    }
}

@Composable
private fun RightRail(
    selected: FoldPage,
    onSelect: (FoldPage) -> Unit,
) {
    val dark = isSystemInDarkTheme()
    Surface(
        modifier = Modifier
            .width(64.dp)
            .fillMaxHeight()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(28.dp),
        color = if (dark) ComposeColor(0xFF1C1F26) else ComposeColor.White,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = 1.dp,
                    color = if (dark) ComposeColor(0xFF2A303A) else DuoRailStroke,
                    shape = RoundedCornerShape(28.dp),
                )
                .padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            FoldPage.entries.forEach { item ->
                val active = item == selected
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelect(item) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) DuoAccent.copy(alpha = 0.16f)
                                else ComposeColor.Transparent,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.glyph,
                            fontSize = 14.sp,
                            color = if (active) DuoAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.railLabel,
                        fontSize = 10.sp,
                        color = if (active) DuoAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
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

    SectionLabel("桌面图标")
    Card {
        DesktopIconRow()
    }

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
    val dark = isSystemInDarkTheme()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = if (dark) ComposeColor(0xFF1C1F26) else ComposeColor.White,
        tonalElevation = 0.dp,
        shadowElevation = 1.dp,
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
