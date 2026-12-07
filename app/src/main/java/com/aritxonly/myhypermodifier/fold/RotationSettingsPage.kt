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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aritxonly.myhypermodifier.fold18.DefaultGamePackages
import com.aritxonly.myhypermodifier.fold18.FoldPrefs
import com.aritxonly.myhypermodifier.fold18.FoldPrefsBridge
import com.aritxonly.myhypermodifier.fold18.FoldPrefsSnapshot
import kotlin.math.roundToInt

/**
 * Minimal「旋转」settings: global mode, hint duration, exempt packages.
 * Per-app overrides are Task 7 — only a short note here.
 */
@Composable
fun RotationSettingsPage() {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(FoldPrefsBridge.load(context)) }
    var draftPackage by remember { mutableStateOf("") }

    fun commit(next: FoldPrefsSnapshot) {
        snapshot = next
    }

    SectionLabel("全局模式")
    Card {
        ModeRow(
            label = "半自动",
            detail = "倾斜时弹出旋转按钮，点击后锁定方向",
            selected = snapshot.globalMode == FoldPrefs.MODE_SEMI,
        ) {
            FoldPrefsBridge.writeGlobalMode(context, FoldPrefs.MODE_SEMI)
            commit(snapshot.copy(globalMode = FoldPrefs.MODE_SEMI))
        }
        HorizontalDivider()
        ModeRow(
            label = "开启系统自动旋转",
            detail = "交给系统加速度计自动旋转",
            selected = snapshot.globalMode == FoldPrefs.MODE_AUTO_ON,
        ) {
            FoldPrefsBridge.writeGlobalMode(context, FoldPrefs.MODE_AUTO_ON)
            commit(snapshot.copy(globalMode = FoldPrefs.MODE_AUTO_ON))
        }
        HorizontalDivider()
        ModeRow(
            label = "关闭系统自动旋转",
            detail = "锁定当前方向，系统不再自动转屏",
            selected = snapshot.globalMode == FoldPrefs.MODE_AUTO_OFF,
        ) {
            FoldPrefsBridge.writeGlobalMode(context, FoldPrefs.MODE_AUTO_OFF)
            commit(snapshot.copy(globalMode = FoldPrefs.MODE_AUTO_OFF))
        }
    }

    SectionLabel("按钮停留时长")
    Card {
        val seconds = (FoldPrefs.clampHintMs(snapshot.hintMs) / 1_000f)
            .coerceIn(
                FoldPrefs.HINT_MS_MIN / 1_000f,
                FoldPrefs.HINT_MS_MAX / 1_000f,
            )
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("半自动按钮显示秒数", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${seconds.roundToInt()} 秒",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }
            Slider(
                value = seconds,
                onValueChange = { value ->
                    val ms = FoldPrefs.clampHintMs((value.roundToInt() * 1_000))
                    FoldPrefsBridge.writeHintMs(context, ms)
                    commit(snapshot.copy(hintMs = ms))
                },
                valueRange = (FoldPrefs.HINT_MS_MIN / 1_000f)..(FoldPrefs.HINT_MS_MAX / 1_000f),
                steps = 58,
            )
            Text(
                text = "范围 1–60 秒；写入时按毫秒夹紧到 FoldPrefs 边界。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionLabel("不干预应用")
    Card {
        val packages = snapshot.rotationExempt.toList().sorted()
        if (packages.isEmpty()) {
            Text(
                text = "名单为空：所有前台应用都会走全局模式。",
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
                            val next = snapshot.rotationExempt - pkg
                            FoldPrefsBridge.writeRotationExempt(context, next)
                            commit(snapshot.copy(rotationExempt = next))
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
                        val next = snapshot.rotationExempt + pkg
                        FoldPrefsBridge.writeRotationExempt(context, next)
                        commit(snapshot.copy(rotationExempt = next))
                        draftPackage = ""
                    },
                ) {
                    Text("添加")
                }
                TextButton(
                    onClick = {
                        FoldPrefsBridge.restoreDefaultRotationExempt(context)
                        commit(snapshot.copy(rotationExempt = DefaultGamePackages.LIST))
                    },
                ) {
                    Text("恢复默认游戏名单")
                }
            }
        }
    }

    Hint("按应用覆盖见后续")
}

@Composable
private fun ModeRow(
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
