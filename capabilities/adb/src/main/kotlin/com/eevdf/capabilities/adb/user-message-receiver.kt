package com.eevdf.capabilities.adb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Where a message from another user arrives. Android starts the app for it when it is closed; see [UserMessages]. */
class UserMessageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = UserMessages.received(context.applicationContext, intent)
}
