package local.pickup.assistant.parsing

internal data class Trial(val rule: CustomRule, val results: List<TrialResult>) {
    val passed get() = results.isNotEmpty() && results.all { it.success }
}
internal data class TrialResult(
    val fields: Map<Field, String>, val success: Boolean, val message: String
)

internal fun Parser.tryRule(
    sample: Example, marks: Marks, title: String, old: CustomRule?, more: List<String>
): Trial {
    require(title.isNotBlank()) { "请输入模板名称" }
    val input = normalize(sample.text)
    require(input.length in 1..Parser.MAX) { "请先提供一条完整短信" }
    val base = builtIn(input, sample.sender)
    val candidate = if (marks.isEmpty() && old != null)
        old.copy(name = title.trim(), number = sample.sender.trim())
    else learn(sample, marks, base.sender.signature, old?.id ?: 0, title)
    val others = custom.filter { it.id != candidate.id }
    val combined = withRules(others + candidate)
    val samples = (listOf(input) + more.map(::normalize)).filter { it.isNotBlank() }.distinct()
    require(samples.size <= 12 && samples.all { it.length <= Parser.MAX }) { "最多测试 12 条短信，每条不超过 4096 字" }
    return Trial(candidate, samples.map { text ->
        val built = builtIn(text, sample.sender)
        val extracted = candidate.extract(text, built.sender)
        val result = combined.parse(text, sample.sender)
        val also = others.filter { it.extract(text, built.sender) != null }.map { it.name }
        val overlap = (also + listOfNotNull(built.rule?.let { "原规则 " + it })).joinToString("、")
        val note = if (overlap.isEmpty()) "" else " · 同时命中：" + overlap
        val ok = extracted != null && result.decision == Decision.PICKUP &&
            result.rule?.startsWith("custom-") == true
        val reason = when {
            result.blockedBy != null -> result.reasons.first() + "。请先检查屏蔽模板"
            extracted == null -> "未能唯一提取所有字段，请检查短信签名、选区和前后文字"
            result.rule == "conflict" -> "结果冲突，请修改标注或先禁用冲突模板"
            !ok -> "未通过快递上下文或安全检查（" + built.kind.title + "）"
            else -> "通过 · 未发现冲突"
        }
        TrialResult(extracted.orEmpty(), ok, reason + note)
    })
}
