package local.pickup.assistant.parsing

internal object Classifier {
    private val otp = Regex("验证码|校验码|动态口令|动态密码|登录码|安全码|一次性密码|(?i)\\bOTP\\b")
    private val ads = Regex("退订|优惠券|领取红包|促销|限时抢|满减|立减|广告|营销|折扣|领券|抽奖|中奖")
    private val collected = Regex("已(?:被|成功)?(?:领取|取走|取出|签收|取件|提取|提货)|取件成功|领取成功|签收成功")
    private val shipping = Regex("快递员已取件|寄件码|寄件订单|寄件成功|上门取件|上门揽件|寄件通知|已揽收|已收寄|取件员")
    private val delivery = Regex("派送中|配送中|正在派送|派件中|正在为您派|即将送达|即将派送|预计送达")
    private val logistics = Regex("运输中|转运|分拨中心|中转站|已发出|已发货|已离开|物流更新|运输途中|发往")
    private val reminder = Regex("取件提醒|再次提醒|催取|尽快(?:领取|取件|取走)|滞留|超时提醒|即将过期|仍未领取")
    private val pickup = Regex("取件码|提货码|领取码|开柜码|取货码|取包裹|取快递|取件|取货|开柜|人工货架|自提|凭.{1,32}领取")
    private val arrival = Regex("已到|到件|已放|已存|暂存|寄存|已投|已入|待领|待取|来取|请取|去取|自取|请凭|请用")
    private val parcel = Regex("快递|包裹|驿站|运单|货架|快件|快递柜|自提柜|取包裹|取快递|到站取件|物流")
    private val locker = Regex("快递柜|自提柜|智能柜|开柜码|储物柜|丰巢|速递易")
    private val station = Regex("驿站|代收点|货架|快递中心|到站|服务站|自提点|暂存")

    fun inTransit(body: String) = logistics.containsMatchIn(body)

    fun hasContext(body: String, s: Sender): Boolean =
        parcel.containsMatchIn(body) || locker.containsMatchIn(body) || station.containsMatchIn(body) ||
            s.courier != null || s.provider != null || s.stationBrand != null

    fun classify(body: String, s: Sender): Kind {
        val all = s.signature.orEmpty() + " " + body
        val context = hasContext(body, s)
        val action = pickup.containsMatchIn(body)
        return when {
            otp.containsMatchIn(all) -> Kind.OTP
            ads.containsMatchIn(all) -> Kind.MARKETING
            !context && !action -> Kind.OTHER
            shipping.containsMatchIn(body) -> Kind.SENDING
            collected.containsMatchIn(body) -> Kind.COLLECTED
            delivery.containsMatchIn(body) -> Kind.DELIVERY
            logistics.containsMatchIn(body) && !action -> Kind.TRACKING
            reminder.containsMatchIn(body) -> Kind.REMINDER
            !action && !arrival.containsMatchIn(body) -> if (context) Kind.TRACKING else Kind.OTHER
            locker.containsMatchIn(all) -> Kind.LOCKER
            station.containsMatchIn(body) || s.stationBrand != null -> Kind.STATION
            else -> Kind.ARRIVAL
        }
    }
}
