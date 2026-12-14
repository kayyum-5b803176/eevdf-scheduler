package com.eevdf.kernel.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** What one endpoint has seen: packets that reached it and how many of them did not end well. */
data class RouteStats(val address: String, val received: Long, val failed: Long)

/** An endpoint a service has registered, with its own counters. */
internal class Served(val handler: EndpointHandler<Any?, Any?>) {
    val received = AtomicLong()
    val failed = AtomicLong()
}

/** A folder's switch inside a service: its endpoints by name. */
internal class Switch(val name: String) {
    val endpoints = ConcurrentHashMap<String, Served>()
}

/** A capability's router: its switches by name. The [CoreRouter] holds one per service. */
internal class Router(val service: String) {
    val switches = ConcurrentHashMap<String, Switch>()

    fun find(address: Address): Served? = switches[address.switch]?.endpoints?.get(address.endpoint)

    fun stats(): List<RouteStats> = switches.values.flatMap { sw ->
        sw.endpoints.map { (name, served) -> RouteStats("$service/${sw.name}/$name", served.received.get(), served.failed.get()) }
    }
}
