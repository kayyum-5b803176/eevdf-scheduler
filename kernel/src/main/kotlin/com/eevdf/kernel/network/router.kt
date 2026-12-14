package com.eevdf.kernel.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** What one endpoint has seen: packets that reached it, how many it threw on ([failed]) and how many it never answered ([lost]). */
data class RouteStats(val address: String, val received: Long, val failed: Long, val lost: Long = 0)

/** What one hop has seen: packets that arrived at it and how many it stopped (refused or could not route). */
data class LevelStats(val name: String, val received: Long, val dropped: Long)

/** The counters every hop (switch, router, core) keeps. */
internal class Counters(val name: String) {
    val received = AtomicLong()
    val dropped = AtomicLong()

    /** A packet arrives here. */
    fun arrive() { received.incrementAndGet() }

    /** This hop stops the packet; returns [name] so the caller can say who stopped it. */
    fun drop(): String { dropped.incrementAndGet(); return name }

    fun stats() = LevelStats(name, received.get(), dropped.get())
}

/** An endpoint a service has registered, with its own counters. */
internal class Served(val handler: EndpointHandler<Any?, Any?>) {
    val received = AtomicLong()
    val failed = AtomicLong()
    val lost = AtomicLong()
}

/** A folder's switch inside a service: its endpoints by name. Packets leave a node and reach an endpoint through it. */
internal class Switch(service: String, val name: String) {
    val counters = Counters("switch:$service/$name")
    val endpoints = ConcurrentHashMap<String, Served>()
}

/** A capability's router: its switches by name. A packet leaves a service and enters another through its router. */
internal class Router(val service: String) {
    val counters = Counters("router:$service")
    val switches = ConcurrentHashMap<String, Switch>()

    /** The switch called [name], made on first use (a sender's folder gets a switch even when it serves nothing). */
    fun switch(name: String): Switch = switches.getOrPut(name) { Switch(service, name) }

    fun stats(): List<RouteStats> = switches.values.flatMap { sw ->
        sw.endpoints.map { (name, served) -> RouteStats("$service/${sw.name}/$name", served.received.get(), served.failed.get(), served.lost.get()) }
    }

    fun levels(): List<LevelStats> = listOf(counters.stats()) + switches.values.map { it.counters.stats() }
}
