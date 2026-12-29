package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord

/**
 * What a message is called everywhere in the bus log: the titles, the filter and the Rules tab (7.77.2). One spelling for both buses,
 * `owner.thing.action`; which bus it is, the `v1` / `v2` tag says. The owner is the short name of its manifest. A report that one listener
 * hears is written the way it goes, `alarm.changed → vibration` (7.93.0). The files a packet passed are in the row's sheet.
 */
object MessageName {
    /** Each capability's short name, from the manifests. The page sets it before it draws anything; without it the full name shows. */
    @Volatile var owners: Map<String, String> = emptyMap()

    /** [topic] as the log records it: a v1 topic stays, `net:task-wake.card.show` is `wake.card.show`, a multicast `net:timer.changed` is `timer.changed`. */
    fun of(topic: String): String {
        if (!topic.startsWith(V2)) return topic
        val name = topic.removePrefix(V2)
        val owner = name.substringBefore('.')
        val endpoint = name.substringAfter('.', "")
        val shown = owners[owner] ?: owner
        return if (endpoint.endsWith(REPORT)) "$endpoint → $shown" else if (endpoint.isEmpty()) shown else "$shown.$endpoint"
    }

    fun of(record: BusRecord): String = of(record.topicName)

    /** The log's own names behind the ones chosen in the filter. */
    fun topics(names: Set<String>, known: Collection<String>): Set<String> = known.filterTo(HashSet()) { of(it) in names }

    private const val V2 = "net:"
    /** A listener's endpoint is `thing.changed`; a multicast itself has only `changed` after its first part. */
    private const val REPORT = ".changed"
}
