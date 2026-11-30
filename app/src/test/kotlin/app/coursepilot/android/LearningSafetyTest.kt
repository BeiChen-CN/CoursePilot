package app.coursepilot.android

import app.coursepilot.model.LearningPolicyEngine
import app.coursepilot.model.LearningSettings
import app.coursepilot.model.LearningState
import app.coursepilot.model.LearningStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningSafetyTest {

    @Test
    fun `learning state machine is fixed and terminals cannot leave`() {
        val allowed = setOf(
            LearningState.Queued to LearningState.Running,
            LearningState.Queued to LearningState.Blocked,
            LearningState.Queued to LearningState.Failed,
            LearningState.Running to LearningState.Paused,
            LearningState.Running to LearningState.Blocked,
            LearningState.Running to LearningState.Completed,
            LearningState.Running to LearningState.Failed,
            LearningState.Paused to LearningState.Running,
            LearningState.Paused to LearningState.Queued,
            LearningState.Paused to LearningState.Failed,
            LearningState.Blocked to LearningState.Paused,
            LearningState.Blocked to LearningState.Queued,
            LearningState.Blocked to LearningState.Failed,
        )
        for (from in LearningState.entries) {
            for (to in LearningState.entries) {
                assertEquals("$from -> $to", (from to to) in allowed, LearningStateMachine.canTransition(from, to))
            }
        }
        LearningStateMachine.terminal.forEach { terminal ->
            LearningState.entries.forEach { target ->
                assertFalse(LearningStateMachine.canTransition(terminal, target))
            }
        }
    }

    @Test
    fun `policy blocks non-wifi low battery and outside hours`() {
        val settings = LearningSettings(
            wifiOnly = true,
            minimumBattery = 20,
            startHour = 8,
            endHour = 22,
        )
        assertTrue(
            LearningPolicyEngine.evaluate(settings, 0L, wifiConnected = false, batteryPercent = 80, hour = 10)
                is app.coursepilot.model.PolicyDecision.Blocked,
        )
        assertTrue(
            LearningPolicyEngine.evaluate(settings, 0L, wifiConnected = true, batteryPercent = 10, hour = 10)
                is app.coursepilot.model.PolicyDecision.Blocked,
        )
        assertTrue(
            LearningPolicyEngine.evaluate(settings, 0L, wifiConnected = true, batteryPercent = 80, hour = 23)
                is app.coursepilot.model.PolicyDecision.Blocked,
        )
        assertEquals(
            app.coursepilot.model.PolicyDecision.Allowed,
            LearningPolicyEngine.evaluate(settings, 0L, wifiConnected = true, batteryPercent = 80, hour = 10),
        )
    }

    @Test
    fun `overnight learning window and all-day window`() {
        assertTrue(LearningPolicyEngine.inWindow(22, 6, hour = 23))
        assertTrue(LearningPolicyEngine.inWindow(22, 6, hour = 5))
        assertFalse(LearningPolicyEngine.inWindow(22, 6, hour = 12))
        assertTrue(LearningPolicyEngine.inWindow(0, 0, hour = 13))
    }

    @Test
    fun `playback advance follows real elapsed time and speed`() {
        assertEquals(30.0, LearningPolicyEngine.advanceSeconds(30_000, 1f), 0.001)
        assertEquals(33.0, LearningPolicyEngine.advanceSeconds(30_000, 1.1f), 0.001)
        assertEquals(60.0, LearningPolicyEngine.advanceSeconds(30_000, 2f), 0.001)
        assertEquals(60.0, LearningPolicyEngine.advanceSeconds(30_000, 5f), 0.001)
    }
}
