package com.eevdf.kernel.network

/**
 * The one list of what a bus v2 message can do (7.77.2). A message is named `owner.thing.action`, or `owner.action` when the thing would repeat
 * the owner (`sync.start`), so its endpoint is written `thing.action` or `action`, and [word] is always its last part. All rules: `docs/manual/NAMES.md`. `scripts/check_architecture.sh` and
 * ActionTest fail for any other word. **A new action is added only when the owner of the app has approved it**; first look for the
 * one below that already means it.
 */
enum class Action {
    // Data
    /** Make something new. */
    CREATE,
    /** Give it, change nothing. */
    READ,
    /** Save a new value over the old one. */
    WRITE,
    /** Remove it. */
    DELETE,
    /** Put values from another device or a backup in use. */
    APPLY,

    // GateQuestion
    /** Answer yes or no, change nothing. */
    CHECK,
    /** Give your reason for a decision that many features make together; the gate joins them (7.98.28). */
    GIVE,
    /** Work out a number from many things, change nothing (7.98.2). */
    COUNT,

    // Something that runs now
    START,
    PAUSE,
    STOP,

    // Something that comes later
    /** Set it, or work out again when it comes. */
    PLAN,
    /** Remove it before it comes; a notification also while it shows. */
    CANCEL,

    // On the screen: a card, a notice, a page
    SHOW,
    HIDE,
    /** Give Android a notification to show, or replace the one with the same id (7.94.0); its opposite is [CANCEL]. */
    POST,

    // Other
    /** Choose a task. */
    SELECT,
    /** Answer when it is finished. */
    WAIT,

    /** Not an order but a report: it happened, look again if it matters to you. The only word for reports. */
    CHANGED;

    val word: String get() = name.lowercase()

    companion object {
        private val NAME = Regex("(?:([a-z]+(?:-[a-z]+)*)\\.)?([a-z]+)")

        /** Is [endpoint] a `thing.action`, or only an action when the thing would repeat the owner (7.93.0), with an action of this list? A report always has its thing. */
        fun names(endpoint: String): Boolean {
            val (thing, word) = NAME.matchEntire(endpoint)?.destructured ?: return false
            return values().any { it.word == word } && (thing.isNotEmpty() || word != CHANGED.word)
        }
    }
}

/**
 * Where a packet goes (7.39.0): a service (a capability's folder, its router, whose file is `manifest.kt`), an optional switch (a real
 * sub-folder of that capability, whose file is `<switch>-switch.kt`) and an endpoint (one named thing that service does). The two-part
 * form is for a destination in the capability's own top folder, which has no switch. The sender writes only this address; the hops in
 * between are the network's job, and a stopped packet is reported by the real files it reached.
 */
data class Address(val service: String, val switch: String, val endpoint: String) {
    constructor(service: String, endpoint: String) : this(service, "", endpoint)

    /** A name, so dots only and no folder (7.93.0); a `/` is for files. */
    override fun toString() = "$service.$endpoint"
}

/**
 * A sender (7.39.0): the source file ([name], for example `alarm-sync.kt`) of a capability. A file in a real sub-folder names that
 * folder as its [switch] and its packets leave by that folder's switch file first; a file in the capability's top folder has none and
 * leaves straight by the capability's router. Either way the file only says where it is; where the packet goes is the address.
 */
data class Node(val service: String, val switch: String, val name: String) {
    constructor(service: String, name: String) : this(service, "", name)

    override fun toString() = if (switch.isEmpty()) "$service/$name" else "$service/$switch/$name"
}

/** Where a packet stands at one hop. [ENTERED] on the last hop means it went in and never came out: lost there. */
enum class HopState { ENTERED, PASSED, STOPPED, FAILED }

/**
 * One hop a packet reached. [atMicros] is how long after the packet was sent it arrived here and [leftMicros] when it left or ended here
 * (-1 while it is still held), both in microseconds because a hop is reached in far less than a millisecond (7.49.0); [kind] is what the hop is:
 * `NODE` (the endpoint's file), `SWITCH`, `ROUTER` (a capability's manifest) or `CORE`.
 */
class Hop(
    val name: String, @Volatile var state: HopState = HopState.ENTERED, val isEndpoint: Boolean = false,
    val atMicros: Long = 0, @Volatile var leftMicros: Long = -1,
) {
    val kind: String
        get() = when {
            isEndpoint -> "NODE"
            name == "core" -> "CORE"
            name.endsWith("manifest.kt") -> "ROUTER"
            else -> "SWITCH"
        }
}

