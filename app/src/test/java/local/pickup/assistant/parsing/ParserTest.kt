package local.pickup.assistant.parsing

import java.io.File
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    private val root = File(requireNotNull(System.getProperty("pickup.root")))
    private val rules = File(root, "app/src/main/res/raw/pickup_rules.json").readText()
    private val parser = Parser(RuleBook(rules))
    private fun parse(text: String) = parser.parse(text)

    // Never print the contents or expected identifiers in assertion messages.
    private fun original(index: Int) {
        val raw = File(root, "fixtures/stage3.txt").readLines()
        val expected = JSONArray(File(root, "fixtures/expected.json").readText()).getJSONArray(index)
        val result = parse(raw[index])
        assertEquals(Decision.PICKUP, result.decision)
        val fields = listOf(result.sender.signature, result.code, result.tail, result.location,
            result.sender.stationBrand, result.sender.courier, result.station, result.address, result.deadline)
        fields.forEachIndexed { column, actual ->
            val target = if (expected.isNull(column)) null else expected.getString(column)
            assertTrue("case #$index field #$column", target == actual)
        }
        assertEquals(listOf("dg-shelf","dg-shelf","dg-counter","cn-hold")[index], result.rule)
        assertEquals(if (index < 3) "递管家" else null, result.sender.provider)
        assertNull(result.sender.address)
    }

    @Test fun newShelfMessage() {
        val result = parse(File(root, "fixtures/stage5.txt").readText().trim())
        val expectedPlace = JSONArray(File(root, "fixtures/expected.json").readText()).getJSONArray(0).getString(3)
        assertEquals(Decision.PICKUP, result.decision)
        assertTrue("missing shelf destination", result.location == expectedPlace)
        assertTrue("code and tail", result.code != null && result.tail?.length == 5)
    }

    @Test fun originalOne() = original(0)
    @Test fun originalTwo() = original(1)
    @Test fun originalThree() = original(2)
    @Test fun originalFour() = original(3)

    @Test fun templatesHandleNewPlacesAndLeadingZeros() {
        for (code in listOf("A2-3-102", "08-2-0091", "０９－２－００", "T07", "0078")) {
            val a = parse("【递管家】您的快递：*00127已到青松路东侧自助区，请用“" + code + "”到人工货架取包裹，咨询电话13800000000")
            assertEquals("dg-shelf", a.rule)
            assertEquals(normalize(code), a.code)
            assertEquals("00127", a.tail)
            assertEquals("青松路东侧自助区", a.location)
            assertNull(a.sender.courier)
        }
        val b = parse("【递管家】请凭取件码A0-1-09到松林楼北侧递驿智选人工货架取运单尾号为00001的包裹")
        assertEquals("松林楼北侧", b.location)
        assertEquals("00001", b.tail)
        val c = parse("【菜鸟驿站】您的圆通包裹已由山海路分店免费暂存，请09：05前到站凭「08-2-0091」领取。地址：山海路07号")
        assertEquals("山海路分店", c.station)
        assertEquals("圆通速递", c.sender.courier)
        assertEquals("09:05", c.deadline)
        assertEquals("山海路07号", c.address)
        assertEquals("08-2-0091", c.code)
    }

    @Test fun genericCodeFormats() {
        for (code in listOf("0009","00-01-02","B7A","a-007","F08-00-Q1","1-8")) {
            for (label in listOf("取件码","提货码","领取码","开柜码")) {
                val a = parse("您的包裹已到星河路，" + label + "为：“" + code + "”，地址：西路92号。")
                assertEquals("generic", a.rule)
                assertEquals(code, a.code)
                assertEquals("星河路", a.location)
            }
        }
        assertEquals("A9-3-01", parse("【丰巢】请凭'A9—3－01'开柜领取包裹").code)
        assertEquals("0031", parse("【中通】请用0031到人工货架取包裹").code)
    }

    @Test fun neverUseNearbyNumbersAsCode() {
        val base = "【顺丰速运】快递已到松林驿站，运单尾号为00231，电话13800000000，地址：东路92号，20:00前领取"
        assertEquals(Decision.REVIEW, parse(base).decision)
        assertNull(parse(base).code)
        assertEquals("B2-00", parse(base + "，取件码B2-00").code)
        for (noise in listOf("13800000000","2026-12-13","20261213","20:00","92号","10元","38.50元","SF012345678901","400-123-4567")) {
            assertNull(parse("【丰巢】快递已到，取件码：" + noise).code)
        }
    }

    @Test fun ambiguityAndUnknownFormatsRequireReview() {
        for (text in listOf("快递已到，取件码01-2，开柜码03-4", "快递已到，取件码0012、0034",
            "快递已到驿站，暗语蓝天", "【中通】快件已到，请领取", "【中通】您的快递，凭证在门卫",
            "【圆通】申通快递已到，取件码0033", "取件码0011", "【丰巢】开柜码0333已失效")) {
            val a = parse(text)
            assertEquals(Decision.REVIEW, a.decision)
            assertNull(a.code)
        }
        assertEquals("007", parse("快递已到，取件码007，请凭007领取").code)
    }

    @Test fun overlappingKnownTemplatesCannotOverrideDifferentCodes() {
        val a = parse("【递管家】包裹:*00012已到青山站，请用R0-001到人工货架取包裹。请凭取件码B-38到北区递驿智选人工货架取运单尾号为00111的包裹")
        assertEquals(Decision.REVIEW, a.decision)
        assertEquals(2, a.candidates.size)
        assertNull(a.code)
        assertNull(a.tail)
        assertNull(a.location)
    }

    @Test fun classifiesAndBlocksNonPickup() {
        val cases = mapOf(
            "【顺丰】您的登录验证码123456，用于登录" to Kind.OTP,
            "【丰巢】验证码6666，取件码0077" to Kind.OTP,
            "【菜鸟驿站】凭0012领取优惠券，回T退订" to Kind.MARKETING,
            "【圆通】快递已领取，取件码1234" to Kind.COLLECTED,
            "【申通】您的包裹正在派送中，电话13800000000" to Kind.DELIVERY,
            "【顺丰】快递员将上门取件，寄件码007" to Kind.SENDING,
            "【中国邮政】包裹运输中，运单尾号0009" to Kind.TRACKING,
            "下午三点到图书馆见" to Kind.OTHER
        )
        for ((text, kind) in cases) {
            val a = parse(text)
            assertEquals(kind, a.kind)
            assertEquals(if (kind == Kind.COLLECTED) Decision.REVIEW else Decision.SKIP, a.decision)
            assertNull(a.code)
            assertTrue(a.candidates.isEmpty())
        }
    }

    @Test fun routesPickupTypes() {
        assertEquals(Kind.LOCKER, parse("【丰巢】开柜码00-8").kind)
        assertEquals(Kind.STATION, parse("【妈妈驿站】取件码00-8").kind)
        assertEquals(Kind.REMINDER, parse("【中通】取件提醒，请尽快领取，取件码00-8").kind)
        assertEquals(Kind.ARRIVAL, parse("快递已到，取件码00-8").kind)
    }

    @Test fun noAttributionByNumber() {
        val a = parser.parse("【递管家】京东物流包裹已到，取件码T-01", "shared-test")
        assertEquals("京东物流", a.sender.courier)
        assertEquals("shared-test", a.sender.address)
        assertNull(parser.parse("【递管家】快递已到，取件码T-02", "shared-test").sender.courier)
        assertEquals(Decision.SKIP, parser.parse("会议改期", "shared-test").decision)
    }

    @Test fun dictionaryAndAliases() {
        for (name in listOf("顺丰速运","京东物流","京东快递","中通快递","圆通速递","申通快递","韵达快递","极兔速递","德邦快递","中国邮政","EMS")) {
            assertEquals(name, parse("【" + name + "】快件已到，取件码：0008").sender.courier)
        }
        for (name in listOf("菜鸟驿站","妈妈驿站","兔喜生活","丰巢","中邮速递易","递驿智选")) {
            assertEquals(name, parse("【" + name + "】包裹已到，取件码：0008").sender.stationBrand)
        }
        assertEquals("EMS", parse("[ems]快件已到，取件码0001").sender.courier)
        assertEquals("中通快递", parse("取件码0001【ZTO】").sender.courier)
    }

    @Test fun boundedInput() {
        assertTrue(runCatching { parse("凭".repeat(Parser.MAX+1)) }.isFailure)
        assertNull(parse("取件码".repeat(1300)).code)
    }
    @Test fun numbersAfterCodeAreNotSecondaryCodes() {
        for (suffix in listOf("92号商铺", "18元", "20:00前", "12月6日", "2026-12-31前", "8.5元")) {
            val a = parse("【顺丰】快件已到，取件码0072，" + suffix)
            assertEquals("0072", a.code)
        }
        assertNull(parse("【丰巢】取件码0202，请25:05前领取").deadline)
        assertEquals("09:15", parse("【丰巢】取件码0202，截止时间：09:15").deadline)
    }

    @Test fun newPhrasingsAndStatusChanges() {
        assertEquals(Decision.REVIEW, parse("【兔喜生活】快件寄存，暗号为蓝色").decision)
        assertEquals(Decision.REVIEW, parse("【菜鸟驿站】包裹存放完毕，取件凭证详见短信").decision)
        assertEquals(Decision.SKIP, parse("【顺丰】您的包裹已到达分拨中心，运输中").decision)
        assertEquals(Kind.SENDING, parse("【顺丰】快递员已取件，寄件订单完成").kind)
        assertEquals(Decision.SKIP, parse("【中国邮政】点击领取礼品，领取码1000，退订回T").decision)
        assertEquals(Decision.REVIEW, parse("【丰巢】开柜码00-81，取件码已取消").decision)
        assertEquals(Decision.REVIEW, parse("【中通】快递已到，取件码分别为001、002").decision)
    }

    @Test fun additionalGenericLocationsAndNoise() {
        val a = parse("【韵达】快递已到，请凭A-003到东门服务站取件，运单尾号：0011。")
        assertEquals("东门服务站", a.location)
        assertEquals("A-003", a.code)
        assertEquals("0011", a.tail)
        assertNull(parse("【菜鸟驿站】取件码：010-12345678").code)
        assertNull(parse("快件已到，取件码：138-0000-0000").code)
        assertNull(parse("【中通】快递已到，取件码123 456").code)
        assertEquals(Decision.REVIEW, parse("【递管家】快递:*01010已到松林站，请用B8到人工货架取包裹。运单尾号为02020").decision)
    }
}
