package local.pickup.assistant

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import local.pickup.assistant.parsing.*
import local.pickup.assistant.storage.*

private const val DEMO = "【松林驿站】包裹已入库，货架凭条H6-2-08，请到东门自提点领取。"
private val tones = listOf(0xFFFFCE8A, 0xFFA9EAD8, 0xFFB2DBFF, 0xFFFFBCBE, 0xFFE1CAFF, 0xFFCAEB97, 0xFFFFE985)
private fun tone(field: Field) = Color(tones[field.ordinal])

@Composable
private fun HistoryPicker(choose: (Example) -> Unit) {
    val context = LocalContext.current.applicationContext
    var filter by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Source>?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        error = false
        results = null
        try {
            results = withContext(Dispatchers.IO) { context.sources(search = query) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true }
    }
    Text("最近 30 天的快递相关短信，最多显示 60 条。点选一条作为样本。")
    Row {
        OutlinedTextField(value = filter, onValueChange = { filter = it }, singleLine = true,
            modifier = Modifier.weight(1f), label = { Text("搜索正文") })
        TextButton(onClick = { query = filter }) { Text("查找") }
    }
    if (error || results?.isEmpty() == true) Text("无法读取或未找到相关短信，请直接粘贴原文。")
    else if (results == null) LinearProgressIndicator()
    else Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
        for (row in results.orEmpty()) {
            Surface(onClick = { choose(row.example) }, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(displayTime(row.date), style = MaterialTheme.typography.labelMedium)
                    Text(row.example.text, maxLines = 4)
                }
            }
            HorizontalDivider()
        }
    }
}

