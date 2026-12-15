package local.pickup.assistant

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms.Intents
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import local.pickup.assistant.parsing.Parser
import local.pickup.assistant.storage.*

internal fun smsBody(parts: List<Pair<String?, String?>>): String? {
    val measurement = Probe.combine(parts) ?: return null
    if (measurement.characters > Parser.MAX || (parts.first().first?.length ?: 0) > 64) return null
    return parts.joinToString("") { it.second.orEmpty() }.takeIf { it.length <= Parser.MAX }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intents.SMS_RECEIVED_ACTION || !context.granted(Manifest.permission.RECEIVE_SMS)) return
        val app = context.applicationContext
        val auto = app.options().auto
        if (!auto && !Session.listeningSms()) return
        val parts = try {
            Intents.getMessagesFromIntent(intent)?.takeIf { it.size in 1..255 }
                ?.map { it.originatingAddress to it.messageBody }.orEmpty()
        } catch (_: RuntimeException) { emptyList() }
        if (Session.listeningSms()) Session.sms = Arrival(Probe.combine(parts))
        if (!auto) return
        val body = smsBody(parts) ?: return
        val sender = parts.first().first
        val now = System.currentTimeMillis()
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(7500) {
                    scanLock.withLock {
                        if (!app.options().auto || !app.granted(Manifest.permission.RECEIVE_SMS)) return@withLock
                        val result = app.localParser().parse(body, sender)
                        val item = result.toIncoming(body, now) ?: return@withLock
                        val sms = if (app.granted(Manifest.permission.READ_SMS))
                            runCatching { app.original(item.row) }.getOrNull() else null
                        ensureActive()
                        if (app.options().auto && app.granted(Manifest.permission.RECEIVE_SMS)) {
                            val linked = sms?.let { result.toIncoming(body, it.time, it.id, now) }
                            PickupDatabase.open(app).parcels().importOne(linked ?: item)
                        }
                    }
                }
            } catch (_: Exception) {
                // An optional inbox scan on resume repairs missed deliveries. Never log the SMS.
            } finally { pending.finish() }
        }
    }
}
