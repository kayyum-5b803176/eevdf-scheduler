package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Plug

/**
 * The brain of the app: every rule about who may run, when and how much. Pure math; `task-storage` keeps the tasks and writes the numbers.
 *
 * One folder for each rule (7.95.2). To change one, work in its folder, `src/test` has the same folders:
 *
 *   quota/      how much a task may use per period, and how it comes back
 *   deadline/   the budget per period that puts a task first in line
 *   realtime/   the time window, its priority, FIFO and round-robin
 *   fair/       EEVDF: VRT, lag, virtual deadline, placing a new or woken task
 *   shares/     the share of each task, fixed shares, the fairness number
 *   load/       how a task's load climbs while it runs and fades while it rests
 *   sleep/      who sleeps, who is hidden, who wakes now
 *   slots/      the waiting slots of a group (semaphore): who has one, who waits, who is next
 *   next/       puts the rules together: the one order of the app ([OrderRule])
 *
 * [SchedTask] is a task as these rules see it, [QueueEntry] as sleep and slots see it; [Usage] and [RunEnd] are what quota and deadline share.
 */

/**
 * CORRECTED IN v6.10.2 — the Phase 2 split created a dependency CYCLE.
 *
 * The redesign spec §4 said to keep the Task <-> SchedTask bridge and put it
 * in task-scheduling. Taken literally that is impossible: the bridge must
 * know Task (owned by task-storage), while task-storage must know SchedTask
 * and the schedulers (owned here). Gradle rejected the resulting cycle, and
 * it would not have been fixable by any build-file tweak — it was a real
 * layering mistake, not a wiring one.
 *
 * The fix restores the layering the original :core / :data split already had:
 *
 *   task-scheduling  = PURE domain. SchedTask, SchedConfig, EevdfScheduler,
 *                      the shares, the realtime rules, QuotaRule, DeadlineRule, OrderRule. Knows nothing about
 *                      Task, RunLog, Room or Android. Depends on no capability.
 *                      (This is what lived in :core/scheduler.)
 *
 *   task-storage     = owns Task, and therefore owns every Task-aware adapter:
 *                      scheduler-facade, load-ewma-reconstructor — in
 *                      task-storage/scheduling/. (This is what lived in
 *                      :data/scheduler.)
 *
 * So the sanctioned exception from the spec still exists and is still exactly
 * one edge — but it points task-storage -> task-scheduling, one way, and the
 * bridge file sits on the task-storage side where Task already lives.
 */
object TaskSchedulingManifest : CapabilityManifest {
    override val capabilityId = "task-scheduling"
    override val shortName = "scheduler"
    override val publishes = setOf(Topics.REALTIME_WINDOW_EXPIRED)
    override val subscribes: Set<Topic<*>> = emptySet()
    override val serves: Set<Address> = setOf(
        Address("task-scheduling", "sleep", "sleep.give"),   // a socket: its reason why tasks are hidden
        Address("task-scheduling", "slots", "slot.give"),   // a socket: its reason why tasks are hidden
        Address("task-scheduling", "fair", "vrt.read"),   // the fairness number of many tasks, from their runs and moves
        Address("task-scheduling", "fair", "lag.count"),   // a socket: how far each task is behind, and its virtual deadline
        Address("task-scheduling", "fair", "lag.read"),   // a socket: the lag that a task takes along to sleep
        Address("task-scheduling", "fair", "place.read"),   // a socket: where a new or woken task starts
        Address("task-scheduling", "fair", "rank.read"),   // a socket: which group of a list is behind most
        Address("task-scheduling", "quota", "quota.read"),   // a socket: what is used and left of a quota now
        Address("task-scheduling", "quota", "quota.count"),   // a socket: what is used of a quota after many runs
        Address("task-scheduling", "deadline", "deadline.read"),   // a socket: what is left of a deadline budget now, and when the next period starts
        Address("task-scheduling", "deadline", "deadline.count"),   // a socket: what is used of the budget after many runs
        Address("task-scheduling", "load", "load.read"),   // a socket: the load of a task at one moment
        Address("task-scheduling", "load", "load.count"),   // a socket: the load after each of many runs
        Address("task-scheduling", "realtime", "realtime.read"),   // a socket: is a realtime window open, and when does that change
        Address("task-scheduling", "shares", "share.read"),   // a socket: which part of the time each task gets
        Address("task-scheduling", "shares", "weight.read"),   // a socket: the weight that one task needs for a pinned share
        Address("task-scheduling", "shares", "weight.count"),   // a socket: the weights of all pinned tasks
        Address("task-scheduling", "shares", "fairness.read"),   // a socket: how equal the tasks are treated
        Address("task-scheduling", "slots", "slot.read"),   // a socket: who waits for a slot, and at which place
        Address("task-scheduling", "slots", "slot.check"),   // a socket: does a task that arrives get a slot at once
        Address("task-scheduling", "slots", "slot.select"),   // a socket: who gets the free slots
        Address("task-scheduling", "sleep", "wake.read"),   // a socket: who must wake now, and who still sleeps
    )
    // Hidden is asleep or waiting: the sleep box asks the slots box.

    /** Why tasks are hidden (7.98.28): each folder gives its own reason. */
    override val plugs: List<Plug> = listOf(
        Plug("gate.hidden", "Sleep", call = Address("task-scheduling", "sleep", "sleep.give")),
        Plug("gate.hidden", "Slots", call = Address("task-scheduling", "slots", "slot.give")),
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // FLAGGED, same debt class as task-storage: reached by direct import
        // from task-list-screen and add-task-screen today (scheduling
        // decisions computed inline, not via the bus). No defined fallback
        // yet — resolved when those capabilities migrate (Phase 4).
    }
}

/**
 * RESOLVED, but NOT from this capability — `Topics.REALTIME_WINDOW_EXPIRED`
 * is now genuinely published, from `task-list-screen`'s
 * `ListBuilderDelegate` (see its `rtResortRunnable`), not from anywhere in
 * `task-scheduling` itself.
 *
 * WHY THAT'S THE CORRECT PLACE, NOT A WORKAROUND
 * -------------------------------------------------
 * This manifest's own KDoc above states the layering explicitly: this
 * capability is PURE domain — "knows nothing about Task, RunLog, Room or
 * Android," "depends on no capability." Publishing to the kernel event bus
 * needs a live `EventBus` instance and a place to detect the actual
 * activation/deactivation TRANSITION, not just evaluate the current window
 * state — the realtime box here is a stateless, side-effect-free
 * function; it has no notion of "was active a moment ago" to compare
 * against. `ListBuilderDelegate` already has exactly that: a one-shot
 * `Handler` callback armed for the precise millisecond the realtime
 * box works out as the next activation-or-deactivation boundary, plus the task
 * ids that were active when that callback was armed — the actual
 * transition-detection state this capability was never meant to hold.
 *
 * `publishes` above stays as declared: this capability's domain logic
 * (the realtime box) is still what task-list-screen's real-owner
 * code calls to answer the question the publish depends on, even though the
 * `bus.publish()` call itself lives one layer up.
 */

/**
 * DEFERRED, still not done:
 * - `eevdf-scheduler.kt`'s class is still named `EevdfScheduler` (rule 8
 *   flags this as the canonical *bad* example — should become something
 *   like `RankFairShareTasks`). Renaming the class (not just the file)
 *   touches every call site across this capability; deferred to keep this
 *   already-large phase's blast radius bounded.
 */
