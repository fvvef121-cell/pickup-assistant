package local.pickup.assistant

import android.content.Intent
import local.pickup.assistant.storage.*
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private var resumeCount by mutableIntStateOf(0)
    private var prefs by mutableStateOf(Options())
    private var permissions by mutableStateOf(Access(false, false, false, null))
    private fun refresh() {
        permissions = access()
        if (!permissions.receive) Session.stopSms()
        if (!validSource(Session.source, permissions.source, permissions.candidates) ||
            (Session.notificationStart != null && !permissions.listener)) Session.stopNotice()
    }

    private fun openSettings(notification: Boolean) {
        val settings = if (notification) Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
        try {
            startActivity(settings)
        } catch (_: RuntimeException) {
            Toast.makeText(this, "请在系统设置中手动搜索「通知使用权」或「应用权限」。", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        prefs = options()
        resumeCount++
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = options()
        refresh()
        val sharedText = if (savedInstanceState == null && intent.action == Intent.ACTION_SEND &&
            intent.type == "text/plain") {
            val text = runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull()
            intent = Intent(this, MainActivity::class.java)
            if (text.isNullOrBlank() || text.length > 4096) {
                Toast.makeText(this, "分享内容为空或过长，请直接粘贴短信。", Toast.LENGTH_LONG).show()
                null
            } else text
        } else null
        setContent {
            val dark = when (prefs.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            MaterialTheme(colorScheme = pickupColors(dark)) {
                ParcelHome(permissions, ::openSettings, ::refresh, sharedText, prefs, resumeCount) {
                    setOptions(it)
                    prefs = it
                }
            }
        }
    }
}
