package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.TimerStateSnapshot
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The call switch, run on the REAL event bus against a stand-in timer owner: it checks exactly which requests are sent, in
 * which order, and — just as important — which are NOT sent (nothing starts when no INT task holds the slot, nothing resumes
 * when the earlier task is gone). The real owner is tested on a device (TimerOwnerRequestsTest).
 */
class CallSwitchFlowTest {

    // ── a stand-in for task-list-screen's timer owner ─────────────────────────

    /** Answers the same requests the real owner does, with the same rules, and records what it was asked. */
    private class FakeOwner(bus: EventBus, answers: Boolean = true) {
        val log = mutableListOf<String>()
        var current: String? = null
        var currentSlot: String? = null
        var running = false
        val ordinaryTasks = mutableSetOf<String>()
        val interruptBySlot = mutableMapOf<String, String>()

        init {
            bus.subscribe(Topics.TASK_SELECT_REQUESTED, "owner") { r -> select(r) }
            bus.subscribe(Topics.TIMER_START_REQUESTED, "owner") { _ -> log += "start"; if (current != null) running = true }
            bus.subscribe(Topics.TIMER_PAUSE_REQUESTED, "owner") { _ -> log += "pause"; running = false }
            bus.subscribe(Topics.OVERLAY_CALL_STARTED_REQUESTED, "owner") { _ -> log += "overlay-started" }
            bus.subscribe(Topics.OVERLAY_CALL_ENDED_REQUESTED, "owner") { _ -> log += "overlay-ended" }
            if (answers) {
                bus.respondTo(Topics.TIMER_STATE_REQUESTED, "owner") { _ ->
                    TimerStateSnapshot(taskId = current, taskName = current, running = running, interruptSlot = currentSlot)
                }
            }
        }

        private fun select(r: TaskSelectRequest) {
            log += when {
                r.none -> "select none"
                r.interruptSlot != null -> "select slot=${r.interruptSlot}"
                else -> "select task=${r.taskId}"
            }
            if (r.none) { running = false; current = null; currentSlot = null; return }
            val id = when {
                r.interruptSlot != null -> interruptBySlot[r.interruptSlot]
                r.taskId != null -> r.taskId.takeIf { it in ordinaryTasks || it in interruptBySlot.values }
                else -> null
            } ?: return                                   // a task that is gone / hidden / not assigned: ignored
            running = false                               // selecting pauses whatever was running
            current = id
            currentSlot = interruptBySlot.entries.firstOrNull { it.value == id }?.key
        }
    }

    private class MemoryStore : CallReturnStore {
        var value = CallReturn(false, null, null, null, false)
        override fun begin(taskId: String?, symlinkId: String?, membershipId: String?, wasRunning: Boolean) {
            value = CallReturn(true, taskId, symlinkId, membershipId, wasRunning)
        }
        override fun load() = value
        override fun clear() { value = CallReturn(false, null, null, null, false) }
    }

    private class Rig(answers: Boolean = true, var slot: String? = "A", var enabled: Boolean = true, var mode: Boolean = true) {
        val bus = EventBus(Supervisor())
        val owner = FakeOwner(bus, answers)
        val store = MemoryStore()
        /** The saved green (true) / blue (false) mode, standing in for the database. */
        val saved = mutableListOf<Boolean>()
        val flow = CallSwitchFlow(bus, store, { slot }, { enabled }, switchOn = { mode }, saveSwitchOn = { mode = it; saved += it })

        init {
            owner.ordinaryTasks += listOf("t1", "t2")
            owner.interruptBySlot["A"] = "int-a"
        }
        fun start() = runBlocking { flow.onCallStarted() }
        fun end() = runBlocking { flow.onCallEnded() }
        fun tap() = runBlocking { flow.onBubbleTapped() }
    }

    // ── call started ──────────────────────────────────────────────────────────