/**
 * Every hop one packet reached, in order, with how it left each (7.34.0). Each hop notes "entered" when the packet arrives and
 * "passed" when it hands it on; a hop that refuses it is [HopState.STOPPED], an endpoint that throws is [HopState.FAILED], and a hop
 * the packet entered but never left is where it was lost ([lostAt]) — for example an endpoint that never answered.
 */
class Trace(val packetId: Long, private val began: Long = System.nanoTime()) {
    private val steps = java.util.concurrent.CopyOnWriteArrayList<Hop>()
    val hops: List<Hop> get() = steps

    /** The packet arrives at [name]; the hop before it, if it was still holding the packet, has handed it on. */
    internal fun enter(name: String, endpoint: Boolean = false) {
        val now = micros()
        steps.lastOrNull()?.takeIf { it.state == HopState.ENTERED }?.let { it.state = HopState.PASSED; it.leftMicros = now }
        steps.add(Hop(name, isEndpoint = endpoint, atMicros = now))
    }

    /** A copy of the hops so far, for one receiver of a group send: they share the sender's first hops and then go their own ways. */
    internal fun fork(): Trace = Trace(packetId, began).also { copy -> steps.forEach { copy.steps.add(Hop(it.name, it.state, it.isEndpoint, it.atMicros, it.leftMicros)) } }

    internal fun passed() = mark(HopState.PASSED)
    internal fun stopped() = mark(HopState.STOPPED)
    internal fun failed() = mark(HopState.FAILED)

    private fun mark(state: HopState) { steps.lastOrNull()?.let { it.state = state; it.leftMicros = micros() } }

    private fun micros() = (System.nanoTime() - began) / 1_000

    /** The hop the packet entered and never left, or null when every hop either passed it on or ended it on purpose. */
    val lostAt: String? get() = steps.lastOrNull()?.takeIf { it.state == HopState.ENTERED }?.name

    /** The hop that refused or failed the packet, or null. */
    val stoppedAt: Hop? get() = steps.lastOrNull()?.takeIf { it.state == HopState.STOPPED || it.state == HopState.FAILED }

    /** Text for the bus log: one line per hop, `✓` passed, `✗` stopped or failed, `●` lost. */
    fun render(): String {
        if (steps.isNotEmpty() && steps.all { it.state == HopState.PASSED }) return "packet #$packetId  all ${steps.size} hops passed"
        return "packet #$packetId\n" + steps.joinToString("\n") { hop ->
            when (hop.state) {
                HopState.PASSED -> "  ✓ ${hop.name}"
                HopState.STOPPED -> "  ✗ ${hop.name}  STOPPED"
                HopState.FAILED -> "  ✗ ${hop.name}  FAILED"
                HopState.ENTERED -> "  ● ${hop.name}  LOST"
            }
        }
    }

    companion object {
        /** The trace of a reply that was never sent through the network (none). */
        val NONE = Trace(-1)
    }
}

/**
 * What a [Port.call] got back. Every way a call can end is a distinct value, so a caller never has to guess from a null, and every
 * reply carries the [trace] of the hops the packet went through (empty only for a reply built by hand).
 */
sealed class Reply<out T> {
    /** The hops this packet reached and where it ended; set by the network, never part of the reply's equality. */
    var trace: Trace = Trace.NONE
        internal set

    /** The endpoint answered with [value]. */
    data class Ok<out T>(val value: T) : Reply<T>()

    /** Nothing is registered at the address; [at] is the hop that found out (for example `core` or `switch:task-storage/call-switch`). */
    data class NoRoute(val at: String) : Reply<Nothing>()

    /** A hop refused the packet: [by] is the switch or router whose rule it broke (the manifest does not declare the address). */
    data class Denied(val by: String) : Reply<Nothing>()

    /** The destination router found its service quarantined by the supervisor; [at] names that router. */
    data class Unavailable(val at: String) : Reply<Nothing>()

    /** The endpoint did not answer within [afterMillis]; the trace's [Trace.lostAt] says where the packet was last seen. */
    data class TimedOut(val afterMillis: Long) : Reply<Nothing>()

    /** The endpoint threw; [reason] is its message. */
    data class Failed(val reason: String) : Reply<Nothing>()

