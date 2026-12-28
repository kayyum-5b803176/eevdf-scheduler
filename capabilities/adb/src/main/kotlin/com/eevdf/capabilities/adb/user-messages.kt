package com.eevdf.capabilities.adb

import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

/** Another user that answered, and after how long. */
internal data class UserAnswer(val user: Int, val ms: Long)

/** How a hello ended. [refused]: Android did not let this user send. [own]: this user's own copy arrived, so Android did deliver. */
internal class HelloResult(val answers: List<UserAnswer>, val refused: Boolean, val own: Boolean)

/**
 * Messages to the same app in the other users of this phone. A message is a broadcast to [UserMessageReceiver], which only this app can
 * reach. Android delivers it to every user that is running and starts the app there when it is closed; a user that was not opened since
 * the phone started gets nothing.
 *
 * One object for the process, because Android makes a new receiver for each message. Memory only.
 */
internal object UserMessages {
    private const val TAG = "AdbUsers"

    /** Android gives each user a block of this many uids: uid / this = the user number. */
    private const val UIDS_PER_USER = 100_000

    /** The user number that means "every running user" (Android's `UserHandle.USER_ALL`). */
    private const val EVERYONE = -1

    /** Long enough for Android to start the app in another user. */
    private const val WAIT_MS = 10_000L

    private const val HELLO = "hello"
    private const val ANSWER = "answer"
    private const val KIND = "kind"
    private const val FROM = "from"
    private const val NUMBER = "number"

    val me: Int = Process.myUid() / UIDS_PER_USER

    fun nextNumber(): Long = numbers.incrementAndGet()

    private class Round(val startedAt: Long) { val answers = ConcurrentHashMap<Int, Long>(); @Volatile var own = false }

    private val numbers = AtomicLong(SystemClock.elapsedRealtime())
    private val open = ConcurrentHashMap<Long, Round>()

    /** Says hello to every other user and waits [waitMs] for the answers. Needs the permission. */
    suspend fun hello(context: Context, waitMs: Long = WAIT_MS): HelloResult {
        val number = nextNumber()
        val round = Round(SystemClock.elapsedRealtime())
        open[number] = round
        try {
            if (!send(context, EVERYONE, HELLO, number)) return HelloResult(emptyList(), refused = true, own = false)
            delay(waitMs)
        } finally {
            open.remove(number)
        }
        return HelloResult(round.answers.map { (user, ms) -> UserAnswer(user, ms) }.sortedBy { it.ms }, refused = false, own = round.own)
    }

    fun received(context: Context, message: Intent) {
        val from = message.getIntExtra(FROM, me)
        val number = message.getLongExtra(NUMBER, 0L)
        if (from == me) { open[number]?.own = true; return }   // "every user" includes this one
        val kind = message.getStringExtra(KIND)
        if (UserConnections.received(context, from, kind, number, message)) return
        when (kind) {
            HELLO -> { Log.i(TAG, "user $me: hello from user $from"); send(context, from, ANSWER, number) }
            ANSWER -> {
                val round = open[number]
                val ms = round?.let { SystemClock.elapsedRealtime() - it.startedAt }
                if (round != null && ms != null) round.answers.putIfAbsent(from, ms)
                Log.i(TAG, "user $from answered user $me" + (ms?.let { " after $it ms" } ?: ", too late"))
            }
        }
    }

    /** False when Android refused it. [more] adds to the message; [quiet] leaves it out of the log. */
    fun send(context: Context, to: Int, kind: String, number: Long, quiet: Boolean = false, more: Intent.() -> Unit = {}): Boolean {
        val message = Intent(context, UserMessageReceiver::class.java)
            // Also the package (7.84.2): Android clears the receiver's name after the first of several users. Without a package the copy
            // for the next one counts as a message to anybody, which an app in the background does not get.
            .setPackage(context.packageName)
            .putExtra(KIND, kind).putExtra(FROM, me).putExtra(NUMBER, number)
            // At once, and also to an app that was swiped away on a phone that force-stops it.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            .apply(more)
        return try {
            context.sendBroadcastAsUser(message, UserHandle.getUserHandleForUid(to * UIDS_PER_USER))
            if (!quiet) Log.i(TAG, "user $me: $kind sent to " + if (to == EVERYONE) "every user" else "user $to")
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "user $me may not send to user $to: the permission was not given to user $me", e)
            false
        }
    }
}
