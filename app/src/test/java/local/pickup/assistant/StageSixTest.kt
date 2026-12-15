package local.pickup.assistant

import java.io.File
import local.pickup.assistant.parsing.*
import local.pickup.assistant.storage.*
import org.junit.Assert.*
import org.junit.Test

class StageSixTest {
    private val root = File(requireNotNull(System.getProperty("pickup.root")))
    private val book = RuleBook(File(root, "app/src/main/res/raw/pickup_rules.json").readText())
    private val food = File(root, "fixtures/stage6.txt").readLines()
    private val parser = Parser(book)
    private val normal = "【蜂鸟配送】您的包裹已到东门服务站，取件码A8-007。"

    @Test fun reportedFoodIsFilteredBeforeSaving() {
        assertEquals(2, food.size)
        food.forEachIndexed { i, sms ->
            val old = Parser(book, blocks = emptyList()).parse(sms)
            assertEquals(Decision.REVIEW, old.decision)
            val result = parser.parse(sms)
            assertEquals(Decision.SKIP, result.decision)
            assertEquals(i + 1L, result.blockedBy)
            assertNull(result.toIncoming(sms, 1000, 1))
        }
    }

    @Test fun realParcelsAndUnrelatedSignaturesStillPass() {
        for (name in listOf("stage3","stage5")) for (sms in File(root, "fixtures/" + name + ".txt").readLines()) {
            assertEquals(Decision.PICKUP, parser.parse(sms).decision)
        }
        assertEquals(Decision.PICKUP, parser.parse(normal).decision)
        assertNull(parser.parse("【小区快递】请到取餐楼的服务站取快递，取件码0001").blockedBy)
        assertNull(parser.parse("【美团外卖】快递已到智能柜货架，取件码0010").blockedBy)
    }

    @Test fun blockConditionsAreLiteralAndEditable() {
        val rule = BlockRule(8, "测试", "【蜂鸟配送】", "10677", "a+b，东门").cleaned()
        assertNull(rule.invalid())
        assertTrue(parser.matchesBlock(rule, normal, "10677"))
        assertFalse(parser.matchesBlock(rule, normal, "10678"))
        assertFalse(parser.matchesBlock(rule, normal.replace("蜂鸟配送","别家"), "10677"))
        assertFalse(parser.matchesBlock(rule, normal.replace("东门","aab"), "10677"))
        assertTrue(parser.matchesBlock(rule, normal.replace("东门","a+b"), "10677"))
        assertFalse(parser.matchesBlock(rule.copy(enabled = false), normal, "10677"))
        assertNotNull(BlockRule(name = "空").invalid())
        assertNotNull(BlockRule(name = "过宽", words = "取").invalid())
        assertTrue(parser.matchesBlock(rule.copy(words = ""), normal, "10677"))
    }

    @Test fun originalMustMatchIdentitySenderTimeAndContent() {
        val sms = Original(31, 400000, "106", normal)
        val row = parser.parse(normal, "106").toIncoming(normal, sms.time, sms.id)!!.row
        assertTrue(row.verifies(sms))
        assertFalse(row.verifies(sms.copy(id = 39)))
        assertFalse(row.verifies(sms.copy(time = 1)))
        assertFalse(row.verifies(sms.copy(number = "107")))
        assertFalse(row.verifies(sms.copy(text = normal + "新")))
        assertFalse(Parcel(receivedAt = 400000).verifies(sms))
        assertTrue(row.copy(sourceMessageId = null).verifies(sms.copy(time = 400600)))
        assertFalse(row.copy(sourceMessageId = null).verifies(sms.copy(time = 1)))
    }

    @Test fun multipartUsesSameParserAndBlocks() {
        val body = smsBody(normal.chunked(5).map { "106" to it })!!
        assertEquals("A8-007", parser.parse(body).code)
        val skip = smsBody(food.first().chunked(5).map { "106" to it })!!
        assertNull(parser.parse(skip).toIncoming(skip, 8))
        assertNull(smsBody(listOf("1" to "快递", "2" to "取件码1123")))
        assertNull(smsBody(listOf("1" to "字".repeat(4097))))
    }

    @Test fun groupingSearchAndStatus() {
        val a = Parcel(id = 1, receivedAt = 1, pickupCode = "X8", pickupLocation = "东门", courierCompany = "甲速递")
        val b = a.copy(id = 2, receivedAt = 2, pickupCode = "A9")
        val c = b.copy(id = 3, receivedAt = 3, pickupLocation = "西门", status = Status.PICKED)
        val rows = listOf(a,b,c,a.copy(id = 4, pickupLocation = "西门"),a.copy(id = 5, hiddenBy = 1))
        assertEquals(2, sections(rows, Status.PENDING, "", true).size)
        assertEquals(listOf(b,a), sections(rows, Status.PENDING, "东门", true).single().rows)
        assertEquals(b, sections(rows, Status.PENDING, "", false).single().rows.first())
        for (q in listOf("a9","甲速递","西门")) assertEquals(c, sections(rows, Status.PICKED, q, false).single().rows.single())
    }
}