    /**
     * The destination service is at its limit (7.44.0): its [ResourceProfile] allows only so many packets at once and so many
     * waiting, and this one did not fit (or waited its whole time). [at] names the router that refused it. The endpoint never saw
     * the packet and the service is not blamed (no quarantine), so the sender can retry later, skip, or use its cached value.
     */
    data class Busy(val at: String) : Reply<Nothing>()

    /**
     * The service is there but does not know this request (7.45.0): nothing is served at the address's endpoint name. The packet is
     * dropped at [at] and the log says what was asked and what that service does answer. Nothing in the service is touched, so a
     * sender that has started asking something new gets this until the receiver learns it, and the sender uses its own fallback.
     */
    data class Unrecognized(val at: String) : Reply<Nothing>()

    /**
     * The endpoint knows the request but the packet's [Fields] do not fit it (7.45.0): [field] is missing or has the wrong type, and
     * [reason] says which. The sender's mistake, not the endpoint's: the service is not blamed and its failure count does not rise.
     */
    data class Malformed(val field: String, val reason: String) : Reply<Nothing>()

    /**
     * The packet is written in a bus version the receiving side does not speak (7.57.0). [speaks] lists the versions the receiver does
     * speak, so a sender that speaks one of them can send again in it. Nothing was delivered and nothing is blamed: no quarantine.
     */
    data class Incompatible(val speaks: List<Int>) : Reply<Nothing>()

    /** The answer, or null for every other ending. */
    fun orNull(): T? = (this as? Ok<T>)?.value
}

/**
 * A flat packet payload (7.45.0): named values, each a text, a whole number, a decimal or a yes/no, and nothing else, so a packet
 * carries no class that both ends must share. The receiver reads the fields it knows and ignores the rest; the ones it never read
 * are listed in the log ([unread]). A field that is missing or of the wrong type is a [MalformedPacket], which the network turns
 * into `Reply.Malformed` and does not count as a failure of the receiving service.
 */
class Fields private constructor(private val values: Map<String, Any>, val schema: Int = 1) {
    private val read = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** The same fields written as layout number [number] (7.58.0): the sender bumps it when it changes what a payload holds. Starts at 1. */
    fun withSchema(number: Int): Fields {
        require(number in 1..0xFFFF) { "schema $number does not fit in two bytes" }
        return Fields(values, number)
    }

    /** The values as they are, for the codec. */
    internal val raw: Map<String, Any> get() = values

    /** Every field name the sender put in. */
    val names: Set<String> get() = values.keys

    /** The names nobody has read yet (after the handler ran: what the receiver ignored). */
    fun unread(): Set<String> = values.keys.filter { it !in read && !it.startsWith(MULTICAST_PREFIX) }.toSet()

    /** The same fields with the multicast's own added (7.67.0): this send's [sequence], how many copies this member [missed] before it, and who sent it. */
    internal fun withMulticast(sequence: Long, missed: Long, sender: String = ""): Fields =
        Fields(values + (SEQUENCE_FIELD to sequence) + (MISSED_FIELD to missed) + (SENDER_FIELD to sender), schema)

    /** The capability that sent the multicast this copy came from (7.91.0), for reports that several may send; empty when it did not come by multicast. */
    val sender: String get() = values[SENDER_FIELD] as? String ?: ""

    /** The number of the multicast this copy came from, counted per publisher and group; null when it did not come by multicast. */
    val sequence: Long? get() = (values[SEQUENCE_FIELD] as? Number)?.toLong()

    /** How many copies of this group this member missed just before this one (failed, suspended or lost); 0 when none or not a multicast. */
    val missedCopies: Long get() = (values[MISSED_FIELD] as? Number)?.toLong() ?: 0L

    fun string(name: String): String = need(name, "text") { it as? String }
    fun long(name: String): Long = need(name, "a whole number") { (it as? Number)?.takeIf { n -> n !is Double && n !is Float }?.toLong() }
    fun double(name: String): Double = need(name, "a number") { (it as? Number)?.toDouble() }
    fun boolean(name: String): Boolean = need(name, "yes or no") { it as? Boolean }

    /** The field, or [fallback] when the sender left it out; a field that is there with the wrong type is still malformed. */
    fun stringOr(name: String, fallback: String): String = if (name in values) string(name) else fallback
    fun longOr(name: String, fallback: Long): Long = if (name in values) long(name) else fallback
    fun booleanOr(name: String, fallback: Boolean): Boolean = if (name in values) boolean(name) else fallback

