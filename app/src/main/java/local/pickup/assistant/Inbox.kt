package local.pickup.assistant

import android.Manifest
import android.content.Context
import android.provider.Telephony.Sms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class InboxResult(
    val status: String,
    val samples: List<Pair<Long, Measurement?>> = emptyList()
)

internal suspend fun Context.readInbox(days: Int): InboxResult = withContext(Dispatchers.IO) {
    val denied = InboxResult("系统拒绝读取或权限已撤销，可改用粘贴测试。")
    if (!granted(Manifest.permission.READ_SMS)) return@withContext denied
    val since = System.currentTimeMillis() - days * 86_400_000L
    try {
        val cursor = contentResolver.query(
            Sms.Inbox.CONTENT_URI, arrayOf(Sms.DATE, Sms.BODY),
            "${Sms.DATE} >= ?", arrayOf(since.toString()), Sms.DEFAULT_SORT_ORDER
        ) ?: return@withContext InboxResult("系统未返回收件箱。可检查权限或改用粘贴测试。")
        val rows = mutableListOf<Pair<Long, Measurement?>>()
        cursor.use {
            while (rows.size < Probe.HISTORY_LIMIT && it.moveToNext()) {
                rows += it.getLong(0) to Probe.inspect(it.getString(1))
            }
        }
        if (!granted(Manifest.permission.READ_SMS)) return@withContext denied
        val readable = rows.count { it.second != null }
        val status = when {
            rows.isEmpty() -> "范围内未返回短信。可能没有记录，也可能被系统过滤。"
            readable == 0 -> "返回 ${rows.size} 条记录，正文均为空、过长或不可读。"
            else -> "近 $days 天抽查 ${rows.size} 条，读到 $readable 条正文。"
        }
        InboxResult(status, rows.take(3))
    } catch (_: SecurityException) {
        denied
    } catch (_: RuntimeException) {
        InboxResult("系统收件箱查询失败。请检查短信权限或改用粘贴测试。")
    }
}
