package local.pickup.assistant

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class SmsNotifications : NotificationListenerService() {
    override fun onListenerConnected() {
        Session.connected = true
    }

    override fun onListenerDisconnected() {
        Session.connected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!Session.listeningNotice() || sbn.packageName != Session.source ||
            sbn.user != android.os.Process.myUserHandle() || !listenerAllowed()) return
        val notification = sbn.notification
        val summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val current = defaultSms()
        val candidates = if (current == null) smsCandidates() else emptyList()
        if (!Probe.acceptsNotification(Session.source, current, sbn.packageName, summary, candidates)) return

        val measurement = try {
            val extras = notification.extras
            val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?.takeUnless { it.isBlank() } ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            Probe.inspect(text)
        } catch (_: RuntimeException) {
            null
        }
        Session.notice = Arrival(measurement)
    }
}
