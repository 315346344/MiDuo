package com.aritxonly.myhypermodifier.fold

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aritxonly.myhypermodifier.fold18.DefaultGamePackages
import com.aritxonly.myhypermodifier.fold18.DeviceGate
import com.aritxonly.myhypermodifier.fold18.FoldPrefs
import com.aritxonly.myhypermodifier.fold18.FoldPrefsBridge
import com.aritxonly.myhypermodifier.fold18.FoldPrefsSnapshot

/**
 * 「分屏」settings: light-fold master switch, current-app side, exempt packages.
 * Keys: [split.light_fold_enabled] / [split.current_app_side] / [split.exempt_packages].
 */
@Composable
fun SplitSettingsPage() {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(FoldPrefsBridge.load(context)) }
    var draftPackage by remember { mutableStateOf("") }
    val gateOk = remember { DeviceGate.isXiaomi18Fold() }

    fun commit(next: FoldPrefsSnapshot) {
        snapshot = next
    }

    SectionLabel("轻折分屏")
    Card {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = "轻折加分屏", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "轻微折合再回弹时将当前应用分到半屏；默认关闭。约 1.5 秒内完成动作。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = snapshot.splitEnabled,
                onCheckedChange = { enabled ->
                    FoldPrefsBridge.writeSplitEnabled(context, enabled)
                    commit(snapshot.copy(splitEnabled = enabled))
                },
            )
        }
        HorizontalDivider()
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (gateOk) {
                    "设备门控：通过（18 Fold）"
                } else {
                    "设备门控：未通过 — 非 18 Fold 不会安装分屏 hook"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (gateOk) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            Text(
                text = "开启后请强制停止「系统界面」或重启手机；LSPosed 需勾选 com.android.systemui。" +
                    "日志过滤 MiDuoSplit / MiDuoFold。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionLabel("当前应用位置")
    Card {
        SideRow(
            label = "左半屏",
            detail = "轻折后当前应用留在左侧",
            selected = FoldPrefs.normalizeSide(snapshot.splitSide) == FoldPrefs.SIDE_LEFT,
        ) {
            FoldPrefsBridge.writeSplitSide(context, FoldPrefs.SIDE_LEFT)
            commit(snapshot.copy(splitSide = FoldPrefs.SIDE_LEFT))
        }
        HorizontalDivider()
        SideRow(
            label = "右半屏",
            detail = "轻折后当前应用留在右侧",
            selected = FoldPrefs.normalizeSide(snapshot.splitSide) == FoldPrefs.SIDE_RIGHT,
        ) {
            FoldPrefsBridge.writeSplitSide(context, FoldPrefs.SIDE_RIGHT)
            commit(snapshot.copy(splitSide = FoldPrefs.SIDE_RIGHT))
        }
    }

    SectionLabel("不分屏应用")
    Hint("名单中的前台应用不会因轻折触发分屏。")
    Card {
        val packages = snapshot.splitExempt.toList().sorted()
        if (packages.isEmpty()) {
            Text(
                text = "名单为空：所有前台应用都可触发轻折分屏。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            packages.forEachIndexed { index, pkg ->
                if (index > 0) HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = pkg,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val next = snapshot.splitExempt - pkg
                            FoldPrefsBridge.writeSplitExempt(context, next)
                            commit(snapshot.copy(splitExempt = next))
                        },
                    ) {
                        Text("移除")
                    }
                }
            }
        }
    }

    Card {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draftPackage,
                onValueChange = { draftPackage = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("包名") },
                placeholder = { Text("例如 com.tencent.tmgp.sgame") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        val pkg = draftPackage.trim()
                        if (pkg.isEmpty()) return@TextButton
                        val next = snapshot.splitExempt + pkg
                        FoldPrefsBridge.writeSplitExempt(context, next)
                        commit(snapshot.copy(splitExempt = next))
                        draftPackage = ""
                    },
                ) {
                    Text("添加")
                }
                TextButton(
                    onClick = {
                        FoldPrefsBridge.restoreDefaultSplitExempt(context)
                        commit(snapshot.copy(splitExempt = DefaultGamePackages.LIST))
                    },
                ) {
                    Text("恢复默认游戏名单")
                }
            }
        }
    }
}

@Composable
private fun SideRow(
    label: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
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
