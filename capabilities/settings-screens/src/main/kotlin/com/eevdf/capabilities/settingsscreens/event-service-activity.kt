package com.eevdf.capabilities.settingsscreens

import android.util.Log
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.StatusHandle
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings → app → event handle service (`assets/screens/event-service.screen.yaml`): a test of the messages between the users of this
 * phone (7.84.0). The `adb` capability does the work; this page asks it over bus v2 and shows the answer.
 */
@AndroidEntryPoint
class EventServiceActivity : ScreenActivity() {

    @Inject lateinit var net: CoreRouter

    override val screenName = "event-service"

    private lateinit var card: StatusHandle

    override fun onScreen(screen: ScreenHandle) {
        card = screen.status("other-users")
        card.onClick(SkeletonIcon.SYNC) { test() }
    }

    override fun onResume() {
        super.onResume()
        if (!card.enabled) return   // a test is running and will write the line
        lifecycleScope.launch {
            val permission = ask(PERMISSION) ?: return@launch
            card.state = if (permission.boolean("allowed")) "allowed" else "not allowed yet"
            if (permission.boolean("allowed")) show(start = false)   // the last test, or one that is still running
        }
    }

    private fun test() {
        lifecycleScope.launch {
            val permission = ask(PERMISSION) ?: return@launch
            if (!permission.boolean("allowed")) { showCommand(permission.long("user")); return@launch }
            card.enabled = false
            card.state = "asking the other users…"
            show(start = true)
            card.enabled = true
        }
    }

    private suspend fun show(start: Boolean) {
        val result = ask(SPEED_TEST, TEST_MS, Fields.of("start" to start)) ?: return
        if (result.boolean("known")) card.state = line(result)
    }

    private fun line(f: Fields): String {
        if (f.boolean("refused")) return "Android refused to send"
        val users = f.long("users").toInt()
        if (users == 0) return if (f.boolean("own")) "sent, but no other user answered" else "Android delivered nothing"
        return (1..users).joinToString(" · ") {
            val mega = f.long("mega$it")
            "user ${f.long("user$it")} in ${seconds(f.long("ms$it"))}, " + if (mega < 0) "1 MB did not arrive" else "1 MB in ${seconds(mega)}"
        }
    }

    private fun seconds(ms: Long) = String.format(Locale.US, "%.1f s", ms / 1000.0)

    /** Null, and said on the card, when `adb` did not answer. */
    private suspend fun ask(what: Address, timeoutMs: Long = ASK_MS, request: Fields = Fields.EMPTY): Fields? {
        val reply = net.port(Node("settings-screens", "event-service-activity.kt")).call<Fields, Fields>(what, request, timeoutMs)
        return reply.orNull() ?: run {
            Log.w("EventService", "$what did not answer: $reply")
            card.state = "the test could not run"
            null
        }
    }

    private fun showCommand(user: Long) {
        val command = "adb shell pm grant --user $user $packageName android.permission.INTERACT_ACROSS_USERS"
        AlertDialog.Builder(this)
            .setTitle("Not allowed yet")
            .setMessage("Run this once on a computer, for this user (user $user):\n\n$command\n\nEvery other user needs it too, with its own number.")
            .setPositiveButton("OK", null)
            .show()
    }

    private companion object {
        val PERMISSION = Address("adb", "permission.check")
        val SPEED_TEST = Address("adb", "speed-test.start")
        const val ASK_MS = 5_000L
        /** The test waits 10 seconds for answers and then sends 1 MB to each user that answered. */
        const val TEST_MS = 180_000L
    }
}