    private fun <T : Any> need(name: String, what: String, pick: (Any) -> T?): T {
        read.add(name)
        val value = values[name] ?: throw MalformedPacket(name, "field '$name' is missing")
        return pick(value) ?: throw MalformedPacket(name, "field '$name' should be $what, not ${value::class.java.simpleName}")
    }

    override fun toString() = values.entries.joinToString(", ", "{", "}") { "${it.key}=${it.value}" }

    companion object {
        val EMPTY = Fields(emptyMap())
        private const val MULTICAST_PREFIX = "multicast."
        private const val SEQUENCE_FIELD = "multicast.seq"
        private const val MISSED_FIELD = "multicast.missed"
        private const val SENDER_FIELD = "multicast.sender"

        /** Builds a payload; a value that is not a text, number or yes/no is refused at once, so a sender cannot smuggle an object in. */
        fun of(vararg pairs: Pair<String, Any>): Fields {
            for ((name, value) in pairs) {
                require(value is String || value is Number || value is Boolean) { "field '$name' must be text, a number or yes/no, not ${value::class.java.simpleName}" }
            }
            return Fields(pairs.toMap())
        }
    }
}

/** Thrown by [Fields] when a field is missing or of the wrong type; the network answers `Reply.Malformed`. */
class MalformedPacket(val field: String, reason: String) : RuntimeException(reason)

/** What a service runs when a packet reaches one of its endpoints. */
fun interface EndpointHandler<Req, Res> {
    suspend fun handle(request: Req): Res
}

/**
 * What [Port.post] hands back at once (7.35.0): the packet's live [trace] and, when the sender wants it, the final reply. The sender
 * can look at [accepted] (the core took it) and [delivered] (it reached the endpoint) without waiting, or [await] the ending.
 */
class Receipt<Res> internal constructor(val trace: Trace, private val result: kotlinx.coroutines.Deferred<Reply<Res>>) {
    /** The packet got out of the sender: it reached the core, or (inside one capability) the endpoint. */
    val accepted: Boolean get() = trace.hops.any { it.name == "core" || it.isEndpoint }

    /** The packet reached the endpoint (it was handed to the service's code). */
    val delivered: Boolean get() = trace.hops.any { it.isEndpoint }

    /** The packet has ended, one way or another. */
    val done: Boolean get() = result.isCompleted

    /** Waits for the ending and returns it, with its trace. */
    suspend fun await(): Reply<Res> = result.await()
}

/** What one member of a group did with a group send: [reply] is `Ok` when it handled it, otherwise how and where it did not (see its trace). */
class Delivery(val member: Address, val reply: Reply<Unit>)

/**
 * The result of one group send ([Port.broadcast]): every member's own [Delivery], so one failed receiver can never hide behind the
 * ones that worked. [refused] is set when the sender's own switch or router stopped the packet, so nobody was tried.
 */
class Broadcast(val group: Address, val packetId: Long, val refused: Reply<Nothing>?, val deliveries: List<Delivery>) {
    /** Members that handled it. */
    val handled: List<Delivery> get() = deliveries.filter { it.reply is Reply.Ok }

    /** Members that did not: refused, no route, unavailable, failed, or lost (see each reply's trace). */
    val missed: List<Delivery> get() = deliveries.filter { it.reply !is Reply.Ok }

    /** Every member handled it, and the sender was not refused. (A group with no members trivially counts.) */
    val allHandled: Boolean get() = refused == null && missed.isEmpty()
}

/**
 * The bus version this build speaks (7.57.0). Bus v1 is the event bus and bus v2 is the packet network, so the packet network is 2.
 * The number changes only when the [Envelope] or the [PacketHeader] changes in a way an old reader cannot parse, never on an app release.
 */
const val BUS_VERSION = 2

/** How many hops a packet is allowed. A packet today goes through at most seven; the limit is carried now and enforced later. */
const val DEFAULT_HOPS_ALLOWED = 16

/**
 * What every packet carries in front of its payload (7.57.0).
 *
 *  • [version]: the bus version the sender wrote the packet in.
 *  • [packetId]: the id of this packet, the same number the log shows as `#41`.
 *  • [replyTo]: the id of the packet this one answers; 0 for a packet that starts a conversation.
 *  • [hopsAllowed]: the most hops the packet may travel.
 *  • [deadlineMillis]: how long the sender allows, counted from the send.
 *
 * Only [version] is acted on today (a receiver that does not speak it answers [Reply.Incompatible]). The rest is carried and shown in
 * the log so the later phases (dedupe, deadlines, hop limit) have a place to read them from.
 */
