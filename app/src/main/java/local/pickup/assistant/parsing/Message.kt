package local.pickup.assistant.parsing

internal enum class Kind(val title: String) {
    ARRIVAL("快递到件"), LOCKER("快递柜取件"), STATION("驿站取件"), REMINDER("取件提醒"),
    COLLECTED("已领取通知"), DELIVERY("派送通知"), SENDING("寄件通知"), TRACKING("物流状态"),
    OTP("验证码"), MARKETING("营销广告"), OTHER("其他短信")
}

internal enum class Decision(val title: String) {
    PICKUP("可取件"), REVIEW("待确认"), SKIP("不生成待领取包裹")
}

internal data class Sender(
    val address: String?, val signature: String?, val provider: String?,
    val courier: String?, val stationBrand: String?, val conflict: Boolean
)

internal data class Analysis(
    val sender: Sender, val kind: Kind, val decision: Decision, val reasons: List<String>,
    val code: String? = null, val location: String? = null, val station: String? = null,
    val address: String? = null, val tail: String? = null, val deadline: String? = null,
    val rule: String? = null, val candidates: List<String> = emptyList(), val blockedBy: Long? = null
) {
    val confidence: String get() = when {
        decision == Decision.REVIEW -> "低 · 需要人工核对"
        decision == Decision.SKIP -> "未评估取件码"
        rule?.startsWith("custom-") == true -> "本地自定义模板 · 上下文一致"
        rule == "generic" -> "中 · 通用规则与上下文一致"
        else -> "高 · 模板与上下文一致"
    }
}

// Normalize only the syntax used for SMS extraction, without converting codes to numbers.
internal fun normalize(text: String) = buildString(text.length) {
    for (ch in text) append(when (ch) {
        in '０'..'９', in 'Ａ'..'Ｚ', in 'ａ'..'ｚ' -> ch - 0xfee0
        '－', '﹣', '‐', '‑', '‒', '–', '—', '−' -> '-'
        '：' -> ':'
        '＊' -> '*'
        '　', ' ' -> ' '
        else -> ch
    })
}.trim()
