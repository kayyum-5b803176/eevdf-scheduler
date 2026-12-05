# user-link — cross-user cards (6.84.0)

An Android phone can have several users, and each runs this app in its own process with its own database and its own
event bus. When a timer's alarm rings in one user, the others used to know nothing until you switched to it.
`capabilities/user-link` carries the ringing alarm's **card** to the other users and carries their **Stop** back.
Phase 1 covers the expired-alarm card and Stop. It is off by default, per user, switched on in Multiuser sync → Tool tab.

## How it works

```
owner user                         global settings                  viewer user
ALARM_RINGING ─▶ my snapshot ─────▶ eevdf_link_u<me>  ─────▶ remote card ─▶ CARD_SHOW "remote:u<me>:alarm"
ALARM_STOP_REQUESTED ◀─ command ◀── eevdf_link_u<viewer> ◀── CARD_ACTION "stop" on that card
```

- **Transport:** the phone's global settings (`Settings.Global`). One value per user, `eevdf_link_u<androidUserId>`,
  plus a registry value `eevdf_link_users` (the ids that have taken part). A value is a few lines of text
  (`link-model.kt`); each user writes only its own, so users never overwrite each other. Because the registry is one
  value, two users registering at once can overwrite each other's entry, so every user re-checks it on every look.
- **What a user publishes:** the cards it owns (an `ALARM` card: task name, when it started), the commands it wants
  another user to carry out (`STOP_ALARM`, with an id and a time), and the ids of commands addressed to it that it has
  already carried out (acks). A command stays in the sender's value until the target acks it or 30 s pass.
- **Owner side** is driven by the process-wide topics `ALARM_RINGING` / `ALARM_STOPPED`, not by the card on screen: the
  ALARM card is built by the main screen and exists only while that screen is open; a ringing alarm does not need one.
  An alarm that is already ringing when the switch goes on is shared at once (`AlarmRingingQuery`).
- **Viewer side:** a snapshot's card becomes an ordinary card, `CARD_SHOW` with id `remote:u<owner>:alarm`; `timer-card`
  draws it and knows nothing of this capability. It counts up by itself from the owner's start instant (one phone, one
  clock). It is removed with `CARD_HIDE` when the owner no longer has it.
- **Stop:** pressing Stop on that card (`CARD_ACTION`) writes a `STOP_ALARM` command to the owner. The owner publishes
  `ALARM_STOP_REQUESTED`, which `alarm-ringer` answers with no screen involved; `AlarmSync` then carries the stop to
  other phones exactly as a local Stop would. The card closes at once; if the owner still rings 10 s later (the command
  was lost) it comes back.
- **Heartbeat:** while a user owns a card it rewrites its value every 30 s. A viewer treats a value not refreshed for
  90 s as gone (the owner's process was probably killed), so a dead owner does not leave a card up for ever.
- **Staying alive:** while on, the capability holds the shared foreground service (owner `user-link`, type
  `SPECIAL_USE`, notification 7424, no time limit) so the process survives its user being switched away. The claim is
  renewed when the app comes on screen; if Android refuses it the Tool tab says so.

## Requirements and limits

- **Permission:** writing global settings needs `WRITE_SECURE_SETTINGS`, granted over adb once for each Android user
  that takes part (the viewer writes the Stop command): `adb shell pm grant --user N <package> android.permission.WRITE_SECURE_SETTINGS`
  (debug build: `com.eevdf.scheduler.debug`). Reading needs no permission. Some ROMs refuse the grant unless a developer
  option ("USB debugging (security settings)" / "disable permission monitoring") is on and the adb session restarted.
- **Privacy:** every app on the phone can READ global settings, so the ringing task's name is readable by any app.
  Only apps holding the permission can write. Phase 1 sends the task name; a "hide the name" option is not built.
- **The card is shown in the viewer's main screen.** A viewer whose app is not on screen sees nothing until it is
  opened (a notification with a Stop action is phase 3).
- A user whose process was killed sees nothing until its app is started again.
- No feature flag: nothing in the app reads flags to gate a capability's own screen, and the switch is the gate.

## Files

`link-model.kt` (wire format, `LinkStore`) · `link-engine.kt` (publish / read / commands, pure) ·
`user-link-controller.kt` (the bus side) · `android-user-link.kt` (the global settings and the preference) ·
`manifest.kt` · tests in `user-link-test.kt` (two simulated users, each with a real bus, sharing one fake settings table).

## Phases

1. Alarm card and Stop (this release). 2. The timer card, read-only, then Start/Pause. 3. A notification with a Stop action
for a viewer whose app is not on screen.
