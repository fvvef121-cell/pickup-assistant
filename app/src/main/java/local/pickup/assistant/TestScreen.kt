package local.pickup.assistant

import android.Manifest
import android.content.ClipboardManager
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun Panel(title: String, status: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text(status, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
            }
            content()
        }
    }
}

private fun grantLabel(granted: Boolean) = if (granted) "已授权" else "未授权"
private fun stamp(time: Long) = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date(time))
private fun measurement(value: Measurement?): String = when {
    value == null -> "未取得有效正文"
    value.matched -> "${value.characters} 字符 · 三处标记匹配"
    else -> "${value.characters} 字符 · 标记未匹配"
}

@Composable
private fun TimedResult(start: Long?, arrival: Arrival?, sms: Boolean, stop: () -> Unit) {
    if (start == null) return
    var running by remember(start) { mutableStateOf(Probe.active(start, SystemClock.elapsedRealtime())) }
    LaunchedEffect(start) {
        delay((start + Probe.WINDOW_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        running = false
    }
    Text(if (running && Probe.active(start, SystemClock.elapsedRealtime()))
        "测试中 · 10 分钟后停止接收" else "测试已结束")
    if (arrival != null) {
        val parts = if (sms && arrival.measured != null) " · ${arrival.measured.segments} 段" else ""
        Text("最近回调 ${stamp(arrival.time)}$parts\n${measurement(arrival.measured)}")
    } else Text("尚未收到回调")
    OutlinedButton(onClick = stop) { Text("结束并清除") }
}

@Composable
private fun ClipboardPanel() {
    val context = LocalContext.current
    var result by remember { mutableStateOf("") }
    Panel("粘贴测试", "无需授权") {
        Text("复制一段纯文本后点下方按钮。仅本次读取剪贴板，不显示原文。")
        Button(onClick = {
            result = try {
                val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text else null
                val read = Probe.inspect(text)
                if (read == null) "请复制非空纯文本，长度不要超过 16,384 个 UTF-16 单元。"
                else "粘贴成功 · ${measurement(read)}"
            } catch (_: RuntimeException) {
                "无法读取剪贴板。请在前台复制纯文本再试。"
            }
        }) { Text("粘贴并检查") }
        if (result.isNotEmpty()) Text(result)
    }
}

@Composable
private fun HistoryPanel(read: Boolean, refresh: () -> Unit, settings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var days by remember { mutableIntStateOf(1) }
    var result by remember { mutableStateOf<InboxResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    Panel("历史短信", grantLabel(read)) {
        Text("只读抽查最近 20 条收件箱短信，列出最新 3 条的时间和长度。")
        if (!read) {
            PermissionAction(Manifest.permission.READ_SMS, refresh, settings)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (value in listOf(1, 7, 30)) {
                    FilterChip(selected = days == value, enabled = !busy,
                        onClick = { days = value; result = null }, label = { Text("$value 天") })
                }
            }
            Button(enabled = !busy, onClick = {
                busy = true
                result = null
                scope.launch {
                    try { result = context.readInbox(days) } finally { busy = false }
                }
            }) { Text(if (busy) "读取中…" else "读取最近短信") }
            result?.let { data ->
                Text(data.status)
                data.samples.forEach { (at, measured) ->
                    Text("${stamp(at)}  ·  ${measurement(measured)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun NotificationPanel(access: Access, settings: () -> Unit) {
    val selected = Session.source
    val sources = access.source?.let { listOf(it) } ?: access.candidates
    Panel("通知备用测试", grantLabel(access.listener)) {
        Text("系统通知使用权范围较广。本页只检查你明确选定的短信应用的新通知。无法补读历史，内容可能隐藏或截断。")
        Text(if (access.listener && Session.connected) "监听服务已连接" else "监听服务未连接")
        if (selected == null) {
            when {
                sources.isEmpty() -> Text("系统未提供可确认的短信应用。可在系统设置中检查「默认应用 → 短信」后刷新。此项不影响上方读取权限申请。")
                access.source == null -> Text("系统未返回默认短信应用。请仅选择你认识并正在使用的短信应用，不确定可跳过。")
                else -> Text("当前默认短信应用")
            }
            for (source in sources) {
                Text(source)
                OutlinedButton(onClick = { Session.source = source }) { Text("仅允许此来源") }
            }
        } else {
            Text("已确认来源 · 本次进程有效\n$selected")
            if (access.listener && Session.connected && Session.notificationStart == null) {
                Button(onClick = {
                    Session.notice = null
                    Session.notificationStart = SystemClock.elapsedRealtime()
                }) { Text("开始通知测试") }
            }
            TimedResult(Session.notificationStart, Session.notice, false, Session::stopNotice)
            if (Session.notificationStart == null) {
                TextButton(onClick = Session::stopNotice) { Text("取消来源确认") }
            }
        }
        if (access.listener || selected != null) {
            OutlinedButton(onClick = settings) { Text("管理通知使用权") }
        }
        Text("结束测试不会撤销系统授权，建议测试后在设置中关闭。", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun TestScreen(
    access: Access,
    settings: (Boolean) -> Unit, refresh: () -> Unit, onExit: () -> Unit
) {
    var generation by remember { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TextButton(onClick = onExit) { Text("返回包裹") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.parcel), null, Modifier.size(60.dp))
                Column {
                    Text("短信获取测试", style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.version), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("仅在本机测试", fontWeight = FontWeight.Bold)
                    Text("不显示号码和正文，不改动系统短信。授权后仍需手动开始测试。请保持本页打开。")
                    Text("示例　测试开始甲测试中间乙测试结束", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { settings(false) }) { Text("应用权限") }
                TextButton(onClick = refresh) { Text("刷新状态") }
            }
            key(generation) {
                key(access.read) {
                    HistoryPanel(access.read, refresh) { settings(false) }
                }
                Panel("新短信接收", grantLabel(access.receive)) {
                    Text("开始后，请用另一部手机发送普通 SMS。只统计最近一次回调的段数和拼接后长度。")
                    if (!access.receive) {
                        PermissionAction(Manifest.permission.RECEIVE_SMS, refresh) { settings(false) }
                    } else if (Session.smsStart == null) {
                        Button(onClick = {
                            Session.sms = null
                            Session.smsStart = SystemClock.elapsedRealtime()
                        }) { Text("开始接收测试") }
                    } else {
                        TimedResult(Session.smsStart, Session.sms, true, Session::stopSms)
                    }
                }
                ClipboardPanel()
                NotificationPanel(access) { settings(true) }
            }
            OutlinedButton(onClick = {
                Session.stopSms()
                Session.stopNotice()
                generation++
                refresh()
            }, modifier = Modifier.fillMaxWidth()) { Text("结束所有测试并清除结果") }
        }
    }
}
