package com.eevdf.capabilities.appforeground

import android.content.Context
import android.os.UserManager

/**
 * Is THIS Android user the one in the foreground right now? A phone can have several users; each runs its own copy of the app, and only
 * one is in front. Android is asked every time (`UserManager.isUserForeground`, Android 12 and later, so on every phone this app runs
 * on) and the answer is never kept: it changes when the person switches, also while this process is not running.
 *
 * Until 7.82.1 Android was asked only from Android 14 on. On Android 12 and 13 the answer was guessed from the user switches this process
 * had heard, and a process started after the switch had heard none and said "in front": the alarm rang.
 */
internal class ForegroundUserProbe(private val context: Context) {

    fun inFront(): Boolean {
        val users = context.getSystemService(UserManager::class.java)
        // A work profile or a cloned app is on screen together with its owner, but Android says "not in front" for it.
        return users.isProfile || users.isUserForeground
    }
}
