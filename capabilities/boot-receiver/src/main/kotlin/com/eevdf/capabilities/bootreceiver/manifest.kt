package com.eevdf.capabilities.bootreceiver

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * boot-receiver — the one place that hears "the system forgot our alarms" and tells the app, over the bus.
 *
 * AlarmManager loses every alarm when the phone reboots, when the app is updated, and when the app is force-stopped. Before
 * this capability only task-wake had a boot receiver, so a running timer was never put back. Now there is one listener
 * ([BootReceiver], plus [BootRestorer.install] for a process that starts with no broadcast, such as the call bubble service
 * after a boot) and one event, [Topics.SYSTEM_RESTORE_REQUESTED]. Each feature that owns something time-critical subscribes
 * and rebuilds it from its own saved data; this capability knows none of them. A feature added later only has to subscribe.
 *
 * PUBLISHES `Topics.SYSTEM_RESTORE_REQUESTED`, with a [com.eevdf.kernel.eventbus.RestoreReason]: BOOT (after the first unlock),
 * APP_UPDATED, PROCESS_START. Only when Settings → platform → alarm → "Restore alarms after reboot" is on; off means it
 * publishes nothing at all, so nothing is restored until the app is opened.
 *
 * SUBSCRIBES to nothing. `Topics.SYSTEM_RESTORE_REPORTED` is published by the participants, not here.
 *
 * Participants today: alarm-ringer (the timer alarm and its countdown notification) and task-wake (scheduled wakes and the
 * class-wake alarm). `scripts/check_architecture.sh` fails the build if a capability sets an AlarmManager alarm and does not
 * subscribe to the restore event.
 *
 * Not covered here: the locked-boot window before the first unlock (an alarm due then waits for the unlock), and clock or
 * time-zone changes (still handled by task-wake's own receiver).
 *
 * Fallback if this capability is unavailable: no restore event arrives, so alarms come back only when the app is opened
 * (each participant keeps its own on-open re-arm), exactly as before it existed.
 */
object BootReceiverManifest : CapabilityManifest {
    override val capabilityId = "boot-receiver"
    override val publishes: Set<Topic<*>> = setOf(Topics.SYSTEM_RESTORE_REQUESTED)
    override val subscribes: Set<Topic<*>> = emptySet()

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // Nothing to do: see the class comment. The participants' own on-open re-arm is the safety net.
    }
}
