# All capabilities: slots, commands and reports

Written by the build from every `manifest.kt`; do not edit it. How to add a capability: `ADDING_A_FEATURE.md`.

## Slots: where you can plug in

Put a `Plug("<slot>", …)` into `plugs` of your manifest. The owner of the slot is not changed.

| Slot | What a plug does there | Offered by | Used by |
|---|---|---|---|
| `backup.after-restore` | a box to tick in the restore window; its command is sent when the restored data is in | backup-restore | shutdown |
| `sync.connection` | a way to reach other devices, for the list Other devices; needs the commands `radio.read`, `devices.read`, `listening.start`, `listening.stop`, `connection.start`, `connection.stop` | multi-device-sync | bluetooth |
| `settings.toolbar` | a button in the toolbar of Settings, with an icon, that has to be held for 3 seconds; a tap shows its label | settings-screens | shutdown |
| `settings.menu` | an entry of the overflow menu of Settings | settings-screens | shutdown |
| `settings.page` | a row in Settings, tab app, with a second line; for the settings page of a capability | settings-screens | nobody yet |

## Capabilities

### accessibility

`accessibility` owns the app's one accessibility service, the way `notification` owns notifications (6.83.0).

### adb

The ONLY capability that talks to the same app in another user of this phone (7.84.0). It can because of a permission that is given with adb, which is where its name comes from. Like `bluetooth` it only carries messages: it knows no tasks, no timers, no sync.

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `adb/permission.check` | `adb.permission.check` | was the permission given to this user? | multi-device-sync, settings-screens |
| `adb/users.check` | `adb.users.check` | says hello to the other users and waits for their answers | settings-screens |
| `adb/users.read` | `adb.users.read` | the other users that can be reached now | multi-device-sync |
| `adb/connection.start` | `adb.connection.start` | connects to another user; the answer is a number | multi-device-sync |
| `adb/connection.stop` | `adb.connection.stop` | closes a connection that nobody took | multi-device-sync |

Reports: `connection.changed`

### add-task-screen

### alarm-ringer

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `alarm-ringer/schedule.start` | `alarm.schedule.start` |  | multi-device-sync, task-list-screen |
| `alarm-ringer/schedule.pause` | `alarm.schedule.pause` |  | multi-device-sync, task-list-screen |
| `alarm-ringer/schedule.cancel` | `alarm.schedule.cancel` |  | task-list-screen |
| `alarm-ringer/delay.start` | `alarm.delay.start` |  | task-list-screen |
| `alarm-ringer/ring.start` | `alarm.ring.start` |  | task-list-screen |
| `alarm-ringer/ring.stop` | `alarm.ring.stop` |  | multi-device-sync, task-list-screen |
| `alarm-ringer/excluded-app.check` | `alarm.excluded-app.check` | answers task-wake's "is an Exclude App list app in front?". | task-wake |
| `alarm-ringer/service-claim.changed` | `alarm.service-claim.changed` | Android refused a claim on the foreground service: the "already ringing" guard must not stay set. | - |

Reports: `alarm.changed`

### app-foreground

Genuinely generic: "is any of this app's Activities currently started (visible)?" — zero domain knowledge, no exceptions for any particular screen. Any capability that needs a special-case adjustment (e.g. alarm-ringer not wanting its own full-screen alarm overlay to count as "the user is using the app") makes that adjustment locally, by combining what `screen.changed` last said with its own signal — see alarm-ringer's `AlarmOverlayTracker` for that pattern. This capability never grows a second exception for a second caller; that would be the same mistake repeated (see the redecomposition note in `notification`'s manifest.kt for the same principle applied there).

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `app-foreground/user.check` | `app.user.check` |  | alarm-ringer, task-wake |

Reports: `screen.changed`

### backup-restore

### bluetooth

The ONLY capability that touches Android's Bluetooth (7.80.0; the radio was a file of `multi-device-sync` before). It makes and holds connections to paired devices and knows nothing about what goes through them: no tasks, no sync, no files.

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `bluetooth/radio.read` | `bluetooth.radio.read` | is there Bluetooth, is it allowed, on, and does it listen? | multi-device-sync |
| `bluetooth/devices.read` | `bluetooth.devices.read` | the devices paired in Android's settings | multi-device-sync |
| `bluetooth/listening.start` | `bluetooth.listening.start` | wait for a paired device to connect | multi-device-sync |
| `bluetooth/listening.stop` | `bluetooth.listening.stop` |  | multi-device-sync |
| `bluetooth/connection.start` | `bluetooth.connection.start` | connect to one device | multi-device-sync |
| `bluetooth/connection.stop` | `bluetooth.connection.stop` | close a connection nobody wants | multi-device-sync |

