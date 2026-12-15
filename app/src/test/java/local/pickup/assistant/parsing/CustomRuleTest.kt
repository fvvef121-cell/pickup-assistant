package local.pickup.assistant.parsing

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CustomRuleTest {
    private val root = File(requireNotNull(System.getProperty("pickup.root")))
    private val parser = Parser(RuleBook(File(root, "app/src/main/res/raw/pickup_rules.json").readText()))
    private val demo = "【松林驿站】包裹已入库，货架凭条H6-2-08，请到东门自提点领取。"
    private fun String.mark(value: String): IntRange {
        val start = indexOf(value)
        check(start >= 0)
        return start until start + value.length
    }
    private val marks = mapOf(Field.CODE to demo.mark("H6-2-08"), Field.PLACE to demo.mark("东门自提点"))
    private fun generate(number: String = "") = parser.tryRule(Example(demo, number), marks, "松林", null, emptyList()).rule

    @Test fun differentCodesPlacesAndDemo() {
        val inputs = listOf("C3-7-42","A2-3-102","08-2-0091","０８－００１","0082")
            .map { demo.replace("H6-2-08", it).replace("东门", "西门") }
        assertNotEquals(Decision.PICKUP, parser.parse(demo).decision)
        val trial = parser.tryRule(Example(demo), marks, "松林", null, inputs + demo)
        assertTrue(trial.passed)
        assertEquals(6, trial.results.size)
        assertEquals("08-001", trial.results[4].fields[Field.CODE])
        assertEquals("西门自提点", trial.results.last().fields[Field.PLACE])
        val json = trial.rule.encode()
        assertFalse("H6-2-08" in json || "东门" in json || demo in json)
        val copy = CustomRule.decode(9, "松林", "", json)
        assertEquals("custom-9", parser.withRules(listOf(copy)).parse(demo).rule)
    }

    @Test fun senderAndSignatureBothConstrain() {
        val p = parser.withRules(listOf(generate("106000")))
        assertEquals("H6-2-08", p.parse(demo, "106000").code)
        assertNull(p.parse(demo).code)
        assertNull(p.parse(demo, "106001").code)
        assertNull(p.parse(demo.replace("松林", "北岸"), "106000").code)
    }

    @Test fun originalExamplesStillWorkWithUnrelatedTemplate() {
        val p = parser.withRules(listOf(generate()))
        for (path in listOf("stage3", "stage5")) for (sms in File(root, "fixtures/" + path + ".txt").readLines()) {
            assertTrue(parser.parse(sms) == p.parse(sms))
        }
    }

    @Test fun allFieldsLearnedWithLiteralMetacharacters() {
        val text = "【小站】快递，凭条(09-6)；位置东门；站名绿叶店；承运蓝天；单尾00026；路址新街2号；最迟20:00。"
        val parts = listOf("09-6","东门","绿叶店","蓝天","00026","新街2号","20:00")
        val trial = parser.tryRule(Example(text), Field.entries.zip(parts.map { text.mark(it) }).toMap(),
            "小站", null, listOf(text.replace("09-6","X3-999").replace("新街2号","长街21号")))
        assertTrue(trial.passed)
        assertEquals(7, trial.results.last().fields.size)
        assertEquals("长街21号", trial.results.last().fields[Field.ADDRESS])
        assertEquals("00026", trial.results.last().fields[Field.TAIL])
    }

    @Test fun failureAndConflictStopActivation() {
        val trial = parser.tryRule(Example(demo), marks, "松林", null, listOf("其他格式", demo + "另一个取件码0002"))
        assertFalse(trial.passed)
        assertFalse(trial.results[1].success)
        assertTrue("冲突" in trial.results.last().message)
        val p = parser.withRules(listOf(generate()))
        assertEquals(Decision.REVIEW, p.parse(demo + "另一个取件码0002").decision)
    }

    @Test fun conflictingCustomRulesRequireReview() {
        val text = "【松林驿站】包裹入库，提货凭条Y1-4，柜台凭条A8-2。"
        fun make(code: String, id: Long) = learn(Example(text), mapOf(Field.CODE to text.mark(code)), "松林驿站", id, "站")
        val p = parser.withRules(listOf(make("Y1-4",1), make("A8-2",2)))
        val result = p.parse(text)
        assertEquals(Decision.REVIEW, result.decision)
        assertNull(result.code)
        assertEquals(2, result.candidates.size)
    }

    @Test fun safetyFiltersSurviveCustomMatch() {
        val p = parser.withRules(listOf(generate()))
        for (suffix in listOf("登录验证码","退订","已领取","已失效","寄件成功","派送中")) {
            assertNotEquals(Decision.PICKUP, p.parse(demo + suffix).decision)
        }
        assertFalse(parser.tryRule(Example(demo), marks, "松林", null,
            listOf(demo.replace("H6-2-08", "13800000000"))).passed)
    }

    @Test fun invalidSelectionsCannotGenerate() {
        for (bad in listOf(emptyMap(), mapOf(Field.CODE to demo.mark("东门")),
            marks + (Field.ADDRESS to demo.mark("东门")))) {
            assertTrue(runCatching { generateWith(bad) }.isFailure)
        }
    }
    private fun generateWith(m: Marks) = learn(Example(demo), m, null, 0, "练习")

    @Test fun newRuleCannotTurnTransitIntoPickup() {
        val sms = "【松林驿站】快递运输中，货架凭条H6-2-08。"
        val trial = parser.tryRule(Example(sms), mapOf(Field.CODE to sms.mark("H6-2-08")), "测试", null, emptyList())
        assertFalse(trial.passed)
    }

    @Test fun severalDestinationsAndNoise() {
        for (word in listOf("至", "到", "前往", "去")) {
            val a = parser.parse("【递管家】请凭取件码 07-01-23 " + word + "云杉园区北馆三层自助区人工货架取运单尾号为00072的包裹")
            assertEquals("云杉园区北馆三层自助区", a.location)
            assertEquals("00072", a.tail)
            assertEquals("07-01-23", a.code)
        }
        assertEquals("枫园西门", parser.parse("快递请凭取件码００８２到枫园西门取运单尾号为01234的包裹").location)
        assertEquals("书院楼3层", parser.parse("包裹请用A01到书院楼3层人工货架取包裹").location)
        assertEquals("站前路西门取件区", parser.parse("快递请凭取件码0302到站前路西门取件区人工货架取运单尾号为00013的包裹").location)
        assertNull(parser.parse("快递请用A01到人工货架取包裹").location)
    }
}
