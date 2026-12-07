package com.aritxonly.myhypermodifier.fold

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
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
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

private enum class FoldPage(val title: String) {
    HOME("Mi Duo"),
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

    BackHandler(enabled = page != FoldPage.HOME) { pageName = FoldPage.HOME.name }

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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (page) {
                    FoldPage.HOME -> HomePage(
                        onOpenRotation = { pageName = FoldPage.ROTATION.name },
                        onOpenSplit = { pageName = FoldPage.SPLIT.name },
                        onOpenAbout = { pageName = FoldPage.ABOUT.name },
                        onOpenDockDetail = {
                            context.startActivity(
                                Intent(context, DockDetailSettingsActivity::class.java),
                            )
                        },
                    )
                    FoldPage.ROTATION -> RotationSettingsPage()
                    FoldPage.SPLIT -> SplitSettingsPage()
                    FoldPage.ABOUT -> AboutPage()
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
    onOpenRotation: () -> Unit,
    onOpenSplit: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDockDetail: () -> Unit,
) {
    SectionLabel("功能")
    Card {
        NavRow(
            title = "桌面",
            subtitle = "玻璃图标（后续接入）",
            onClick = { /* placeholder until fold glass pages are restored */ },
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
            subtitle = "外屏视频（后续接入）",
            onClick = { },
        )
        HorizontalDivider()
        NavRow(
            title = "壁纸",
            subtitle = "壁纸对齐（后续接入）",
            onClick = { },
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
        NavRow(
            title = "关于",
            subtitle = "版本与说明",
            onClick = onOpenAbout,
        )
    }
}

@Composable
private fun AboutPage() {
    Card {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mi Duo", style = MaterialTheme.typography.titleMedium)
            Text(
                "面向小米 18 Fold 的 LSPosed 模块：柔光玻璃底栏 + 半自动旋转 + 轻折分屏。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "旋转 / 分屏偏好写入 modifier_settings（rotation.* / split.*），并镜像到 LSPosed remote prefs。",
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
