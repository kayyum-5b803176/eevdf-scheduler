package com.eevdf.capabilities.tasklistscreen

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.eevdf.kernel.eventbus.Topics

/**
 * The two ways the scheduled wake reaches the main screen — and nothing else of it does:
 *
 *  • `wake.armed-changed` — which tasks have an armed wake, so their icon blinks.
 *  • (`scheduler.task-select-requested` — "make this task the current one" — is no longer answered here. Since
 *    6.68.0 [TimerOwnerHost] answers it, and the other timer requests, for the whole life of the process, with
 *    or without a screen; a screen-bound listener could not serve a call that arrives with the app closed.)
 *
 * WHY THIS IS NOT IN THE VIEWMODEL (v6.51.1). These used to be subscribed by the ViewModel under the
 * screen's capability id, and `MainActivity.onStop()` calls `bus.unsubscribeAll(CAPABILITY_ID)` — which
 * removes EVERY subscription under that id, the ViewModel's included, and nothing puts the ViewModel's
 * back. So the first time the screen stopped (switching apps, locking the phone, opening the Add
 * screen) both links died for the rest of the process: the card still appeared and its buttons still
 * reached the wake, but the icon never changed and Select / Preempt selected nothing, until the app
 * was closed and reopened.
 *
 * Here they live under an id of their own, registered when the screen is created and removed only when
 * it is DESTROYED — a stop, and the start that follows, never touch them. One instance listens at a
 * time ([activeOwner]), so a recreated screen does not leave two, and the Add screen's ViewModel (a
 * second [TaskViewModel] instance that never had a card or a task list to act on) does not answer
 * selection requests too.
 */
internal class WakeLinks(private val activity: MainActivity) {

    private val vm get() = activity.viewModel

    fun start() {
        activeOwner = this
        // One subscription set for this id however many times the screen is recreated.
        vm.bus.unsubscribeAll(SUBSCRIBER_ID)
        vm.bus.subscribe(Topics.WAKE_ARMED_CHANGED, SUBSCRIBER_ID) { ids -> vm.setWakeArmedIds(ids) }

        // Whatever was armed before this screen existed (or while it was destroyed): the topic is retained.
        vm.bus.getLast(Topics.WAKE_ARMED_CHANGED)?.let { vm.setWakeArmedIds(it) }

        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                if (activeOwner === this@WakeLinks) {
                    vm.bus.unsubscribeAll(SUBSCRIBER_ID)
                    activeOwner = null
                }
            }
        })
    }

    private companion object {
        /** Its own id: NOT the screen's CAPABILITY_ID, which onStop wipes. */
        const val SUBSCRIBER_ID = "task-list-screen.wake"

        /** The instance currently listening, so a recreated screen does not leave two. */
        @Volatile var activeOwner: WakeLinks? = null
    }
}
