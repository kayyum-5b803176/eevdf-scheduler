# All capabilities: slots, commands and reports

Written by the build from every `manifest.kt`; do not edit it. How to add a capability: `ADDING_A_FEATURE.md`. How names are made: `NAMES.md`.

## Slots: where you can plug in

Put a `Plug("<slot>", …)` into `plugs` of your manifest. The owner of the slot is not changed.

| Slot | What a plug does there | Offered by | Used by |
|---|---|---|---|
| `backup.after-restore` | a box to tick in the restore window; its command is sent when the restored data is in | backup-restore | shutdown |
| `gate.hidden` | a reason why tasks are hidden | logic-gate | task-links, task-scheduling |
| `sync.connection` | a way to reach other devices, for the list Other devices; needs the commands `radio.read`, `devices.read`, `listening.start`, `listening.stop`, `connection.start`, `connection.stop` | multi-device-sync | bluetooth |
| `settings.toolbar` | a button in the toolbar of Settings, with an icon, that has to be held for 3 seconds; a tap shows its label | settings-screens | shutdown |
| `settings.menu` | an entry of the overflow menu of Settings | settings-screens | shutdown |
| `settings.page` | a row in Settings, tab app, with a second line; for the settings page of a capability | settings-screens | nobody yet |

## Capabilities

### accessibility

`accessibility` owns the app's one accessibility service, the way `notification` owns notifications (6.83.0).

### adb

The ONLY capability that talks to the same app in another user of this phone (7.84.0). It can because of a permission that is given with adb, which is where its name comes from. Like `bluetooth` it only carries messages: it knows no tasks, no timers, no sync.

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `adb.permission.check` | `Address("adb", "permission.check")` | was the permission given to this user? | multi-device-sync, settings-screens |
| `adb.speed-test.start` | `Address("adb", "speed-test.start")` | says hello to the other users, sends each 1 MB, and waits for the answers | settings-screens |
| `adb.users.read` | `Address("adb", "users.read")` | the other users that can be reached now | multi-device-sync |
| `adb.connection.start` | `Address("adb", "connection.start")` | connects to another user; the answer is a number | multi-device-sync |
| `adb.connection.stop` | `Address("adb", "connection.stop")` | closes a connection that nobody took | multi-device-sync |

Reports: `connection.changed`

### add-task-screen

### alarm-ringer

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `alarm.schedule.start` | `Address("alarm-ringer", "schedule.start")` | plans the alarm for a running timer | multi-device-sync, task-list-screen |
| `alarm.schedule.pause` | `Address("alarm-ringer", "schedule.pause")` | the timer was paused: takes its alarm away | multi-device-sync, task-list-screen |
| `alarm.schedule.cancel` | `Address("alarm-ringer", "schedule.cancel")` | the timer is over or gone: forgets its alarm | task-list-screen |
| `alarm.delay.start` | `Address("alarm-ringer", "delay.start")` | counts down before a timer starts | task-list-screen |
| `alarm.ring.start` | `Address("alarm-ringer", "ring.start")` | the time is up: rings, if this phone should | task-list-screen |
| `alarm.ring.stop` | `Address("alarm-ringer", "ring.stop")` | stops the ringing | multi-device-sync, task-list-screen |
| `alarm.excluded-app.check` | `Address("alarm-ringer", "excluded-app.check")` | is an app of the Exclude App list in front? | task-wake |

Hears: `service-claim.changed`, `screen.changed`

Reports: `alarm.changed`

### app-foreground

Genuinely generic: "is any of this app's Activities currently started (visible)?" — zero domain knowledge, no exceptions for any particular screen. Any capability that needs a special-case adjustment (e.g. alarm-ringer not wanting its own full-screen alarm overlay to count as "the user is using the app") makes that adjustment locally, by combining what `screen.changed` last said with its own signal — see alarm-ringer's `AlarmOverlayTracker` for that pattern. This capability never grows a second exception for a second caller; that would be the same mistake repeated (see the redecomposition note in `notification`'s manifest.kt for the same principle applied there).

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `app.user.check` | `Address("app-foreground", "user.check")` | is this Android user the one in front? | alarm-ringer, task-wake |

Reports: `screen.changed`

### backup-restore

