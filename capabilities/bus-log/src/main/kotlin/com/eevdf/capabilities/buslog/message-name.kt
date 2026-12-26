package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord

/**
 * What a message is called everywhere in the bus log: the titles, the filter and the Rules tab (7.77.2). One spelling for both buses,
 * `owner.thing.action`; which bus it is, the `v1` / `v2` tag says. Pure.
 */
object MessageName {
    /** [topic] as the log records it: `sync.failed` stays, `net:a/b/c.read` is `a.b.c.read`, `net:multicast/timer/changed` is `timer.changed`. */
    fun of(topic: String): String =
        if (!topic.startsWith(V2)) topic else topic.removePrefix(V2).removePrefix("multicast/").replace('/', '.')

    fun of(record: BusRecord): String = of(record.topicName)

    /** The log's own names behind the ones chosen in the filter. */
    fun topics(names: Set<String>, known: Collection<String>): Set<String> = known.filterTo(HashSet()) { of(it) in names }

    private const val V2 = "net:"
}
