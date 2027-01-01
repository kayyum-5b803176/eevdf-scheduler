# How to work with the user on the eevdf scheduler (read this first in a new session)

Written 2026-12-25 at versionName 7.70.1. The architecture and history are in `network-architecture-decisions.md`; this file is the working agreement.

## The project
Android EEVDF scheduler app: Kotlin, Gradle multi-module "capabilities", a kernel with the event bus (bus v1) and the packet network (bus v2). Goal: a change limited to one behaviour should not touch other files; capabilities talk only through the bus, the packet network or `AppRoutes` Intent routes, never directly. Latest working copy: version 7.98.23. Source tree is delivered to the user as zips; ask the user for the full source zip if the workspace copy is gone (it is kept at most 30 days).

## Building and testing
- Android code CANNOT be compiled in the workspace (no SDK). Only the kernel and the bus-log pure code run in a JVM harness; the flow tests of a capability can be added to a harness run by listing the pure files. The user builds every zip in Android Studio and pastes compile errors, crash logs or screenshots back.
- Before a zip goes out, compile the changed files without Android and compare the "unresolved reference" names with the version before: a name that is new and not an Android or library name is a real error (7.75.0 shipped with one).
- Convention: when the user says "next", "continue" or "code", everything shipped before has been built and run on a device. Only the zip just handed over is uncompiled.
- Always tell the user the Android code was not compiled. List only the few CRITICAL device tests, in simple words.
- Checks before shipping: kernel + bus-log tests (`/tmp/runall.sh` in the old workspace: kernel main + listed bus-log pure files + tests), `bash scripts/check_architecture.sh` (PASS), a Kotlin syntax check of changed Android files. If the workspace tools are gone, rebuild an equivalent JVM run from the Gradle distribution's Kotlin compiler and JUnit jars.
- Architecture guard facts: kernel file ceiling is 15 (all used, so new kernel types go into existing files); source files over 1000 lines are blocked except those in `scripts/file-size-baseline.txt` (that list may only shrink; `sync-coordinator.kt` must stay at 1181 lines).

## Delivery rules
- Export changed files only, folder structure preserved. Zip name `{version}_{kebab-slug}.zip`; send with SendUserFile.
- Every change goes into a zip with its own version, build settings and small config lines too. Never ask the user to paste lines by hand (user, 2026-12-26).
- Version: bump versionName major.minor.bug by what changed. A fix is a bug (patch) bump. NEVER touch versionCode.
- Every released version gets an entry in `docs/manual/CHANGELOG.md`, newest first, above the previous one. Say when nothing is deleted.
- File deletions go in `scripts/apply-<version>-deletions.sh` (`set -uo pipefail`, `cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1`, `rm -f` lines, safe to run twice, chmod +x) and the script goes in the zip. When a layout is deleted, lower `scripts/layout-ceiling.txt`.
- Never remove something the user did not ask to remove. A reverted file must be in the next zip.
- Uploaded files are originals: work on a copy.

## Before coding
- Always show an example UI or diagram of what is changing before coding ("text output ui" monospace mocks are accepted). "code", "next", "continue" or "all correct" confirms. "don't code" means analysis or mocks only.
- Do work in phases and get approval so the user knows what is being done; explain why each phase is needed in simple points.
- For risky alarm-path work show the mock and wait.

## Code and UI rules
- No hardcoded dp, padding or text sizes in code (named dimens). Pages are YAML (`*.screen.yaml` + `ScreenActivity`); activities never build views.
- Card rule: any description on a card goes behind the `i` icon. Text/number input is per row (inline). Bottom sheets are for status, multiselect or something custom.
- Don't change icons, only styles. Tabs show only their name, no counts.
- A sheet `Line` gives its label whatever width the value leaves, so keep sheet values short.
- Kotlin/Android gotchas: a Hilt qualifier cannot be a typealias; an override may not re-declare defaults; backticked test names cannot contain `:`; rename seds must cover all case forms; avoid experimental `getCompleted()`.

## Naming standard
"bus v1" = the event bus, "bus v2" = the packet network, the page is the "bus log" (tabs Traffic, Map, Rules). Retire the labels "net", "network", "event" as bus names, and retire "group": use "unicast" and "multicast".

Hardlinks and symlinks follow `docs/manual/LINK-RULES.md` (7.98.12): 15 rules, the bugs that are known, and the six steps to their own box. A fix takes its bug out of that page and its line out of `HardlinkRulesTest`.

The bus is a network and is there to show where data goes and where it stops. Use the words of a network and no others (user, 2027-01-01): node, switch, router, core; a packet is **unicast** (one receiver, which replies) or **multicast** (everyone who joined the group); a **socket** is a connection, opened once and then asked directly. "Event" is only the old bus v1. In the bus log a thing that happened and a thing that exists are never mixed (7.98.16): Traffic is what was sent, Map is who is there, Sockets is who is connected to whom, Rules is who may. Do not add numbered layers or new words to that page; it has the form of Wireshark and PCAPdroid.

