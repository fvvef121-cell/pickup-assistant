package local.pickup.assistant

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay

private tailrec fun Context.host(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.host()
    else -> null
}

@Composable
internal fun PermissionAction(permission: String, refresh: () -> Unit, settings: () -> Unit) {
    val context = LocalContext.current
    val read = permission == Manifest.permission.READ_SMS
    val name = if (read) "读取" else "接收"
    var state by rememberSaveable(permission) { mutableStateOf(RequestState.IDLE) }
    var dialog by rememberSaveable(permission) { mutableStateOf(false) }

    fun report(failed: Boolean = false) {
        refresh()
        val granted = context.granted(permission)
        val policy = runCatching {
            context.packageManager.isPermissionRevokedByPolicy(permission, context.packageName)
        }.getOrDefault(false)
        val rationale = runCatching {
            context.host()?.shouldShowRequestPermissionRationale(permission) == true
        }.getOrDefault(false)
        state = permissionOutcome(granted, policy, failed, rationale)
        dialog = !granted
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        report()
    }
    LaunchedEffect(state) {
        if (state == RequestState.WAITING) {
            delay(8000)
            if (state == RequestState.WAITING) {
                refresh()
                state = RequestState.TIMEOUT
            }
        }
    }
    val waiting = state == RequestState.WAITING
    Button(
        modifier = Modifier.fillMaxWidth(), enabled = !waiting,
        onClick = {
            state = RequestState.WAITING
            try {
                launcher.launch(permission)
            } catch (_: RuntimeException) {
                report(failed = true)
            }
        }
    ) {
        Text(when {
            waiting -> "正在申请${name}权限…"
            state == RequestState.IDLE -> "申请${name}权限"
            else -> "重新申请${name}权限"
        })
    }
    if (state != RequestState.IDLE) {
        Text(state.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    TextButton(onClick = settings) { Text("去应用设置查看短信权限") }
    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("未获得短信${name}权限") },
            text = { Text(state.message + "\n\n打开「权限」，查看是否有「短信」开关。若没有或不可选，请保留系统提示并使用粘贴测试。") },
            confirmButton = {
                TextButton(onClick = { dialog = false; settings() }) { Text("去应用设置") }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("知道了") } }
        )
    }
}
