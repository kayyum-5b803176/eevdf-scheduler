package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.AlarmDelayStartRequest
import com.eevdf.kernel.eventbus.AlarmTimerExpireRequest
import com.eevdf.kernel.eventbus.AlarmTimerStartRequest
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationAction
import com.eevdf.kernel.eventbus.NotificationActivityTarget
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import com.eevdf.kernel.eventbus.ServiceLaunch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The foreground claim as flat fields and back (7.59.0). */
class PayloadFieldsTest {

    private val plain = ForegroundServiceRequest(
        ownerId = "file-manager.job", type = ForegroundServiceType.DATA_SYNC,
        content = NotificationContent(id = 12, channelId = "files", channelName = "File operations", importance = NotificationImportance.LOW,
            title = "Copying", text = "40%", icon = NotificationIconKind.SYNC, silent = true),
    )

    private val full = ForegroundServiceRequest(
        ownerId = "task-wake.alert", type = ForegroundServiceType.SPECIAL_USE,
        content = NotificationContent(
            id = 3101, channelId = "wake", channelName = "Wake", importance = NotificationImportance.HIGH, title = "Class ended ☕", text = "Yield?",
            icon = NotificationIconKind.ALARM, ongoing = false, autoCancel = true, opensApp = true, silent = false, showBadge = true,
            chronometerEpochMs = 1_700_000_000_000L, chronometerCountDown = true, alarmCategory = true, publicOnLockScreen = true,
            channelDescription = "Wake alerts", channelAudible = true,
            action = NotificationAction("Yield", "com.eevdf.Receiver", "ACT_YIELD", 7),
            fullScreen = NotificationActivityTarget("com.eevdf.Wake", mapOf("task" to "Tea", "mode" to "alert"), 9),
            atOnce = true,
        ),
        launch = ServiceLaunch("com.eevdf.Worker", "START"),
    )

    @Test
    fun `a plain claim survives the round trip, and so does one with every optional part`() {
        assertEquals(plain, plain.toFields().toForegroundServiceRequest())
        assertEquals(full, full.toFields().toForegroundServiceRequest())
    }

    @Test
    fun `a notification on its own survives the round trip, also as bytes`() {
        for (content in listOf(plain.content, full.content)) {
            assertEquals(content, content.toFields().toNotificationContent())
            val header = PacketHeader(version = BUS_VERSION, packetId = 5, deadlineMillis = 5000, schema = NOTIFICATION_SCHEMA)
            assertEquals(content, (PayloadCodec.decode(PayloadCodec.encode(header, content.toFields())) as Decoded.Packet).fields.toNotificationContent())
        }
        assertEquals("the claim's layout has not moved", "Tea", full.toFields().string("content.fullScreen.extra.task"))
    }

    @Test
    fun `reading a notification leaves no field unread`() {
        val fields = full.content.toFields()
        fields.toNotificationContent()
        assertEquals(emptySet<String>(), fields.unread())
    }

    @Test
    fun `it survives being written as bytes and read back`() {
        for (request in listOf(plain, full)) {
            val header = PacketHeader(version = BUS_VERSION, packetId = 5, deadlineMillis = 5000, schema = FOREGROUND_CLAIM_SCHEMA)
            val decoded = PayloadCodec.decode(PayloadCodec.encode(header, request.toFields())) as Decoded.Packet
            assertEquals(request, decoded.fields.toForegroundServiceRequest())
            assertEquals(FOREGROUND_CLAIM_SCHEMA, decoded.header.schema)
        }
    }

    @Test
    fun `parts that are not set are left out of the fields`() {
        val names = plain.toFields().names
        assertFalse(names.any { it.startsWith("launch.") || it.startsWith("content.action.") || it.startsWith("content.fullScreen.") })
        assertFalse("content.chronometerEpochMs" in names)
        assertNull(plain.toFields().toForegroundServiceRequest().launch)
    }

    @Test
    fun `an older sender that left out the optional yes-no fields gets the typed defaults`() {
        val minimal = Fields.of(
            "ownerId" to "x", "type" to "DATA_SYNC", "content.id" to 1, "content.channelId" to "c", "content.channelName" to "C",
            "content.importance" to "LOW", "content.title" to "T", "content.icon" to "SYNC",
        )
        val request = minimal.toForegroundServiceRequest()
        assertEquals("", request.content.text)
        assertTrue(request.content.ongoing)
        assertFalse(request.content.silent)
    }

