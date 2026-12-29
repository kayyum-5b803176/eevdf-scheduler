# Packet network architecture: agreed decisions (2026-12-10), progress to 7.50.0 (2026-12-15)

Full design: https://claude.ai/artifact/1CHscgiq2E82bXnP4tL6ec (project is eevdf-scheduler versionName 6.87.1 when written; the uploaded zip was named 6.80.0). The original design is unchanged; the sections "Direction since 7.43.0" and "Progress 7.32.0 to 7.50.0" below record what was built and decided after it. The versionCode is never touched by this work.

## Purpose
A change limited to one behaviour should not require modifying other files. The user's example: adding the scheduler class "window close" meant modifying 26 files at once. The DB NAS example was a real-world networking analogy.

## Mindset for developing the protocol
1. First priority: decoupling between thousands of files.
2. Second priority: monitoring the data.

Concept (confirmed): upgrade the event bus into a standard network protocol with source/destination routing, efficient, removing current bus limitations; keep how the bus works; add a switch level per subfolder. The old bus is replaced step by step.

Agreed:
- Each file is a node; each folder has a switch; capability folders are routers joined by a core router.
- Local functions stay local; cross-file calls are packets. Sync and async modes; per-request timeout.
- Nothing bypasses the network; a failed part must not collapse the system.
- Each capability does only one job. foreground-service asks notification to build notifications.
- Packets carry data. One exception (7.94.2): `notification.create` answers with a built Android Notification, in memory, because only the foreground service may show its own.
- Shared files stay where they are; kernel holds only critical parts.
- ACL/routing per router and switch, set at development; read-only in app. Traffic viewable at any selected router/switch.

## Direction since 7.43.0 (the user's goal: behave like ESPHome nodes in a cluster)
- Everything must still work in the worst condition without nodes coupling to each other: node-a -> switch -> node-b over the standard packet protocol. A new need in node-a changes only node-a.
- Stop splitting big files for now (sync-coordinator and the other files over 1000 lines): do not resume unless asked. The 1000-line limit stays as a ratchet in the guard.
- Contract files are dropped. A request node-b does not recognise is dropped and logged, and the sender is told with a typed reply (`Unrecognized`).
- Work in phases, most valuable for reliability and performance first.
- The switch-file facade calls (7.41.0 and 7.43.0) and the shared `WakeState` still break the "two files only talk through a packet" rule. The user asked to convert them; the plan is alarm-ringer's remaining slices first, then task-wake (alert, class-end, class-wake, scheduled). Lock-held `...Locked` calls cannot cross packets, so they become coarse commands. Android receivers need `goAsync` and cannot suspend.
- Alarm rules (decided): the ring never depends on the network (AlarmManager stays the guaranteed path); fail open; alarm endpoints are critical. A ring must never sound without its notification, so there is no bare-sound fallback: if a ring packet fails, only a log row is written (no notice is posted). alarm-ringer never creates notifications itself; the notification capability owns them.

## Progress 7.25.0 to 7.31.0 (each version built and run in Android Studio)
- 7.25.0 Settings contract: other capabilities read settings through `settingsstorage.contract`, never `settingsstorage.state`. Guard rule 12 enforces it.
- 7.26.0 Boundary cleanup: `SortHelper` and `AppPreferences` moved to public packages. Imports into another capability's `logic|state|input` went from 47 to 0.
- 7.26.1 Kernel file ceiling in the guard, with the reason beside the number (10 then; 15 now, all used, so new kernel types go in existing files).
- 7.27.0 to 7.28.1 Event log became the network view: tabs Traffic, Map and Rules, driven by a screen file (`*.screen.yaml` + `ScreenActivity`; activities never build views). The screen engine gained a `list` component and a toolbar.
- 7.29.0 Manifests tell the truth: `asks` and `answers` for request topics; 11 of 31 manifests were corrected. A test fails whenever code uses a topic or `Address` literal its manifest does not declare.
- 7.30.0 Rules tab reads the manifests (`EventBus.declare/declared()`).
- 7.31.0 Failed requests are told apart from "no responder" and "unavailable".

