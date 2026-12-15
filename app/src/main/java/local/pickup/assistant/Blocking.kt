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
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.sync.withLock
import local.pickup.assistant.parsing.*
import local.pickup.assistant.storage.*

@Composable
internal fun BlockScreen(seed: Parcel?, back: () -> Unit, scan: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val dao = remember { PickupDatabase.open(app).blocks() }
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val flow = remember { dao.observe().catch { feedback = "无法读取规则，请重新打开。" } }
    val rules by flow.collectAsState(initial = emptyList())
    var draft by remember { mutableStateOf(seed?.let {
        BlockRule(name = it.smsSignature.orEmpty(), signature = it.smsSignature.orEmpty(),
            number = if (it.smsSignature == null) it.senderAddress.orEmpty() else "")
    }) }
    var sample by remember { mutableStateOf("") }
    var testFrom by remember { mutableStateOf(seed?.senderAddress.orEmpty()) }
    var trial by remember(draft, sample, testFrom) { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf<() -> Unit>({}) }
    LaunchedEffect(seed) {
        if (seed != null) {
            val text = withContext(Dispatchers.IO) { runCatching { app.original(seed)?.text }.getOrNull() }
            if (sample.isEmpty() && draft != null) sample = text.orEmpty()
        }
    }
    fun closeEditor() { draft = null; sample = ""; testFrom = ""; feedback = "" }
    val leave = { if (draft == null) back() else closeEditor() }
    BackHandler { if (!busy) leave() }
    fun write(change: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { scanLock.withLock { change() } }
                closeEditor()
                feedback = "已更新。要重新处理历史消息，请按原日期范围全量重扫。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { feedback = "更新失败，请重新打开后再试。" }
            finally { busy = false }
        }
    }
    fun ask(text: String, action: () -> Unit) { question = text; confirmed = action }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
            ScreenTitle(if (draft == null) "屏蔽模板" else "编辑屏蔽条件", !busy, leave)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (feedback.isNotBlank()) Text(feedback, color = MaterialTheme.colorScheme.primary)
            val d = draft
            key(d?.id) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (d == null) {
                        Text("仅在取件助手内过滤。新短信若命中规则，不会进入待领取或待确认，手机短信保持原样。")
                        Button(onClick = { draft = BlockRule(); feedback = "" }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) { Text("＋ 新增屏蔽模板") }
                        OutlinedButton(onClick = scan, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("重扫历史短信")
                        }
                        Text("全范围重扫会隐藏命中的旧待确认记录。修改或停用规则会解除旧记录的隐藏。此前跳过的短信需重新扫描。已领取和待领取不变。",
                            style = MaterialTheme.typography.bodyMedium)
                        for (item in rules) Panel {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                Text(if (item.enabled) "启用" else "停用")
                                Switch(checked = item.enabled, enabled = !busy, onCheckedChange = {
                                    write { dao.save(item.copy(enabled = it)) }
                                })
                            }
                            if (item.signature.isNotBlank()) Text("短信签名　【" + item.signature + "】")
                            if (item.number.isNotBlank()) Text("发送号码　" + item.number)
                            Text(if (item.words.isEmpty()) "该来源的全部短信" else "正文含任一词　" + item.words)
                            Row {
                                TextButton(enabled = !busy, onClick = {
                                    feedback = ""; draft = item; testFrom = item.number
                                }) { Text("修改与测试") }
                                TextButton(enabled = !busy, onClick = {
                                    ask("删除「" + item.name + "」？不会删除系统短信。") { write { dao.save(item, true) } }
                                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                        TextButton(enabled = !busy, onClick = {
                            ask("将删除当前屏蔽规则，并恢复两条默认取餐规则。识别模板不会改变。") { write { dao.reset() } }
                        }) { Text("重置屏蔽模板") }
                    } else {
                        val clean = d.cleaned()
                        Text("签名、号码和关键词组需要同时匹配，留空的条件不限。关键词用逗号分隔，命中任意一个即可。")
                        RuleInput("名称", d.name, 40) { draft = d.copy(name = it) }
                        RuleInput("短信签名，如 美团外卖", d.signature, 34) { draft = d.copy(signature = it) }
                        RuleInput("发送号码 · 精确匹配", d.number, 64) { draft = d.copy(number = it) }
                        RuleInput("正文关键词，如 取餐，骑手", d.words, 180) { draft = d.copy(words = it) }
                        if (clean.words.isBlank()) Text("不填关键词将屏蔽该来源全部短信。", color = MaterialTheme.colorScheme.error)
                        if (clean.signature.isBlank() && clean.number.isBlank()) Text("未限定来源，所有短信均会检查关键词。",
                            color = MaterialTheme.colorScheme.error)
                        HorizontalDivider()
                        Text("试一下 · 不保存测试内容", fontWeight = FontWeight.Bold)
                        RuleInput("测试短信", sample, Parser.MAX, 3) { sample = it }
                        RuleInput("测试发送号码", testFrom, 64) { testFrom = it }
                        OutlinedButton(enabled = !busy && sample.isNotBlank() && clean.invalid() == null, onClick = {
                            val text = sample
                            val from = testFrom
                            busy = true
                            scope.launch {
                                try {
                                    val hit = withContext(Dispatchers.IO) {
                                        app.localParser().matchesBlock(clean.copy(enabled = true), text, from)
                                    }
                                    if (draft == d && sample == text && testFrom == from)
                                        trial = if (hit) "本条规则启用后会屏蔽该短信" else "本条规则未命中"
                                } catch (_: Exception) { trial = "无法测试，请重试。" }
                                finally { busy = false }
                            }
                        }) { Text("测试这条规则") }
                        if (trial.isNotBlank()) Text(trial, color = MaterialTheme.colorScheme.primary)
                        clean.invalid()?.let { Text(it) }
                        Button(enabled = !busy && clean.invalid() == null, modifier = Modifier.fillMaxWidth(), onClick = {
                            ask("保存「" + clean.name + "」？" + if (clean.enabled) "将优先于取件识别。" else "保存后仍为停用状态。") {
                                write { dao.save(clean) }
                            }
                        }) { Text("保存屏蔽模板") }
                    }
                }
            }
        }
    }
    if (question.isNotEmpty()) AlertDialog(onDismissRequest = { question = "" },
        title = { Text("确认修改") }, text = { Text(question) },
        confirmButton = { TextButton(onClick = { question = ""; confirmed() }) { Text("确认") } },
        dismissButton = { TextButton(onClick = { question = "" }) { Text("取消") } })
}

@Composable
private fun RuleInput(label: String, value: String, max: Int, lines: Int = 1, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= max) change(it) }, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 6)
}