@Composable
internal fun RuleEditor(
    seed: Example, original: RuleRow?, all: List<RuleRow>, access: Boolean, saving: Boolean,
    save: (CustomRule) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var name by remember { mutableStateOf(original?.name.orEmpty()) }
    var number by remember { mutableStateOf(seed.sender) }
    var input by remember { mutableStateOf(TextFieldValue(seed.text)) }
    var marks by remember { mutableStateOf<Marks>(emptyMap()) }
    var history by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    var trial by remember(input.text, marks, name, number, more, all) { mutableStateOf<Trial?>(null) }
    val enabled = !running && !saving
    val old = remember(original) { original?.rule() }
    val scroll = rememberScrollState()
    fun setSample(value: Example) {
        input = TextFieldValue(value.text)
        number = value.sender
        marks = emptyMap()
        warning = ""
        history = false
    }
    fun mark(field: Field) {
        val start = input.selection.min
        val end = input.selection.max
        val selected = input.text.substring(start, end)
        val value = selected.trim()
        if (value.isEmpty()) { warning = "请长按短信并拖动手柄，先选中一段文字。"; return }
        val from = start + selected.indexOf(value)
        val range = from until from + value.length
        if (marks.any { (f, r) -> f != field && range.first <= r.last && r.first <= range.last }) {
            warning = "选区与已有标注重叠，请先移除原标注。"
            return
        }
        marks = marks + (field to range)
        input = input.copy(selection = TextRange(range.last + 1))
        warning = ""
        focus.clearFocus()
    }
    val overlay = remember(marks) {
        VisualTransformation { raw ->
            val styled = buildAnnotatedString {
                append(raw)
                for ((field, r) in marks) if (r.last < raw.length)
                    addStyle(SpanStyle(color = Color.Black, background = tone(field)), r.first, r.last + 1)
            }
            TransformedText(styled, OffsetMapping.Identity)
        }
    }

    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("1  选择短信", fontWeight = FontWeight.Bold)
        Row {
            if (access) TextButton(onClick = { history = !history }, enabled = enabled) {
                Text(if (history) "收起历史" else "从历史短信选择")
            }
            TextButton(onClick = {
                setSample(Example(DEMO))
                if (name.isBlank()) name = "松林货架"
                more = DEMO.replace("H6-2-08", "08-2-0091")
            }, enabled = enabled) { Text("填入练习样本") }
        }
        if (!access) Text("未获读取权限，可长按粘贴或通过系统分享导入。")
        if (history && access && enabled) HistoryPicker(::setSample)
        Text("长按选中文字，再点下方字段。取件码必选，其他字段按需标注。编辑原文会清除标注。",
            style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(input, onValueChange = { next ->
            if (next.text.length <= Parser.MAX) {
                if (input.text != next.text) marks = emptyMap()
                input = next
                warning = ""
            } else warning = "短信过长，请控制在 4096 字以内。"
        }, enabled = enabled, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 9,
            label = { Text("短信原文 · 可粘贴") }, visualTransformation = overlay)
        val selection = input.selection
        Text(if (selection.collapsed) "2  标注字段" else "已选中  " +
            input.text.substring(selection.min, selection.max).take(48), fontWeight = FontWeight.Bold)
        for (group in Field.entries.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (field in group) Button(onClick = { mark(field) }, enabled = enabled,
                colors = ButtonDefaults.buttonColors(containerColor = tone(field), contentColor = Color.Black),
                contentPadding = PaddingValues(6.dp), modifier = Modifier.weight(1f)) {
                Text(field.label + if (field == Field.CODE) " *" else "")
            }
            repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
        }
        for ((field, r) in marks) Row {
            Text(field.label + "　" + input.text.substring(r), Modifier.weight(1f).padding(top = 10.dp))
            TextButton(enabled = enabled, onClick = { marks = marks - field; warning = "" }) { Text("移除") }
        }
        if (warning.isNotEmpty() && selection.collapsed) Text(warning, color = MaterialTheme.colorScheme.error)
        if (old != null) {
            Text("留空标注可直接测试原规则或修改名称、号码。要改变提取方式，请重新标注。")
            old.anchors.forEach { Text(it.preview()) }
        }
        OutlinedTextField(name, { if (it.length <= 40) name = it }, label = { Text("模板名称") },
            enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(number, { if (it.length <= 64) number = it }, label = { Text("适用号码 · 留空不限") },
            enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("3  多样本测试", fontWeight = FontWeight.Bold)
        OutlinedTextField(more, { if (it.length <= 45067) more = it }, label = { Text("其他同类短信，每行一条") },
            enabled = enabled, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
        Text("最多 11 条额外样本，按上方号码测试。测试短信仅临时显示，模板会保存标注附近的短语。")
        Button(enabled = enabled, modifier = Modifier.fillMaxWidth(), onClick = {
            focus.clearFocus()
            running = true
            warning = ""
            trial = null
            val raw = input.text
            val text = normalize(raw)
            val offset = raw.length - raw.trimStart().length
            val spans = marks.mapValues { (_, r) -> r.first - offset..r.last - offset }
            val sample = Example(text, number.trim())
            val title = name
            val extra = more.lines()
            scope.launch {
                try {
                    trial = withContext(Dispatchers.IO) {
                        context.localParser().tryRule(sample, spans, title, old, extra)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: IllegalArgumentException) { warning = e.message ?: "请检查标注" }
                catch (_: Exception) { warning = "模板测试失败，请重新检查样本和标注。" }
                finally { running = false }
            }
        }) { Text(if (running) "测试中…" else "生成规则并测试") }
        if (warning.isNotEmpty()) Text(warning, color = MaterialTheme.colorScheme.error)
        trial?.let { result ->
            Text("规则预览 · " + (result.rule.signature ?: "未限定签名"), fontWeight = FontWeight.Bold)
            result.rule.anchors.forEach { Text(it.preview(), color = MaterialTheme.colorScheme.primary) }
            if (result.results.size == 1) Text("只有一条不同的样本，尚未充分验证。建议换码后再测。", color = MaterialTheme.colorScheme.error)
            result.results.forEachIndexed { i, r ->
                HorizontalDivider()
                Text("样本 " + (i + 1) + "  " + r.message, fontWeight = FontWeight.Bold,
                    color = if (r.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                for ((f, v) in r.fields) Text(f.label + "　" + v)
            }
            Button(onClick = { save(result.rule) }, enabled = result.passed && enabled,
                modifier = Modifier.fillMaxWidth()) { Text("确认保存并启用") }
        }
        Spacer(Modifier.height(24.dp))
    }
}
