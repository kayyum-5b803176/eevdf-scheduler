package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.AlarmDelayStartRequest
import com.eevdf.kernel.eventbus.AlarmRingingEvent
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
import com.eevdf.kernel.eventbus.SyncRemoteApplied
import com.eevdf.kernel.eventbus.SyncStatus

/**
 * Typed payloads written as flat [Fields] and read back (7.59.0), so a packet that carries one can be written as bytes ([PayloadCodec]).
 * A nested part gets a dotted name (`content.title`, `content.action.label`, `launch.className`); a part or value that is not set is
 * left out, and the reader uses the default the typed object has. Enums travel by name. One pair of functions per payload, here, so no
 * capability has to know another's layout and a layout is bumped in one place ([FOREGROUND_CLAIM_SCHEMA]).
 */

/** The layout of [ForegroundServiceRequest] as fields; bump when a field is renamed or changes meaning. */
const val FOREGROUND_CLAIM_SCHEMA = 1

fun ForegroundServiceRequest.toFields(): Fields {
    val p = mutableListOf<Pair<String, Any>>("ownerId" to ownerId, "type" to type.name)
    p += content.parts(CONTENT)
    launch?.let { p += listOf("launch.className" to it.className, "launch.action" to it.action) }
    return Fields.of(*p.toTypedArray()).withSchema(FOREGROUND_CLAIM_SCHEMA)
}

/** Reads the claim back. A missing required field or an enum name this side does not know is a [MalformedPacket] (the sender's mistake). */
fun Fields.toForegroundServiceRequest(): ForegroundServiceRequest {
    val ownerId = string("ownerId")
    val type = enumOf<ForegroundServiceType>("type")
    val content = contentAt(CONTENT)
    val launch = if ("launch.className" in names) ServiceLaunch(string("launch.className"), string("launch.action")) else null
    return ForegroundServiceRequest(ownerId = ownerId, type = type, content = content, launch = launch)
}

/** The layout of [NotificationContent] as fields, for `notification.post` (7.94.0); bump when a field is renamed or changes meaning. */
const val NOTIFICATION_SCHEMA = 1

fun NotificationContent.toFields(): Fields = Fields.of(*parts("").toTypedArray()).withSchema(NOTIFICATION_SCHEMA)

fun Fields.toNotificationContent(): NotificationContent = contentAt("")

/** A notification as fields whose names start with [at]: the same layout on its own and inside a claim. */
private fun NotificationContent.parts(at: String): List<Pair<String, Any>> {
    val p = mutableListOf<Pair<String, Any>>(
        "id" to id, "channelId" to channelId, "channelName" to channelName,
        "importance" to importance.name, "title" to title, "text" to text, "icon" to icon.name,
        "ongoing" to ongoing, "autoCancel" to autoCancel, "opensApp" to opensApp, "silent" to silent,
        "showBadge" to showBadge, "chronometerCountDown" to chronometerCountDown, "alarmCategory" to alarmCategory,
        "publicOnLockScreen" to publicOnLockScreen, "channelAudible" to channelAudible, "atOnce" to atOnce,
    )
    chronometerEpochMs?.let { p += "chronometerEpochMs" to it }
    channelDescription?.let { p += "channelDescription" to it }
    action?.let {
        p += listOf("action.label" to it.label, "action.receiverClassName" to it.receiverClassName,
            "action.intentAction" to it.intentAction, "action.requestCode" to it.requestCode)
    }
    fullScreen?.let { target ->
        p += listOf("fullScreen.className" to target.className, "fullScreen.requestCode" to target.requestCode)
        target.stringExtras.forEach { (key, value) -> p += "$EXTRA$key" to value }
    }
    return p.map { (name, value) -> "$at$name" to value }
}

private fun Fields.contentAt(at: String): NotificationContent {
    fun has(name: String) = "$at$name" in names
    val action = if (has("action.label")) NotificationAction(
        label = string("${at}action.label"), receiverClassName = string("${at}action.receiverClassName"),
        intentAction = string("${at}action.intentAction"), requestCode = long("${at}action.requestCode").toInt(),
    ) else null
    val fullScreen = if (has("fullScreen.className")) NotificationActivityTarget(
        className = string("${at}fullScreen.className"),
        stringExtras = names.filter { it.startsWith("$at$EXTRA") }.associate { it.removePrefix("$at$EXTRA") to string(it) },
        requestCode = long("${at}fullScreen.requestCode").toInt(),
    ) else null
    return NotificationContent(
        id = long("${at}id").toInt(),
        channelId = string("${at}channelId"),
        channelName = string("${at}channelName"),
        importance = enumOf<NotificationImportance>("${at}importance"),
        title = string("${at}title"),
        text = stringOr("${at}text", ""),
        icon = enumOf<NotificationIconKind>("${at}icon"),
        ongoing = booleanOr("${at}ongoing", true),
        autoCancel = booleanOr("${at}autoCancel", false),
        opensApp = booleanOr("${at}opensApp", false),
        silent = booleanOr("${at}silent", false),
        showBadge = booleanOr("${at}showBadge", false),
        chronometerEpochMs = if (has("chronometerEpochMs")) long("${at}chronometerEpochMs") else null,
        chronometerCountDown = booleanOr("${at}chronometerCountDown", false),
        alarmCategory = booleanOr("${at}alarmCategory", false),
        publicOnLockScreen = booleanOr("${at}publicOnLockScreen", false),
        channelDescription = if (has("channelDescription")) string("${at}channelDescription") else null,
        channelAudible = booleanOr("${at}channelAudible", false),
        action = action,
        fullScreen = fullScreen,
        atOnce = booleanOr("${at}atOnce", false),
    )
}

