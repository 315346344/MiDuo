package com.aritxonly.myhypermodifier.fold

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
import androidx.compose.ui.unit.dp
import com.aritxonly.myhypermodifier.fold.subscreen.GlassMask
import com.aritxonly.myhypermodifier.fold.subscreen.Prefs

private data class GlassFeature(
    val bit: Int,
    val title: String,
    val subtitle: String,
)

/** Labels from 18duo SettingsActivity feature bits N. */
private val GLASS_FEATURES = listOf(
    GlassFeature(1, "柔光玻璃图标", "桌面图标使用柔光玻璃材质"),
    GlassFeature(8, "动态图标 / MAML 小组件", "为时钟、日历和 MAML 小组件应用玻璃材质"),
    GlassFeature(4, "Android 小组件玻璃化", "Android 小组件使用玻璃卡片"),
)

@Composable
fun DesktopSettingsPage() {
    val context = LocalContext.current
    GlassMask.attach(context)
    Prefs.syncMasterFromMaskFile(context)

    var master by remember { mutableStateOf(Prefs.isMasterEnabled(context)) }
    var bits by remember {
        mutableStateOf(GLASS_FEATURES.associate { it.bit to Prefs.isBitEnabled(context, it.bit) })
    }
    var status by remember { mutableStateOf("当前 mask=${Prefs.computeMask(context)}") }

    fun scheduleApply() {
        val mask = Prefs.computeMask(context)
        status = "正在写入 mask=$mask…"
        Thread {
            val ok = GlassMask.applyAndRestartHome(context)
            status = if (ok) "已应用 mask=$mask，并尝试重启桌面" else "写入失败（需要 root），mask=$mask"
        }.start()
    }

    SectionLabel("玻璃效果")
    Card {
        SwitchRow(
            title = "启用柔光玻璃",
            subtitle = "关闭后 mask 写 0，桌面不再套用玻璃材质",
            checked = master,
            onCheckedChange = {
                master = it
                Prefs.setMasterEnabled(context, it)
                scheduleApply()
            },
        )
        GLASS_FEATURES.forEach { feature ->
            HorizontalDivider()
            SwitchRow(
                title = feature.title,
                subtitle = feature.subtitle,
                checked = bits[feature.bit] == true,
                enabled = master,
                onCheckedChange = { next ->
                    bits = bits + (feature.bit to next)
                    Prefs.setBitEnabled(context, feature.bit, next)
                    scheduleApply()
                },
            )
        }
    }

    SectionLabel("应用")
    Card {
        Text(
            text = status,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 10.dp),
        )
        TextButton(onClick = { scheduleApply() }) {
            Text("立即应用并重启桌面")
        }
        Text(
            text = "开关改动会自动下发 mask 到 /data/local/tmp/hg6325.mask 与 /sdcard/.hg6325.mask，并 kill 桌面进程。需要 root。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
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
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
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
