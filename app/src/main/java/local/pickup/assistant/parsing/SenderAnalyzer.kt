package local.pickup.assistant.parsing

internal class SenderAnalyzer(private val rules: RuleBook) {
    private val prefix = Regex("""^[【\[]([^】\]\n]{1,32})[】\]]""")
    private val suffix = Regex("""[【\[]([^】\]\n]{1,32})[】\]]$""")

    fun analyze(text: String, number: String?): Pair<Sender, String> {
        val match = prefix.find(text) ?: suffix.find(text)
        val signature = match?.groupValues?.get(1)?.trim()?.ifBlank { null }
        val body = if (match != null) text.removeRange(match.range).trim() else text
        val header = signature.orEmpty()
        val context = body.substringBefore("地址:")
        val courierSet = rules.couriers.identify(header) + rules.couriers.identify(context)
        val stations = rules.stations.identify(header) + rules.stations.identify(context)
        val providers = rules.providers.identify(header) + rules.providers.identify(context)
        val sender = Sender(
            number?.trim()?.ifBlank { null }, signature, providers.singleOrNull(),
            courierSet.singleOrNull(), stations.singleOrNull(),
            courierSet.size > 1 || stations.size > 1 || providers.size > 1
        )
        return sender to body
    }
}
