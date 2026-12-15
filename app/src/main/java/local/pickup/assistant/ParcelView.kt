package local.pickup.assistant

import local.pickup.assistant.storage.*

internal data class Section(val title: String?, val rows: List<Parcel>)

internal fun sections(rows: List<Parcel>, status: Status, query: String, grouped: Boolean): List<Section> {
    val term = query.trim()
    val visible = rows.filter { row ->
        row.hiddenBy == null && row.status == status && (term.isEmpty() || listOfNotNull(
            row.pickupCode, row.courierCompany, row.stationName, row.stationBrand,
            row.place, row.pickupAddress, row.trackingTail, row.smsSignature
        ).any { it.contains(term, ignoreCase = true) })
    }.sortedWith(compareByDescending<Parcel> { it.receivedAt }.thenByDescending { it.id })
    if (visible.isEmpty()) return emptyList()
    if (!grouped) return listOf(Section(null, visible))
    return visible.groupBy { it.place.trim() }.toSortedMap(compareBy<String> { it == "地点未知" }.thenBy { it })
        .map { Section(it.key, it.value) }
}
