package local.pickup.assistant.storage

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
internal abstract class ParcelDao {
    @Query("SELECT * FROM parcels WHERE hiddenBy IS NULL ORDER BY receivedAt DESC, id DESC")
    abstract fun observe(): Flow<List<Parcel>>

    @Query("SELECT * FROM parcels WHERE id = :id")
    abstract fun byId(id: Long): Parcel?

    @Query("SELECT * FROM parcels WHERE hiddenBy IS NULL AND receivedAt BETWEEN :start AND :end AND (sourceDigest = :digest OR pickupCode = :code OR trackingTail = :tail)")
    abstract fun nearby(start: Long, end: Long, digest: String?, code: String?, tail: String?): List<Parcel>

    @Insert
    abstract fun insert(row: Parcel): Long

    @Update
    abstract fun update(row: Parcel): Int

    @Delete
    abstract fun remove(row: Parcel): Int

    @Query("SELECT EXISTS(SELECT 1 FROM receipts WHERE messageKey = :key)")
    abstract fun seen(key: String): Boolean

    @Query("SELECT parcels.* FROM parcels JOIN receipts ON parcels.id = receipts.parcelId WHERE messageKey = :key")
    abstract fun imported(key: String): Parcel?

    @Insert
    abstract fun remember(receipt: Receipt)

    @Query("SELECT * FROM scan_checkpoint WHERE id = 1")
    abstract fun checkpoint(): Checkpoint?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun saveCheckpoint(checkpoint: Checkpoint)

    @Query("DELETE FROM scan_checkpoint")
    abstract fun resetScan()

    @Query("DELETE FROM receipts")
    abstract fun forgetReceipts()

    @Query("DELETE FROM parcels")
    abstract fun removeAll()

    // Refresh only missing fields on the exact source. Tombstones, user edits and status survive.
    private fun enrich(old: Parcel?, fresh: Parcel): ImportResult {
        if (old == null || old.sourceDigest == null || old.sourceDigest != fresh.sourceDigest ||
            old.confidence == "人工确认" || fresh.status != Status.PENDING ||
            (old.pickupCode != null && old.pickupCode != fresh.pickupCode) ||
            (old.trackingTail != null && fresh.trackingTail != null && old.trackingTail != fresh.trackingTail)
        ) return ImportResult.DUPLICATE
        val filled = old.copy(
            pickupCode = old.pickupCode ?: fresh.pickupCode,
            pickupLocation = old.pickupLocation ?: fresh.pickupLocation,
            stationName = old.stationName ?: fresh.stationName,
            courierCompany = old.courierCompany ?: fresh.courierCompany,
            pickupAddress = old.pickupAddress ?: fresh.pickupAddress,
            trackingTail = old.trackingTail ?: fresh.trackingTail,
            pickupDeadline = old.pickupDeadline ?: fresh.pickupDeadline
        )
        if (filled == old) return ImportResult.DUPLICATE
        update(filled.copy(updatedAt = maxOf(old.updatedAt + 1, fresh.createdAt),
            matchedRuleId = fresh.matchedRuleId ?: old.matchedRuleId,
            reviewReason = if (old.status == Status.REVIEW) "已补全信息，请核对后确认。原提示：" +
                old.reviewReason.orEmpty().takeLast(100) else old.reviewReason))
        return ImportResult.FILLED
    }

    @Transaction
    open fun importOne(item: Incoming): ImportResult {
        if (item.key != null && seen(item.key)) return enrich(imported(item.key), item.row)
        val row = item.row
        val neighbors = nearby(row.receivedAt - MATCH_WINDOW, row.receivedAt + MATCH_WINDOW,
            row.sourceDigest, row.pickupCode, row.trackingTail)
        val related = neighbors.groupBy { relation(it, row) }
        val same = related[Relation.SAME].orEmpty()
        if (item.key == null && same.any { it.sourceDigest == row.sourceDigest }) return enrich(same.singleOrNull(), row)
        if (same.size == 1) {
            var original = same.single()
            if (item.key != null) {
                remember(Receipt(item.key, original.id))
                // Enrich a pasted record when the matching system message is later found.
                if (original.sourceMessageId == null && original.sourceDigest == row.sourceDigest) {
                    original = original.copy(sourceMessageId = row.sourceMessageId,
                        senderAddress = row.senderAddress ?: original.senderAddress,
                        receivedAt = row.receivedAt, updatedAt = maxOf(row.createdAt, original.updatedAt + 1))
                    update(original)
                }
            }
            return enrich(original, row)
        }
        val uncertain = same.isNotEmpty() || !related[Relation.UNCERTAIN].isNullOrEmpty()
        val saved = if (uncertain) row.copy(status = Status.REVIEW,
            reviewReason = "可能重复或取件码已变更，请与原包裹核对。原记录未改动。") else row
        val id = insert(saved)
        if (item.key != null) remember(Receipt(item.key, id))
        return if (saved.status == Status.REVIEW) ImportResult.REVIEW else ImportResult.NEW
    }

    @Transaction
    open fun saveManual(row: Parcel, now: Long): Long {
        require(!row.pickupCode.isNullOrBlank())
        if (row.id == 0L) return insert(row.copy(status = Status.PENDING, pickedUpAt = null))
        val original = byId(row.id) ?: error("missing")
        check(original.updatedAt == row.updatedAt)
        val status = if (original.status == Status.REVIEW) Status.PENDING else original.status
        check(update(row.copy(status = status, confidence = "人工确认", reviewReason = null,
            candidates = null, updatedAt = maxOf(now, original.updatedAt + 1))) == 1)
        return row.id
    }

    @Transaction
    open fun setPicked(id: Long, picked: Boolean, now: Long) {
        val row = byId(id) ?: error("missing")
        update(row.decide(if (picked) Status.PICKED else Status.PENDING, now))
    }

    @Transaction
    open fun hideReview(key: String, id: Long, fingerprint: String, rule: Long): Boolean {
        val row = imported(key) ?: return false
        if (row.status != Status.REVIEW || row.sourceMessageId != id || row.sourceDigest != fingerprint ||
            row.hiddenBy == rule) return false
        return update(row.copy(hiddenBy = rule, updatedAt = row.updatedAt + 1)) == 1
    }

    @Transaction
    open fun pickMany(items: List<Parcel>, now: Long) {
        require(items.isNotEmpty())
        for (item in items) {
            val current = byId(item.id)
            check(current == item && item.status == Status.PENDING)
            check(update(item.decide(Status.PICKED, now)) == 1)
        }
    }

    @Transaction
    open fun clear() {
        resetScan()
        forgetReceipts()
        removeAll()
    }
}
