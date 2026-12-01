package com.eevdf.capabilities.callautoswitch

import android.content.Context
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
import com.eevdf.kernel.eventbus.CallState
import com.eevdf.kernel.eventbus.EventBus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android's side of the call switch: hands each genuine call start / end to [CallSwitchFlow], which asks the timer owner over
 * the event bus (see its KDoc for the exact requests). This capability never reads or writes a task, the database, run time or
 * an alarm.
 *
 * Calls arrive one start and one end at a time; [lock] keeps an end from overtaking its start.
 */
@Singleton
class CallSwitchHandler @Inject constructor(
    @ApplicationContext private val context: Context,
    bus: EventBus,
) {

    private val lock = Mutex()

    private val flow = CallSwitchFlow(
        bus = bus,
        store = PrefsCallReturnStore(context),
        callSlot = { AutoSwitchPrefs.getCallSlot(context) },
        detectionEnabled = { AutoSwitchPrefs.isCallDetectionEnabled(context) },
    )

    /** Handles one call event. Suspends until the whole switch has been asked for (the caller keeps the process alive meanwhile). */
    suspend fun handle(state: CallState) = lock.withLock {
        when (state) {
            CallState.STARTED -> flow.onCallStarted()
            CallState.ENDED   -> flow.onCallEnded()
        }
    }
}
