package local.pickup.assistant

import android.Manifest
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import local.pickup.assistant.storage.*

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun ScreenTitle(label: String, enabled: Boolean, back: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        TextButton(onClick = back, enabled = enabled) { Text("返回") }
    }
}

@Composable
internal fun AppSettings(
    access: Access, prefs: Options, change: (Options) -> Unit, busy: Boolean, feedback: String,
    refresh: () -> Unit, settings: (Boolean) -> Unit, probe: () -> Unit,
    clear: (Boolean) -> Unit, back: () -> Unit
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
            ScreenTitle("设置", !busy, back)
            if (feedback.isNotBlank()) Text(feedback, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("自动添加取件码", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Switch(checked = prefs.auto, enabled = !busy && (prefs.auto || access.receive || access.read),
                            onCheckedChange = { change(prefs.copy(auto = it)) })
                    }
                    Text("收到快递短信后，取件助手会自动找出取件码，加入「待领取」。看不准的放进「待确认」。")
                    Text(automaticHint(prefs.auto, access.read, access.receive),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider()
                    Text("检查最近几天的短信？", fontWeight = FontWeight.Bold)
                    Text("手动扫描和打开应用时检查漏件，都用这个范围。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (d in listOf(1,7,30)) FilterChip(prefs.days == d, { change(prefs.copy(days = d)) },
                            label = { Text("$d 天") }, enabled = !busy)
                    }
                }
                Panel {
                    Text("短信权限", fontWeight = FontWeight.Bold)
                    for ((label, value) in listOf("读取短信" to access.read, "接收新短信" to access.receive,
                        "通知使用权（备用）" to access.listener)) {
                        Row {
                            Text(label, Modifier.weight(1f))
                            Text(if (value) "已允许" else "未授权", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text("「接收新短信」让应用知道有新短信到了。「读取短信」用于查历史短信和查看原文。是否自动添加取件码，由上面的开关决定。",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!access.read) PermissionAction(Manifest.permission.READ_SMS, refresh) { settings(false) }
                    if (!access.receive) PermissionAction(Manifest.permission.RECEIVE_SMS, refresh) { settings(false) }
                    Text("通知仅用于备用测试，无需为自动添加开启。拒绝权限后可粘贴和手动添加。", style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { settings(false) }) { Text("系统权限") }
                        TextButton(onClick = probe, enabled = !busy) { Text("获取测试") }
                    }
                }
                Panel {
                    Text("外观", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (mode in ThemeMode.entries) FilterChip(prefs.theme == mode, { change(prefs.copy(theme = mode)) },
                            label = { Text(mode.title) }, enabled = !busy)
                    }
                }
                Panel {
                    Text("本地数据与隐私", fontWeight = FontWeight.Bold)
                    Text("应用离线运行，保存包裹字段、来源摘要和本地模板。短信原文仅按需从系统读取。复制的取件码会进入系统剪贴板。清除应用数据不会删除系统短信。")
                    TextButton(onClick = { clear(false) }, enabled = !busy) { Text("清空包裹和扫描记录") }
                    TextButton(onClick = { clear(true) }, enabled = !busy) {
                        Text("清除全部本地数据", color = MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(R.string.version), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
