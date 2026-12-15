package local.pickup.assistant.storage

import android.Manifest
import android.content.Context
import android.database.Cursor
import android.provider.Telephony.Sms
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.pickup.assistant.granted
import local.pickup.assistant.parsing.Parser
import local.pickup.assistant.parsing.normalize
import local.pickup.assistant.localParser

internal const val DAY = 86_400_000L
private const val OVERLAP = 10 * 60_000L

internal data class ScanPlan(val start: Long, val end: Long, val last: Checkpoint?) {
    val filter = "date >= ? AND date <= ?" + if (last != null) " AND (date >= ? OR _id > ?)" else ""
    val args = (listOf(start, end) + if (last != null) listOf(last.untilTime - OVERLAP, last.maxId)
        else emptyList()).map { it.toString() }.toTypedArray()
}

internal fun planScan(now: Long, days: Int, rescan: Boolean, saved: Checkpoint?): ScanPlan {
    require(days in listOf(1, 7, 30))
    val start = now - days * DAY
    val last = saved?.takeIf { !rescan && it.fromTime <= start && it.untilTime in start..now }
    return ScanPlan(start, now, last)
}

internal class ScanResult(val incremental: Boolean) {
    var inspected = 0
    var added = 0
    var review = 0
    var filled = 0
    var repeated = 0
    var blocked = 0
    var hidden = 0
    var skipped = 0
    fun summary(): String {
        val mode = if (incremental) "增量" else "按范围"
        if (inspected == 0) return mode + "扫描未返回短信。可能没有新记录或受系统限制，可重新扫描。"
        return mode + "检查 $inspected 条 · 补全 $filled · 新增 $added · 待确认 $review · 已处理 $repeated · 屏蔽 $blocked（隐藏旧待确认 $hidden）· 跳过 $skipped"
    }
}

// Serialize scans and clearing across activity recreation. No background polling.
internal val scanLock = Mutex()

internal suspend fun scanInbox(
    context: Context, dao: ParcelDao, days: Int, rescan: Boolean, auto: Boolean = false
): ScanResult = scanLock.withLock {
    fun checkAccess() {
        if (!context.granted(Manifest.permission.READ_SMS) || (auto && !context.options().auto)) throw SecurityException()
    }
    checkAccess()
    val parser = context.localParser()
    val plan = planScan(System.currentTimeMillis(), days, rescan, dao.checkpoint())
    val cursor = context.contentResolver.query(
        Sms.Inbox.CONTENT_URI, arrayOf(Sms._ID, Sms.DATE, Sms.ADDRESS, Sms.BODY),
        plan.filter, plan.args, "date ASC, _id ASC"
    ) ?: error("inbox unavailable")
    cursor.use { processInbox(it, plan, dao, parser, ::checkAccess) }
}

// Each source and its parcel are committed together. Advance the cursor only after the
// complete scan, so a cancellation can be retried without skipping or doubling any rows.
internal suspend fun processInbox(
    cursor: Cursor, plan: ScanPlan, dao: ParcelDao, parser: Parser, checkAccess: () -> Unit
): ScanResult {
    val result = ScanResult(plan.last != null)
    val idColumn = cursor.getColumnIndexOrThrow(Sms._ID)
    val timeColumn = cursor.getColumnIndexOrThrow(Sms.DATE)
    val bodyColumn = cursor.getColumnIndexOrThrow(Sms.BODY)
    val senderColumn = cursor.getColumnIndexOrThrow(Sms.ADDRESS)
    var highId = plan.last?.maxId ?: 0L
    while (cursor.moveToNext()) {
        currentCoroutineContext().ensureActive()
        checkAccess()
        val id = cursor.getLong(idColumn)
        val time = cursor.getLong(timeColumn)
        if (time !in plan.start..plan.end) continue
        result.inspected++
        highId = maxOf(highId, id)
        val body = cursor.getString(bodyColumn)
        val sender = cursor.getString(senderColumn)
        if (body.isNullOrBlank() || body.length > Parser.MAX || (sender?.length ?: 0) > 64) {
            result.skipped++
            continue
        }
        val analysis = parser.parse(body, sender)
        if (analysis.blockedBy != null) {
            val hash = digest(normalize(body))
            val key = messageKey(id, time, analysis.sender.address, hash)
            if (dao.hideReview(key, id, hash, analysis.blockedBy)) result.hidden++
            result.blocked++
            continue
        }
        val item = analysis.toIncoming(body, time, id, plan.end)
        when (if (item != null) dao.importOne(item) else ImportResult.SKIP) {
            ImportResult.FILLED -> result.filled++
            ImportResult.NEW -> result.added++
            ImportResult.REVIEW -> result.review++
            ImportResult.DUPLICATE -> result.repeated++
            ImportResult.SKIP -> result.skipped++
        }
    }
    currentCoroutineContext().ensureActive()
    checkAccess()
    if (result.inspected > 0) dao.saveCheckpoint(Checkpoint(plan.start, plan.end, highId))
    return result
}
