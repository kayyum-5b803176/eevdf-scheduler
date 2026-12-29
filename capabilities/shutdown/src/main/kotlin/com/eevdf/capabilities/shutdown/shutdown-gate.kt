package com.eevdf.capabilities.shutdown

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.AppComponentFactory
import android.app.Application
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.IBinder
import com.eevdf.capabilities.accessibility.EmptyAccessibilityService
import java.io.File

/**
 * The one gate (7.88.0). Android asks this class for every part of the app before it makes it, the application object first. While the
 * app is shut down it hands out empty parts, so nothing is built: no database, no bus, no alarm, no sync. A part added later is covered
 * without doing anything.
 *
 * Decided once for the life of the process: shutting down and starting again both end the process.
 *
 * What stays: Android may start an empty process for a moment (an old alarm, a boot, a phone call), and it keeps the accessibility
 * service switched on, bound to an empty one. Switched off, the person would have to allow it again by hand.
 */
class ShutdownGate : AppComponentFactory() {

    @Volatile private var down = false

    /** The first call of all, and the only one that says where the app's data is. */
    override fun instantiateClassLoader(cl: ClassLoader, aInfo: ApplicationInfo): ClassLoader {
        down = aInfo.dataDir?.let { ShutdownSwitch(File(it)).isDown() } ?: false
        return super.instantiateClassLoader(cl, aInfo)
    }

    override fun instantiateApplication(cl: ClassLoader, className: String): Application =
        if (down) Application() else super.instantiateApplication(cl, className)

    override fun instantiateActivity(cl: ClassLoader, className: String, intent: Intent?): Activity =
        // The page with the commands for a computer is the one other page that may open.
        if (down && className != ShutdownCommandsActivity::class.java.name) ShutdownActivity() else super.instantiateActivity(cl, className, intent)

    override fun instantiateReceiver(cl: ClassLoader, className: String, intent: Intent?): BroadcastReceiver =
        if (down) NoReceiver() else super.instantiateReceiver(cl, className, intent)

    override fun instantiateService(cl: ClassLoader, className: String, intent: Intent?): Service = when {
        !down -> super.instantiateService(cl, className, intent)
        AccessibilityService::class.java.isAssignableFrom(Class.forName(className, false, cl)) -> EmptyAccessibilityService()
        else -> NoService()
    }

    private class NoReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = Unit
    }

    private class NoService : Service() {
        override fun onBind(intent: Intent?): IBinder? = null
        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int { stopSelf(); return START_NOT_STICKY }
    }
}
