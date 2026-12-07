package com.aritxonly.myhypermodifier.fold

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.aritxonly.myhypermodifier.fold.subscreen.WallpaperConfig

@Composable
fun WallpaperSettingsPage() {
    val context = LocalContext.current
    var snapshot by remember {
        mutableStateOf(WallpaperConfig.ensureOuterSize(context))
    }

    SectionLabel("外屏壁纸")
    Hint("内屏完整壁纸，折叠后外屏只显示右半张")
    Card {
        SwitchRow(
            title = "图片壁纸右对齐",
            subtitle = "开启后，仅在确认外屏尺寸、系统图片居中裁切时右对齐",
            checked = snapshot.rightAlign,
            onCheckedChange = {
                WallpaperConfig.setRightAlign(context, it)
                snapshot = snapshot.copy(rightAlign = it)
            },
        )
    }

    SectionLabel("外屏画布")
    Card {
        val sizeLabel = if (snapshot.outerW > 0) {
            "${snapshot.outerW}x${snapshot.outerH}"
        } else {
            "未探测"
        }
        Text(
            text = "外屏画布 $sizeLabel",
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = "右对齐 hook 需要外屏宽高；探测取物理分辨率最小的那块屏。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        TextButton(
            onClick = {
                val probed = WallpaperConfig.probeOuterSize(context)
                if (probed[0] > 0 && probed[1] > 0) {
                    WallpaperConfig.setOuterSize(context, probed[0], probed[1])
                    snapshot = snapshot.copy(outerW = probed[0], outerH = probed[1])
                }
            },
        ) {
            Text("重新探测外屏尺寸")
        }
        Spacer(Modifier.height(4.dp))
    }

    SectionLabel("说明")
    Card {
        Text(
            text = "图片壁纸右对齐由 miwallpaper 进程 hook changeMvpMatrixCrop 实现，" +
                "请确保 LSPosed 作用域勾选 com.miui.miwallpaper。" +
                "一键裁剪外屏 *_small 文件尚未移植（需要 root 改写主题壁纸目录）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}
