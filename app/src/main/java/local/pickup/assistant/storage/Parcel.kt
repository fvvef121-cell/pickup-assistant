package local.pickup.assistant.storage

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

internal enum class Status(val title: String) {
    PENDING("待领取"), REVIEW("待确认"), PICKED("已领取")
}

@Entity(tableName = "parcels", indices = [Index("receivedAt")])
internal data class Parcel(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val senderAddress: String? = null,
    val smsSignature: String? = null,
    val smsProvider: String? = null,
    val courierCompany: String? = null,
    val stationName: String? = null,
    val stationBrand: String? = null,
    val pickupLocation: String? = null,
    val pickupAddress: String? = null,
    val pickupCode: String? = null,
    val trackingTail: String? = null,
    val receivedAt: Long,
    val pickupDeadline: String? = null,
    val status: Status = Status.PENDING,
    val confidence: String = "手动添加",
    val matchedRuleId: String? = null,
    val sourceMessageId: Long? = null,
    val createdAt: Long = receivedAt,
    val updatedAt: Long = createdAt,
    val pickedUpAt: Long? = null,
    val reviewReason: String? = null,
    val sourceDigest: String? = null,
    val candidates: String? = null,
    val hiddenBy: Long? = null
) {
    val place: String get() = pickupLocation ?: stationName ?: pickupAddress ?: stationBrand ?: "地点未知"
}

// These keys prevent full rescans from resurrecting individually deleted SMS imports.
@Entity(tableName = "receipts")
internal data class Receipt(@PrimaryKey val messageKey: String, val parcelId: Long)

@Entity(tableName = "scan_checkpoint")
internal data class Checkpoint(
    val fromTime: Long, val untilTime: Long, val maxId: Long, @PrimaryKey val id: Int = 1
)
