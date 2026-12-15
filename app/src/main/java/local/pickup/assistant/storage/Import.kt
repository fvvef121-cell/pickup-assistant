package local.pickup.assistant.storage

import java.security.MessageDigest
import local.pickup.assistant.parsing.*

internal const val MATCH_WINDOW = 48L * 60 * 60 * 1000
internal enum class ImportResult(val label: String) {
    FILLED("已补全原记录"), NEW("已加入待领取"), REVIEW("已放入待确认"), DUPLICATE("已处理，原记录不变"), SKIP("跳过非取件信息")
}

internal fun digest(input: String): String {
    val hash = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    val hex = "0123456789abcdef"
    return buildString(64) {
        for (byte in hash) {
            append(hex[(byte.toInt() and 255) ushr 4])
            append(hex[byte.toInt() and 15])
        }
    }
}

internal fun messageKey(id: Long, time: Long, sender: String?, fingerprint: String) =
    digest("$id|$time|" + sender.orEmpty() + "|" + fingerprint)

internal data class Incoming(val row: Parcel, val key: String?)

internal fun Analysis.toIncoming(
    text: String, received: Long, messageId: Long? = null, created: Long = received
): Incoming? {
    if (decision == Decision.SKIP) return null
    // An isolated "凭 … 领取" can be about a gift or food. Never file it as an SMS record.
    if (decision == Decision.REVIEW && !Classifier.hasContext(text, sender) &&
        !text.contains("取件码")) return null
    val fingerprint = digest(normalize(text))
    val row = Parcel(
        senderAddress = sender.address, smsSignature = sender.signature, smsProvider = sender.provider,
        courierCompany = sender.courier, stationName = station, stationBrand = sender.stationBrand,
        pickupLocation = location, pickupAddress = address, pickupCode = code, trackingTail = tail,
        receivedAt = received, pickupDeadline = deadline, confidence = confidence, matchedRuleId = rule,
        status = if (decision == Decision.PICKUP) Status.PENDING else Status.REVIEW,
        sourceMessageId = messageId, createdAt = created, updatedAt = created, sourceDigest = fingerprint,
        reviewReason = if (decision == Decision.REVIEW) kind.title + " · " + reasons.takeLast(2).joinToString("，") else null,
        candidates = candidates.takeIf { decision == Decision.REVIEW && it.isNotEmpty() }?.take(6)?.joinToString("、")
    )
    // Restored inboxes can reuse an ID. Include time, sender and content in the source key.
    val key = messageId?.let { messageKey(it, received, sender.address, fingerprint) }
    return Incoming(row, key)
}

internal enum class Relation { DISTINCT, SAME, UNCERTAIN }

private fun conflict(a: String?, b: String?) = a != null && b != null && a != b
private fun matches(a: String?, b: String?) = a != null && a == b

internal fun relation(a: Parcel, b: Parcel): Relation {
    if (kotlin.math.abs(a.receivedAt - b.receivedAt) > MATCH_WINDOW) return Relation.DISTINCT
    val sameText = matches(a.sourceDigest, b.sourceDigest)
    val senderDiffers = conflict(a.senderAddress, b.senderAddress) || conflict(a.smsSignature, b.smsSignature)
    // An edit must not break the original paste identity. Two distinct OS rows still require parcel evidence.
    if (sameText && !senderDiffers && (a.sourceMessageId == null || b.sourceMessageId == null)) {
        return Relation.SAME
    }
    if (conflict(a.trackingTail, b.trackingTail) || conflict(a.courierCompany, b.courierCompany) ||
        conflict(a.stationName, b.stationName) || conflict(a.pickupAddress, b.pickupAddress) ||
        conflict(a.pickupLocation, b.pickupLocation) || conflict(a.stationBrand, b.stationBrand)
    ) return Relation.DISTINCT
    val samePlace = matches(a.pickupLocation, b.pickupLocation) ||
        matches(a.pickupAddress, b.pickupAddress) || matches(a.stationName, b.stationName)
    val sameTail = matches(a.trackingTail, b.trackingTail)
    val sameCode = matches(a.pickupCode, b.pickupCode)
    if (sameCode && sameTail && a.trackingTail!!.length >= 4 && samePlace && !senderDiffers &&
        a.status != Status.REVIEW && b.status != Status.REVIEW) return Relation.SAME
    if (sameText || sameTail || (sameCode && samePlace)) return Relation.UNCERTAIN
    return Relation.DISTINCT
}

internal fun Parcel.decide(newStatus: Status, now: Long): Parcel {
    require(status != Status.REVIEW && newStatus != Status.REVIEW)
    if (status == newStatus) return this
    return copy(status = newStatus, pickedUpAt = if (newStatus == Status.PICKED) now else null,
        updatedAt = maxOf(now, updatedAt + 1))
}
