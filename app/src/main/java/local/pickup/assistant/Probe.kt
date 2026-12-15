package local.pickup.assistant

// Only non-content measurements can leave the acquisition callbacks.
internal data class Measurement(
    val characters: Int,
    val segments: Int,
    val matched: Boolean
)

internal object Probe {
    const val MAX_LENGTH = 16_384
    const val WINDOW_MS = 600_000L
    const val HISTORY_LIMIT = 20

    // Three unique boundaries let the user verify order without displaying personal text.
    const val START = "测试开始"
    const val MIDDLE = "测试中间"
    const val END = "测试结束"

    fun inspect(text: CharSequence?): Measurement? {
        if (text == null || text.length !in 1..MAX_LENGTH || text.isBlank()) return null
        val middle = text.indexOf(MIDDLE, START.length)
        return Measurement(
            Character.codePointCount(text, 0, text.length), 1,
            text.startsWith(START) && middle >= START.length && text.endsWith(END)
        )
    }

    fun combine(parts: List<Pair<String?, String?>>): Measurement? {
        if (parts.size !in 1..255) return null
        val sender = parts.first().first
        if (parts.size > 1 && sender.isNullOrBlank()) return null
        val joined = StringBuilder()
        for ((address, body) in parts) {
            if (address != sender || body.isNullOrEmpty() || body.length > MAX_LENGTH - joined.length) return null
            joined.append(body)
        }
        return inspect(joined)?.copy(segments = parts.size)
    }

    fun acceptsNotification(confirmed: String?, current: String?, source: String, summary: Boolean,
                            candidates: List<String> = emptyList()): Boolean =
        !summary && source == confirmed && validSource(confirmed, current, candidates)

    fun active(start: Long?, now: Long): Boolean =
        start != null && now >= start && now - start < WINDOW_MS
}
