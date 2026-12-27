package com.eevdf.capabilities.multidevicesync

import java.io.InputStream
import java.io.OutputStream

/** The bytes to and from one other device. [close] may be called from any thread. */
class DeviceChannel(val input: InputStream, val output: OutputStream, private val onClose: () -> Unit) {
    fun close() = onClose()
}

/**
 * What the sync wants from whoever makes connections (7.80.0): connection number `id`, once, as a pair of streams; null when it is gone.
 * The composition layer answers it with the `bluetooth` capability; neither names the other.
 */
fun interface DeviceChannels {
    fun open(id: Long): DeviceChannel?
}