## Progress 7.32.0 to 7.50.0
- 7.32.0 to 7.34.0 The packet network: `Address(service, switch, endpoint)`, `Node`, `Port`, `CoreRouter`, hops (sender switch, sender router, core, destination router, destination switch, endpoint), and a per-packet `Trace`. A packet gets a `Reply`: Ok, NoRoute, Denied, Unavailable, TimedOut, Failed.
- 7.35.0 to 7.39.0 Real folders: a switch is the real switch file in each sub-folder (`<folder>/<folder>-switch.kt`), a router is the capability's manifest, and a guard and tests keep the folders and manifests honest (no file outside a folder may name a top-level class declared in it, except the switch file).
- 7.40.0 Local path: a send inside one capability goes switch -> switch -> endpoint with no router, core, quarantine or slot limits.
- 7.41.0 to 7.43.0 alarm-ringer sorted into sub-folders (ring, schedule, screen, decide and others) with switches; task-wake split out in the ESPHome style.
- 7.44.0 Admission control: `Priority {CRITICAL, NORMAL, BULK}` and `ResourceProfile` (slots, waiting room, handler time budget) declared in each manifest. A packet from another capability takes a slot or waits in a bounded lane; a full lane gives `Busy`. Critical addresses and local packets skip the slots. Busy never quarantines a service. alarm-ringer is CRITICAL; multi-device-sync is BULK.
- 7.45.0 `Reply.Unrecognized` (the service and folder exist, the endpoint does not; the log lists what it does answer) and `Reply.Malformed` (a field is missing or the wrong type; the sender's mistake, not blamed on the receiver). `Fields` is the flat payload (text, number, yes/no) with typed readers and a list of unread fields.
- 7.46.0 alarm-ringer slice 1: the alarm command handler sends local packets to 12 endpoint files (`schedule/`, `ring/`, `screen/`), each registered through its folder's switch. Still direct by design: restore after boot, the excluded-app question, the `ring/` calls into `schedule/`, `screen/` and `decide/`, and Intent names and receiver classes (Android callbacks that need an immediate answer).
- 7.47.0 to 7.49.0 Traffic tab redesign: one log row per packet with the packet as data (`PacketInfo`, `PacketResult`, hops). Rows have three lines (title, metric, additional information) with plain-text dots (● ok, ▲ attention, ✕ problem). A summary row for the last five minutes, and a filter with "Only problems" and "Show packets inside one capability" (routine local packets are hidden by default). Tapping a row opens a sheet; its route reads like a traceroute: numbered hops, one name per hop (never the whole path), what each hop is (node, switch, router, core), the time it arrived in microseconds shown as `0.09 ms`, how long a node's code ran, `* * *` for a node that never answered, and hops never reached marked `not reached`.
- 7.50.0 Map tab is a network monitor: the core and each capability's router as a three-line row (problems first), a router sheet with its switches and nodes and their counters, and Show its traffic. Counters run from the start of the app.

## Reliability (as it stands)
- In-process, at-most-once delivery, no persistence. The alarm path is protected by AlarmManager, not by the network.
- Every handler runs under `runIsolated` with a bounded timeout: an exception or hang is contained and reported to the supervisor; three failures in a row quarantine a capability and the core refuses its packets (critical addresses excepted).
- A capability cannot flood the others: slots and a bounded waiting room per capability, bulk served after normal, critical never queued.
- Every kind of failure has its own typed reply and its own log result (Ok, Busy, No answer, Not recognized, Bad request, No route, Not allowed, Unavailable, Failed), and the tapped sheet shows where a packet stopped.
- The old bus (events) is still in use beside the packet network; ACL rules from manifests are enforced on packets (switch and router checks), set at development.
- Checked on a JVM here (the kernel, rules and Traffic/Map builders); Android code cannot be compiled here, so each zip is built and run on device by the user.

## Still open
- Remaining alarm-ringer slices (restore, the receivers' immediate reads, `decide/` and the excluded-app question), then converting the switch-file calls of 7.41.0 and 7.43.0 and the shared `WakeState` to packets (alert first, then class-end, class-wake, scheduled). task-wake's folders were converted in 7.51.0 to 7.55.0 (see the progress file).
- Crash-loop safe mode (critical nodes only), and running the alarm in its own Android process.
- Per-node thread pools, and a truth test comparing the sender's field names with the receiver's.
- Row colours for the Traffic and Map dots belong to the design system and need their own change; for now the dots are text shapes (coloured circles since 7.56.2).
- Senders address service names, not file paths, for bus events (not started).
- Build-enforced contract-only imports: the `design-system` and `task-storage` hubs remain (`Task` is imported about 70 times).
- One owner for realtime window logic (task-scheduling); move timer ownership out of task-list-screen.
- Rule files beside each folder; alarm-path protection test.
- Dropped and not to be resumed unless asked: the ACL UI, wake host, timer card, accessibility, main page and settings dev screens phases, and the Fluent look.
- On-device checks worth doing: the 7.48.0 filter (summary row, inside choice, badge), the 7.49.0 sheet and its hop lines on a narrow screen, and the 7.50.0 Map tab (core row, critical label, problems first, Show its traffic).