Reports: `radio.changed`, `connection.changed`

Plugs in: "Bluetooth" into `sync.connection`

### boot-receiver

boot-receiver — the one place that hears "the system forgot our alarms" and tells the app, over the bus.

### bus-log

### call-autoswitch

### countdown-timer

### design-system

### feature-toggles

### file-manager

The in-app file manager: browsing, every ordinary file operation, and the folder each action (export, import, the sync folder, safety copies) works in. No screen in the app uses the system file dialogs; each opens this one, for its own folder, by Intent (see `FileManagerRoute` in navigation-routes) and gets the chosen path back as the activity result.

### foreground-service

Owns the Android foreground service and every startForeground()/stopForeground() call, so features never write their own service for "stay alive". A feature sends a claim (the `foreground-service/claim.start` endpoint) with plain-data notification content and hears the outcome back (started / refused / stopped).

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `foreground-service/claim.start` | `service.claim.start` |  | alarm-ringer, file-manager, multi-device-sync, task-wake |
| `foreground-service/claim.stop` | `service.claim.stop` |  | alarm-ringer, file-manager, multi-device-sync, task-wake |

Reports: `service-claim.changed`

### fork-screen

### group-picker

### links-screen

### multi-device-sync

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `multi-device-sync/task.changed` | `sync.task.changed` | hears that tasks were saved here (7.78.6) | - |
| `multi-device-sync/settings.changed` | `sync.settings.changed` | hears that a setting was saved in its table here (7.81.0) | - |
| `multi-device-sync/exchange.changed` | `sync.exchange.changed` | hears what a round did | - |
| `multi-device-sync/screen.changed` | `sync.screen.changed` | the app came on the screen or left it (7.80.4) | - |
| `multi-device-sync/service-claim.changed` | `sync.service-claim.changed` | Android refused the background link (7.80.4) | - |
| `multi-device-sync/full-sync.stop` | `sync.full-sync.stop` | the app shuts down (7.88.0) | - |
| `multi-device-sync/full-sync.start` | `sync.full-sync.start` | the toolbar's sync icon (7.80.2) | task-list-screen |
| `multi-device-sync/status.read` | `sync.status.read` | how the sync is doing (7.80.2) | task-list-screen |
| `multi-device-sync/backup.apply` | `sync.backup.apply` | a restore, answered when it is over (7.80.3) | backup-restore |
| `multi-device-sync/safety-copies.read` | `sync.safety-copies.read` | the copies made before a restore or before joining (7.80.3) | backup-restore |

Reports: `sync-status.changed`, `merged-data.changed`, `sync-news.changed`

### navigation-routes

### notification

The ONLY capability that touches the platform notification API. Everything else asks over the bus, with plain data, and hears the result back:

### permissions

### run-history

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `run-history/task.changed` | `history.task.changed` | hears that tasks were saved (7.78.6) | - |

### settings-screens

### settings-storage

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `settings-storage/merged-data.changed` | `settings.merged-data.changed` | rows of the `setting` table came from another device or a backup (7.81.0) | - |

Reports: `settings.changed`

### shutdown

Turns the whole app off and on again (7.88.0), as `docker stop` and `start` do: the data stays, nothing runs. Made for a test phone that holds a copy of real data and must not ring, notify or sync.

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `shutdown/app.stop` | `shutdown.app.stop` | shuts the app down | - |

Plugs in: "Hold 3 seconds to shut down" into `settings.toolbar`, "Commands" into `settings.menu`, "Shut down after restore (for a test phone: nothing rings or syncs)" into `backup.after-restore`

### sound