### bluetooth

The ONLY capability that touches Android's Bluetooth (7.80.0; the radio was a file of `multi-device-sync` before). It makes and holds connections to paired devices and knows nothing about what goes through them: no tasks, no sync, no files.

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `bluetooth.radio.read` | `Address("bluetooth", "radio.read")` | is there Bluetooth, is it allowed, on, and does it listen? | multi-device-sync |
| `bluetooth.devices.read` | `Address("bluetooth", "devices.read")` | the devices paired in Android's settings | multi-device-sync |
| `bluetooth.listening.start` | `Address("bluetooth", "listening.start")` | wait for a paired device to connect | multi-device-sync |
| `bluetooth.listening.stop` | `Address("bluetooth", "listening.stop")` | stop waiting | multi-device-sync |
| `bluetooth.connection.start` | `Address("bluetooth", "connection.start")` | connect to one device | multi-device-sync |
| `bluetooth.connection.stop` | `Address("bluetooth", "connection.stop")` | close a connection nobody wants | multi-device-sync |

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

Owns the Android foreground service and every startForeground()/stopForeground() call, so features never write their own service for "stay alive". A feature sends a claim (the `foreground.claim.start` endpoint) with plain-data notification content and hears the outcome back (started / refused / stopped).

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `foreground.claim.start` | `Address("foreground-service", "claim.start")` | keeps the app alive with this notification; the answer says whether Android allowed it | alarm-ringer, file-manager, multi-device-sync, task-wake |
| `foreground.claim.stop` | `Address("foreground-service", "claim.stop")` | no longer needed | alarm-ringer, file-manager, multi-device-sync, task-wake |

Reports: `service-claim.changed`

### fork-screen

### group-picker

### links-screen

### logic-gate

Joins what many features say about one thing into one answer. It knows none of the features.

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `gate.hidden.read` | `Address("logic-gate", "hidden.read")` | a socket: which tasks are hidden, and who says so | task-storage |

### multi-device-sync

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `sync.ring.check` | `Address("multi-device-sync", "alarm", "ring.check")` | should this phone ring for that timer? | alarm-ringer |
| `sync.wake.check` | `Address("multi-device-sync", "alarm", "wake.check")` | should a wake ring here? (7.78.0) | task-wake |
| `sync.stop` | `Address("multi-device-sync", "stop")` | the app shuts down (7.88.0) | - |
| `sync.start` | `Address("multi-device-sync", "start")` | the toolbar's sync icon (7.80.2) | task-list-screen |
| `sync.status.read` | `Address("multi-device-sync", "status.read")` | how the sync is doing (7.80.2) | task-list-screen |
| `sync.backup.apply` | `Address("multi-device-sync", "backup.apply")` | a restore, answered when it is over (7.80.3) | backup-restore |
| `sync.safety-copies.read` | `Address("multi-device-sync", "safety-copies.read")` | the copies made before a restore or before joining (7.80.3) | backup-restore |

Hears: `wake.changed`, `task.changed`, `settings.changed`, `alarm.changed`, `exchange.changed`, `screen.changed`, `service-claim.changed`, `radio.changed`, `connection.changed`

Reports: `sync-status.changed`, `merged-data.changed`, `sync-news.changed`

### navigation-routes

### notification

The ONLY capability that touches the platform notification API. Everything else asks over the bus with plain data: `notification.post` shows one or replaces it, `notification.cancel` takes it away, `notification.read` tells whether it is there. The answer says that it was done (bus v2 since 7.94.0).

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `notification.create` | `Address("notification", "create")` | makes a finished notification and gives it back, for the foreground service to show | foreground-service |
| `notification.post` | `Address("notification", "post")` | shows a notification, or replaces the one with the same id | alarm-ringer, foreground-service, task-wake |
| `notification.cancel` | `Address("notification", "cancel")` | takes the notification with this id away, or all of them | alarm-ringer, foreground-service, shutdown, task-wake |
| `notification.read` | `Address("notification", "read")` | tells whether this notification is showing, and whether the phone allows it | task-wake |

### permissions

### run-history

Hears: `task.changed`

### settings-screens

### settings-storage

Hears: `merged-data.changed`

Reports: `settings.changed`

### shutdown

