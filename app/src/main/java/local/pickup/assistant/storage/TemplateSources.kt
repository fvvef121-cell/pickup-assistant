package local.pickup.assistant.storage

import android.Manifest
import android.content.Context
import android.provider.Telephony.Sms
import local.pickup.assistant.granted
import local.pickup.assistant.localParser
import local.pickup.assistant.parsing.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class Source(val example: Example, val date: Long)

// The history picker holds at most 60 relevant samples, in memory only. For one
// existing parcel require its actual inbox identity, including the original digest.
internal suspend fun Context.sources(row: Parcel? = null, search: String = ""): List<Source> {
    if (row != null) {
        val sms = original(row) ?: return emptyList()
        return listOf(Source(Example(sms.text, sms.number), sms.time))
    }
    fun access() { if (!granted(Manifest.permission.READ_SMS)) throw SecurityException() }
    access()
    val parser = localParser()
    val filter = "date >= ?"
    val args = arrayOf((System.currentTimeMillis() - 30 * DAY).toString())
    val result = mutableListOf<Source>()
    val cursor = contentResolver.query(Sms.Inbox.CONTENT_URI, arrayOf(Sms.BODY, Sms.ADDRESS, Sms.DATE),
        filter, args, "date DESC") ?: error("unavailable")
    cursor.use {
        val message = it.getColumnIndexOrThrow(Sms.BODY)
        val from = it.getColumnIndexOrThrow(Sms.ADDRESS)
        val date = it.getColumnIndexOrThrow(Sms.DATE)
        while (result.size < 60 && it.moveToNext()) {
            currentCoroutineContext().ensureActive()
            val body = it.getString(message) ?: continue
            val sender = it.getString(from).orEmpty()
            if (body.isBlank() || body.length > Parser.MAX || sender.length > 64 ||
                !body.contains(search.trim(), ignoreCase = true)) continue
            val parsed = parser.builtIn(body, sender)
            if (parsed.kind in listOf(Kind.OTP, Kind.MARKETING)) continue
            if (!Classifier.hasContext(body, parsed.sender) && "取件码" !in body) continue
            result += Source(Example(body, sender), it.getLong(date))
        }
    }
    access()
    return result
}
