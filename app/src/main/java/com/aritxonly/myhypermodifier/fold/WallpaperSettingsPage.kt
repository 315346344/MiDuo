package com.aritxonly.myhypermodifier.fold

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.aritxonly.myhypermodifier.fold.subscreen.ConfigPrefsBridge
import com.aritxonly.myhypermodifier.fold.subscreen.WallpaperConfig
import com.aritxonly.myhypermodifier.fold.subscreen.WallpaperCrop

@Composable
fun WallpaperSettingsPage() {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var snapshot by remember {
        mutableStateOf(WallpaperConfig.ensureOuterSize(context))
    }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var progress by remember { mutableFloatStateOf(0f) }

    fun runCropJob(restore: Boolean) {
        if (busy) return
        busy = true
        status = if (restore) "正在恢复…" else "正在裁剪…"
        progress = 0f
        val prefs = WallpaperConfig.preferences(context)
        Thread {
            val callback = object : WallpaperCrop.Callback {
                override fun onStatus(message: String) {
                    mainHandler.post { status = message }
                }

                override fun onProgress(percent: Int) {
                    mainHandler.post {
                        progress = (percent.coerceIn(0, 100)) / 100f
                    }
                }

                override fun onFinished(success: Boolean, message: String) {
                    mainHandler.post {
                        busy = false
                        status = message
                        progress = if (success) 1f else progress
                        snapshot = WallpaperConfig.load(context)
                        ConfigPrefsBridge.pushToRemote(context)
                    }
                }
            }
            if (restore) {
                WallpaperCrop.restoreOriginal(prefs, callback)
            } else {
                WallpaperCrop.cropAndApply(context, prefs, callback)
            }
        }.start()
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
                    status = "已探测 ${probed[0]}x${probed[1]}"
                } else {
                    status = "探测失败"
                }
            },
            enabled = !busy,
        ) {
            Text("重新探测外屏尺寸")
        }
        Spacer(Modifier.height(4.dp))
    }

    SectionLabel("一键裁剪（视频 / 图片）")
    Card {
        Text(
            text = if (status.isBlank()) "就绪" else status,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
        )
        if (busy || progress > 0f) {
            LinearProgressIndicator(
                progress = { if (busy) progress else progress.coerceAtLeast(0.02f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            )
        }

        Text(
            text = "裁剪范围",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = "只裁锁屏时桌面那份保持原样，反之亦然；恢复也按这里的选择来",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            WallpaperConfig.TARGET_OPTIONS.forEach { (value, label) ->
                val selected = snapshot.target == value
                TextButton(
                    onClick = {
                        if (busy) return@TextButton
                        WallpaperConfig.setTarget(context, value)
                        snapshot = snapshot.copy(target = value)
                    },
                    enabled = !busy,
                ) {
                    Text(
                        text = if (selected) "● $label" else label,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }

        TextButton(
            onClick = { runCropJob(restore = false) },
            enabled = !busy,
        ) {
            Text("一键裁剪并应用")
        }
        Text(
            text = "桌面与锁屏各自判类型：视频换 *_small.mp4，静态图裁 *_small.jpg（含深色那份）；" +
                "从内屏全幅出发，连点不会越裁越窄",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )

        TextButton(
            onClick = { runCropJob(restore = true) },
            enabled = !busy,
        ) {
            Text("恢复原始文件")
        }
        Text(
            text = "把全幅那张复制回外屏文件，等同系统默认的居中裁剪（需 root）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 10.dp),
        )
    }

    SectionLabel("说明")
    Card {
        Text(
            text = "图片壁纸右对齐由 miwallpaper 进程 hook changeMvpMatrixCrop 实现，" +
                "请确保 LSPosed 作用域勾选 com.miui.miwallpaper。" +
                "一键裁剪需 root：改写 theme_magic 外屏 *_small 副本后重启壁纸服务。",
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
