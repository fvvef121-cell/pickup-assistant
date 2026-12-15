package local.pickup.assistant.parsing

import androidx.room.Entity
import androidx.room.PrimaryKey

// The user supplies literal phrases only. Different conditions are AND, phrases are OR.
@Entity(tableName = "block_rules")
internal data class BlockRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "", val signature: String = "", val number: String = "",
    val words: String = "", val enabled: Boolean = true
) {
    fun phrases() = words.split('，', ',', '、', '\n').map(::normalize).filter(String::isNotBlank).distinct()
    fun cleaned() = copy(name = name.trim(), signature = normalize(signature).removeSurrounding("【","】")
        .removeSurrounding("[","]").trim(), number = number.trim(), words = phrases().joinToString("，"))
    fun invalid(): String? = when {
        name.isBlank() -> "请填写规则名称"
        signature.isBlank() && number.isBlank() && phrases().isEmpty() -> "请指定签名、发送号码或关键词"
        phrases().any { it.length !in 2..32 } -> "每个关键词请填写 2 到 32 个字"
        name.length > 40 || signature.length > 32 || number.length > 64 || words.length > 180 -> "规则内容过长"
        else -> null
    }
    fun matches(sender: Sender, body: String): Boolean {
        if (!enabled || (signature.isNotEmpty() && signature != sender.signature) ||
            (number.isNotEmpty() && number != sender.address)) return false
        val keys = phrases()
        return if (keys.isEmpty()) signature.isNotBlank() || number.isNotBlank()
        else keys.any { body.contains(it, ignoreCase = true) }
    }
    companion object {
        val defaults = listOf(
            BlockRule(1, "美团外卖取餐", "美团外卖", words = "取餐，骑手，找餐"),
            BlockRule(2, "蜂鸟配送取餐", "蜂鸟配送", words = "取餐，骑手，找餐")
        )
    }
}
