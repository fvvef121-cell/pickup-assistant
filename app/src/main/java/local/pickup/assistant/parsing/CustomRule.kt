package local.pickup.assistant.parsing

import org.json.JSONArray
import org.json.JSONObject

internal enum class Field(val label: String, val expression: String) {
    CODE("取件码", """[A-Za-z0-9][A-Za-z0-9-]{1,19}"""),
    PLACE("取件地点", TEXT),
    STATION("驿站名称", TEXT),
    COURIER("快递公司", """[^，,。；;！!\n]{1,32}?"""),
    TAIL("运单尾号", """[0-9]{3,10}"""),
    ADDRESS("取件地址", TEXT),
    DEADLINE("截止时间", """[^，,。；;！!\n]{1,32}?""");

    fun accepts(value: String): Boolean = Regex(expression).matches(value) && when (this) {
        CODE -> Tokens.valid(value)
        TAIL -> true
        DEADLINE -> value.any { it.isDigit() } || "今天" in value || "明天" in value
        else -> value.any { it.isLetter() }
    }
}

private const val TEXT = """[^，,。；;！!\n]{1,100}?"""
internal typealias Marks = Map<Field, IntRange>
internal data class Example(val text: String, val sender: String = "")

internal data class Anchor(val type: Field, val left: String, val right: String) {
    // Only escaped literals and bounded, app-owned field patterns are used.
    private val pattern = Regex(
        (if (left.isEmpty()) "^" else Regex.escape(left)) + "\\s{0,4}(" +
            type.expression + ")\\s{0,4}" + (if (right.isEmpty()) "$" else Regex.escape(right))
    )
    fun ranges(text: String): List<IntRange> {
        val result = mutableListOf<IntRange>()
        var start = 0
        while (start < text.length) {
            val match = pattern.find(text, start) ?: break
            val group = match.groups[1]!!
            val value = group.value.trim()
            if (type.accepts(value)) {
                val first = group.range.first + group.value.indexOf(value)
                result += first until first + value.length
            }
            if (result.size > 1) break
            start = group.range.last + 1
        }
        return result
    }

    fun preview() = left.ifEmpty { "开头" } + " 〔" + type.label + "〕 " + right.ifEmpty { "结尾" }
}

internal data class CustomRule(
    val id: Long, val name: String, val number: String, val signature: String?,
    val anchors: List<Anchor>
) {
    fun locate(text: String): Marks? {
        val result = linkedMapOf<Field, IntRange>()
        for (anchor in anchors) {
            val range = anchor.ranges(text).singleOrNull() ?: return null
            if (range.first <= (result.values.lastOrNull()?.last ?: -1)) return null
            result[anchor.type] = range
        }
        return result
    }
    fun extract(text: String, sender: Sender): Map<Field, String>? {
        if (number.isNotEmpty() && sender.address != number) return null
        if (signature != null && signature != sender.signature) return null
        return locate(text)?.mapValues { text.substring(it.value) }
    }
    fun encode(): String = JSONObject().apply {
        put("signature", signature.orEmpty())
        put("fields", JSONArray().apply {
            for (a in anchors) put(JSONArray(listOf(a.type.name, a.left, a.right)))
        })
    }.toString()

    companion object {
        fun decode(id: Long, name: String, number: String, json: String): CustomRule {
            val obj = JSONObject(json)
            val fields = obj.getJSONArray("fields")
            val anchors = List(fields.length()) {
                val row = fields.getJSONArray(it)
                Anchor(Field.valueOf(row.getString(0)), row.getString(1), row.getString(2))
            }
            require(anchors.any { it.type == Field.CODE })
            return CustomRule(id, name, number, obj.getString("signature").ifBlank { null }, anchors)
        }
    }
}

internal fun learn(sample: Example, marks: Marks, signature: String?, id: Long, name: String): CustomRule {
    val text = normalize(sample.text)
    require(text.length in 1..Parser.MAX && sample.sender.length <= 64) { "请检查短信和号码长度" }
    require(Field.CODE in marks) { "请先选中并标注取件码" }
    val ordered = marks.entries.sortedBy { it.value.first }
    // Keep a short literal on either side, never the marked value or a neighbouring number.
    fun context(chars: String): String = chars.trimStart().take(9).takeWhile {
        !it.isDigit() && it !in "\r\n，,。；;！!？?"
    }.ifEmpty { chars.trimStart().take(1).filterNot(Char::isDigit) }
    val anchors = ordered.mapIndexed { i, (field, range) ->
        val from = ordered.getOrNull(i - 1)?.value?.last?.plus(1) ?: 0
        val to = ordered.getOrNull(i + 1)?.value?.first ?: text.length
        require(!range.isEmpty() && range.first >= from && range.last < to) { "标注重叠或越界，请重新选择" }
        val value = text.substring(range)
        require(field.accepts(value)) { field.label + "格式不合适，请缩小选区或检查内容" }
        val before = text.substring(from, range.first)
        val after = text.substring(range.last + 1, to)
        val left = context(before.reversed()).reversed()
        val right = context(after)
        require((left.isNotBlank() || range.first == 0) &&
            (right.isNotBlank() || range.last == text.lastIndex)) { field.label + "与相邻字段之间需要固定文字或标点" }
        if (field == Field.CODE) {
            require(left.length + right.length >= 2 && (left + right).any(Char::isLetter)) {
                "取件码附近缺少固定文字，无法可靠定位"
            }
            require(!Regex("尾号|电话|手机|单号|订单号|验证码").containsMatchIn(left)) { "请勿把尾号或电话标为取件码" }
        }
        Anchor(field, left, right)
    }
    val rule = CustomRule(id, name.trim(), sample.sender.trim(), signature, anchors)
    require(rule.locate(text) == marks) { "字段无法唯一定位，请核对选区，或增加相邻字段标注" }
    return rule
}

internal fun Analysis.values(): Map<Field, String> = listOfNotNull(
    code?.let { Field.CODE to it }, location?.let { Field.PLACE to it },
    station?.let { Field.STATION to it }, sender.courier?.let { Field.COURIER to it },
    address?.let { Field.ADDRESS to it }, tail?.let { Field.TAIL to it },
    deadline?.let { Field.DEADLINE to it }
).toMap()
