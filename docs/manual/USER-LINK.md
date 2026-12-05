# user-link — cross-user cards and one user rings (6.85.0)

An Android phone can have several users, and each runs this app in its own process with its own database and its own
event bus. When a timer's alarm rings in one user, the others used to know nothing until you switched to it.
`capabilities/user-link` carries the ringing alarm's **card** to the other users and carries their **Stop** back.
Phase 1 covers the expired-alarm card and Stop, and (6.85.0) makes only one user of the phone ring. It is off by default, per user, switched on in Settings → App → event handle service.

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
  renewed when the app comes on screen; if Android refuses it the settings page says so.

## One user rings (6.85.0)

A phone's users share their data, so a timer, class wake or scheduled wake that comes due used to ring in **every** user at
once. Now `alarm-ringer` (timers) and `task-wake` (wakes) ask one more question over the bus, right after the existing
multi-device question says this phone rings: `USER_LINK_MAY_RING_REQUESTED` (task name → yes/no), answered by `user-link`.
A "no" takes the existing silent path (`AlarmRingingEvent.silent`: card and Stop, no sound or vibration), and the viewer
cards above let the person stop it from any user.

- **Order:** the user in the **foreground** first (live check: `UserManager.isUserForeground` on Android 14+, "the app is on
  screen" on older versions), then the user that **ran the timer last** (a start pressed or triggered in that user, or seen
  while it is on screen; a start that only arrives by sync does not count), then the lowest user id (`ring-ranking.kt`).
- **Claim:** whoever rings first writes `R|time|task` in its own value ("I am ringing this"). The others, which wait before
  deciding, see it and stay silent. The foreground user does not wait; every other user waits one step (3 s) for it, the
  next two, and so on, at most 3 steps (9 s). When nobody has claimed by then, that user rings and claims. So a foreground
  user that is not running the app, or whose switch is off, costs the next user 3 s, never the alarm.
- **Simultaneous claims:** two users that claim in the same instant each let the other's write land (150 ms), then both look
  at the same claims; the earliest claim, then the lowest user id, keeps the ring. Alone on the phone there is no wait.
- **Fail open:** a switch that is off, no answer, an error, a write the system refuses, or a timeout (12 s) all mean ring.
  A second ring is better than a missed one. A claim counts only for the same task name, for 30 s after it was made, and
  is withdrawn when the alarm stops; one nobody withdrew is dropped after 2 minutes.
- **Presence hints:** each user writes `P|foreground|lastRunAt` when its foreground state changes (the platform's user
  switch broadcast, the app coming on or off screen) or a timer starts. The others only use it to rank; it can be stale,
  so a user's own live foreground check always wins for itself.
- **Switching off** removes the user from the registry, so the others stop counting it. A killed process stays listed; the
  others then wait at most their step for it.
- **Other phones:** unchanged. Phones linked over Bluetooth still ring together (Swarm) or by hand-over, each applying
  this rule to its own users.
- **Needs the switch on in every user** that should take part; a user with it off rings as before.
- `task-wake` asks while holding its internal lock, so in a background user a wake's own bookkeeping can wait up to 9 s.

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
`ring-ranking.kt` (the order) · `manifest.kt` · tests in `user-link-test.kt` (two simulated users, each with a real bus, sharing one fake settings table).

## Phases

1. Alarm card and Stop (this release). 2. The timer card, read-only, then Start/Pause. 3. A notification with a Stop action
for a viewer whose app is not on screen.
