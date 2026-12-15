package local.pickup.assistant

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import local.pickup.assistant.storage.Parcel
import local.pickup.assistant.storage.Status

@Composable
private fun ValueField(name: String, value: String?, onEdit: (String?) -> Unit) {
    OutlinedTextField(
        value = value.orEmpty(),
        onValueChange = { if (it.length <= 160) onEdit(it.ifEmpty { null }) },
        label = { Text(name) }, modifier = Modifier.fillMaxWidth(), singleLine = true
    )
}

@Composable
internal fun ParcelEditor(
    original: Parcel, busy: Boolean, feedback: String, back: () -> Unit, save: (Parcel) -> Unit
) {
    var row by remember(original) { mutableStateOf(original) }
    val review = original.status == Status.REVIEW
    val title = when {
        original.id == 0L -> "手动添加"
        review -> "确认包裹"
        else -> "修改包裹"
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold)
                TextButton(onClick = back, enabled = !busy) { Text("取消") }
            }
            if (review) {
                Text("确认后将成为独立的待领取包裹。若是换码，请返回修改原记录，再删除这条提醒。")
                row.reviewReason?.let { Text(it) }
                row.candidates?.let { Text("候选取件码　$it") }
            }
            ValueField("取件码（必填）", row.pickupCode) { row = row.copy(pickupCode = it) }
            ValueField("取件地点", row.pickupLocation) { row = row.copy(pickupLocation = it) }
            ValueField("快递公司", row.courierCompany) { row = row.copy(courierCompany = it) }
            ValueField("驿站名称", row.stationName) { row = row.copy(stationName = it) }
            ValueField("详细地址", row.pickupAddress) { row = row.copy(pickupAddress = it) }
            ValueField("运单尾号", row.trackingTail) { row = row.copy(trackingTail = it) }
            ValueField("截止信息", row.pickupDeadline) { row = row.copy(pickupDeadline = it) }
            if (feedback.isNotEmpty()) Text(feedback, color = MaterialTheme.colorScheme.error)
            Button(
                enabled = !busy && !row.pickupCode.isNullOrBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                onClick = {
                    fun String?.clean() = this?.trim()?.ifEmpty { null }
                    save(row.copy(
                        pickupCode = row.pickupCode.clean(), pickupLocation = row.pickupLocation.clean(),
                        courierCompany = row.courierCompany.clean(), stationName = row.stationName.clean(),
                        pickupAddress = row.pickupAddress.clean(), trackingTail = row.trackingTail.clean(),
                        pickupDeadline = row.pickupDeadline.clean()
                    ))
                }
            ) { Text(if (review) "确认加入待领取" else "保存") }
            if (original.id != 0L) {
                Text("来源信息", fontWeight = FontWeight.Bold)
                Text("签名　" + (row.smsSignature ?: "未知") + "　平台　" + (row.smsProvider ?: "未知"))
                Text("驿站标识　" + (row.stationBrand ?: "未知"))
                Text(row.confidence + (row.matchedRuleId?.let { " · $it" } ?: ""))
            }
        }
    }
}
