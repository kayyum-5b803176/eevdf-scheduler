package com.eevdf.capabilities.userlink

import com.eevdf.kernel.eventbus.UserLinkRing

/** One Android user as the ring order sees it. */
internal data class RingCandidate(val userId: Int, val foreground: Boolean, val lastRunAt: Long)

/**
 * Which Android user of a phone rings, when every user's process hears the same alarm.
 *
 * Order: the foreground user first (the person is looking at it and can stop it), then whoever ran the timer last, then the
 * lowest user id so every user computes the same order. The first rings at once; each next one waits one more step for the
 * ones ahead to say they ring, and rings itself if none did. Pure — no clock, no Android.
 */
internal object RingRanking {

    fun order(candidates: List<RingCandidate>): List<RingCandidate> =
        candidates.sortedWith(
            compareByDescending<RingCandidate> { it.foreground }
                .thenByDescending { it.lastRunAt }
                .thenBy { it.userId },
        )

    /**
     * How many steps [me] waits before ringing.
     *
     * The user that really is in the foreground right now ([me].foreground comes from a live check) rings at once whatever
     * the others' last-written hints say. Everyone else leaves the first step to the foreground user, who may simply not
     * have written yet, and then goes by rank: when none of the others is marked foreground the best-ranked waits one step,
     * the next two, and so on; when another is marked foreground it holds rank 0 and the rest wait their rank. Never more
     * than [UserLinkRing.MAX_STEPS].
     */
    fun waitSteps(me: RingCandidate, others: List<RingCandidate>): Int {
        if (me.foreground) return 0
        val rest = others.filter { it.userId != me.userId }
        val rank = order(listOf(me) + rest).indexOfFirst { it.userId == me.userId }
        val steps = if (rest.any { it.foreground }) rank.coerceAtLeast(1) else rank + 1
        return steps.coerceAtMost(UserLinkRing.MAX_STEPS)
    }
}