    @Test
    fun `a missing required field or an unknown enum name is a malformed packet naming the field`() {
        val noOwner = runCatching { Fields.of("type" to "DATA_SYNC").toForegroundServiceRequest() }.exceptionOrNull() as MalformedPacket
        assertEquals("ownerId", noOwner.field)
        val badType = runCatching { plain.toFields().let { f -> Fields.of(*f.names.map { it to (if (it == "type") "ROCKET" else f.raw.getValue(it)) }.toTypedArray()) }.toForegroundServiceRequest() }.exceptionOrNull() as MalformedPacket
        assertEquals("type", badType.field)
        assertTrue(badType.message.orEmpty(), badType.message.orEmpty().contains("DATA_SYNC"))
    }

    @Test
    fun `the claim goes over the network as flat fields and shows its size in the log`() = kotlinx.coroutines.runBlocking<Unit> {
        val log = com.eevdf.kernel.eventbus.BusLog()
        val net = CoreRouter(com.eevdf.kernel.supervisor.Supervisor(), log)
        val address = Address("foreground-service", "claim-start")
        var got: ForegroundServiceRequest? = null
        net.serve(address, "controller.kt", EndpointHandler<Fields, Boolean> { got = it.toForegroundServiceRequest(); true })
        assertEquals(true, net.port(Node("task-wake", "alert", "alert-wakes.kt")).call<Fields, Boolean>(address, full.toFields()).orNull())
        assertEquals(full, got)
        val packet = log.events.value.first().packet!!
        assertEquals(FOREGROUND_CLAIM_SCHEMA, packet.schema)
        assertTrue(packet.encodedBytes > 200)
    }

    @Test
    fun `the timer-start request round trips, also through bytes, and uses the field names alarm-ringer already knows`() {
        val request = AlarmTimerStartRequest("Tea ☕", remainingSecs = 300, taskType = "ALARM", alarmSecs = 290)
        val fields = request.toFields()
        assertEquals(setOf("task", "remainingSecs", "type", "alarmSecs"), fields.names)
        assertEquals(request, fields.toAlarmTimerStartRequest())
        val header = PacketHeader(version = BUS_VERSION, packetId = 1, deadlineMillis = 5000, schema = ALARM_REQUEST_SCHEMA)
        val back = (PayloadCodec.decode(PayloadCodec.encode(header, fields)) as Decoded.Packet).fields
        assertEquals(request, back.toAlarmTimerStartRequest())
    }

    @Test
    fun `a timer-start request without the optional fields gets the typed defaults, and without the required ones is malformed`() {
        val minimal = Fields.of("task" to "Tea", "remainingSecs" to 120)
        assertEquals(AlarmTimerStartRequest("Tea", 120, "DEFAULT", 120), minimal.toAlarmTimerStartRequest())
        val missing = runCatching { Fields.of("task" to "Tea").toAlarmTimerStartRequest() }.exceptionOrNull() as MalformedPacket
        assertEquals("remainingSecs", missing.field)
    }

    @Test
    fun `the delayed-start request round trips and reports the field it lacks`() {
        val request = AlarmDelayStartRequest("Tea", 45)
        assertEquals(request, request.toFields().toAlarmDelayStartRequest())
        assertEquals(ALARM_REQUEST_SCHEMA, request.toFields().schema)
        val missing = runCatching { Fields.of("task" to "Tea").toAlarmDelayStartRequest() }.exceptionOrNull() as MalformedPacket
        assertEquals("delaySecs", missing.field)
    }

    @Test
    fun `the ring-expire request round trips, also through bytes, and defaults its type`() {
        val request = AlarmTimerExpireRequest("Tea ☕", "ALARM")
        assertEquals(setOf("task", "type"), request.toFields().names)
        assertEquals(request, request.toFields().toAlarmTimerExpireRequest())
        val header = PacketHeader(version = BUS_VERSION, packetId = 2, deadlineMillis = 5000, schema = ALARM_REQUEST_SCHEMA)
        val back = (PayloadCodec.decode(PayloadCodec.encode(header, request.toFields())) as Decoded.Packet).fields
        assertEquals(request, back.toAlarmTimerExpireRequest())
        assertEquals(AlarmTimerExpireRequest("Tea", "DEFAULT"), Fields.of("task" to "Tea").toAlarmTimerExpireRequest())
        val missing = runCatching { Fields.of("type" to "ALARM").toAlarmTimerExpireRequest() }.exceptionOrNull() as MalformedPacket
        assertEquals("task", missing.field)
    }
}
