package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.MalformedPacket
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.Reply
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * How the folders of the sync ask each other (7.79.4). Something that could not be done (no card, a file that is no backup) comes back
 * as an ordinary answer with an `error` in it, so it never counts as a failure of the capability; [askLocal] throws it at the asker.
 */
internal fun answerOrError(work: () -> Fields): Fields = try {
    work()
} catch (e: MalformedPacket) {
    throw e
} catch (e: Exception) {
    Fields.of("error" to (e.message ?: e.javaClass.simpleName))
}

/** Never cut off halfway: a job that is replaced by a newer one still hears what was done. Throws [IllegalStateException] with the reason. */
internal suspend fun Port.askLocal(to: Address, fields: Fields, waitMs: Long): Fields = withContext(NonCancellable) {
    val reply = call<Fields, Fields>(to, fields, waitMs)
    val answer = reply.orNull() ?: throw IllegalStateException((reply as? Reply.Failed)?.reason ?: "no answer from $to ($reply)")
    if ("error" in answer.names) throw IllegalStateException(answer.string("error"))
    answer
}

/** Far above what the work needs, a first sync of a long history included: a slow card or a big database must not count as a hang. */
internal const val LOCAL_SMALL_MS = 60L * 1000L
internal const val LOCAL_WRITE_MS = 10L * 60L * 1000L
internal const val LOCAL_LONG_MS = 60L * 60L * 1000L
