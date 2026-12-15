package local.pickup.assistant

internal enum class RequestState(val message: String) {
    IDLE(""),
    WAITING("已提交申请，等待系统返回。"),
    TIMEOUT("尚未收到系统结果。若没有弹窗，请到应用设置查看短信权限。"),
    POLICY("系统报告设备管理策略已撤销此权限。"),
    FAILED("未能启动系统授权请求。请检查应用权限。"),
    RETRY("本次未授权。可以重新申请，也可以继续使用粘贴测试。"),
    UNGRANTED("系统返回未授权。若未见弹窗，可能受安装来源或系统设置限制，应用无法确定具体原因。")
}

internal fun permissionOutcome(granted: Boolean, policy: Boolean, failed: Boolean, rationale: Boolean) =
    when {
        granted -> RequestState.IDLE
        policy -> RequestState.POLICY
        failed -> RequestState.FAILED
        rationale -> RequestState.RETRY
        else -> RequestState.UNGRANTED
    }

// When the default is hidden, only a user-confirmed SMS delivery receiver may be used.
internal fun validSource(selected: String?, current: String?, candidates: List<String>): Boolean =
    !selected.isNullOrBlank() && if (current != null) selected == current else selected in candidates
