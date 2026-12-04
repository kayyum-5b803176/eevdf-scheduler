package com.eevdf.capabilities.taskstorage

/**
 * The instant a class wake happened, as `scheduler.class-task-woke` reports it — pure, so it can be tested.
 *
 * A sleeper is woken when someone looks (the screen's tick, the class-wake alarm, the first start after the phone was
 * switched off), which can be long after its wake time. The wake HAPPENED when the wake time passed, not when somebody
 * noticed: reporting the moment of noticing would make a wake from hours ago look fresh and ring.
 */
internal object ClassWakeTiming {

    /**
     * When the wake time passed that made [t] runnable: its own sleep time ([dueAt], by task id, read before the wake
     * cleared it), else that of the nearest woken group above it that was hiding it; [fallbackMs] when none is known.
     */
    fun wokeAt(t: Task, byId: Map<String, Task>, dueAt: Map<String, Long>, fallbackMs: Long): Long {
        val seen = HashSet<String>()
        var id: String? = t.id
        while (id != null && seen.add(id)) {
            dueAt[id]?.takeIf { it > 0L }?.let { return it }
            id = byId[id]?.parentId
        }
        return fallbackMs
    }
}
