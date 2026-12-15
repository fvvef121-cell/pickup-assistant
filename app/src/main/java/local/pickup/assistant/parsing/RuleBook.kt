package local.pickup.assistant.parsing

import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray.strings() = List(length()) { getString(it) }

internal class Brands(json: JSONObject) {
    private val names = buildMap<String, String> {
        for (brand in json.keys()) {
            put(brand, brand)
            json.getJSONArray(brand).strings().forEach { put(it, brand) }
        }
    }
    // Longest alias first, so 京东物流 does not also count as 京东快递.
    private val search = Regex(names.keys.sortedByDescending { it.length }
        .joinToString("|") {
            if (it.first().isLetter() && it.first().code < 128)
                "(?<![a-zA-Z0-9])" + Regex.escape(it) + "(?![a-zA-Z0-9])"
            else Regex.escape(it)
        }, RegexOption.IGNORE_CASE)

    fun identify(text: String) = search.findAll(text).mapNotNull { hit ->
        names[hit.value] ?: names.entries.firstOrNull { it.key.equals(hit.value, true) }?.value
    }.toSet()
}

internal data class TemplateHit(val id: String, val label: String, val fields: Map<String, String>)

internal class RuleBook(json: String) {
    private val data = JSONObject(json)
    val couriers = Brands(data.getJSONObject("couriers"))
    val stations = Brands(data.getJSONObject("stations"))
    val providers = Brands(data.getJSONObject("providers"))

    private class Template(row: JSONObject) {
        val id = row.getString("id")
        val label = row.getString("label")
        val signature = row.getString("signature")
        val fields = row.getJSONArray("fields").strings()
        val pattern = Regex(row.getString("pattern").replace("@CODE", Tokens.wrapped))
    }
    private val templates = data.getJSONArray("templates").let { rows ->
        List(rows.length()) { Template(rows.getJSONObject(it)) }
    }

    fun matches(signature: String?, body: String): List<TemplateHit> = buildList {
        for (t in templates) {
            if (signature != t.signature) continue
            for (match in t.pattern.findAll(body)) {
                val fields = t.fields.zip(match.groupValues.drop(1).map { it.trim() }).toMap()
                if (Tokens.valid(fields.getValue("code"))) add(TemplateHit(t.id, t.label, fields))
            }
        }
    }
}