Turns the whole app off and on again (7.88.0), as `docker stop` and `start` do: the data stays, nothing runs. Made for a test phone that holds a copy of real data and must not ring, notify or sync.

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `shutdown.app.stop` | `Address("shutdown", "app.stop")` | shuts the app down | - |

Plugs in: "Hold 3 seconds to shut down" into `settings.toolbar`, "Commands" into `settings.menu`, "Shut down after restore (for a test phone: nothing rings or syncs)" into `backup.after-restore`

### sound

Fully isolated: zero dependency on `vibration`, `alarm-ringer`, `task-list-screen`, or `settings-screens`. Every trigger arrives as a topic (see `subscribes`) and every real action it takes is itself published as a topic (see `publishes`) — nothing here is reached by a direct import from anywhere, and this capability never imports anything outside `kernel` and `settings-storage` (for the pure prefs-key constants it shares with settings-screens — see `SoundPrefs`'s own KDoc for why that's data-sharing, not a behavior dependency).

Hears: `alarm.changed`

### stats-screens

### task-links

The rules of hardlinks and symlinks (7.98.13); the page with all of them is docs/manual/LINK-RULES.md. Pure rules: it gets the places of the tasks with each question, and `task-storage` keeps them.

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `link.place.read` | `Address("task-links", "place", "place.read")` | a socket: where each task of a list is shown | task-list-screen, task-storage |
| `link.path.read` | `Address("task-links", "place", "path.read")` | a socket: the groups above many places | task-list-screen, task-storage |
| `link.shown.read` | `Address("task-links", "place", "shown.read")` | a socket: which tasks are hidden with their groups | task-list-screen, task-storage |
| `link.content.count` | `Address("task-links", "place", "content.count")` | a socket: how many groups and tasks are inside each group | task-list-screen |
| `link.place.check` | `Address("task-links", "place", "place.check")` | a socket: may a task be in these groups | task-storage |
| `link.home.select` | `Address("task-links", "place", "home.select")` | a socket: which tasks must go to the top list, because they are inside themselves | task-storage |

Plugs in: "Group" into `gate.hidden`

### task-list-screen

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `timer.read` | `Address("task-list-screen", "read")` | which task is chosen, does it run, and since when? | call-autoswitch, task-wake |
| `timer.task.select` | `Address("task-list-screen", "task.select")` | chooses a task; starts nothing | call-autoswitch, task-wake |
| `timer.start` | `Address("task-list-screen", "start")` | starts the timer of the chosen task | call-autoswitch |
| `timer.pause` | `Address("task-list-screen", "pause")` | pauses the timer | call-autoswitch, task-wake |
| `timer.backup.wait` | `Address("task-list-screen", "backup.wait")` | answers once the run that a backup paused is saved | backup-restore |

Hears: `task.changed`, `sync-status.changed`, `alarm.changed`, `merged-data.changed`

Reports: `timer.changed`

### task-scheduling

