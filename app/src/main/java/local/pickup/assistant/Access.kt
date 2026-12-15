package local.pickup.assistant

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony

internal fun Context.granted(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal fun Context.defaultSms(): String? =
    runCatching { Telephony.Sms.getDefaultSmsPackage(this) }.getOrNull()?.takeIf { it.isNotBlank() }

// Visibility is limited by the SMS_DELIVER query already in the manifest.
@Suppress("DEPRECATION")
internal fun Context.smsCandidates(): List<String> = runCatching {
    packageManager.queryBroadcastReceivers(Intent(Telephony.Sms.Intents.SMS_DELIVER_ACTION), 0)
        .mapNotNull { it.activityInfo }
        .filter { it.enabled && it.exported && it.permission == Manifest.permission.BROADCAST_SMS }
        .map { it.packageName }.distinct().sorted()
}.getOrDefault(emptyList())

internal fun Context.listenerAllowed(): Boolean = runCatching {
    val service = ComponentName(this, SmsNotifications::class.java)
    if (Build.VERSION.SDK_INT >= 27) {
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(service)
    } else {
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == service } == true
    }
}.getOrDefault(false)

internal data class Access(
    val read: Boolean, val receive: Boolean, val listener: Boolean, val source: String?,
    val candidates: List<String> = emptyList()
)

internal fun Context.access(): Access {
    val default = defaultSms()
    return Access(
        granted(Manifest.permission.READ_SMS), granted(Manifest.permission.RECEIVE_SMS),
        listenerAllowed(), default, if (default == null) smsCandidates() else emptyList()
    )
}
