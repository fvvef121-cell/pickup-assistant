package local.pickup.assistant

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import local.pickup.assistant.storage.*

@Composable
internal fun ParcelList(
    rows: List<Parcel>?, selected: Status, error: Boolean, busy: Boolean, feedback: String,
    showScan: Boolean, canRead: Boolean, days: Int, range: (Int) -> Unit,
    onSelect: (Status) -> Unit, onAdd: () -> Unit, onParse: () -> Unit, onSettings: () -> Unit,
    templates: (Parcel?) -> Unit, block: (Parcel) -> Unit, toggleScan: () -> Unit,
    onScan: (Int, Boolean) -> Unit, refresh: () -> Unit, settings: () -> Unit,
    onEdit: (Parcel) -> Unit, onDelete: (Parcel) -> Unit, onToggle: (Parcel) -> Unit,
    batch: (List<Parcel>) -> Unit
) {
    val groups = remember(rows) { rows.orEmpty().groupBy { it.status } }
    var grouped by remember(selected) { mutableStateOf(selected == Status.PENDING) }
    var search by remember(selected) { mutableStateOf(false) }
    var query by remember(selected) { mutableStateOf("") }
    val visible = remember(rows, selected, query, grouped) { sections(rows.orEmpty(), selected, query, grouped) }
    var picking by remember(selected) { mutableStateOf(false) }
    var chosen by remember(selected, query, picking) { mutableStateOf(setOf<Long>()) }
    var ask by remember { mutableStateOf<List<Parcel>?>(null) }
    var original by remember { mutableStateOf<Parcel?>(null) }
    var detail by remember { mutableStateOf<Parcel?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(selected, showScan, feedback, search, grouped) { list.scrollToItem(0) }
    BackHandler(enabled = picking || search || showScan) {
        when {
            picking -> picking = false
            search -> { search = false; query = "" }
            !busy -> toggleScan()
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding().fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.box_line), null, Modifier.size(26.dp))
                Spacer(Modifier.width(9.dp))
                Text("取件助手", Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Icon(painterResource(R.drawable.shield_line), null, Modifier.size(19.dp),
                    tint = if (MaterialTheme.colorScheme.surface == Color.Black) Color(0xFF77CF99) else Color(0xFF176A40))
                Spacer(Modifier.width(6.dp))
                Text("本地模式", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!search && !picking && !showScan) item(key = "overview") {
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("待领取包裹", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(groups[Status.PENDING].orEmpty().size.toString(), fontSize = 39.sp,
                                        lineHeight = 46.sp, fontWeight = FontWeight.SemiBold)
                                    Text("件", Modifier.padding(start = 6.dp, bottom = 5.dp))
                                }
                                Text("已领取 " + groups[Status.PICKED].orEmpty().size + " 件",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            }
                            Column {
                                TextButton(enabled = !busy, onClick = { templates(null) }) {
                                    Icon(painterResource(R.drawable.file_line), null, Modifier.size(17.dp))
                                    Text("短信模板", Modifier.padding(start = 8.dp))
                                }
                                TextButton(enabled = !busy, onClick = onSettings) {
                                    Icon(painterResource(R.drawable.sliders_line), null, Modifier.size(17.dp))
                                    Text("设置", Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    }
                }
                if (error || feedback.isNotBlank()) item {
                    Text(if (error) "本地数据库无法读取，请重新打开应用，不要卸载或清除数据。" else feedback,
                        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                if (showScan) item {
                    Panel {
                        Text("扫描收件箱", fontWeight = FontWeight.Bold)
                        Text("全范围重扫可补全旧记录，并隐藏命中屏蔽模板的待确认短信。系统原文不受影响。")
                        if (canRead) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (n in listOf(1,7,30)) FilterChip(days == n, { range(n) }, enabled = !busy, label = { Text("$n 天") })
                            }
                            Row {
                                Button(onClick = { onScan(days, false) }, enabled = !busy) { Text("开始扫描") }
                                TextButton(onClick = { onScan(days, true) }, enabled = !busy) { Text("重新扫描整个范围") }
                            }
                        } else PermissionAction(Manifest.permission.READ_SMS, refresh, settings)
                    }
                }
                item(key = "tabs") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (tab in listOf(Status.PENDING, Status.REVIEW, Status.PICKED)) {
                            val active = tab == selected
                            Surface(onClick = { onSelect(tab) },
                                modifier = Modifier.semantics { this.selected = active }.heightIn(min = 44.dp),
                                shape = RoundedCornerShape(24.dp),
                                color = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent) {
                                Box(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                                    Text(tab.title + " (" + groups[tab].orEmpty().size + ")",
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { grouped = !grouped }) { Text(if (grouped) "按地点分组 ⇄" else "按到件时间 ⇄") }
                        TextButton(onClick = { search = !search; query = "" }) { Text(if (search) "关闭搜索" else "搜索") }
                        if (selected == Status.PENDING) TextButton(enabled = !busy, onClick = { picking = !picking }) {
                            Text(if (picking) "取消" else "批量领取")
                        }
                    }
                    if (search) OutlinedTextField(query, { query = it.take(120) }, singleLine = true,
                        label = { Text("取件码、公司、地点或尾号") }, modifier = Modifier.fillMaxWidth())
                }
                if (visible.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(R.drawable.box_line), null, Modifier.size(56.dp).padding(6.dp))
                        Text(when {
                            rows == null -> "正在读取包裹…"
                            query.isNotBlank() -> "没有匹配的包裹"
                            selected == Status.PICKED -> "还没有领取记录"
                            selected == Status.REVIEW -> "没有需要核对的短信"
                            else -> "暂无待领取包裹"
                        }, fontWeight = FontWeight.Bold)
                        if (selected == Status.PENDING && query.isBlank()) Text("扫描短信或手动添加，也可在设置中开启「自动添加取件码」。",
                            Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                for (section in visible) {
                    if (section.title != null) item(key = "group-" + section.title) {
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.pin_line), null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(7.dp))
                            Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(section.rows.size.toString() + " 件", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    items(section.rows, key = { it.id }) { row ->
                        PackageCard(row, busy, grouped, picking, row.id in chosen,
                            { chosen = if (row.id in chosen) chosen - row.id else chosen + row.id },
                            { original = row }, { detail = row }, { onEdit(row) }, { onToggle(row) },
                            { onDelete(row) }, { templates(row) }, { block(row) })
                    }
                }
            }
            HorizontalDivider()
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (picking) {
                        val all = visible.flatMap { it.rows }
                        val picked = all.filter { it.id in chosen }
                        TextButton(onClick = { chosen = if (picked.size == all.size) emptySet() else all.map { it.id }.toSet() }) {
                            Text(if (picked.size == all.size) "取消全选" else "全选当前结果")
                        }
                        Button(onClick = { ask = picked }, enabled = picked.isNotEmpty() && !busy, modifier = Modifier.weight(1f)) {
                            Text("标记已领取 · " + picked.size)
                        }
                    } else {
                        OutlinedButton(onClick = toggleScan, enabled = !busy, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                            Text(if (showScan) "收起扫描" else "扫描短信")
                        }
                        OutlinedButton(onClick = onParse, enabled = !busy, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("粘贴解析") }
                        OutlinedButton(onClick = onAdd, enabled = !busy, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("手动添加") }
                    }
                }
            }
        }
    }
    ask?.let { items ->
        AlertDialog(onDismissRequest = { ask = null }, title = { Text("确认领取 " + items.size + " 件包裹？") },
            text = { Text("领取后可以在「已领取」逐件撤销。") },
            confirmButton = { TextButton(onClick = { ask = null; picking = false; batch(items) }) { Text("确认领取") } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("取消") } })
    }
    original?.let { sms -> OriginalDialog(sms, canRead, { original = null }, { original = null; block(sms) }) }
    detail?.let { row ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text("包裹详情") },
            text = { Text(listOfNotNull(row.pickupCode, row.pickupLocation, row.stationName, row.pickupAddress,
                row.stationBrand, row.courierCompany, row.trackingTail?.let { "尾号　" + it },
                row.pickupDeadline?.let { "截止　" + it }, row.smsSignature, row.senderAddress, row.smsProvider,
                row.confidence, row.matchedRuleId, "到件　" + displayTime(row.receivedAt),
                row.pickedUpAt?.let { "领取　" + displayTime(it) }).distinct().joinToString("\n"),
                Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } })
    }
}