data class PacketHeader(
    val version: Int,
    val packetId: Long,
    val replyTo: Long = 0,
    val hopsAllowed: Int = DEFAULT_HOPS_ALLOWED,
    val deadlineMillis: Long,
    /** The layout of the payload (7.58.0), not the bus version: the sender bumps it when it changes the fields. Starts at 1. */
    val schema: Int = 1,
    /** The sender's idempotency key (7.62.0), empty for none: a call that repeats it is answered from the endpoint's memory, not run again. */
    val key: String = "",
)

/**
 * The fixed front of every packet in every bus version, four bytes: the marker `E`, `V`, then the bus version as two bytes. It never
 * changes. A receiver reads only this first, so an app that speaks another version can still see "this is a bus packet, version N" and
 * answer [Reply.Incompatible] without understanding anything else in it.
 */
object Envelope {
    const val SIZE = 4
    private const val MARK_1 = 'E'.code.toByte()
    private const val MARK_2 = 'V'.code.toByte()

    fun write(version: Int): ByteArray {
        require(version in 1..0xFFFF) { "bus version $version does not fit in two bytes" }
        return byteArrayOf(MARK_1, MARK_2, (version shr 8).toByte(), version.toByte())
    }

    /** The bus version in [bytes], or null when they do not start with an envelope (too short, or not a bus packet). */
    fun readVersion(bytes: ByteArray): Int? {
        if (bytes.size < SIZE || bytes[0] != MARK_1 || bytes[1] != MARK_2) return null
        val version = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        return version.takeIf { it > 0 }
    }
}

/** The most a packet may weigh as bytes (7.58.0): below Binder's roughly 1 MB limit. Bigger data is handed over as a file, not inside a packet. */
const val MAX_PACKET_BYTES = 512 * 1024

/** What [PayloadCodec.decode] made of some bytes. */
sealed class Decoded {
    class Packet(val header: PacketHeader, val fields: Fields) : Decoded()

    /** A bus packet in a version this side does not speak; [version] is read from the [Envelope] and nothing else was read. */
    class Incompatible(val version: Int) : Decoded()

    /** Not a packet this side can read: [reason] says why (not a bus packet, cut off, a type it does not know, too big). */
    class Invalid(val reason: String) : Decoded()
}

/**
 * A packet as bytes and back (7.58.0): the [Envelope], then the header, then the fields, so a packet can leave the process (a Binder
 * call to another app). Numbers are big-endian. A text is a length and its UTF-8 bytes; a field is its name, one type byte
 * (1 text, 2 whole number, 3 decimal, 4 yes/no) and its value. A reader never throws for bad bytes: it answers [Decoded.Invalid].
 */
object PayloadCodec {
    private const val TEXT: Int = 1
    private const val WHOLE: Int = 2
    private const val DECIMAL: Int = 3
    private const val YES_NO: Int = 4