/** The layout of the alarm requests as fields; bump when a field is renamed or changes meaning. */
const val ALARM_REQUEST_SCHEMA = 1

/** The schedule.start request (7.60.0): `task`, `remainingSecs`, `type` and `alarmSecs`, the names alarm-ringer already uses inside its folders. */
fun AlarmTimerStartRequest.toFields(): Fields =
    Fields.of("task" to taskName, "remainingSecs" to remainingSecs, "type" to taskType, "alarmSecs" to alarmSecs).withSchema(ALARM_REQUEST_SCHEMA)

/** Reads it back; `type` and `alarmSecs` fall back to the typed defaults, `task` and `remainingSecs` are required. */
fun Fields.toAlarmTimerStartRequest(): AlarmTimerStartRequest {
    val remaining = long("remainingSecs")
    return AlarmTimerStartRequest(taskName = string("task"), remainingSecs = remaining, taskType = stringOr("type", "DEFAULT"), alarmSecs = longOr("alarmSecs", remaining))
}

/** The delayed-start request (7.60.0): `task` and `delaySecs`. */
fun AlarmDelayStartRequest.toFields(): Fields = Fields.of("task" to taskName, "delaySecs" to delaySecs).withSchema(ALARM_REQUEST_SCHEMA)

fun Fields.toAlarmDelayStartRequest(): AlarmDelayStartRequest = AlarmDelayStartRequest(taskName = string("task"), delaySecs = long("delaySecs"))

/** The ring.start request (7.61.0): `task` and `type`, the names `alarm.sound.start` already reads. `type` falls back to the typed default. */
fun AlarmTimerExpireRequest.toFields(): Fields = Fields.of("task" to taskName, "type" to taskType).withSchema(ALARM_REQUEST_SCHEMA)

fun Fields.toAlarmTimerExpireRequest(): AlarmTimerExpireRequest = AlarmTimerExpireRequest(taskName = string("task"), taskType = stringOr("type", "DEFAULT"))

/** `Multicasts.ALARM_CHANGED` for an alarm that began to ring (7.80.6). */
fun AlarmRingingEvent.toFields(): Fields = Fields.of("state" to "ringing", "task" to taskName, "type" to taskType, "silent" to silent)

/** The same report for one that was stopped; [taskName] may be empty when it is not known. */
fun alarmStoppedFields(taskName: String): Fields = Fields.of("state" to "stopped", "task" to taskName)

/** The alarm that rings, or null when the report says it was stopped. */
fun Fields.toAlarmRingingEvent(): AlarmRingingEvent? =
    if (string("state") == "ringing") AlarmRingingEvent(string("task"), stringOr("type", "DEFAULT"), booleanOr("silent", false)) else null

/** The sync's state (7.80.2): `phase`, `waiting`, and `message` when there is one. */
fun SyncStatus.toFields(): Fields =
    Fields.of("phase" to phase.name, "waiting" to waiting, *listOfNotNull(message?.let { "message" to it }).toTypedArray())

fun Fields.toSyncStatus(): SyncStatus = SyncStatus(enumOf("phase"), stringOr("message", "").ifEmpty { null }, booleanOr("waiting", false))

/** Merged rows (7.80.2): `source`, `changes` and `tables`, the table names with commas between them. */
fun SyncRemoteApplied.toFields(): Fields = Fields.of("source" to source, "changes" to changes, "tables" to tables.joinToString(","))

fun Fields.toSyncRemoteApplied(): SyncRemoteApplied =
    SyncRemoteApplied(string("source"), long("changes").toInt(), string("tables").split(',').filter { it.isNotEmpty() })

/** Where the notification sits inside a claim. */
private const val CONTENT = "content."
private const val EXTRA = "fullScreen.extra."

private inline fun <reified E : Enum<E>> Fields.enumOf(name: String): E {
    val text = string(name)
    return enumValues<E>().firstOrNull { it.name == text }
        ?: throw MalformedPacket(name, "field '$name' is '$text', which is not one of ${enumValues<E>().joinToString { it.name }}")
}
