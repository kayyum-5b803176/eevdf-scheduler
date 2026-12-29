package com.eevdf.capabilities.shutdown

import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.ApplicationInfo
import android.os.Process
import android.widget.Toast
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle

/**
 * The commands of [ShutdownCommands], each with a copy icon (`assets/screens/shutdown-commands.screen.yaml`). Opened from the overflow menu
 * of Settings and of the shutdown page; [ShutdownGate] lets it through while the app is down, so it uses nothing of the app.
 */
class ShutdownCommandsActivity : ScreenActivity() {

    override val screenName = "shutdown-commands"

    override fun onScreen(screen: ScreenHandle) {
        val debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        screen.visible("release", !debug)
        val commands = ShutdownCommands(packageName, Process.myUid() / 100_000)
        for ((id, command) in listOf("start" to commands.start, "check" to commands.check)) {
            screen.visible(id, debug)
            val card = screen.status(id)
            card.state = command
            card.onClick(SkeletonIcon.COPY) { copy(command) }
        }
    }

    private fun copy(command: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Command", command))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }
}
