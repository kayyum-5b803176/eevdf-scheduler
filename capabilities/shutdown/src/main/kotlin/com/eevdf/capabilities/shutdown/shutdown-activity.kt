package com.eevdf.capabilities.shutdown

import android.app.NotificationManager
import android.content.Intent
import android.os.Process
import android.widget.Toast
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The page while the app is shut down (`assets/screens/shutdown.screen.yaml`): since when, and the power icon that starts the app
 * again. It uses nothing but files, because nothing else of the app exists then.
 */
class ShutdownActivity : ScreenActivity() {

    override val screenName = "shutdown"

    override fun onScreen(screen: ScreenHandle) {
        val since = ShutdownSwitch(dataDir).sinceMs()
        screen.status("down").state = if (since == null) "down" else "since " + SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(since))
        val power = screen.action("power")
        power.alert = true
        power.onClick { start() }
        screen.menuItem("commands").onClick { startActivity(Intent(this, ShutdownCommandsActivity::class.java)) }
        // One that Android showed again after the app had ended.
        getSystemService(NotificationManager::class.java).cancelAll()
    }

    /** Ends this empty process; Android makes a new one for the main page, and that one is the whole app. */
    private fun start() {
        val main = packageManager.getLaunchIntentForPackage(packageName)?.component
        if (main == null || !ShutdownSwitch(dataDir).up()) {
            Toast.makeText(this, "The app could not be started: the phone's storage refused it", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(Intent.makeRestartActivityTask(main))
        Process.killProcess(Process.myPid())
    }
}