CORRECTED IN v6.10.2 — the Phase 2 split created a dependency CYCLE.

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `scheduler.vrt.read` | `Address("task-scheduling", "fair", "vrt.read")` | the fairness number of many tasks, from their runs and moves | task-storage |
| `scheduler.lag.count` | `Address("task-scheduling", "fair", "lag.count")` | a socket: how far each task is behind, and its virtual deadline | task-storage |
| `scheduler.lag.read` | `Address("task-scheduling", "fair", "lag.read")` | a socket: the lag that a task takes along to sleep | task-storage |
| `scheduler.place.read` | `Address("task-scheduling", "fair", "place.read")` | a socket: where a new or woken task starts | task-storage |
| `scheduler.rank.read` | `Address("task-scheduling", "fair", "rank.read")` | a socket: which group of a list is behind most | task-list-screen |
| `scheduler.quota.read` | `Address("task-scheduling", "quota", "quota.read")` | a socket: what is used and left of a quota now | stats-screens, task-list-screen |
| `scheduler.quota.count` | `Address("task-scheduling", "quota", "quota.count")` | a socket: what is used of a quota after many runs | task-storage |
| `scheduler.deadline.read` | `Address("task-scheduling", "deadline", "deadline.read")` | a socket: what is left of a deadline budget now, and when the next period starts | task-list-screen, task-wake |
| `scheduler.deadline.count` | `Address("task-scheduling", "deadline", "deadline.count")` | a socket: what is used of the budget after many runs | task-storage |
| `scheduler.load.read` | `Address("task-scheduling", "load", "load.read")` | a socket: the load of a task at one moment | stats-screens, task-list-screen, task-storage |
| `scheduler.load.count` | `Address("task-scheduling", "load", "load.count")` | a socket: the load after each of many runs | task-storage |
| `scheduler.realtime.read` | `Address("task-scheduling", "realtime", "realtime.read")` | a socket: is a realtime window open, and when does that change | task-list-screen, task-wake |
| `scheduler.share.read` | `Address("task-scheduling", "shares", "share.read")` | a socket: which part of the time each task gets | task-list-screen |
| `scheduler.weight.read` | `Address("task-scheduling", "shares", "weight.read")` | a socket: the weight that one task needs for a pinned share | task-list-screen |
| `scheduler.weight.count` | `Address("task-scheduling", "shares", "weight.count")` | a socket: the weights of all pinned tasks | task-list-screen |
| `scheduler.fairness.read` | `Address("task-scheduling", "shares", "fairness.read")` | a socket: how equal the tasks are treated | task-list-screen |
| `scheduler.slot.read` | `Address("task-scheduling", "slots", "slot.read")` | a socket: who waits for a slot, and at which place | task-list-screen, task-storage |
| `scheduler.slot.check` | `Address("task-scheduling", "slots", "slot.check")` | a socket: does a task that arrives get a slot at once | task-list-screen, task-storage |
| `scheduler.slot.select` | `Address("task-scheduling", "slots", "slot.select")` | a socket: who gets the free slots | task-storage |
| `scheduler.wake.read` | `Address("task-scheduling", "sleep", "wake.read")` | a socket: who must wake now, and who still sleeps | task-list-screen, task-storage |

Plugs in: "Sleep" into `gate.hidden`, "Slots" into `gate.hidden`

### task-storage

| Name | In the code | What it does | Called by |
|---|---|---|---|
| `task.call-mode.read` | `Address("task-storage", "call-mode.read")` | the saved mode of the call switch | call-autoswitch |
| `task.call-mode.write` | `Address("task-storage", "call-mode.write")` | saves the mode of the call switch | call-autoswitch |
| `task.press.create` | `Address("task-storage", "press.create")` | saves one press on Start or Stop | task-list-screen |
| `task.press.wait` | `Address("task-storage", "press.wait")` | answers when every press so far is counted | - |
| `task.order.write` | `Address("task-storage", "order.write")` | works out lag and virtual deadlines again | - |
| `task.clock-match.write` | `Address("task-storage", "clock-match.write")` | which device this is, and how two devices' clocks compared | multi-device-sync |
| `task.timeline.read` | `Address("task-storage", "timeline.read")` | the timeline between two times, worked out from the presses | timeline-screen |
| `task.backup-copy.create` | `Address("task-storage", "backup-copy.create")` | one checked copy of the database, for a backup | backup-restore |

Hears: `merged-data.changed`, `hidden.changed`

Reports: `task.changed`

### task-wake

Scheduled wake: a task can be set to "wake" at a date/time (alarm) or after a duration (timer); when it comes due it asks to preempt the current task, by scheduler class.

Hears: `class-timer.changed`, `timer.changed`, `screen.changed`, `merged-data.changed`, `task.changed`

Reports: `wake.changed`

### timeline-screen

### timer-card

The card above the task list — the running timer, an expired alarm, a wake asking to preempt — drawn by ONE capability and described by everyone else over the bus.

### vibration

Fully isolated: zero dependency on `sound`, `alarm-ringer`, `task-list-screen`, or `settings-screens`. Every trigger arrives as a topic (see `subscribes`) and every real action it takes is itself published as a topic (see `publishes`) — nothing here is reached by a direct import from anywhere, and this capability never imports anything outside `kernel` and `settings-storage` (for the pure prefs-key constants and pattern list it shares with settings-screens — see `VibrationPrefs`'s own KDoc for why that's data-sharing, not a behavior dependency).

Hears: `alarm.changed`