    @Test fun start_aRunningTask_isRemembered_thenTheCallTaskIsSelectedAndStarted() {
        val rig = Rig().apply { owner.current = "t1"; owner.running = true }
        rig.start()
        assertEquals(listOf("select slot=A", "pause", "start", "overlay-started"), rig.owner.log)
        assertEquals(CallReturn(true, "t1", null, null, true), rig.store.value)
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun start_aPausedTask_isRemembered_asNotRunning() {
        val rig = Rig().apply { owner.current = "t1"; owner.running = false }
        rig.start()
        assertEquals(CallReturn(true, "t1", null, null, false), rig.store.value)
        assertEquals(listOf("select slot=A", "pause", "start", "overlay-started"), rig.owner.log)
    }

    @Test fun start_withNothingSelected_remembersNothing_andStillSwitches() {
        val rig = Rig()
        rig.start()
        assertEquals(CallReturn(true, null, null, null, false), rig.store.value)
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun start_whenTheCallTaskIsAlreadyRunning_isTreatedLikeAnyTask_paused_thenStarted() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.start()
        assertEquals(listOf("select slot=A", "pause", "start", "overlay-started"), rig.owner.log)
        assertEquals(CallReturn(true, "int-a", null, null, true), rig.store.value)   // remembered like any other task
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun end_whenTheCallTaskWasAlreadyRunning_itIsStillTheCurrentRunningTask_notClosed() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.start(); rig.owner.log.clear()
        rig.end()
        assertEquals(listOf("pause", "select task=int-a", "start", "overlay-ended"), rig.owner.log)
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test fun callTaskAlreadyPaused_startStartsIt_endPausesItAgain_andKeepsItSelected() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = false }
        rig.start()
        assertEquals(listOf("select slot=A", "pause", "start", "overlay-started"), rig.owner.log)
        assertTrue(rig.owner.running)
        rig.owner.log.clear()
        rig.end()
        assertEquals(listOf("pause", "select task=int-a", "overlay-ended"), rig.owner.log)
        assertEquals("int-a", rig.owner.current)
        assertFalse(rig.owner.running)
    }

