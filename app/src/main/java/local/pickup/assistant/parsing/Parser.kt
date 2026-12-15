package local.pickup.assistant.parsing

internal class Parser(private val rules: RuleBook, val custom: List<CustomRule> = emptyList(),
    private val blocks: List<BlockRule> = BlockRule.defaults) {
    private val senders = SenderAnalyzer(rules)
    private val invalidation = Regex("已失效|已过期|无需取件|请勿领取|已取消|已退回|已作废|取消取件|不要取件|尚未到达")
    private val explicit = Regex("取件码|提货码|领取码|开柜码|取货码|自提码")
    private val contextAction = Regex("取快递|取件|领取|取包裹|人工货架|开柜|提货|自提")
    private val unknownPickup = Regex("待取|来取|自取|请取|提取|领取|取货|提货|收货码|取码|取走|凭证|货架|取件|快递码|代收|到站")
    private val actionable = setOf(Kind.ARRIVAL, Kind.LOCKER, Kind.STATION, Kind.REMINDER)

    fun withRules(list: List<CustomRule>) = Parser(rules, list, blocks)

    fun matchesBlock(rule: BlockRule, text: String, number: String?): Boolean {
        val (source, body) = senders.analyze(normalize(text), number)
        return rule.matches(source, body)
    }

    fun parse(input: String, senderAddress: String? = null): Analysis {
        require(input.length in 1..MAX && input.isNotBlank() && (senderAddress?.length ?: 0) <= 64)
        val (source, body) = senders.analyze(normalize(input), senderAddress)
        val block = blocks.firstOrNull { it.matches(source, body) }
        if (block != null) return Analysis(source, Kind.OTHER, Decision.SKIP,
            listOf("命中屏蔽模板「" + block.name + "」，不会生成包裹或待确认记录"),
            rule = "block-" + block.id, blockedBy = block.id)
        val base = builtIn(input, senderAddress)
        if (custom.isEmpty()) return base
        val text = normalize(input)
        val hits = custom.mapNotNull { rule -> rule.extract(text, base.sender)?.let { rule to it } }
        return combine(base, text, hits)
    }

    fun builtIn(input: String, senderAddress: String? = null): Analysis {
        require(input.length in 1..MAX && input.isNotBlank() && (senderAddress?.length ?: 0) <= 64)
        val (sender, body) = senders.analyze(normalize(input), senderAddress)
        val kind = Classifier.classify(body, sender)
        val reasons = mutableListOf<String>()
        if (sender.address != null) reasons += "发送号码仅作记录，不单凭号码判断归属"
        if (sender.signature != null) reasons += "签名来自短信文本，未验证身份"
        if (sender.provider != null) reasons += "通知平台与承运公司分别识别"
        if (sender.courier != null) reasons += "签名或正文出现快递品牌"
        if (sender.stationBrand != null) reasons += "识别到驿站或柜机标识"
        val context = Classifier.hasContext(body, sender)

        if (kind !in actionable) {
            val uncertain = kind == Kind.COLLECTED ||
                (kind == Kind.TRACKING && unknownPickup.containsMatchIn(body))
            reasons += when {
                kind == Kind.COLLECTED -> "未关联已有包裹，需要人工核对领取状态"
                uncertain -> "疑似取件信息，但未识别到可靠格式"
                else -> "分类为" + kind.title + "，不提取取件码"
            }
            return Analysis(sender, kind, if (uncertain) Decision.REVIEW else Decision.SKIP, reasons)
        }

        val hits = rules.matches(sender.signature, body)
        val known = hits.flatMap { it.fields.entries }.groupBy({ it.key }, { it.value })
        val details = Tokens.details(body)
        fun values(key: String): Set<String> {
            val fromTemplate = known[key].orEmpty().toSet()
            val fromText = details[key].orEmpty()
            // An explicit second waybill suffix must never be hidden by a template.
            return if (key == "tail") fromTemplate + fromText else fromTemplate.ifEmpty { fromText }
        }
        fun field(key: String) = values(key).singleOrNull()
        val preferred = hits.maxByOrNull { it.fields.size }
        if (preferred != null) reasons += "模板命中 · " + preferred.label
        else reasons += "未命中内置模板，按取件关键词和前后文检查"
        // Also check for alternative codes outside the matched fragment.
        val codes = (values("code") + Tokens.candidates(body)).toList()
        val conflict = known.values.any { it.distinct().size > 1 } ||
            details.keys.any { values(it).size > 1 } || sender.conflict
        val action = explicit.containsMatchIn(body) || contextAction.containsMatchIn(body)
        val blocked = invalidation.containsMatchIn(body)
        if (conflict) reasons += "主体或提取字段存在冲突"
        if (blocked) reasons += "包含取消、失效或否定信息"
        if (!context) reasons += "缺少快递、驿站或柜机证据"
        if (!action) reasons += "取件动作不明确"
        reasons += when (codes.size) {
            0 -> "未找到可用的取件码"
            1 -> "取件提示附近只有一个符合格式的候选"
            else -> "出现多个候选，不自动选择"
        }
        val reliable = context && action && !blocked && !conflict && codes.size == 1
        return Analysis(
            sender, kind, if (reliable) Decision.PICKUP else Decision.REVIEW, reasons,
            code = codes.singleOrNull()?.takeIf { reliable },
            location = field("location"), station = field("station"),
            address = field("address"), tail = field("tail"), deadline = field("deadline"),
            rule = preferred?.id ?: "generic", candidates = if (blocked) emptyList() else codes
        )
    }

    private fun combine(
        base: Analysis, text: String, hits: List<Pair<CustomRule, Map<Field, String>>>
    ): Analysis {
        if (hits.isEmpty() || base.kind !in actionable + setOf(Kind.TRACKING, Kind.OTHER) ||
            invalidation.containsMatchIn(text) || Classifier.inTransit(text) || !Classifier.hasContext(text, base.sender)) return base
        val candidates = hits.flatMap { it.second.entries }.groupBy({ it.key }, { it.value })
        val codes = (base.candidates + candidates[Field.CODE].orEmpty() + Tokens.candidates(text)).distinct()
        val existing = base.values()
        val conflict = codes.size != 1 || base.sender.conflict ||
            candidates.any { (key, values) -> (values + listOfNotNull(existing[key])).distinct().size > 1 } ||
            Tokens.details(text).any { it.value.size > 1 } ||
            base.reasons.contains("主体或提取字段存在冲突")
        val labels = hits.joinToString("、") { it.first.name }
        val reasons = listOf("命中自定义模板 · " + labels)
        if (conflict) return base.copy(decision = Decision.REVIEW, code = null, candidates = codes,
            rule = "conflict", reasons = reasons + "模板、原有识别或多个候选存在冲突，请人工核对")
        val best = hits.maxBy { (if (it.first.number.isNotEmpty()) 20 else 0) +
            (if (it.first.signature != null) 10 else 0) + it.second.size }.first
        val fields = existing + candidates.mapValues { it.value.first() }
        return base.copy(
            kind = if (base.kind in actionable) base.kind else Kind.ARRIVAL,
            sender = base.sender.copy(courier = fields[Field.COURIER]), decision = Decision.PICKUP,
            reasons = reasons + "已检查快递上下文，所有命中字段一致",
            code = codes.single(), candidates = codes, rule = "custom-" + best.id,
            location = fields[Field.PLACE], station = fields[Field.STATION],
            address = fields[Field.ADDRESS], tail = fields[Field.TAIL], deadline = fields[Field.DEADLINE]
        )
    }

    companion object { const val MAX = 4096 }
}
