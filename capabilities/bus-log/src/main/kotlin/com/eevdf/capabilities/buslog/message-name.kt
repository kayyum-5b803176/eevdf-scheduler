package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord

/**
 * What a message is called everywhere in the bus log: the titles, the filter and the Rules tab (7.77.2). One spelling for both buses,
 * `owner.thing.action`; which bus it is, the `v1` / `v2` tag says. The owner is the short name of its manifest and the folder is left
 * out (7.77.4), so a title has at most three parts; the full address is in the row's sheet.
 */
object MessageName {
    /** Each capability's short name, from the manifests. The page sets it before it draws anything; without it the full name shows. */
    @Volatile var owners: Map<String, String> = emptyMap()

    /** [topic] as the log records it: `sync.failed` stays, `net:a/b/c.read` is `<short a>.c.read`, `net:multicast/timer/changed` is `timer.changed`. */
    fun of(topic: String): String {
        if (!topic.startsWith(V2)) return topic
        val parts = topic.removePrefix(V2).split('/')
        if (parts[0] == "multicast") return parts.drop(1).joinToString(".")
        return "${owners[parts[0]] ?: parts[0]}.${parts.last()}"
    }

    fun of(record: BusRecord): String = of(record.topicName)

    /** The log's own names behind the ones chosen in the filter. */
    fun topics(names: Set<String>, known: Collection<String>): Set<String> = known.filterTo(HashSet()) { of(it) in names }

    private const val V2 = "net:"
}
