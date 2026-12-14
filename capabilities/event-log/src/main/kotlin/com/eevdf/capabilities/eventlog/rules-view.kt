package com.eevdf.capabilities.eventlog

import com.eevdf.kernel.eventbus.BusRoute
import com.eevdf.kernel.eventbus.DeclaredRoute

/** One line of the Rules tab: a topic, what the manifests declare for it, and what is wrong with it (empty when nothing is). */
data class RuleRow(val topic: String, val isRequest: Boolean, val sender: String, val receiver: String, val note: String)

/**
 * Builds the Rules tab from three views of the bus: what the manifests [declared], who receives each topic right now ([routes]),
 * and who has been seen sending each topic ([seen], from the event log). Pure: no Android, no bus.
 *
 * A topic is flagged when it is declared but nobody sends / receives it (asks / answers for a request), when a request has askers but
 * no answerer registered right now (the asker gets null), when a sender was seen that
 * the manifests do not name, and when a receiver is live that the manifests do not name. A topic that is only seen or only live and
 * that no manifest mentions says so too. Only the first problem is written, so a row has one short note.
 */
object RulesView {

    fun rows(declared: List<DeclaredRoute>, routes: List<BusRoute>, seen: Map<String, List<String>>): List<RuleRow> {
        val byDeclared = declared.associateBy { it.topicName }
        val byRoute = routes.associateBy { it.topicName }
        return (byDeclared.keys + byRoute.keys + seen.keys).toSortedSet().map { topic ->
            val d = byDeclared[topic]
            val live = byRoute[topic]
            val isRequest = d?.isRequest ?: live?.isRequest ?: false
            val sendWord = if (isRequest) "asked by" else "sends"
            val receiveWord = if (isRequest) "answered by" else "receives"
            val seenSenders = seen[topic].orEmpty().distinct().sorted()
            val declaredSenders = d?.senders.orEmpty()
            val declaredReceivers = d?.receivers.orEmpty()
            val liveReceivers = live?.receivers.orEmpty()
            val note = when {
                d == null -> "Not declared in any manifest"
                declaredSenders.isEmpty() -> "Declared, but nobody " + (if (isRequest) "asks it" else "sends it")
                declaredReceivers.isEmpty() -> "Declared, but nobody " + (if (isRequest) "answers it" else "receives it")
                isRequest && liveReceivers.isEmpty() -> "Asked by " + declaredSenders.joinToString() + ", but no answerer is registered now"
                !isRequest && (seenSenders - declaredSenders.toSet()).isNotEmpty() ->
                    "Seen from " + (seenSenders - declaredSenders.toSet()).joinToString() + ", not declared"
                (liveReceivers - declaredReceivers.toSet()).isNotEmpty() ->
                    "Live receiver " + (liveReceivers - declaredReceivers.toSet()).joinToString() + " is not declared"
                else -> ""
            }
            RuleRow(
                topic = topic,
                isRequest = isRequest,
                sender = "$sendWord: " + (declaredSenders.ifEmpty { seenSenders }.joinToString().ifEmpty { "nobody" }),
                receiver = "$receiveWord: " + (declaredReceivers.ifEmpty { liveReceivers }.joinToString().ifEmpty { "nobody" }),
                note = note,
            )
        }
    }
}