    @Test fun tap_greenToBlue_whenTheCallTaskWasAlreadyRunning_leavesItRunningAndSelected() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.start(); rig.owner.log.clear()
        rig.tap()
        assertEquals(listOf("pause", "select task=int-a", "start"), rig.owner.log)
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
        assertEquals(listOf(false), rig.saved)
    }

    @Test fun start_whenNoIntTaskHoldsTheSlot_startsNothing_andForgets() {
        val rig = Rig().apply { owner.interruptBySlot.clear(); owner.current = "t1"; owner.running = true }
        rig.start()
        // The select was ignored; starting now would have restarted "t1". Nothing else was asked, nothing changed.
        assertEquals(listOf("select slot=A"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test fun start_whenTheTimerOwnerDoesNotAnswer_startsNothing() {
        val rig = Rig(answers = false)
        rig.start()
        assertEquals(listOf("select slot=A"), rig.owner.log)
        assertFalse(rig.store.value.active)
    }

    @Test fun start_doesNothing_whenDetectionIsOff_orNoSlotIsChosen() {
        val off = Rig(enabled = false).apply { owner.current = "t1"; owner.running = true }
        off.start()
        assertTrue(off.owner.log.isEmpty())
        val noSlot = Rig(slot = null).apply { owner.current = "t1"; owner.running = true }
        noSlot.start()
        assertTrue(noSlot.owner.log.isEmpty())
    }

    // ── call ended ────────────────────────────────────────────────────────────

    @Test fun end_aTaskThatWasRunning_isSelectedAgainAndStarted() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.store.begin("t1", null, null, true)
        rig.end()
        assertEquals(listOf("pause", "select task=t1", "start", "overlay-ended"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test fun end_aTaskThatWasPaused_isSelectedAgain_butNotStarted() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.store.begin("t1", null, null, false)
        rig.end()
        assertEquals(listOf("pause", "select task=t1", "overlay-ended"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertFalse(rig.owner.running)
    }

    @Test fun end_withNothingBeforeTheCall_closesTheCard() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.store.begin(null, null, null, false)
        rig.end()
        assertEquals(listOf("pause", "select none", "overlay-ended"), rig.owner.log)
        assertNull(rig.owner.current)
        assertFalse(rig.owner.running)
    }

    @Test fun end_whenTheEarlierTaskIsGone_doesNotRestartTheCallTask() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.store.begin("gone", null, null, true)
        rig.end()
        // The select was ignored, so the call task is still current: starting would have restarted IT.
        assertEquals(listOf("pause", "select task=gone", "overlay-ended"), rig.owner.log)
        assertFalse(rig.owner.running)
    }

    @Test fun end_withoutACallSwitchInProgress_onlyTakesTheBubbleDown() {
        val rig = Rig().apply { owner.current = "t1"; owner.running = true }
        rig.end()
        assertEquals(listOf("overlay-ended"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun end_passesThePlacementBack() {
        val rig = Rig().apply { owner.current = "int-a"; owner.currentSlot = "A"; owner.running = true }
        rig.store.begin("t1", "link-9", null, true)
        var asked: TaskSelectRequest? = null
        rig.bus.subscribe(Topics.TASK_SELECT_REQUESTED, "spy") { r -> asked = r }
        rig.end()
        assertEquals("t1", asked?.taskId)
        assertEquals("link-9", asked?.symlinkId)
    }

    // ── a whole call ──────────────────────────────────────────────────────────

    @Test fun aWholeCall_putsEverythingBack() {
        val rig = Rig().apply { owner.current = "t2"; owner.running = true }
        rig.start()
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
        rig.end()
        assertEquals("t2", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test fun aWholeCall_overAPausedTask_leavesItPaused() {
        val rig = Rig().apply { owner.current = "t2"; owner.running = false }
        rig.start()
        rig.end()
        assertEquals("t2", rig.owner.current)
        assertFalse(rig.owner.running)
    }

    // ── the green / blue mode (v6.84.0) ──────────────────────────────────────

    @Test fun blue_aCallStart_switchesNothing_butStillShowsTheBubble() {
        val rig = Rig(mode = false).apply { owner.current = "t1"; owner.running = true }
        rig.start()
        assertEquals(listOf("overlay-started"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test fun blue_aCallEnd_switchesNothing() {
        val rig = Rig(mode = false).apply { owner.current = "t1"; owner.running = true }
        rig.start(); rig.owner.log.clear()
        rig.end()
        assertEquals(listOf("overlay-ended"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun blue_staysBlue_forTheNextCall() {
        val rig = Rig(mode = false).apply { owner.current = "t1"; owner.running = true }
        rig.start(); rig.end(); rig.start(); rig.end()
        assertTrue(rig.saved.isEmpty())                       // nothing wrote the mode
        assertFalse(rig.mode)
        assertEquals("t1", rig.owner.current)
        assertEquals(listOf("overlay-started", "overlay-ended", "overlay-started", "overlay-ended"), rig.owner.log)
    }

    @Test fun tap_greenToBlue_midCall_putsTheEarlierTaskBack_andResumesIt() {
        val rig = Rig().apply { owner.current = "t1"; owner.running = true }
        rig.start(); rig.owner.log.clear()
        rig.tap()
        assertEquals(listOf(false), rig.saved)
        assertEquals(listOf("pause", "select task=t1", "start"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test fun tap_greenToBlue_leavesAPausedEarlierTaskPaused() {
        val rig = Rig().apply { owner.current = "t1"; owner.running = false }
        rig.start(); rig.owner.log.clear()
        rig.tap()
        assertEquals(listOf("pause", "select task=t1"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertFalse(rig.owner.running)
    }

    @Test fun tap_greenToBlue_thenTheCallEnds_doesNothingMore() {
        val rig = Rig().apply { owner.current = "t1"; owner.running = true }
        rig.start(); rig.tap(); rig.owner.log.clear()
        rig.end()
        assertEquals(listOf("overlay-ended"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun tap_blueToGreen_midCall_remembersTheTaskCurrentNow_andSwitchesToTheCallTask() {
        val rig = Rig(mode = false).apply { owner.current = "t1"; owner.running = true }
        rig.start(); rig.owner.log.clear()
        rig.owner.current = "t2"; rig.owner.running = true   // the user changed task during the call
        rig.tap()
        assertEquals(listOf(true), rig.saved)
        assertEquals(listOf("select slot=A", "pause", "start"), rig.owner.log)
        assertEquals(CallReturn(true, "t2", null, null, true), rig.store.value)
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun tap_blueToGreen_thenTheCallEnds_returnsToTheRememberedTask() {
        val rig = Rig(mode = false).apply { owner.current = "t1"; owner.running = true }
        rig.start(); rig.tap(); rig.owner.log.clear()
        rig.end()
        assertEquals(listOf("pause", "select task=t1", "start", "overlay-ended"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun tap_blueToGreen_withNoCallTaskOnTheSlot_staysBlue() {
        val rig = Rig(mode = false).apply { owner.interruptBySlot.clear(); owner.current = "t1"; owner.running = true }
        rig.start(); rig.owner.log.clear()
        rig.tap()
        assertEquals(listOf("select slot=A"), rig.owner.log)
        assertTrue(rig.saved.isEmpty())
        assertFalse(rig.mode)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test fun tap_greenBlueGreen_inOneCall_endsBackOnTheEarlierTask() {
        val rig = Rig().apply { owner.current = "t1"; owner.running = true }
        rig.start(); rig.tap(); rig.tap(); rig.owner.log.clear()
        assertEquals(listOf(false, true), rig.saved)
        rig.end()
        assertEquals(listOf("pause", "select task=t1", "start", "overlay-ended"), rig.owner.log)
        assertEquals("t1", rig.owner.current)
        assertTrue(rig.owner.running)
    }

    @Test fun tap_doesNothing_whenNoSlotIsChosen() {
        val rig = Rig(slot = null)
        rig.tap()
        assertTrue(rig.owner.log.isEmpty())
        assertTrue(rig.saved.isEmpty())
    }
}