@Composable
private fun PackageCard(row: Parcel, busy: Boolean, grouped: Boolean, picking: Boolean, checked: Boolean,
    select: () -> Unit, original: () -> Unit, detail: () -> Unit, edit: () -> Unit, toggle: () -> Unit,
    delete: () -> Unit, template: () -> Unit, block: () -> Unit) {
    val context = LocalContext.current
    val review = row.status == Status.REVIEW
    var expanded by remember { mutableStateOf(false) }
    Panel {
        if (!grouped) Text(row.place, fontWeight = FontWeight.Bold)
        val info = listOfNotNull(row.courierCompany ?: row.smsProvider ?: row.smsSignature,
            row.stationName, row.stationBrand, row.trackingTail?.let { "尾号 " + it })
            .distinct().filter { it != row.place }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (picking) Checkbox(checked, { select() })
            Text(info.joinToString(" · ").ifBlank { if (row.sourceDigest == null) "手动添加" else "取件通知" },
                Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge)
            row.pickupCode?.let { code ->
                IconButton(onClick = {
                    val clip = ClipData.newPlainText("取件码", code)
                    if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
                        putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "已复制取件码", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(painterResource(R.drawable.copy_line), "复制取件码", Modifier.size(21.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(row.pickupCode ?: "待核对", style = if (row.pickupCode == null)
            MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp, color = MaterialTheme.colorScheme.onSurface)
        if (row.pickupAddress != null && row.pickupAddress != row.place) Text(row.pickupAddress)
        row.candidates?.let { Text("候选　" + it) }
        row.reviewReason?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        row.pickupDeadline?.let { Text("截止　" + it, color = MaterialTheme.colorScheme.primary) }
        Text("到件　" + displayTime(row.receivedAt), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        row.pickedUpAt?.let { Text("领取　" + displayTime(it), style = MaterialTheme.typography.bodySmall) }
        if (!picking) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = !busy, onClick = original, contentPadding = PaddingValues(2.dp)) { Text("查看短信原文") }
            Box {
                TextButton(enabled = !busy, onClick = { expanded = true }, contentPadding = PaddingValues(2.dp)) { Text("更多") }
                DropdownMenu(expanded, { expanded = false }) {
                    for ((label, action) in listOf("查看详情" to detail, "修改信息" to edit, "创建识别模板" to template,
                        "创建屏蔽模板" to block, (if (review) "忽略这条短信" else "删除记录") to delete)) {
                        DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; action() })
                    }
                }
            }
            OutlinedButton(enabled = !busy, onClick = if (review) edit else toggle,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), contentPadding = PaddingValues(10.dp)) {
                if (row.status == Status.PENDING) {
                    Icon(painterResource(R.drawable.check_line), null, Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(when (row.status) { Status.REVIEW -> "核对信息"; Status.PENDING -> "标记已取"; Status.PICKED -> "撤销领取" })
            }
        }
    }
}

@Composable
private fun OriginalDialog(row: Parcel, read: Boolean, close: () -> Unit, block: () -> Unit) {
    val app = LocalContext.current.applicationContext
    var text by remember(row, read) { mutableStateOf("正在核对原短信…") }
    LaunchedEffect(row, read) {
        text = when {
            row.sourceDigest == null -> "这是手动添加的记录，没有关联短信。"
            row.sourceMessageId == null && row.senderAddress == null -> "这条记录来自粘贴或没有可核实的发送号码，未保存原文。"
            !read -> "请在「设置」允许读取短信，再查看原文。"
            else -> try {
                val sms = withContext(Dispatchers.IO) { app.original(row) }
                if (sms == null) "未找到可核实的原短信。短信可能已删除、尚未入库，或记录来自粘贴。"
                else sms.number + "　" + displayTime(sms.time) + "\n\n" + sms.text
            } catch (e: CancellationException) { throw e } catch (_: Exception) { "无法读取，请检查短信权限。" }
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("短信原文") }, text = {
        Text(text, Modifier.verticalScroll(rememberScrollState()))
    }, confirmButton = { TextButton(onClick = close) { Text("关闭") } },
        dismissButton = { if (row.sourceDigest != null) TextButton(onClick = block) { Text("创建屏蔽模板") } })
}
