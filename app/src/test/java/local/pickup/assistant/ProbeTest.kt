package local.pickup.assistant

import org.junit.Assert.*
import org.junit.Test

class ProbeTest {
    @Test fun verifiesTheLongManualSampleAtEverySplit() {
        val sample = "测试开始" + "一二三四五六七八九十".repeat(4) +
            "测试中间" + "甲乙丙丁戊己庚辛壬癸".repeat(4) + "测试结束"
        for (split in 1 until sample.length) {
            val parts = listOf("A" to sample.take(split), "A" to sample.drop(split))
            assertEquals(Measurement(92, 2, true), Probe.combine(parts))
        }
    }

    @Test fun joinsInDeliveryOrderAcrossMarkerBoundaries() {
        val joined = Probe.combine(listOf("A" to "测试开", "A" to "始🍊测试中", "A" to "间测试结束"))
        assertEquals(Measurement(13, 3, true), joined)
    }

    @Test fun noFalseSuccessOnReorderingOrMissingMiddle() {
        assertFalse(Probe.inspect("测试结束测试中间测试开始")!!.matched)
        assertFalse(Probe.inspect("测试开始测试结束")!!.matched)
    }

    @Test fun noJoiningMixedOrMissingSenders() {
        assertNull(Probe.combine(listOf("A" to "1", "B" to "2")))
        assertNull(Probe.combine(listOf(null to "1", null to "2")))
        assertEquals(1, Probe.combine(listOf(null to "短"))!!.segments)
    }

    @Test fun invalidPartsAreRejected() {
        assertNull(Probe.combine(emptyList()))
        assertNull(Probe.combine(listOf("A" to null)))
        assertNull(Probe.combine(List(256) { "A" to "短" }))
        assertNull(Probe.inspect("  "))
    }

    @Test fun boundsAreEnforcedAcrossSegments() {
        val max = "甲".repeat(Probe.MAX_LENGTH)
        assertNotNull(Probe.inspect(max))
        assertNull(Probe.inspect(max + "乙"))
        assertNull(Probe.combine(listOf("A" to max, "A" to "乙")))
    }

    @Test fun listenerRequiresCurrentExplicitSourceAndNoSummary() {
        assertTrue(Probe.acceptsNotification("a", "a", "a", false))
        assertFalse(Probe.acceptsNotification(null, "a", "a", false))
        assertFalse(Probe.acceptsNotification("a", "b", "a", false))
        assertFalse(Probe.acceptsNotification("a", "a", "b", false))
        assertFalse(Probe.acceptsNotification("a", "a", "a", true))
    }

    @Test fun outsideTestWindowIsRejected() {
        assertFalse(Probe.active(null, 100))
        assertFalse(Probe.active(100, 99))
        assertTrue(Probe.active(100, 600099))
        assertFalse(Probe.active(100, 600100))
    }
}
