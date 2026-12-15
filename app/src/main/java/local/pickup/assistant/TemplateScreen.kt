package local.pickup.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.sync.withLock
import local.pickup.assistant.parsing.*
import local.pickup.assistant.storage.*

internal fun displayTime(epoch: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(epoch))

@Composable
internal fun TemplateScreen(
    seed: Example?, source: Parcel?, access: Boolean, parcels: List<Parcel>, back: () -> Unit,
    blocks: () -> Unit, parse: () -> Unit, scan: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val dao = remember { PickupDatabase.open(context).templates() }
    var catalog by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val stream = remember { dao.observe().catch { notice = "读取模板失败，请重新打开应用。" } }
    val items by stream.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(seed) }
    var original by remember { mutableStateOf<RuleRow?>(null) }
    var question by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf<() -> Unit>({}) }
    var initial by remember { mutableStateOf(source != null) }
    LaunchedEffect(source) {
        if (source != null) {
            val sms = try {
                withContext(Dispatchers.IO) { context.sources(source).singleOrNull()?.example }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (sms == null) notice = "无法核实原短信，或该记录来自粘贴。请手动粘贴原文。"
            draft = sms ?: Example("", source.senderAddress.orEmpty())
            initial = false
        }
    }
    fun list() {
        draft = null
        original = null
        notice = ""
    }
    fun run(message: String, action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { scanLock.withLock { action() } }
                list()
                notice = message
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = "保存失败或数据有变化，请返回列表重新操作。" }
            finally { busy = false }
        }
    }
    fun ask(text: String, action: () -> Unit) {
        question = text
        confirmed = action
    }

    val leave = { if (draft != null) list() else back() }
    BackHandler { if (!busy) leave() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val title = if (draft == null) "短信模板" else if (original == null) "新建模板" else "测试与修改"
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold)
                TextButton(onClick = leave, enabled = !busy) {
                    Text(if (draft == null) "返回包裹" else "返回列表")
                }
            }
            if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.primary)
            if (busy || initial || items == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (initial || items == null) return@Column
            if (draft != null) {
                RuleEditor(draft!!, original, items.orEmpty(), access, busy) { rule ->
                    val old = original
                    ask("保存并启用「" + rule.name + "」？仅在本机保存字段前后短语、签名和适用号码。重扫历史需另行选择。") {
                        run("已保存并启用。可选择重扫历史短信。") {
                            dao.save(rule, old, System.currentTimeMillis())
                        }
                    }
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Panel {
                        Text("屏蔽模板", fontWeight = FontWeight.Bold)
                        Text("过滤取餐等无关短信。可修改条件、停用或删除。")
                        OutlinedButton(onClick = blocks, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("管理屏蔽模板")
                        }
                    }
                    Row {
                        TextButton(onClick = parse, enabled = !busy) { Text("粘贴解析测试") }
                        TextButton(onClick = { catalog = !catalog }) { Text(if (catalog) "收起列表" else "内置规则与发送方") }
                    }
                    if (catalog) Catalog(parcels)
                    Button(onClick = { notice = ""; draft = Example("") }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth()) { Text("＋ 新建模板") }
                    Text("长按选中取件码，标出地点等字段，再用不同的短信测试。模板仅保存在本机。")
                    OutlinedButton(onClick = scan, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("重扫历史短信 · 选择范围")
                    }
                    Text("在扫描区选择天数，点击「重新扫描整个范围」。已删除的包裹不会恢复。",
                        style = MaterialTheme.typography.bodySmall)
                    Text("我的模板 · " + items.orEmpty().size, style = MaterialTheme.typography.titleMedium)
                    for (item in items.orEmpty()) key(item.id) {
                        val rule = remember(item) { item.rule() }
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                    Text(if (item.enabled) "启用" else "停用")
                                    Switch(checked = item.enabled, enabled = !busy, onCheckedChange = {
                                        run(if (it) "已启用" else "已停用") { dao.toggle(item, System.currentTimeMillis()) }
                                    })
                                }
                                Text((rule.signature ?: "未限定签名") + " · " + item.number.ifBlank { "不限号码" })
                                for (part in rule.anchors) Text(part.preview(), color = MaterialTheme.colorScheme.primary)
                                Text("创建 " + displayTime(item.createdAt) + "\n修改 " + displayTime(item.updatedAt),
                                    style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = {
                                        notice = ""
                                        original = item
                                        draft = Example("", item.number)
                                    }, enabled = !busy) { Text("测试与修改") }
                                    if (item.previous != null) TextButton(enabled = !busy, onClick = {
                                        ask("恢复上一个已测试版本？启用状态保持不变。") {
                                            run("已恢复上一版") { dao.undo(item, System.currentTimeMillis()) }
                                        }
                                    }) { Text("恢复上版") }
                                    TextButton(enabled = !busy, onClick = {
                                        ask("删除「" + item.name + "」及上个版本？已导入的包裹不受影响。") {
                                            run("模板已删除") { check(dao.delete(item) == 1) }
                                        }
                                    }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                    if (items.orEmpty().any { it.enabled }) TextButton(enabled = !busy, onClick = {
                        ask("停用全部自定义模板，恢复内置识别？所有模板均会保留。") {
                            run("已恢复默认规则") { dao.restoreDefaults(System.currentTimeMillis()) }
                        }
                    }) { Text("恢复默认识别规则") }
                }
            }
        }
    }
    if (question.isNotEmpty()) AlertDialog(onDismissRequest = { question = "" },
        title = { Text("确认操作") }, text = { Text(question) },
        confirmButton = { TextButton(onClick = { question = ""; confirmed() }) { Text("确认") } },
        dismissButton = { TextButton(onClick = { question = "" }) { Text("取消") } })
}


@Composable
private fun Catalog(rows: List<Parcel>) {
    val app = LocalContext.current.applicationContext
    val info = remember {
        val json = app.resources.openRawResource(R.raw.pickup_rules).bufferedReader().use { org.json.JSONObject(it.readText()) }
        listOf("快递公司" to "couriers", "驿站与快递柜" to "stations", "通知平台" to "providers").map { (name,key) ->
            name + "　" + json.getJSONObject(key).keys().asSequence().joinToString("、")
        }
    }
    Panel {
        for (line in info) Text(line)
        Text("已识别发送方", fontWeight = FontWeight.Bold)
        val senders = remember(rows) { rows.mapNotNull {
            listOfNotNull(it.smsSignature, it.senderAddress).joinToString("　").ifBlank { null }
        }.distinct() }
        if (senders.isEmpty()) Text("暂无来源信息")
        else Text(senders.joinToString("\n"), Modifier.heightIn(max = 230.dp).verticalScroll(rememberScrollState()))
    }
}
