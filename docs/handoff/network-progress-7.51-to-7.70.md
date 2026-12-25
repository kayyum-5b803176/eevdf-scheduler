# Packet network: progress from 7.51.0 to 7.70.1 and what is next

Continues `network-architecture-decisions.md` (which stops at 7.50.0). Read `00-start-here-working-rules.md` first. Written 2026-12-25; the project is at versionName 7.70.1.

## Progress 7.51.0 to 7.70.1 (each built and run on a device unless noted; written 2026-12-25)

### task-wake onto packets (7.51.0 to 7.55.1)
- 7.51.0 to 7.55.0: the wake notices, dialogs, card and ring calls between task-wake's folders (alert, class-end, class-wake, scheduled) travel as packets; each folder keeps its own live state; one card slot, owned by alert (7.53.0). 7.55.0 device test: all pass.
- 7.55.1: a wake ring never sounds without its notification.

### Bus log (7.56.0 to 7.56.3)
- 7.56.0 to 7.56.2: the page is named "bus log"; every row carries a bus version (`● v2 name` / `○ v1 name`) with a Version filter (V1/V2); status circles are coloured (`RowTone`).
- 7.56.3: the timer owner announces `timer.running-changed` only when running or the current task id changed (it used to chatter every second).

### Protocol roadmap (12 items) and what is done
1 and 2 done earlier; 3 header; 4 and 5 payload schema and codec; 6 to 8 safe repeats; subscribe is realised as multicast; 9 verified sender; 10 link layer; 11 discovery and presence; 12 per-node thread pools and flow control. Items 9 to 12 are not started.
- 7.57.0 packet header: `BUS_VERSION = 2`, `PacketHeader(version, packetId, replyTo, hopsAllowed, deadlineMillis, schema, key)`, fixed 4-byte `Envelope` (`E`,`V`, version u16, never changes), `Reply.Incompatible(speaks)`, `PacketResult.INCOMPATIBLE`, `CoreRouter(speaks = setOf(BUS_VERSION))`. Dual-stack rule (IPv4/IPv6 analogy): an app speaks one or more bus versions; a side that does not speak a packet's version replies Incompatible listing the versions it speaks; no translation; sender-side retry in a common version comes with the link and discovery phases.
- 7.58.0 to 7.58.2 payload schema and `PayloadCodec` (`encode`/`decode` to `Decoded.Packet | Incompatible | Invalid`, `MAX_PACKET_BYTES = 512 KiB`, bad bytes never throw), `Fields.withSchema`; the sheet shows five short header rows and a Size row (`N bytes encoded`, `no payload`, `typed object, can't leave this app yet`).
- 7.59.0 to 7.61.0 typed payloads converted to flat `Fields` (`network/payload-fields.kt`): the foreground claim, the three alarm start/delay/expire requests. `ShowCard` is deliberately NOT converted (internal to task-wake, never leaves the capability). Typed in-process payloads remain allowed.
- 7.62.0 repeat key: `Port.call(key)`, per-endpoint `Repeats` memory (256 answers, 60 s, scoped to sender and key, only `Ok` kept); row `· repeat`. I declined to put a key on the alarm ring: it already has guards and the scheduled-wake key is not unique per ring.
- 7.63.0 limits: route hops against `hopsAllowed` (`Failed("hop limit …")` before sending); `timeoutMillis <= 0` gives `TimedOut(0)`; cancelling the caller cancels the endpoint's work.
- 7.64.0 retry rule: `Repeat {SAFE, ONCE, NEVER}` per endpoint, `Retry(times 1..5, delayMillis)` on `Port.call`; retried only on Busy/Unavailable/TimedOut and if the endpoint allows; row `· retry N`. No app caller opts into key or retry yet.

### Multicast (7.65.0 to 7.67.0) — IP model
- Unicast = `Port.call` to one `Address`. Multicast = `Multicast(domain, name)` (its own type, shown `multicast/timer/running-changed`), `Port.multicast(group, payload, timeoutMillis)` fire and forget returning a `MulticastReceipt` (packet id, members, `refused`, `sequence`, `await()`). One isolated copy per member, each with its own slot and time limit; a failing or hanging member loses only its own copy; nothing is thrown at the sender.
- Membership: `CoreRouter.subscribe/unsubscribe/unsubscribeAll/membersOf/suspendedIn/report/membershipRound/startMembershipRounds`. Declared publisher and subscriber in the manifest (`multicastPublishes`, `multicastSubscribes`, enforced in `AccessRules`; a refused send answers `Denied`, a join without the declaration fails at start-up).
- 7.66.0 soft state: membership is a lease (`MulticastRules`: round 30 s, drop after 3 missed rounds, suspend after 3 failed copies in a row, 32 members per group, 64 sends in flight per group, Busy when over). A delivered copy counts as a report. `startMembershipRounds()` is NOT started anywhere yet (members would need to report).
- 7.67.0 sequence numbers per (publisher, group); a copy carries `fields.sequence` and `fields.missedCopies`; `SequenceWatch` for a member's own gap detection; repair is a unicast to the owner. No scope switch: only "this app" exists until the link phase.
- Bus log: one row per multicast (`● v2 name`, metric `Multicast · 3 of 3 · 4 ms · sender`), orange when a member missed, red when refused; the sheet has a Members list. The old v2 "group" API (`broadcast`, `join`, manifest `joins`, `GROUP_SERVICE`) is still present and unused in the app; remove it only when the user agrees.

