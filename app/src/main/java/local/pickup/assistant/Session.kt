package local.pickup.assistant

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal data class Arrival(
    val measured: Measurement?,
    val time: Long = System.currentTimeMillis()
)

// Accessed only on the main thread by the activity, receiver and listener callbacks.
// No raw body, phone number or notification is retained, even in the UI state.
internal object Session {
    var smsStart by mutableStateOf<Long?>(null)
    var notificationStart by mutableStateOf<Long?>(null)
    var source by mutableStateOf<String?>(null)
    var connected by mutableStateOf(false)
    var sms by mutableStateOf<Arrival?>(null)
    var notice by mutableStateOf<Arrival?>(null)

    fun listeningSms() = Probe.active(smsStart, SystemClock.elapsedRealtime())
    fun listeningNotice() = Probe.active(notificationStart, SystemClock.elapsedRealtime())

    fun stopSms() {
        smsStart = null
        sms = null
    }

    fun stopNotice() {
        source = null
        notificationStart = null
        notice = null
    }
}
