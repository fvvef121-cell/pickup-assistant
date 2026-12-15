package local.pickup.assistant

import org.junit.Assert.*
import org.junit.Test

class PermissionStateTest {
    @Test fun noRationaleDoesNotImplyPolicyOrUserRefusal() {
        assertEquals(RequestState.UNGRANTED, permissionOutcome(false, false, false, false))
        assertEquals(RequestState.RETRY, permissionOutcome(false, false, false, true))
    }

    @Test fun positivePolicyAndLaunchFailureAreDistinct() {
        assertEquals(RequestState.POLICY, permissionOutcome(false, true, false, false))
        assertEquals(RequestState.FAILED, permissionOutcome(false, false, true, false))
        assertEquals(RequestState.IDLE, permissionOutcome(true, false, false, false))
    }

    @Test fun everyNonIdleStateProvidesFeedback() {
        RequestState.entries.filterNot { it == RequestState.IDLE }.forEach {
            assertTrue(it.message.isNotBlank())
        }
    }

    @Test fun fallbackOnlyForExplicitVisibleReceiver() {
        val visible = listOf("sms.one", "sms.two")
        assertTrue(Probe.acceptsNotification("sms.one", null, "sms.one", false, visible))
        assertFalse(Probe.acceptsNotification(null, null, "sms.one", false, visible))
        assertFalse(Probe.acceptsNotification("sms.one", null, "sms.two", false, visible))
        assertFalse(Probe.acceptsNotification("sms.one", null, "sms.one", false))
        assertFalse(Probe.acceptsNotification("sms.one", "sms.two", "sms.one", false, visible))
        assertFalse(Probe.acceptsNotification("sms.one", null, "sms.one", true, visible))
    }
}