    fun encode(header: PacketHeader, fields: Fields): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        val out = java.io.DataOutputStream(bytes)
        out.write(Envelope.write(header.version))
        out.writeShort(header.schema)
        out.writeLong(header.packetId)
        out.writeLong(header.replyTo)
        out.writeShort(header.hopsAllowed)
        out.writeLong(header.deadlineMillis)
        text(out, header.key)
        out.writeShort(fields.raw.size)
        for ((name, value) in fields.raw) {
            text(out, name)
            when {
                value is String -> { out.writeByte(TEXT); text(out, value) }
                value is Boolean -> { out.writeByte(YES_NO); out.writeBoolean(value) }
                value is Double || value is Float -> { out.writeByte(DECIMAL); out.writeDouble((value as Number).toDouble()) }
                else -> { out.writeByte(WHOLE); out.writeLong((value as Number).toLong()) }
            }
        }
        require(bytes.size() <= MAX_PACKET_BYTES) { "a packet may weigh at most $MAX_PACKET_BYTES bytes, this one ${bytes.size()}" }
        return bytes.toByteArray()
    }

    /** The packet in [bytes]; [speaks] are the bus versions this side reads. */
    fun decode(bytes: ByteArray, speaks: Set<Int> = setOf(BUS_VERSION)): Decoded {
        if (bytes.size > MAX_PACKET_BYTES) return Decoded.Invalid("packet is ${bytes.size} bytes, the most allowed is $MAX_PACKET_BYTES")
        val version = Envelope.readVersion(bytes) ?: return Decoded.Invalid("not a bus packet")
        if (version !in speaks) return Decoded.Incompatible(version)
        return try {
            val input = java.io.DataInputStream(java.io.ByteArrayInputStream(bytes, Envelope.SIZE, bytes.size - Envelope.SIZE))
            val schema = input.readUnsignedShort()
            val header = PacketHeader(
                version = version, schema = schema.coerceAtLeast(1), packetId = input.readLong(), replyTo = input.readLong(),
                hopsAllowed = input.readUnsignedShort(), deadlineMillis = input.readLong(), key = readText(input),
            )
            val count = input.readUnsignedShort()
            val pairs = ArrayList<Pair<String, Any>>(count)
            repeat(count) {
                val name = readText(input)
                val value: Any = when (val tag = input.readUnsignedByte()) {
                    TEXT -> readText(input)
                    WHOLE -> input.readLong()
                    DECIMAL -> input.readDouble()
                    YES_NO -> input.readBoolean()
                    else -> return Decoded.Invalid("field '$name' has a type ($tag) this side does not know")
                }
                pairs += name to value
            }
            if (input.available() > 0) return Decoded.Invalid("${input.available()} unexpected bytes after the last field")
            Decoded.Packet(header, Fields.of(*pairs.toTypedArray()).withSchema(header.schema))
        } catch (e: java.io.IOException) {
            Decoded.Invalid("the packet is cut off")
        }
    }

    private fun text(out: java.io.DataOutputStream, value: String) {
        val utf8 = value.toByteArray(Charsets.UTF_8)
        out.writeInt(utf8.size)
        out.write(utf8)
    }

    private fun readText(input: java.io.DataInputStream): String {
        val length = input.readInt()
        if (length < 0 || length > input.available()) throw java.io.IOException("text length $length")
        val utf8 = ByteArray(length)
        input.readFully(utf8)
        return String(utf8, Charsets.UTF_8)
    }
}

/**
 * Whether a call to an endpoint may be sent again (7.64.0), declared by the endpoint that knows what repeating it does.
 *  • [SAFE]: doing it twice is the same as once, so a retry may simply run again.
 *  • [ONCE]: doing it twice is harmful, so a retry must carry the call's idempotency key and a repeat is answered from memory.
 *  • [NEVER]: no retry. This is the default, so an endpoint that says nothing is never retried.
 */
enum class Repeat { SAFE, ONCE, NEVER }

/** How a call asks to be sent again: up to [times] more attempts, waiting [delayMillis] times the attempt number between them (1 to 5 times). */
data class Retry(val times: Int = 2, val delayMillis: Long = 200) {
    init { require(times in 1..5) { "a call may be retried 1 to 5 times, not $times" } }
}

/**
 * Where a multicast goes (7.65.0): one name that many endpoints can join, `thing.action` like every message (7.83.1). It is its own type, not an [Address], so a
 * unicast call to it, or a multicast to an endpoint, does not compile. The sender never learns who the members are.
 */
data class Multicast(val domain: String, val name: String) {
    override fun toString() = "$domain.$name"
}

/** The multicast addresses the app uses (7.68.0), in one place so a publisher and its subscribers, which never see each other, agree on the name. */
object Multicasts {
    /** The timer started, paused or moved to another task. Fields: `running` (yes/no) and `task` (the current task's id, empty when none). A hint: the truth is `timer.read`. */
    val TIMER_RUNNING_CHANGED = Multicast("timer", "changed")

    /** A setting that is synced changed on this device (7.77.1). No fields: a hint, the truth is the `setting` table, which has the change already (7.81.0). */
    val SETTINGS_CHANGED = Multicast("settings", "changed")

    /** A wake was set, changed, answered or cleared on this device (7.78.0). Field `person`: a person did it, not the clock. A hint: the truth is the wake table. */
    val WAKE_CHANGED = Multicast("wake", "changed")

    /**
     * Tasks were saved on this device (7.78.6; it was the bus v1 topic `task.saved`). Fields: `count`, how many, and `task`, the id when it is one
     * (empty otherwise). One change that saves many tasks is one message. A hint: the truth is the task table.
     */
    val TASK_CHANGED = Multicast("task", "changed")

    /** A feature that hides tasks has other reasons than before, for example its setting was changed (7.98.28). Look again who is hidden. */
    val HIDDEN_CHANGED = Multicast("hidden", "changed")