A bus v2 message is called `owner.thing.action`, or `owner.action` when the thing would repeat the owner: `wake.card.show`, `sync.start`. The 11 rules are in `docs/manual/NAMES.md` (7.93.0) and the build checks them. In short: only dots, a `/` is always a file and never a bus name, also in comments, docs and chat; the owner is the `shortName` of the manifest; the action is a word of `enum class Action`, a new one needs the user's approval first; a report is `thing.changed`, shown as `alarm.changed → vibration`; every name has its explanation in the manifest; a name between capabilities is permanent (`docs/manual/RETIRED-NAMES.md`). In code the address still has the capability's id and folder, `Address("multi-device-sync", "alarm", "wake.check")`; the folder is no part of the name.

## Decisions still in force
- Total time, run count, used quota, used deadline budget, load and the fairness number (VRT) are worked out from the presses, and written only by `task-storage`'s `account/` folder (since 7.95.0, load since 7.96.1, VRT since 7.97.0). A feature never adds to them; it only lets Start and Stop be pressed. The build check stops a second writer. VRT = seconds run divided by the weight + the moves (table `vrt_move`: new, woke, slot, home, weight). Whoever places a task sends `moveVrt`; a new reason is one word in `MoveReason`.
- Every sub-folder has a switch (`<folder>/<folder>-switch.kt`), and it is the only way in, no direct call (the user, 2026-12-31). It opens packets for work and sockets for quick math. All data passes node, switch and router, packets and questions through a socket alike, and is counted there in ONE metric: in and dropped at a hop, got, failed and lost at a node (the user, 2027-01-01). A socket is the inner layer that runs over them. Never a second unit on one page, and no traffic that the Map does not show. One packet carries the whole job, never one number: a packet costs about 0.01 ms here, a direct call 0.003. Done: `account`, `task-scheduling/fair` (VRT). To do: the other rule folders, `task-storage/scheduling` and `logic`, and the folders of the other capabilities.
- Rocket rules (the user, 2026-12-31): every part has a reason and is a closed box; others see only its plug. The bus has two connections: a packet for work that takes time or can fail, and a socket (7.98.0, `network/socket.kt`) for answers needed at once. A box puts its socket, question and answer into `<folder>/<x>-plug.kt` and answers in `<folder>/<folder>-switch.kt`. The first is `task-scheduling/quota`, closed since 7.98.1: copy its three files for the next box. What an asker stores must have a "not known" answer, so that a missing box never writes zeros. A socket is always counted and seen in the Sockets tab; a blind connection is not allowed.
- Imports between capabilities may only go down (`scripts/weld-baseline.txt`, 596 at 7.98.13); a plug does not count.
- "Where is this task" is asked of the place box (`PlacedTasks`), never read from `parentId` or a type of link: `scripts/home-baseline.txt` may only go down.
- Run ALL kernel tests before a zip, `FolderSwitchTest` and `ManifestTruthTest` too: they read the whole project. 7.97.0 went out with the first one failing.
- What waits is in `docs/pending/`: look there before proposing something, write there what the user puts off, with every measured number.
- One box per version; the next one only after the user's phone test.
- Never merge different jobs into one file or function to save lines (the user, 2026-12-31). Many lines in one box are fine; split them into small files in the same folder, one job each. Closing a box does not rewrite its rule.
- Before asking the user to choose, test the options: does it survive the worst situation, is it fast, can it be extended. Ask only when still stuck, with a text UI example.
- Who does what (agreed 2026-12-31): `task-storage` is the memory (tasks, presses, runs; keeps them safe, decides nothing), `task-scheduling` the brain (all rules: VRT, lag, order, next task, quota, deadline, realtime, sleep, waiting slots; pure math), `countdown-timer` the heart (start, pause, count, expire), screens only show and pass on taps. Moving there step by step; quota and deadline (7.95.1, 7.96.2), the order (7.96.0), load (7.96.1), sleep and waiting slots (7.96.3) are done; VRT (7.97.0) too. In `task-scheduling` each rule has its own folder, tests too: `quota`, `deadline`, `realtime`, `fair`, `shares`, `load`, `sleep`, `slots`, `next`; whoever changes one rule works in one folder. A new capability only when a job has no home.
- New capability = new folder, no change in an existing one (7.90.0): `scripts/new_capability.sh`, slots and plugs in the manifest, `docs/manual/ADDING_A_FEATURE.md`. Never edit `docs/manual/CAPABILITIES.md` by hand. `accessibility`, `adb`, `bluetooth`, `notification`, `run-history`, `shutdown`, `sound`, `timer-card` and `vibration` are on this way; the other capabilities move one by one, each with the user's approval.
- The sync names no way to other devices (7.91.0): they plug into `sync.connection` and are found by the address, `owner/address`; an address without an owner is Bluetooth's, as saved before. `adb` is not one of them: it reaches other users of the same phone, so the sync asks it by name.
- Alarm rules: the ring never depends on the network (AlarmManager stays the guaranteed path); fail open; alarm endpoints are critical; a ring must never sound without its notification; alarm-ringer never creates notifications itself.
- Cluster/ESPHome goal: nodes must not couple to each other. "Stop splitting" big files (sync-coordinator etc.) must not resume unless asked.
- Fluent look dropped. Earlier dropped phases (ACL UI, wake host, timer card, accessibility, main page, settings dev screens) must not be resumed unless asked.
- Multicast = hint, unicast = truth. A multicast carries no reply; a member that misses one asks the owner by unicast.

## Tone
Be honest about mistakes, don't over-apologise. End the text before each Visualizer call with one short sentence saying the drawing follows. Send a short status line when a long run of tool calls passes without text.