### The timer owner on bus v2 (7.68.0 to 7.70.0)
- 7.68.0 `task-list-screen/timer-state` unicast; the owner multicasts `Multicasts.TIMER_RUNNING_CHANGED`; task-wake joins it (endpoint `task-wake/timer-changed`) and asks `timer-state` on every notice. Device test: all working, multicast rows shown.
- 7.69.0 `timer-select`, `timer-start`, `timer-pause` unicasts; task-wake sends select and pause with `post` (no wait). Device test: all working.
- 7.70.0 call-autoswitch reaches the owner through `TimerOwner` (`BusTimerOwner` v1 as the flow's default for its tests, `PortTimerOwner` v2 in the app); `CallSwitchHandler.timerState()`. 29 existing flow tests plus 3 new ones pass in the JVM. Not yet device-tested because of the call issue below.
- Bus v1 still carries: the owner still publishes `timer.running-changed` and answers the four v1 requests (the timer screen's view model reads the v1 topic). The v1 requests are now unused by the app; remove them only when the user agrees.

### Open issue (since before 7.70.0): a phone call switches nothing
- Symptom: when a call arrives the bus log shows only a `call-switch-mode` row and NO `phone.call-state-changed` row (the older versions showed started and ended rows). Settings are fine: Auto switch enabled, call detection enabled, INT slot assigned, Phone permission allowed and used in the last 24 hours.
- The receiver logic (`CallStateReceiver`) has not changed since 6.80.0 apart from logging. 7.70.1 added Logcat lines, tag `CallState`, for every phone broadcast, each reason it stops, the state change, and whether the switch finished. NEXT STEP: the user makes a call with Logcat filtered by `CallState` and pastes it. Reading: no line = Android does not deliver the broadcast (battery/auto-start restriction, possibly the Phone permission screen not telling the whole story); "ignored" = names the setting; "no new start or end" = a stale remembered state hides the start (fix by a reset). If the saved call-switch mode is blue the call switches nothing by design (the mode row's answer would be `false`).
- 7.70.1 not yet reported back.

### Answered design questions worth keeping
- App-to-app (other apps with different signatures and bus versions): each app exports a link service with its own ACL; UID to package to certificate check, certificate pinned on first approval; `<queries>` for discovery on Android 11+; Binder about 1 MB payload limit; same-user scope assumed. An app may speak only the newest bus version and answer older callers `Incompatible`.
- Flat fields: only packets that leave the process must be flat `Fields`; typed objects work in-process.
- The file-copy foreground notification needs a job of at least 16 MB (`SERVICE_FROM_BYTES`).

## Next steps (the user chooses)
1. Resolve the phone-call issue from the `CallState` log (see above), then device-test 7.70.0's call switch (select, pause, start; return after the call; bubble tap).
2. Optional: remove the unused bus v1 timer requests; start membership rounds; remove the old v2 group API.
3. Protocol items 9 to 12: verified sender, link layer (Binder first), discovery and presence, per-node thread pools and flow control. Multicast across apps comes with the link and discovery phases, then bus v1 topics move to multicast one by one.
4. Older open items: alarm-ringer remaining slices, crash-loop safe mode, alarm in its own Android process, per-node thread pools, a truth test comparing sender and receiver field names. Do not resume splitting `sync-coordinator`.

## Data plan agreed 2026-12-26 (after 7.70.1)
- One person, 3 devices with 4 profiles each, one timeline. Every device and profile is a window onto it.
- B1 complete backup (7.70.2, done). B2a (7.71.0, built) saves presses beside the old history and logs differences; 7.72.0 adds the Timeline page; B2b (7.73.0, built) makes history and totals come from them (`TimelineLedger`, the only writer). B2 one timeline: only Start / Stop presses are stored, sorted by time; runs, slice ends and totals are calculated; each press carries a second steady clock (elapsed time + boot) and a number per place. B3a (7.74.0, built) shared clock (`SharedClock`); B3b several devices (7.75.x, built), B3c the dot (7.76.0, built):, green dot = the other side confirmed. B4a settings and menu options (7.77.0, built), B4b shared wakes (rings by the Swarm / Handover choice, answered once). B5 calibration, suggested only when something stays wrong. B6 Timeline page in the overflow menu.
- Later: split the `tasks` table, database only through its owner, the Stop / edit page / once-a-second speed fixes.