    /**
     * The radio of a capability went on or off, or it stopped listening by itself (7.80.0). [Fields.sender] says whose. Fields: `available`, `permitted`,
     * `on`, `listening`, as its `radio.read` answers.
     */
    val RADIO_CHANGED = Multicast("radio", "changed")

    /**
     * A device connected to this one (7.80.0), or another user of this phone (from `adb`, 7.86.0; its address is the user number).
     * [Fields.sender] says who holds the connection. Fields: `id`, the number to open it by ([ConnectionSource]), `address`, and `service`, the id both
     * sides use, so two uses never meet.
     */
    val CONNECTION_CHANGED = Multicast("connection", "changed")

    /** How the sync is doing (7.80.2; it was `sync.status-changed`). Fields: `phase`, `message`, `waiting`. The truth is `sync.status.read`. */
    val SYNC_STATUS_CHANGED = Multicast("sync-status", "changed")

    /** Rows from another device or a restored backup were merged into the live database (7.80.2; it was `sync.remote-applied`). Fields: `source`, `changes`, `tables`. */
    val MERGED_DATA_CHANGED = Multicast("merged-data", "changed")

    /** A step of the sync worth seeing in the bus log (7.80.2; it was four topics). Fields: `what` (written, exchanged, failed, note) and `text`. Nobody has to listen. */
    val SYNC_NEWS_CHANGED = Multicast("sync-news", "changed")

    /** The app came on the screen or left it (7.80.4; it was `app.foreground-changed`). Field: `on`. Remember the last one; before the first report it is no. */
    val SCREEN_CHANGED = Multicast("screen", "changed")

    /**
     * What became of a claim on the foreground service (7.80.4; it was `foreground-service.refused`). Fields: `owner` and `state`, which is
     * `refused`: Android would not run the service, and the claim is dropped. The owner decides what to tell the user.
     */
    val SERVICE_CLAIM_CHANGED = Multicast("service-claim", "changed")

    /**
     * The timer alarm began to ring or was stopped (7.80.6; it was `alarm.ringing` and `alarm.stopped`). Fields: `state` (ringing, stopped),
     * `task`, and for a ringing one `type` and `silent`. One report for both, so its number says which came last: a listener that hears
     * them the wrong way round ignores the older one ([SequenceWatch]) and never starts a sound that was already stopped.
     */
    val ALARM_CHANGED = Multicast("alarm", "changed")
}

/** What one member did with its copy of a multicast: [reply] is `Ok` when it handled it, otherwise how and where it did not (see its trace). */
class MemberDelivery(val member: Address, val reply: Reply<Unit>, val atMicros: Long)

/**
 * What [Port.multicast] hands back at once (7.65.0): the packet's id, how many copies were made ([members]) and, when the sender was not
 * allowed to send it, the [refused] reply (nobody was tried). The copies go on in the background and never hold the sender; [await] waits
 * for all of them and returns each member's own result.
 */
class MulticastReceipt internal constructor(
    val packetId: Long, val members: Int, val refused: Reply<Nothing>?, val sequence: Long,
    private val result: kotlinx.coroutines.Deferred<List<MemberDelivery>>,
) {
    /** Every copy has ended. */
    val done: Boolean get() = result.isCompleted

    suspend fun await(): List<MemberDelivery> = result.await()
}

/** The numbers that keep a multicast group healthy (7.66.0); one place, so the rules are easy to read and to test. */
object MulticastRules {
    /** A member is asked to report again this often. */
    const val ROUND_MILLIS = 30_000L
    /** A member that missed this many rounds in a row is dropped from its group. */
    const val MISSED_ROUNDS = 3
    /** A member whose copies failed this many times in a row is skipped until it reports again. */
    const val SUSPEND_AFTER = 3
    /** The most members one group takes; the next to join is told no instead of crowding the others. */
    const val MAX_MEMBERS = 32
    /** The most sends of one group still being delivered at the same time; the next is refused as Busy. */
    const val MAX_SENDS_IN_FLIGHT = 64
}

/**
 * The members of the multicast groups (7.65.0, soft state 7.66.0). Membership is a lease: a member stays only while it reports, as IGMP
 * hosts do. A member whose copies keep failing is [suspended] (skipped, group-only) until it reports again. All state is here, in memory.
 */
internal class MulticastGroups {
    class Seat(val address: Address) {
        @Volatile var failures = 0
        @Volatile var suspended = false
        @Volatile var reported = true
        @Volatile var missedRounds = 0
        /** The last multicast number this member received, for each publisher (7.67.0). */
        val lastSequence = java.util.concurrent.ConcurrentHashMap<String, Long>()
    }

