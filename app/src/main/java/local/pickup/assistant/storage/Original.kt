package local.pickup.assistant.storage

import android.Manifest
import android.content.Context
import android.provider.Telephony.Sms
import local.pickup.assistant.granted
import local.pickup.assistant.parsing.Parser
import local.pickup.assistant.parsing.normalize

internal data class Original(val id: Long, val time: Long, val number: String, val text: String)

internal fun Parcel.verifies(sms: Original): Boolean {
    if (sourceDigest == null || sms.text.isBlank() || sms.text.length > Parser.MAX ||
        sms.number.trim() != senderAddress.orEmpty()) return false
    if (sourceMessageId != null) {
        if (sms.id != sourceMessageId || sms.time != receivedAt) return false
    } else if (senderAddress == null || sms.time !in (receivedAt - 120000)..(receivedAt + 120000)) return false
    return digest(normalize(sms.text)) == sourceDigest
}

// A broadcast can arrive just before the system stores the SMS. Without a row ID
// require exactly one recent inbox match, including the sender and body digest.
internal fun Context.original(row: Parcel): Original? {
    if (row.sourceDigest == null || (row.sourceMessageId == null && row.senderAddress == null)) return null
    if (!granted(Manifest.permission.READ_SMS)) throw SecurityException()
    val exact = row.sourceMessageId != null
    val where = if (exact) "_id = ? AND date = ?" else "date >= ? AND date <= ?"
    val args = if (exact) arrayOf(row.sourceMessageId.toString(), row.receivedAt.toString())
        else arrayOf((row.receivedAt - 120000).toString(), (row.receivedAt + 120000).toString())
    val cursor = contentResolver.query(Sms.Inbox.CONTENT_URI, arrayOf(Sms._ID, Sms.DATE, Sms.ADDRESS, Sms.BODY),
        where, args, null) ?: return null
    var found: Original? = null
    cursor.use {
        val id = it.getColumnIndexOrThrow(Sms._ID)
        val time = it.getColumnIndexOrThrow(Sms.DATE)
        val from = it.getColumnIndexOrThrow(Sms.ADDRESS)
        val body = it.getColumnIndexOrThrow(Sms.BODY)
        while (it.moveToNext()) {
            val candidate = Original(it.getLong(id), it.getLong(time), it.getString(from).orEmpty(),
                it.getString(body).orEmpty())
            if (!row.verifies(candidate)) continue
            if (found != null) return null
            found = candidate
        }
    }
    if (!granted(Manifest.permission.READ_SMS)) throw SecurityException()
    return found
}
