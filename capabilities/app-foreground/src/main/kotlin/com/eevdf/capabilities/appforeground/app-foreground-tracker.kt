package com.eevdf.capabilities.appforeground

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node

/**
 * Tracks whether this app itself currently has any Activity started
 * (visible) — i.e. whether the app is in the foreground — and reports
 * `screen/changed` ([Multicasts.SCREEN_CHANGED]) on every 0↔1 transition.
 * `app-foreground/screen.check` answers how it is right now (bus v2 since
 * 7.80.4). Reached only over the bus: there is deliberately no direct-read
 * property here.
 *
 * Deliberately dependency-free otherwise: no `androidx.lifecycle:
 * lifecycle-process` artifact, no `UsageStatsManager`. Same counting
 * mechanism `ProcessLifecycleOwner` itself is built on: count Activity
 * starts/stops via [Application.ActivityLifecycleCallbacks]. A config change
 * (e.g. rotation) destroys and recreates an Activity but does NOT dip the
 * aggregate count to zero in between (the framework starts the recreated
 * instance before stopping the old one), so a single rotating Activity never
 * produces a false "went to background" blip here.
 *
 * Genuinely generic — zero domain knowledge, no per-Activity exceptions.
 * See this capability's manifest.kt for why that's a deliberate, permanent
 * property, not an oversight: a caller with a special case (e.g. alarm-ringer
 * not wanting its own full-screen alarm overlay counted) handles that
 * locally instead of this class growing an exception per caller.
 *
 * It also answers the `app-foreground/user.check` endpoint — "is this Android user the one in front?" — through
 * [ForegroundUserProbe]. That is the same generic question one level up (no caller gets a special case): the app on screen
 * is one of the probe's inputs.
 *
 * [install] must be called once, from `Application.onCreate`.
 */
class AppForegroundTracker(
    @Suppress("UNUSED_PARAMETER") bus: EventBus,
    private val net: CoreRouter,
) {
    private val port = net.port(Node(CAPABILITY_ID, "app-foreground-tracker.kt"))

    @Volatile
    private var startedActivityCount = 0

    fun install(application: Application) {
        installUserForegroundAnswer(application)
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                val wasBackground = startedActivityCount == 0
                startedActivityCount++
                if (wasBackground) publish(true)
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                if (startedActivityCount == 0) publish(false)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Answers "is this Android user in front?" — asked by alarm-ringer and task-wake when "Foreground user" is on. */
    private fun installUserForegroundAnswer(application: Application) {
        val probe = ForegroundUserProbe(application) { startedActivityCount > 0 }
        probe.start()
        // "Is the app on the screen?" Before the first activity starts, "no" is the right answer.
        net.serve(ON_SCREEN, "app-foreground-tracker.kt", EndpointHandler<Unit, Boolean> { _ -> startedActivityCount > 0 })
        net.serve(USER_IN_FRONT, "app-foreground-tracker.kt", EndpointHandler<Unit, Boolean> { _ ->
            val answer = probe.check()
            Log.d(TAG, "user in front: ${answer.inFront} (via ${answer.via})")
            answer.inFront
        })
    }

    private fun publish(foreground: Boolean) {
        // From the main thread, one after the other: the number each report carries is the order things happened in.
        port.multicast(Multicasts.SCREEN_CHANGED, Fields.of("on" to foreground))
    }

    private companion object {
        const val CAPABILITY_ID = "app-foreground"
        val ON_SCREEN = Address("app-foreground", "screen.check")
        val USER_IN_FRONT = Address("app-foreground", "user.check")
        const val TAG = "AppForeground"
    }
}