Fully isolated: zero dependency on `vibration`, `alarm-ringer`, `task-list-screen`, or `settings-screens`. Every trigger arrives as a topic (see `subscribes`) and every real action it takes is itself published as a topic (see `publishes`) — nothing here is reached by a direct import from anywhere, and this capability never imports anything outside `kernel` and `settings-storage` (for the pure prefs-key constants it shares with settings-screens — see `SoundPrefs`'s own KDoc for why that's data-sharing, not a behavior dependency).

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `sound/alarm.changed` | `sound.alarm.changed` |  | - |

### stats-screens

### task-list-screen

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `task-list-screen/timer.read` | `list.timer.read` |  | call-autoswitch, task-wake |
| `task-list-screen/timer.select` | `list.timer.select` | the three requests, as unicasts (task-wake sends them; call-autoswitch still uses bus v1). | call-autoswitch, task-wake |
| `task-list-screen/timer.start` | `list.timer.start` |  | call-autoswitch |
| `task-list-screen/timer.pause` | `list.timer.pause` |  | call-autoswitch, task-wake |
| `task-list-screen/backup.wait` | `list.backup.wait` | answers once the run a backup paused is saved. | backup-restore |
| `task-list-screen/task.changed` | `list.task.changed` | tasks were saved: the order and INT-A / INT-B are read again (7.78.6) | - |
| `task-list-screen/sync-status.changed` | `list.sync-status.changed` | the toolbar dot (7.80.2) | - |
| `task-list-screen/alarm.changed` | `list.alarm.changed` | the alarm was stopped: the card too (7.80.6) | - |
| `task-list-screen/merged-data.changed` | `list.merged-data.changed` | rows changed underneath: read the timer again (7.80.2) | - |

Reports: `timer.changed`

### task-scheduling

CORRECTED IN v6.10.2 — the Phase 2 split created a dependency CYCLE.

### task-storage

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `task-storage/call-mode.read` | `task.call-mode.read` | The saved call-switch mode, asked by call-autoswitch (packet network, 7.32.0). | call-autoswitch |
| `task-storage/call-mode.write` | `task.call-mode.write` |  | call-autoswitch |
| `task-storage/press.create` | `task.press.create` | Saves one Start / Stop press (7.71.0). | task-list-screen |
| `task-storage/clock-match.write` | `task.clock-match.write` | Which device this is, and how two devices' clocks compared (7.74.0). | multi-device-sync |
| `task-storage/timeline.read` | `task.timeline.read` | The timeline calculated from the presses, between two times (7.72.0). | timeline-screen |
| `task-storage/backup-copy.create` | `task.backup-copy.create` | One checked copy of the database for backup-restore (7.70.2). | backup-restore |
| `task-storage/merged-data.changed` | `task.merged-data.changed` | Presses came from another device or a backup: history and totals follow (7.73.0; bus v2 since 7.80.2). | - |

Reports: `task.changed`

### task-wake

Scheduled wake: a task can be set to "wake" at a date/time (alarm) or after a duration (timer); when it comes due it asks to preempt the current task, by scheduler class.

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `task-wake/timer.changed` | `wake.timer.changed` | where the timer's multicast `timer.changed` arrives. | - |
| `task-wake/screen.changed` | `wake.screen.changed` | the app came on the screen: show what waits (7.80.4) | - |
| `task-wake/merged-data.changed` | `wake.merged-data.changed` | a restored backup (7.70.2) or another device (7.78.0) brought or answered wakes | - |
| `task-wake/task.changed` | `wake.task.changed` | tasks were saved: the next class-wake alarm is planned again (7.78.6) | - |

Reports: `wake.changed`

### timeline-screen

### timer-card

The card above the task list — the running timer, an expired alarm, a wake asking to preempt — drawn by ONE capability and described by everyone else over the bus.

### vibration

Fully isolated: zero dependency on `sound`, `alarm-ringer`, `task-list-screen`, or `settings-screens`. Every trigger arrives as a topic (see `subscribes`) and every real action it takes is itself published as a topic (see `publishes`) — nothing here is reached by a direct import from anywhere, and this capability never imports anything outside `kernel` and `settings-storage` (for the pure prefs-key constants and pattern list it shares with settings-screens — see `VibrationPrefs`'s own KDoc for why that's data-sharing, not a behavior dependency).

| Command | In the bus log | What it does | Called by |
|---|---|---|---|
| `vibration/alarm.changed` | `vibration.alarm.changed` |  | - |