    private val sequences = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    /** The next number for [publisher]'s sends to [group]: 1, 2, 3 … A refused send does not use one. */
    fun nextSequence(publisher: String, group: Multicast): Long =
        sequences.getOrPut("$publisher|$group") { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()

    /** How many numbers [seat] skipped before [sequence] from [publisher]; 0 for a first copy (a late joiner missed nothing it asked for). */
    fun missedBefore(seat: Seat, publisher: String, sequence: Long): Long = seat.lastSequence[publisher]?.let { (sequence - it - 1).coerceAtLeast(0) } ?: 0L

    /** [seat] received [sequence] from [publisher]. */
    fun received(seat: Seat, publisher: String, sequence: Long) { seat.lastSequence.merge(publisher, sequence) { old, new -> maxOf(old, new) } }

    private val seats = java.util.concurrent.ConcurrentHashMap<Multicast, java.util.concurrent.CopyOnWriteArrayList<Seat>>()
    private val inFlight = java.util.concurrent.ConcurrentHashMap<Multicast, java.util.concurrent.atomic.AtomicInteger>()

    /** True when [member] is in [group] after this: already there, or added. False when the group is full. */
    fun join(group: Multicast, member: Address): Boolean {
        val list = seats.getOrPut(group) { java.util.concurrent.CopyOnWriteArrayList() }
        synchronized(list) {
            list.firstOrNull { it.address == member }?.let { report(it); return true }
            if (list.size >= MulticastRules.MAX_MEMBERS) return false
            list.add(Seat(member))
            return true
        }
    }

    fun leave(group: Multicast, member: Address) { seats[group]?.removeAll { it.address == member } }

    fun leaveAll(service: String) { seats.values.forEach { list -> list.removeAll { it.address.service == service } } }

    fun members(group: Multicast): List<Seat> = seats[group]?.toList().orEmpty()

    /** [member] says it is still there: its lease is renewed and a suspension ends. */
    fun report(group: Multicast, member: Address) { seats[group]?.firstOrNull { it.address == member }?.let { report(it) } }

    private fun report(seat: Seat) { seat.reported = true; seat.missedRounds = 0; seat.failures = 0; seat.suspended = false }

    /** What a copy did: success clears the count, a failure counts, and the third in a row suspends the member. */
    fun ended(seat: Seat, ok: Boolean) {
        if (ok) { seat.failures = 0; seat.reported = true; return }
        seat.failures += 1
        if (seat.failures >= MulticastRules.SUSPEND_AFTER) seat.suspended = true
    }

    /** One round of asking: a member that did not report since the last round misses it; the third miss in a row drops it. */
    fun round() {
        for (list in seats.values) for (seat in list.toList()) {
            if (seat.reported) { seat.reported = false; seat.missedRounds = 0 }
            else if (++seat.missedRounds >= MulticastRules.MISSED_ROUNDS) list.remove(seat)
        }
    }

    /** Takes one place for a send of [group]; false when too many are still being delivered. */
    fun enter(group: Multicast): Boolean {
        val n = inFlight.getOrPut(group) { java.util.concurrent.atomic.AtomicInteger() }
        if (n.incrementAndGet() > MulticastRules.MAX_SENDS_IN_FLIGHT) { n.decrementAndGet(); return false }
        return true
    }

    fun exit(group: Multicast) { inFlight[group]?.decrementAndGet() }
}

/**
 * The receiving side of sequence numbers (7.67.0), for a member that wants to notice a gap itself, as TCP's receiver does. Keep one per
 * group and publisher. A multicast is a hint and unicast is the truth: on a gap, [accept] says how many were skipped and the member
 * asks the owner for the real state with an ordinary unicast call, then carries on.
 */
class SequenceWatch {
    private var last: Long? = null

    /** What a copy turned out to be: [stale] when it is old or a repeat (ignore it), [missed] copies skipped before it (0 when none). */
    class Verdict(val stale: Boolean, val missed: Long) { val gap: Boolean get() = missed > 0 }

    @Synchronized
    fun accept(fields: Fields): Verdict {
        val n = fields.sequence ?: return Verdict(stale = false, missed = 0)
        val before = last
        if (before != null && n <= before) return Verdict(stale = true, missed = 0)
        last = n
        return Verdict(stale = false, missed = if (before == null) 0 else n - before - 1)
    }
}
