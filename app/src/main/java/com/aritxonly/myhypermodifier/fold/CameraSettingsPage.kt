package com.aritxonly.myhypermodifier.fold

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import com.aritxonly.myhypermodifier.fold.subscreen.CameraConfig
import com.aritxonly.myhypermodifier.fold.subscreen.CameraConfigSnapshot
import com.aritxonly.myhypermodifier.fold.subscreen.GlassMask
import java.io.File
import java.io.FileOutputStream

@Composable
fun CameraSettingsPage() {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(CameraConfig.load(context)) }
    var status by remember { mutableStateOf("") }

    fun commit(next: CameraConfigSnapshot) {
        CameraConfig.save(context, next)
        snapshot = next
    }

    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = "正在导入视频…"
        Thread {
            val copied = runCatching {
                val tmp = File(context.cacheDir, "import-clip.mp4")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                } ?: return@runCatching null
                CameraConfig.copyVideoToMaterial(tmp)
            }.getOrNull()
            if (copied != null) {
                val next = snapshot.copy(video = copied.absolutePath)
                CameraConfig.save(context, next)
                snapshot = next
                status = "视频已导入：${copied.name}"
            } else {
                status = "导入失败"
            }
        }.start()
    }

    SectionLabel("外屏视频")
    Hint("用后摄拍照时，把外屏取景换成你选的视频")
    Card {
        SwitchRow(
            title = "启用外屏视频",
            subtitle = "相机也要在 LSPosed 里勾上作用域，改完要重启相机进程才生效",
            checked = snapshot.enabled,
            onCheckedChange = { commit(snapshot.copy(enabled = it)) },
        )
    }

    SectionLabel("素材")
    Card {
        val material = snapshot.video.ifBlank {
            CameraConfig.latestMaterial()?.absolutePath.orEmpty()
        }
        Text(
            text = if (material.isBlank()) "尚未选择视频" else File(material).name,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = material.ifBlank { CameraConfig.materialDir() },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        TextButton(onClick = { pickVideo.launch("video/mp4") }) {
            Text("选择视频文件")
        }
        Text(
            text = "从文件里挑一个 mp4，会复制到素材目录；也可直接把 mp4 丢进 ${CameraConfig.materialDir()}（自动取最新）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }

    SectionLabel("播放")
    Card {
        SwitchRow(
            title = "静音播放",
            subtitle = "被拍的人通常不想听见视频原声",
            checked = snapshot.mute,
            onCheckedChange = { commit(snapshot.copy(mute = it)) },
        )
        HorizontalDivider()
        SwitchRow(
            title = "完整显示",
            subtitle = "关闭则裁剪铺满外屏；开启则整幅可见但留黑边",
            checked = snapshot.fitFull,
            onCheckedChange = {
                commit(snapshot.copy(fit = if (it) "fit" else "crop"))
            },
        )
        HorizontalDivider()
        SwitchRow(
            title = "显示「视频 / 预览」切换按钮",
            subtitle = "浮在相机内屏上，点一下切换，按住可拖动",
            checked = snapshot.toggleButton,
            onCheckedChange = { commit(snapshot.copy(toggleButton = it)) },
        )
        HorizontalDivider()
        SwitchRow(
            title = "进相机先播视频",
            subtitle = "默认关：先看到真实取景，点按钮才播视频",
            checked = snapshot.startVideoOn,
            onCheckedChange = { commit(snapshot.copy(startVideoOn = it)) },
        )
    }

    SectionLabel("保存")
    Card {
        if (status.isNotBlank()) {
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        TextButton(
            onClick = {
                CameraConfig.save(context, snapshot)
                status = "正在重启相机…"
                Thread {
                    val ok = GlassMask.forceStopCamera()
                    status = if (ok) "已保存并重启相机" else "已保存；强制停止相机失败（需要 root）"
                }.start()
            },
        ) {
            Text("保存并重启相机")
        }
        TextButton(
            onClick = {
                CameraConfig.save(context, snapshot)
                status = "仅保存配置"
            },
        ) {
            Text("仅保存配置")
        }
        Hint(
            "切换按钮浮在相机内屏上：点一下切到视频，再点切回真实预览，按住可拖动，位置会记住。",
        )
        Spacer(Modifier.height(8.dp))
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
