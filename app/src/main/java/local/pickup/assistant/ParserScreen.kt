package local.pickup.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.pickup.assistant.parsing.Analysis
import local.pickup.assistant.parsing.Decision
import local.pickup.assistant.parsing.Parser


private val examples = listOf(
    "到件" to "【递管家】您的包裹:*00072已到松林校区东侧自助区，请用A8-1-007到人工货架取包裹。",
    "多码" to "【丰巢】您的快递已到，开柜码0023，另一个取件码A0-09。",
    "验证码" to "【顺丰】您的登录验证码为000000，仅用于本次模拟登录。"
)

@Composable
internal fun ParserScreen(
    onBack: () -> Unit,
    template: (String, String) -> Unit,
    onImport: (Analysis, String) -> Unit,
    saving: Boolean,
    feedback: String
) {
    val context = LocalContext.current.applicationContext
    val parser = remember { lazy { context.localParser() } }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var body by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Analysis?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun edit(content: String, number: String) {
        body = content
        sender = number
        result = null
        error = ""
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.parcel), null, Modifier.size(56.dp))
                Column(Modifier.weight(1f)) {
                    Text("短信解析", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.version), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onBack, enabled = !saving) { Text("返回包裹") }
            }
            Text("粘贴后先解析，再决定是否保存。只保存包裹字段，不保存短信正文。")
            Surface(
                shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("模拟短信", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((label, example) in examples) {
                            AssistChip(onClick = { edit(example, "") }, enabled = !busy && !saving,
                                label = { Text(label) })
                        }
                    }
                    OutlinedTextField(
                        value = body, onValueChange = { edit(it, sender) }, modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && !saving, minLines = 3, maxLines = 6,
                        label = { Text("输入或长按粘贴完整短信") },
                        isError = body.length > Parser.MAX,
                        supportingText = { Text("${body.length} / ${Parser.MAX}") }
                    )
                    OutlinedTextField(
                        value = sender, onValueChange = { edit(body, it) }, enabled = !busy && !saving,
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("发送号码（选填）") }, isError = sender.length > 64
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = !busy && !saving && body.isNotBlank() && body.length <= Parser.MAX && sender.length <= 64,
                            onClick = {
                                focus.clearFocus()
                                val content = body
                                val number = sender
                                busy = true
                                error = ""
                                scope.launch {
                                    try {
                                        result = withContext(Dispatchers.Default) {
                                            parser.value.parse(content, number)
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        error = "本地解析失败，请清空后用模拟短信重试。"
                                    } finally { busy = false }
                                }
                            }
                        ) { Text(if (busy) "解析中…" else "本地解析") }
                        TextButton(enabled = !busy && !saving, onClick = { edit("", "") }) { Text("清空") }
                    }
                    val hint = when {
                        body.length > Parser.MAX -> "短信过长，请缩短至 4096 个 UTF-16 单元以内。"
                        sender.length > 64 -> "发送号码过长，请缩短至 64 个字符以内。"
                        else -> error
                    }
                    if (hint.isNotEmpty()) Text(hint, color = MaterialTheme.colorScheme.error)
                }
            }
            if (feedback.isNotEmpty()) Text(feedback, color = MaterialTheme.colorScheme.error)
            result?.let { data ->
                if (data.decision != Decision.SKIP) {
                    Button(
                        onClick = { onImport(data, body) }, enabled = !busy && !saving,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (data.decision == Decision.REVIEW) "保存到待确认" else "保存包裹") }
                }
                if (data.blockedBy == null) TextButton(onClick = { template(body, sender) }, enabled = !saving && !busy) {
                    Text("用这条短信创建模板")
                }
                AnalysisCard(data)
            }
        }
    }
}

@Composable
private fun AnalysisCard(data: Analysis) {
    val colors = MaterialTheme.colorScheme
    val heading = remember { BringIntoViewRequester() }
    LaunchedEffect(data) { heading.bringIntoView() }
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = if (data.decision == Decision.PICKUP) colors.primaryContainer else colors.surfaceContainer,
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.bringIntoViewRequester(heading), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(data.decision.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(if (data.blockedBy != null) "已屏蔽" else data.kind.title)
                data.code?.let { Text(it, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold) }
            }
            if (data.decision == Decision.REVIEW && data.candidates.isNotEmpty()) {
                Text("待核对候选　" + data.candidates.take(6).joinToString("、") +
                    if (data.candidates.size > 6) " 等" else "")
            }
            HorizontalDivider()
            val sender = data.sender
            val fields = listOf(
                "发送号码" to sender.address, "短信签名" to sender.signature,
                "通知平台" to sender.provider, "快递公司" to sender.courier,
                "驿站标识" to sender.stationBrand, "驿站名称" to data.station,
                "取件地点" to data.location, "详细地址" to data.address,
                "运单尾号" to data.tail, "截止时间" to data.deadline
            )
            for ((name, value) in fields) {
                Row {
                    Text(name, Modifier.weight(0.36f), style = MaterialTheme.typography.bodyMedium)
                    Text(value ?: "未知", Modifier.weight(0.64f), style = MaterialTheme.typography.bodyMedium)
                }
            }
            HorizontalDivider()
            Text("判断依据", style = MaterialTheme.typography.titleMedium)
            Text(data.confidence)
            data.rule?.let { Text("规则　$it") }
            for (reason in data.reasons) Text("•  $reason", style = MaterialTheme.typography.bodyMedium)
            Text("可信度仅表示规则证据强弱。号码和签名不能验证身份。", style = MaterialTheme.typography.bodySmall)
        }
    }
}
