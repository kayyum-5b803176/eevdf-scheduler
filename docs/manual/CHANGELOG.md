# Changelog

Covers the 6.0.0 line. Newest first. Each entry corresponds to one exported
zip; the zip filename is that change's diff, this file is the summary.

## 7.98.32 — after a sync, a hardlink too many goes, never a task

`versionName` 7.98.31 → 7.98.32, `versionCode` untouched. No database change. Bug 17.

- **Two phones, each did one half:** a task could be twice in one group, or a group inside itself through a hardlink. Now the extra hardlink is removed after every sync and when the app starts. The home stays, and of two hardlinks the older one, so every phone keeps the same.
- **Who says what is too many** is the place box, with the same question as before a hardlink is made (`link.place.check`).
- **Checked:** 200 random trees with wrong places, each in two orders: every place rule holds afterwards, no task is lost, both orders keep the same.

## 7.98.31 — a task that is set back to not done starts like a new one

`versionName` 7.98.30 → 7.98.31, `versionCode` untouched. No database change. Bug 16.

- **Before:** it kept the VRT from when it was finished, while the others went on, so it was first in its list for a long time. Now it starts at the average of its list, at every hardlink too.
- **`arrival.kt`** holds the rule "where does a task start in a list", taken out of `task-repository.kt` unchanged; new, moved, woken and now also set back use the same.

## 7.98.30 — the time goes up the whole way, also through two hardlinks

`versionName` 7.98.29 → 7.98.30, `versionCode` untouched. No database change. Bug 6.

- **Started in a hardlink inside a hardlink** (Evening > Project > Read, both hardlinks): the time and the quota go to Project and Evening. Before, only the nearest hardlink was saved, so above Project it went to Project's home, Work.
- **How:** a place is now all its hardlinks, `h2>h1`, the nearest first (`Way` in `task-links/place/way-plug.kt`). It goes through the same fields as before: the row, the selection, a call or wake that comes back, and `door` of the Start press. With one hardlink nothing is different.
- **Quota colour in drill-down** is right for such a row too.
- **Runs before this version stay as they are:** their way was not saved.
- **Every phone needs this version:** an older one does not know a way of two hardlinks and counts such a run to the home groups.
- **Checked** on 3 000 random trees: 31 090 rows, 514 of them inside two or more hardlinks; the way of each is what is above it on screen; 16 690 rows in drill-down, none with another colour. Not built for Android here.

## 7.98.29 — the build finds the logic gate

`versionName` 7.98.28 → 7.98.29, `versionCode` untouched. 7.98.28 did not build: `task-links`, `task-scheduling` and `task-storage` named the module `decision`, which was renamed to `logic-gate` before the zip. Three build files; no code changed.

## 7.98.28 — one logic gate decides who is hidden

`versionName` 7.98.27 → 7.98.28, `versionCode` untouched. No database change, nothing looks different; going back is installing 7.98.27. The core only: no new feature uses it yet.

- **New capability `logic-gate`**, an OR gate: many features give a yes, one yes is enough, and it is known who said it. Sleep, slots and "every group it is in is hidden" each give their own reason (`scheduler.sleep.give`, `scheduler.slot.give`, `link.group.give`); the task storage asks one question, `gate.hidden.read`, and knows none of them.
- **A new feature that hides tasks** is one new folder that plugs into `gate.hidden`. It can hide on one tab only, say when to look again, and report a changed setting with `hidden.changed`. How: `ADDING_A_FEATURE.md`.
- **New action word `give`:** a feature gives its reason for a decision that many make together.
- **Gone: `scheduler.sleep.read`.** Nobody asks it any more; the sleep box no longer asks the slots box.
- **One reason does not answer:** it hides nothing, the others still count, and nothing that follows from it is stored. Before, all tasks were shown.
- **Files:** `hidden-plug.kt` is the only file of the gate that belongs to this app. `shown-tasks.kt`, `look-again.kt` and `task-plug.kt` in task-storage, `tab-tasks.kt` in the list.
- **Checked:** the real repository, 78 788 lines of random steps, and the real lists on 3 000 random trees (62 253 rows), the same as 7.98.27. Not built for Android here.

## 7.98.27 — found where it is shown, also while the home is hidden

`versionName` 7.98.26 → 7.98.27, `versionCode` untouched. No database change; going back is installing 7.98.26. Step 4 of the places layer, bug 18.

- **Kind filter of the Queue:** a task whose home group is hidden is listed at its hardlink, with the groups above it. Still once.
- **Tap on a symlink** goes to the place that is shown, in the outline and in drill-down. Before, it opened the edit page or an empty level when the home group slept.
- **Wake alarm:** a sleeping group is worth an alarm when a deadline or realtime task is in it at any place, not only at its home; the wake is dated by the group that woke.
- **One answer for all:** `ShownPlaces.way` says which rows lead to a task. The filter, the tap and Locate use it; each had its own walk up the homes.
- **A home in a finished group** is in no list, so who looks for the task now takes its hardlink.
- **Checked** on 3 000 random trees, with and without sleepers: 22 577 matches of the filter and 21 611 taps, none wrong.

## 7.98.26 — quota in one place, for every list

`versionName` 7.98.25 → 7.98.26, `versionCode` untouched. No database change; going back is installing 7.98.25.

- **A row shows that a group above it is over its quota, or nearly,** on the Deadline, Realtime and Fair tabs, in drill-down, and on the Sleep, Wait and Wake tabs too. Until now only Queue and Schedule as an outline did.
- **Why it was missing:** each list worked it out itself. Now no list knows about quota: `quota-marks.kt` marks every list last, from the rows above, and for the first rows from the groups that the place box says are above. A new list, tab or type of link has it without doing anything.
- **As before:** an arrow, a finished task, and everything with groups switched off show only their own quota. Which colour wins (running, deadline, realtime, quota) is unchanged.
- **Checked** on 3 000 random trees: Queue and Schedule show the same as 7.98.25 in every row; 11 164 rows on the class tabs, all as on Schedule; 10 542 rows in drill-down, 34 other, all a hardlink inside a hardlink (bug 6).

## 7.98.25 — class tabs with real numbers, arrows to finished tasks

`versionName` 7.98.24 → 7.98.25, `versionCode` untouched. No database change; going back is installing 7.98.24. Step 3 of the places layer.

- **Deadline, Realtime and Fair tabs:** every row has its real share (`RS`), and every group its `G:` and `T:`. They were 0. The numbers are those of the Schedule tab, not of the rows that the tab leaves over. Bug 14.
- **A symlink to a finished task** keeps the name and is dimmed; "Broken link" is only for a deleted one. Bug 10.
- **When a home is deleted,** the oldest hardlink becomes the home, and with the same age the lowest id, so every device takes the same one. Bug 13.
- **Bug 11 was no bug:** the card of a symlink shows the time of its target already.
- **Checked** on 3 000 random trees: 11 164 rows on the class tabs, all as on the Schedule tab; 2 184 arrows, all right.

## 7.98.24 — a group counts what is seen in it

`versionName` 7.98.23 → 7.98.24, `versionCode` untouched. No database change; going back is installing 7.98.23. Step 2 of the places layer.

- **`G:` and `T:` on a group** are the groups and tasks that are seen when everything in it is open: hardlinks too, and what is inside them; not what a hardlink hides, not what sleeps, not symlinks. Bug 4 of LINK-RULES.md.
- **New question `link.content.count`** (`place/count.kt`), asked once for a list. Each type answers whether its places count. The list builder's own counting is gone.
- **The time was right.** Bug 5 was about `childTotalRuntime`, a sum that was worked out for every row and shown nowhere; it is removed. `TRT` comes from the history, as before.
- **Checked** on 3 000 random trees in the real lists: 14 382 group rows, each with the number of the rows under it.

## 7.98.23 — the place box: a feature no longer knows the types of links

`versionName` 7.98.22 → 7.98.23, `versionCode` untouched. No database change; going back is installing 7.98.22. Run `scripts/apply-7.98.23-deletions.sh` once after unzipping: files moved. Not compiled for Android here.

- **`task-links/place/`** has the rules for every type of place (shown, path, hidden with its groups, allowed, loops). It asks each type through its switch: `home/`, `hardlink/`, `symlink/`. Other capabilities ask only `place/`.
- **What a type must answer** is in `kind-plug.kt`, without defaults: where its places are, whether the task is really there, whether the place has its own VRT. A type that does not answer does not build.
- **`KindsTest`** takes every type through the rules, and one more that only the tests know: "fuse", places found by a rule and saved nowhere. Sleep, wake, the pause, a new start and Locate work with it and have no line about it.
- **`place-store.kt`** in `task-storage` is the one place that reads the links of every table. Sleep, history, order and the screen pass on what it gives, instead of the hardlinks.
- **New check in the build guard:** lines that read the home or a type of link directly may only get less. 195 and 514 lines before, 190 and 444 now.
- **Names:** `link.place.read` is new, `link.place.check` replaces `link.hardlink.check`; `link.hardlink.read` now gives only the places of hardlinks, for `place/`.
- **Repaired on the way,** a mistake of 7.98.22: a task started inside a hardlinked group went on when that group itself went to sleep and the task had another place. It pauses now.
- **Box or one type missing:** nobody says "these are all places", so nothing that follows from it is stored, as before.
- The same as 7.98.22 on 3 000 random trees in the real lists, with and without sleepers, and in the random sleep, wake and slot steps. A list of 341 tasks with 20 hardlinks costs 0.05 ms, as before.

## 7.98.22 — each place follows its own group

`versionName` 7.98.21 → 7.98.22, `versionCode` untouched. No database change; going back is installing 7.98.21. Not compiled for Android here. Step 3 of 6, third part; rule R6, decided by the owner of the app. Bug 3 of LINK-RULES.md is repaired.

- **A group sleeps, and only the places in it disappear.** A task with its home in a sleeping group stays in every awake group where it has a hardlink. When the task itself sleeps, is done or waits for a slot, it is hidden at all its places, as before.
- **The timer** pauses when the group it was started from goes to sleep, and goes on when another one does. The same after a sync.
- **New question `link.shown.read`** in the hardlink box (`shown.kt`): who is hidden with its groups. The sleep box now only says who is asleep or waits itself (`scheduler.sleep.read`); its own search for a sleeping group above is gone, and so is the copy of it in `class-wake-planner.kt`.
- **Which place is on screen** is answered by `ShownPlaces` in `task-storage`, next to `PlacedTasks`: for the pause, for a new start, and for Locate, which opens the groups above the hardlink when the home is hidden.
- **A task whose own sleep ends** while its home group sleeps comes back at its hardlink at once.
- **A hidden home is not counted with:** pinned weight and order of such a task are not worked out from its home list, which is empty then.
- **Changed on the way:** a task put to sleep inside a group that sleeps already keeps its real lag; before, 0 was saved.
- **Box missing:** every task is shown, sleeping ones too, and nothing that follows from it is stored, as when the sleep box is missing.
- Tests: 200 random runs on the real repository now look at R6 too, and find the old bug when it is put back. 20 000 random trees for the rule. 3 000 random trees in the real lists: the same where nobody sleeps; 42 differ as wanted. Random sleep, wake and slot steps: the same, but for the lag above.

## 7.98.21 — path.read: the box answers which groups are above a task

`versionName` 7.98.20 → 7.98.21, `versionCode` untouched. No database change; going back is installing 7.98.20. Not compiled for Android here; no new compile message except the injected line in `application-entry.kt`, whose library is not here. 215 tests of the kernel, 19 of the box, 103 older ones of the storage. Step 3 of 6, second part.

- **New question `link.path.read`** in the hardlink box (`path.kt`): from a place up to the top list, through the hardlink it was started from.
- **Three own searches are gone:** in the run history (`TimelineBook.groups`), for the quota warning (`findAncestorChain`) and for Next.
- **Same answers:** 200,000 random trees for the run history and for Next, 0 different. Quota warning, 25,607 places in 3,000 random trees: every normal place the same. 140 places differ, all with a hardlink inside a hardlink, or a symlink in a group that has a hardlink too: the old search took the first way it found, now it is the home.
- **Box missing:** the run history stores nothing and works everything out again at the next look, the presses are safe; no quota warning; Next stays in its own list.
- **Start of the app:** the box is made before the run history, which asks it at once (`application-entry.kt`).

## 7.98.20 — hardlink.read: the box answers where a task is shown

`versionName` 7.98.19 → 7.98.20, `versionCode` untouched. No database change, no change in behaviour; going back is installing 7.98.19. Not compiled for Android here; no new compile message. 3,000 random trees with hardlinks, symlinks and hide rules, 61,928 rows in every list, tab and drill level, drawn with the old and the new code: identical. The random steps on the real `TaskRepository` as before; 104 older tests, 15 new or extended. Step 3 of 6, first part.

- **New question `link.hardlink.read`** in the hardlink box: one list of places, homes and hardlinks alike (`places.kt`). Asked once for a whole list.
- **The old rule is gone:** `withMemberships` in `task-storage`, which the list and the repository each called for themselves. `PlacedTasks` turns the box's answer into tasks; it holds no rule.
- **Who only carries the id of a place** (wake, call, card, timer, edit page) needs no change, and the order of the rows (`hoist-ranker.kt`) neither.
- **Box missing:** each task is shown at its home only; nothing is deleted.
- A list of 341 tasks with 20 hardlinks costs 0.06 ms, before 0.02 (on a computer).
- New in `docs/pending/`: `bus-log-truth.md`, what the bus log cannot tell yet.

## 7.98.19 — all data is counted at every switch and node

`versionName` 7.98.18 → 7.98.19, `versionCode` untouched. No database change; going back is installing 7.98.18. Not compiled for Android here; the changed files are kernel files without Android and were compiled. 215 tests of the kernel, 69 of the bus log page.

- **One metric in the Map.** A question through a socket is data that goes through the switch to a file, as a packet is, so it is counted in the same numbers: in and dropped at every switch and router and at the core, got, failed and lost at the node. Since 7.98.0 that traffic was missing in the Map; 7.98.18 counted only the making of a connection, so a switch said "3 in" with nothing below it.
- **Every box is a node:** `task-scheduling` has 8 switches and 21 nodes.
- **It adds up:** at every switch of a box, in = got + dropped. A test checks it on 200 random networks.
- **As fast as before,** 23 to 29 ns for a question on a computer. Each connection counts its questions, as it did; the Map adds them to every hop on the way when it is opened.
- The Sockets tab stays for what the Map does not say: who is connected, the state of the line, the last question.
- **Rules:** since 7.98.0 every box was marked "no answerer is registered now", although it answers, because the page knew only who gets packets. Right now.

## 7.98.18 — a connection passes the switch, once

`versionName` 7.98.17 → 7.98.18, `versionCode` untouched. No database change; going back is installing 7.98.17. Not compiled for Android here; the new compile messages are Android names only. 213 tests of the kernel (2 new), 69 of the bus log page.

- **A socket is connected the way a packet travels:** from the asker's switch and router over the core to the box's router and switch. Each of them counts it once, and the one that does not allow it stops it there and counts that as refused. The questions afterwards go straight to the box, as before, and no hop counts them.
- **The Map counts every switch.** `task-scheduling` showed 1 switch, the one that gets packets; it has 8. A box is there from the start, also while nobody asks it.
- **The Map knows nothing about sockets any more:** `network-map.kt` is the file of 7.97.0 again. `task-links` has its row because connections arrive there.
- The rule in the handoff file says now what is true: every folder has a switch, the only way in; it opens packets for work and sockets for quick math. `task-scheduling/next` is the one rule folder without a switch.

## 7.98.17 — sockets are out of the log of the packets

`versionName` 7.98.16 → 7.98.17, `versionCode` untouched. No database change; going back is installing 7.98.16. Not compiled for Android here; no new compile message. 211 tests of the kernel, 70 of the bus log page. The same messages through the page of 7.97.0, before sockets, and this one give the same Traffic and Rules, and the same Map with the row of `task-links` more.

- **Sockets no longer write rows into the log** that holds the last 500 messages. They were hidden on the page since 7.98.16 but still took places, so Traffic had less history, and each of them drew the page again once a second.
- **`bus-log.kt` is the file of 7.97.0 again**, without a trace of sockets. Less code in the bus, nothing new.
- **Nothing is lost:** the reason of a failure, the question that caused it, the file and line, and now also when it was, are with the socket's own counters, in the Sockets tab.
- The Sockets tab looks at the counters once a second while the page is open.
- The row was written on the thread that asks, often the screen's, 0.25 to 0.6 ms on a computer: the known flaw in `docs/pending/scroll-speed.md` is gone.

## 7.98.16 — sockets have their own tab

`versionName` 7.98.15 → 7.98.16, `versionCode` untouched. No database change; going back is installing 7.98.15. Only the bus log page changes, the bus itself does not. Not compiled for Android here; no new compile message. 70 tests of the page.

- **Something that happened and something that exists are no longer mixed.** A packet has a time and is in Traffic; a socket has a state and counters and is in the new tab **Sockets**, as in Wireshark (packets and conversations) and PCAPdroid.
- **Traffic and Map are as they were before 7.98.0.** No socket in either, the layers button is v1 Events and v2 Packets again. What 7.98.15 added there is gone (the kind at the start of the second line, the sockets on the routers).
- **Sockets:** one row for each connection, who asks and who answers, with open, closed or missing on the right. Those with a problem come first. A tap opens the same sheet as before, with Watch every question.
- **Nothing is missed in Traffic:** its first row says "1 socket has a problem: see Sockets".
- **Map:** a capability that only answers sockets, as `task-links`, keeps its row.

## 7.98.15 — the bus log speaks the words of a network

`versionName` 7.98.14 → 7.98.15, `versionCode` untouched. No database change; going back is installing 7.98.14. Only the bus log page changes, the bus itself does not. Not compiled for Android here; no new compile message. 70 tests of the page.

- **Map: every capability has its router.** One that answers only through sockets, as `task-links`, had no row, and 22 socket rows stood between the core and the routers. A socket is now on the router and switch that answer it: "1 switch · 0 nodes · 2 sockets". Show its sockets on the router's sheet opens them, with Watch every question as before.
- **A socket with a problem** marks its router, which comes first and says which socket and why.
- **Traffic says what each row is.** The second line starts with Unicast, Multicast or Socket.
- **A socket that works is no longer in Traffic**, because it sends no packets. It shows when it fails, and while it is watched. The first row counts packets only, and the problems of both.
- **Layers button:** v1 Events, v2 Unicast, v2 Multicast, v2 Sockets.

## 7.98.14 — moved tasks start fair, lost groups come back

`versionName` 7.98.13 → 7.98.14, `versionCode` untouched. No database change; going back is installing 7.98.13. Not compiled for Android here; the new compile messages are Android names only. 10 tests of the box, 55,000 random steps on the real `TaskRepository` and a real SQLite, and the 5,400 older random steps with the same result as before.

- **A moved task starts at the average of its new list** (bug 8), as a new one does. It kept the VRT of its old list: moved from a list at 5 to one at 1000 to 1200 it was first for a long time; now it starts at 1100. A sleeping one is placed when it wakes. New reason `move` for a VRT change.
- **Deleting a group takes its finished tasks too** (bug 9). They stayed behind in a group that was gone. A task that is also a hardlink outside that group stays, in that place.
- Found by the random steps: a task with two places inside the same deleted group stayed behind without a group. Repaired.
- **Groups inside each other are shown again** (bug 15). When the app starts and after a sync, one of each such loop goes back to the top list with everything in it; every phone takes the same one. New question `link.home.select` in the hardlink box.

## 7.98.13 — hardlink.check: where a task may go

`versionName` 7.98.12 → 7.98.13, `versionCode` untouched. No database change; going back is installing 7.98.12. Not compiled for Android here; the new compile messages are Android names only. 6 tests of the box, the random steps on the real `TaskRepository` and a real SQLite (every step that is not allowed is refused, and no other), and the 5,400 random steps without hardlinks as before. Step 2 of 6.

- **New capability `task-links`** with its first box, `hardlink/`. One question, `link.hardlink.check`: may a task be in these groups? Not when the group is the task itself or inside it, and not when the task is there already.
- **Repaired:** choosing a group's own subgroup as its parent made both disappear, and the save never ended (bug 1). A task could be twice in one group, a group inside itself (bug 2).
- **Edit page:** the group picker leaves out the groups that are not allowed. **Links page:** "Already in this group"; its own loop check is gone.
- **Storage is the last guard**, with sleeping and finished tasks counted too. A wrong group is not taken over, everything else is saved.
- **Box missing:** new tasks and the top list work, no task changes its group and no hardlink is made; the pages say so.
- Saving and deleting end now, also when two groups are inside each other already. Showing such groups again follows in 7.98.14.

## 7.98.12 — the rules of hardlinks and symlinks, and a test that looks for bugs

`versionName` 7.98.11 → 7.98.12, `versionCode` untouched. The app itself is the same: only a page, a test and the test's two libraries in `task-storage/build.gradle.kts` (both were in the version list already). Step 1 of 6 to a box for hardlinks and symlinks. Not compiled for Android here; the test ran here on the real `TaskRepository` and a real SQLite, with small stand-ins for Room and Robolectric.

- **One page of rules.** `docs/manual/LINK-RULES.md`: 15 short rules. Each place of a task follows its own group; a symlink is only an arrow and shows the time of its target.
- **14 bugs found**, with what you see, why, and the step that fixes it. Worst: choosing a group's own subgroup as its parent in the edit page makes both disappear and the save never ends.
- **A test without a phone.** `HardlinkRulesTest` takes random steps and looks at the rules after each one. It knows which rules are broken today and fails when another one breaks, and when one is repaired but still on its list.

## 7.98.11 — sleep, wake and slots count the hardlinks too

`versionName` 7.98.10 → 7.98.11, `versionCode` untouched. No database change; going back is installing 7.98.10. Not compiled for Android here; no new compile message. On the real `TaskRepository` with a real database: 400 random lists with hardlinks, every task comes back with the lag it left with (before: 92 did not); the 5,400 random steps without hardlinks as before.

- **One list for all.** Who goes to sleep, wakes up or gets a slot is measured against what the list shows: its tasks and its hardlinks, without what is hidden. New tasks and new hardlinks do that since 7.98.10.
- A task that got its slot started at the average of the real tasks only; with one at 10 and a hardlink at 50 at 10, now at 30.
- A task that sleeps during the update took its lag along by the old rule; it may come back a little off, once.
- Nothing changes in the top list and in groups without hardlinks.

## 7.98.10 — a new task counts the hardlinks of its list

`versionName` 7.98.9 → 7.98.10, `versionCode` untouched. No database change; going back is installing 7.98.9. Not compiled for Android here; no new compile message. Seven cases of the real `TaskRepository` on a real database, and the 5,400 random steps without hardlinks as before.

- **One list for both.** A new task and a new hardlink in the same list start at the same VRT. Until now a new task looked only at the tasks that are really in the group: with one of them at 10 and a hardlink at 50 it started at 10, now at 30.
- Nothing changes in the top list and in groups without hardlinks. Tasks that exist keep their VRT.
- Not changed: a task that wakes up, goes to sleep or gets its slot still looks at the real tasks of its list only.

## 7.98.9 — a hardlink starts like a new task

`versionName` 7.98.8 → 7.98.9, `versionCode` untouched. No database change; going back is installing 7.98.8. Not compiled for Android here; no new compile message. Seven cases of the real `TaskRepository` on a real database, and the 5,400 random steps without hardlinks as before.

- **One rule.** A new hardlink started at the plain average of its list, a new task at the average by weight. Both ask the fair box now (`scheduler.place.read`). With a task of weight 1 at 0 and one of weight 9 at 100 a hardlink starts at 90, before at 50.
- **Only what is in the list counts.** Hardlinks of sleeping or finished tasks and tasks that wait for a slot were in the old average too; one task that waited at 800 pulled the start from 20 to 410.
- When the fair box does not answer, the hardlink is saved as the last of its list, as a new task is.
- Hardlinks that exist keep their VRT.

## 7.98.8 — the fair box is closed

`versionName` 7.98.7 → 7.98.8, `versionCode` untouched. No database change; going back is installing 7.98.7. Not compiled for Android here; no new compile message. 327 tests of the rules, storage and wakes, 205 of the kernel, 93 of the sync. Old against new: 200,000 random lists (lag, virtual deadline, start, wake, sleep lag, RL numbers), 5,400 random steps of the real `TaskRepository` on a real database, and the account's 15,120 comparisons: no difference.

- **One door.** The EEVDF rules are `internal` in `task-scheduling/fair`. Others ask `FairPlug`: `scheduler.lag.count` for lag and virtual deadline of all tasks, `scheduler.place.read` for where a new or woken task starts, `scheduler.lag.read` for what a task takes along to sleep, `scheduler.rank.read` for the RL numbers. The VRT stays the packet `scheduler.vrt.read`.
- **One file for each job.** `eevdf-scheduler.kt` (average, lag, virtual deadline), `placement.kt` (coming and going), `relative-lag.kt` (RL numbers), `vrt-rule.kt` (VRT from runs). The rules are the same lines as before.
- **When the box does not answer.** Nothing is stored that follows from it: no sleep, no wake, no slot from the queue, lag and deadlines stay. A new task is saved as the last of its list, so that it takes nothing from the others. The RL numbers are not shown.
- `next/order-rule.kt` still uses the rules of this folder directly; that is cut when its box is closed.
- Imports between capabilities: 598 → 597.

## 7.98.7 — the shares box is closed

`versionName` 7.98.6 → 7.98.7, `versionCode` untouched. No database change; going back is installing 7.98.6. One file is no longer used: `scripts/apply-7.98.7-deletions.sh`. Not compiled for Android here; the new compile messages come only from missing Android types, and the two changed lines of text were compiled by themselves. 326 tests of the rules, storage and wakes (29 of them, for hardlinks, run here for the first time), 205 of the kernel, 93 of the sync. Old against new: 200,000 random lists (984,133 shares, 428,906 weights, the pinned share of the edit page, the fairness), no difference.

- **One door.** The rules are `internal` in `task-scheduling/shares`. Others ask `SharesPlug`: `scheduler.share.read` for the share of each row, `scheduler.weight.read` for what a pinned share would mean (edit page), `scheduler.weight.count` for the weights to save after a change, `scheduler.fairness.read` for the status bar.
- **One file for each job.** `cpu-shares.kt`, `pinned-weights.kt`, `fairness.kt`; the rules are the same lines as before. The fairness through the groups was in the task storage and is in the box now.
- **When the box does not answer.** Rows say `RS: ?`, the status bar `Fairness: ?%`. The stored weights stay as they are. A pinned share can still be saved, but it is not checked against what the others have pinned.
- What the edit page asks through the list's model is in one small file, `edit-page-answers.kt`.
- Removed because nothing used it: `EevdfSchedulerService`, and the average and total weight in `SchedulerStats`.
- `docs/pending/rr-fifo.md`: FIFO and RR are built properly later.
- Imports between capabilities: 598, as before.

## 7.98.6 — the realtime box is closed

`versionName` 7.98.5 → 7.98.6, `versionCode` untouched. No database change; going back is installing 7.98.5. Two files are no longer used: `scripts/apply-7.98.6-deletions.sh`. Not compiled for Android here; no new compile message. 296 tests of the rules, storage and wakes, 205 of the kernel, 93 of the sync. Old against new: 500,000 random tasks and times of a year in four time zones (open or closed, when it closes, when it opens, the time of the alarm), no difference.

- **One door.** The rules are `internal` in `task-scheduling/realtime`. The list, the badge, the order and the wakes ask `RealtimePlug`: `scheduler.realtime.read` says whether the window is open and when that changes. The days are `RealtimeDays` in the plug.
- **One file for each job.** `rt-config.kt` (the window), `rt-policy.kt` (the rules), `rr-state.kt` (round robin), `rt-task.kt` (a task as these rules see it), `wall-clock.kt` (day and second, until now done in the task storage). The rules are the same lines as before; `SchedTask` no longer carries realtime settings.
- **When the box does not answer.** The badge says `RT ?` and the task stays in the list. As for deadlines, the alarm that is set is not taken away or moved later, and waiting wakes and planned ends of that task are kept.
- Removed because nothing used it: `RtSchedulerService`, and in `task-schedule-bridge.kt` a second copy of the round-robin choice. Saving a realtime task no longer clears a round-robin position that nobody ever wrote. The FIFO / RR choice of the edit page is saved as before and still has no effect; its rule is in the box, not connected.
- Imports between capabilities: 618 → 598.

## 7.98.5 — the slots box is closed

`versionName` 7.98.4 → 7.98.5, `versionCode` untouched. No database change; going back is installing 7.98.4. Not compiled for Android here; the new compile messages come only from the missing Android list type. 292 tests of the rules, storage and wakes, 205 of the kernel, 93 of the sync. Old against new: 200,000 random groups (who waits, at which place, who gets a slot, who is hidden) and 5,400 random steps of the real `TaskRepository` on a real database, no difference.

- **One door.** The rules are `internal` in `task-scheduling/slots`. Others ask `SlotsPlug`: `scheduler.slot.read` for who waits and at which place, `scheduler.slot.check` for whether a task that arrives gets a slot at once, `scheduler.slot.select` for who gets the free slots. The limits (1 to 64, usually 4) are `SlotLimit` in the plug.
- **One file for each job.** The rule file is split: `waiting-tasks.kt`, `arrival.kt`, `free-slots.kt`, and `semaphore-rules.kt` with what they share. The rules themselves are the same lines as before.
- **The sleep box asks the slots box** through its socket; it used the rule directly until now.
- **When the box does not answer.** No slot is given or taken and nobody is put to sleep or woken; the lists show every task. A new or moved task is saved and stands at the back of the queue; the next look puts it right.
- Imports between capabilities: 628 → 618.

## 7.98.4 — the sleep box is closed

`versionName` 7.98.3 → 7.98.4, `versionCode` untouched. No database change; going back is installing 7.98.3. Not compiled for Android here; the one new compile message comes from the missing Android list type. 291 tests of the rules, storage and wakes, 205 of the kernel, 93 of the sync. For the first time the real `TaskRepository` ran in the test stand, on a real database: 5,400 random steps (new, sleep, wake, done, slots), old against new, the same tasks, VRTs, slots, lists and announcements after every step.

- **One door.** The rule is `internal` in `task-scheduling/sleep`. The task storage and the Sleep tab ask `SleepPlug`: `scheduler.sleep.read` for who is hidden, `scheduler.wake.read` for who must wake now and who still sleeps.
- **When the box does not answer.** The lists show every task, so nothing vanishes. Nothing is stored that follows from who sleeps: no sleep, no wake, no slot from the queue, no new order. The next pass tries again. A new task is saved all the same. The moon button says "Sleep does not answer, try again".
- **A wake is all or nothing.** Everything is asked before the first save.
- Removed because nothing used it: `SleepRules.asleepIds`. The same walk up the groups was written twice and is there once.
- Imports between capabilities: 630 → 628.

## 7.98.3 — the load box is closed

`versionName` 7.98.2 → 7.98.3, `versionCode` untouched. No database change; going back is installing 7.98.2. Not compiled for Android here; the new compile messages come only from the missing Android list type. 290 tests of the rules, storage and wakes, 205 of the kernel, 93 of the sync. Old against new: 20,000 random timelines (215,180 history rows), 5,000 charts and 500,000 tasks of the status bar, no difference; the account's 15,120 comparisons with the old way of counting show none either.

- **One door.** The rule is `internal` in `task-scheduling/load`. The status bar, the history, the account and the charts ask `LoadPlug`: `scheduler.load.read` for the load at one moment, `scheduler.load.count` for the load after each of many runs. When a stored load stays and when it is worked out anew was decided in the history; it is part of the rule and is in the box now.
- **When the box does not answer.** The status bar says `load: ?`, the charts are empty. A run is saved with its time as always; its load is marked "not known" (-1), is never shown or used, and is worked out at the next look at the presses.
- Removed because nothing used it: `EevdfSchedulerService.getStats`.
- Imports between capabilities: 647 → 630, mostly because the load types belong to the plug.

## 7.98.2 — the deadline box is closed

`versionName` 7.98.1 → 7.98.2, `versionCode` untouched. No database change; going back is installing 7.98.1. Two files are no longer used: `scripts/apply-7.98.2-deletions.sh`. Not compiled for Android here; the one new compile message is an Android name. 286 tests of the rules, storage and wakes, 205 of the kernel, 93 of the sync; 500,000 random tasks get the same deadline answers as from the old functions, and the account's 15,120 comparisons with the old way of counting show no difference.

- **One door.** The rule is `internal` in `task-scheduling/deadline`. The list, the badge, the order, the wakes and the account ask `DeadlinePlug`: `scheduler.deadline.read` for what is left now, `scheduler.deadline.count` for what is used after many runs. The six deadline functions of `Task` are gone. "The period is as long as the deadline when it is not set" was written in three places and is now in the box only.
- **When the box does not answer.** The badge says `DL ?` and the task stays in the list. The account stores nothing. The alarm that is set stays or moves earlier, never later and never away; wakes and ends that wait are kept. Only that one task is affected: sleep and realtime wakes are planned as always.
- **Clearer name.** `scheduler.quota-use.read` is now `scheduler.quota.count`. `count` is a new action word: work out a number from many things, change nothing.
- Removed because nothing used it: `DlBudget`, `SchedTask.dl`, `hasActiveDlDescendant`. The cases of the old `DlBudget` test are in `deadline-switch-test.kt`.
- Imports between capabilities: 651 → 647.

## 7.98.1 — the quota box is closed

`versionName` 7.98.0 → 7.98.1, `versionCode` untouched. No database change; going back is installing 7.98.0. Not compiled for Android here; the one new compile message is an Android name. 187 tests of the rules and storage, 205 of the kernel; 500,000 random tasks get the same answers from the plug as from the old functions, and the account's 15,120 comparisons with the old way of counting show no difference.

- **One door.** The rule is `internal` in `task-scheduling/quota`: nobody else can call it. The rows, the lists, the order "over quota at the end", the strip on the timer card, the statistics and the account ask `QuotaPlug`. The nine quota functions of `Task` are gone.
- **Never a wrong number stored.** The account asks a second socket, `scheduler.quota-use.read`. When the box does not answer it says "not known", the stored use stays as it is, and the next look asks again.
- `HoistRanker` no longer knows what a quota is; whoever orders a list says which tasks go to the end.
- In the task list screen one small file, `quota-asker.kt`, is connected to the box.
- Imports between capabilities: 652 → 651.
- `docs/pending/` is new: what is put off, with its numbers. First: the speed of scrolling, and a watchdog for boxes.

## 7.98.0 — the socket: an answer at once, still seen by the bus

`versionName` 7.97.0 → 7.98.0, `versionCode` untouched. No database change; going back is installing 7.97.0. Not compiled for Android here; the new compile messages are Android names. 205 tests of the kernel (11 new), 67 of the bus log (3 new) and 170 of the rules and storage (5 new); 500,000 random tasks get the same quota through the socket as from the old functions.

- **Socket.** Bus v2 has a second kind of connection, for answers that are needed while something is drawn. The permission is checked once, when it is connected; then a question goes straight to the box. A box that is missing, closed or throws gives an answer that says "not known", so the asker never crashes. After five failures in a row it is closed and tries again every 30 seconds. It cannot stop an endless loop inside a box; it is for quick math only.
- **It is seen.** Every question is counted, one of 64 is timed and kept, and every kind of failure is written to the log with the file and line. The Map has a row for each socket with who asks it, and its sheet can keep every question. Traffic has one row for each connection and result, always the latest, so a list that asks hundreds of times a second does not push the other messages out.
- **First box: quota.** `quota/quota-plug.kt` is what others see, `quota-switch.kt` answers `scheduler.quota.read`. A task row asks one question instead of five functions. When the box does not answer, the row says `quota ?`. The other users of the quota follow in the next version.
- **Imports counted.** The build check counts the imports between capabilities, 652, and stops when there are more. A plug does not count.
- Two folders of 7.97.0 were still reached past their switch. `MoveReason` is in the switch file of `account/` now; the one tie left, the order rule to `fair/`, is listed in the test and may only go.

## 7.97.0 — the fairness number (VRT) follows from the runs

`versionName` 7.96.3 → 7.97.0, `versionCode` untouched. **The database changes** (40 → 41, new table `vrt_move`): make a backup first, and update all devices together. One file is no longer used: `scripts/apply-7.97.0-deletions.sh`. Not compiled for Android here; the new compile messages are Android names. 260 tests of the rules, 93 of the sync, and on a real database with the real network: 15,120 comparisons with the old way of adding (runs, wakes, slots, other weights, hardlinks, old copies, damaged numbers) without a difference, and 40 rounds with three unconnected phones whose data arrived in another order, all with the same VRT in the end.

- **One rule.** VRT = the seconds run, divided by the weight at that time, plus the moves: new, woke up, got a slot, a hardlink became the home, another weight. A move is saved as how far the VRT moved, so a run that arrives late still counts. `VrtRule` in `task-scheduling/fair`.
- **One writer.** The `account/` folder writes the VRT of tasks and hardlinks. The code that added it by hand after a run is gone from the timer, the notice tasks, the start-up recovery and the repository, so a notice that ends with the app closed and a run that another device ended count too. The build check stops a second writer.
- **Nothing old comes back.** A whole-row save keeps the stored VRT, lag and virtual deadline, as it already kept the quota. The Android test for that old bug tested the removed function and is gone.
- **Switches.** `account/` and `fair/` are the first folders of these capabilities with a switch: they are reached by packets only (`task.figures.write`, `task.vrt.write`, `task.vrt-move.create`, `task.press.wait`, `task.order.write`, `scheduler.vrt.read`). One packet carries a whole job.
- **Sync and backup.** The VRT is worked out on every device and no longer sent; the moves are. A backup from before this version brings its VRTs, and the counting begins again from them.

## 7.96.3 — sleep and waiting slots have their own folders

`versionName` 7.96.2 → 7.96.3, `versionCode` untouched. No database change, no change in behaviour. Moved files: `scripts/apply-7.96.3-deletions.sh`. Not compiled for Android here; the new compile messages come only from the missing Android list type. On 60,000 random task trees the old and the new rules give the same 716,559 answers; 253 tests of the scheduling, storage and wake rules and 91 of the sync pass.

- `SleepRules` is in `task-scheduling/sleep`, `SemaphoreRules` in `task-scheduling/slots`, their tests too. All rules of the scheduler are in `task-scheduling` now, except how the fairness number (VRT) is counted.
- The rules see a task as `QueueEntry`, a short list of what they need; `Task` is one, so nothing is copied. For that `task-storage` shows `task-scheduling` to whoever uses it (`api` in its gradle file).
- The slot rule no longer writes into the task. `arrive` answers which slot a task gets, and `TaskRepository` writes it.
- The test "realtime and deadline children queue like everyone else" is gone: the slot rule cannot see the class of a task any more.

## 7.96.2 — one deadline period rule

`versionName` 7.96.1 → 7.96.2, `versionCode` untouched. No database change, no change in behaviour. Not compiled for Android here; no new compile message. 2,000,000 random periods give the same start, deadline and next start as the old copy, and 202 tests of the scheduling and wake rules pass.

- `task-wake` had its own copy of the deadline period math in `class-wake-rules.kt`. It is gone: `DeadlineRule` in `task-scheduling/deadline` answers (`periodAt`, `deadlineAt`, `nextPeriod`), and its tests moved with it.
- A task tells its own `dlDeadlineAt(now)` and `nextDlPeriod(now)`, so `task-wake` asks the task and does no math.
- `class-end-rules-test.kt` failed because two lists of the same names had another order. The app matches them by name; the test does now too.

## 7.96.1 — the load no longer jumps when a task starts

`versionName` 7.96.0 → 7.96.1, `versionCode` untouched. No database change. One file is no longer used: `scripts/apply-7.96.1-deletions.sh`. Not compiled for Android here; the only new compile messages are Android names. 154 tests of the rules (8 new), 91 of the sync, and 6,720 comparisons of all counted numbers on a real database with random runs, old copies and damaged numbers, on one and two phones.

- **The jump.** At Start the app counted the whole time since the last run as work: a load of 1.59 became 35.72 for a task that rested one day, and a first run began at the full load factor. Now the load sinks while a task rests and climbs only while it runs. Start itself changes nothing.
- **One rule, one writer.** `LoadRule` in `task-scheduling/load` is the only load math. The account in `task-storage` writes the load of a task from its runs, like the total time and the quota, and the build check stops a second writer. A copy of a task from an old backup or another device cannot change it.
- **Old numbers.** A stored run whose load no run can lead to is worked out again once, with the runs after it. A run that arrives late from another device corrects the load of the later runs too, so all devices get the same number.
- After Stop the status bar is drawn again when the run is counted, so it does not dip.
- `load-average.kt` in `task-storage` is gone.

## 7.96.0 — one order, the real EEVDF, and what happens over the quota

`versionName` 7.95.2 → 7.96.0, `versionCode` untouched. No database change. Two files are no longer used: `scripts/apply-7.96.0-deletions.sh`. Not compiled for Android here; the only new compile messages are Android names. 176 tests of the scheduling rules (12 new), among them 3,000 random lists against a second definition of EEVDF and 3,000 random quotas; for 40,000 random trees of fair tasks without an empty group the first task on the screen is the one that the old EEVDF chooser of `task-storage` picked. The page of the setting was read by its test; the lists were not run.

- **The order.** `OrderRule` in `task-scheduling/next` is the one order of the app. In each list: deadline, realtime, then fair tasks that are not ahead of the average, by the earliest virtual deadline, then those that are ahead. Before, fair tasks went by the virtual deadline alone, so a task with a short slice could stay first although it had run more than its share. The Fair tab has the same order now. A hardlink stands where its own run time puts it.
- **Over quota.** New choice in Settings > core > system config. a, the default: only the color and the numbers show it. b: it goes to the end of its own list until its quota is back, and comes back by itself; a group moves as a whole; deadline and realtime tasks stay on top. The choice is shared by the sync like the hoist level.
- **Gone:** the two other ways to choose the next task, `selectNextTask` in `task-storage` and `SchedulerService` in `task-scheduling`. No button used them; the first could pick a deadline task without budget.
- The help of the hoist level said that it does not change what the app picks next. Next and Auto follow the order that is shown, and the help says so.

## 7.95.2 — one folder for each scheduling rule

`versionName` 7.95.1 → 7.95.2, `versionCode` untouched. No database change, no change in behaviour: only places. Files moved: `scripts/apply-7.95.2-deletions.sh`. Not compiled for Android here; no new kind of compile message. 500,000 random tasks give the same answers as before.

- `task-scheduling` has a folder for each rule: `quota`, `deadline`, `realtime`, `fair`, `shares`, and `next`, which puts them together. The tests have the same folders. Whoever changes one rule works in one folder.
- `sched-config.kt` held two rules and is now `realtime/rt-config.kt` and `deadline/dl-budget.kt`; the round-robin memory is `realtime/rr-state.kt`.
- `eevdf-scheduler-test.kt` runs again; it asked for a helper that had moved. All 100 tests of the capability pass.

## 7.95.1 — quota and deadline rules live in task-scheduling

`versionName` 7.95.0 → 7.95.1, `versionCode` untouched. No database change, no change in behaviour. Two files moved: `scripts/apply-7.95.1-deletions.sh`. Not compiled for Android here; there is no new compile message. Old and new code gave the same ten answers for each of 500,000 random tasks, and the account test of 7.95.0 passes as before.

- `QuotaRule` and `DeadlineRule` in `task-scheduling` are the only place of these two rules. `Task` had its own copy, the account of 7.95.0 another one, and `QuotaBudget` a third that only tests used; it is gone, and its tests check the rule itself.
- `task-storage` keeps the runs and writes the numbers; how much a run uses up is asked from `task-scheduling`, as a direct call.
- First step of a clear split: `task-storage` remembers, `task-scheduling` decides. Next: one "next task" and one order.

## 7.95.0 — one account for total time, quota and deadline budget

`versionName` 7.94.6 → 7.95.0, `versionCode` untouched. No database change, nothing is deleted. Install it on every device. Not compiled for Android here; the only new compile messages are names of Android and Room. The real ledger, account and task table code ran on a real SQLite: 1,680 random runs (stopped, run out, app closed), with old copies of the rows written back and numbers damaged on purpose; 6,720 comparisons with a separate copy of the old way, none different. Two phones that got the same presses in another order end with the same numbers. 25 tests of the arithmetic (10 new) and 91 of the sync.

- Used quota and used deadline budget are worked out from the Start and Stop presses, as the total time since 7.73.0. Before, the screen reported each run, and three kinds were lost: a notice task that ended with the app closed, a run that ended because another device started a task, and a pause whose save came after the credit.
- New folder `account/` in `task-storage`: `run-usage.kt` (the arithmetic), `run-account.kt` (when and what), `account-dao.kt` (the only writes).
- Nobody has to tell it: it watches the `tasks` table. New quota, sync, restore or a damaged number: it is worked out again at once.
- Protected twice: every other write of a task's row keeps the stored numbers, and `scripts/check_architecture.sh` (17) stops the build when anything else writes them.
- The used numbers are no longer sent by the sync; each device works them out. The start of the deadline period still is.
- Saving the edit page of a deadline task no longer makes its budget full again; only Sync does.
- A quota given to a task counts what it ran already. Numbers can change once after the update. History from before the presses counts as far as the detailed history goes, 30 days.
- Fairness (VRT) is unchanged and comes next.

## 7.94.6 — one place draws the changing part of a row

`versionName` 7.94.5 → 7.94.6, `versionCode` untouched. No database change, nothing is deleted. Not compiled for Android here; the only new compile message is `R`, which Android makes. The real function ran on a stand-in for a row: the group over its quota, the quota refilled or used up since the list was made, a jumped-to row.

- **Quota jumping between `-0s` and the real time.** A full redraw and the once-a-second refresh each had their own copy of the code. The full one asked "is this task or its group over the quota?", as it was when the list was made; the other one "is this task over its quota now?". `bindLiveValues` in `output/bind-helpers.kt` is the only one now, for the quota text and bar, the deadline and realtime badges and the color of the card.
- The quota of a row is always the task's own. A group over its quota still colors the card.
- The highlight of the row that a jump through a link landed on stays until that group is left; the refresh took it away within a second.

## 7.94.5 — three unused notification files are gone

`versionName` 7.94.4 → 7.94.5, `versionCode` untouched. No database change, no change in behaviour. Three files are no longer used: `scripts/apply-7.94.5-deletions.sh`. Not compiled for Android here; the code of the whole app has no new compile message without them.

- Deleted from `notification`: `banner-notification-builder.kt`, `fullscreen-notification-builder.kt` and `notification-specs.kt`. They were the old way to build a notification and only used each other. `notification-content-builder.kt` builds all of them.

## 7.94.4 — the last two direct notification calls go over the bus

`versionName` 7.94.3 → 7.94.4, `versionCode` untouched. No database change, nothing is deleted. Not compiled for Android here; compared with 7.94.3 the only new compile messages are Android names that the check here does not know. Run in the JVM with the real endpoints, manifests and access rules of `notification` and `shutdown` on a stand-in for Android. The check after a wake alert was not run as a whole, only its question and the answers.

- New name: `notification.read`, `{id, channel}` → `{showing, enabled, importance}`. `task-wake` asks it 1.5 seconds after a wake alert, and no longer asks Android itself. As before, a notice that is not showing is posted.
- `notification.cancel` also takes `{all: true}`. `shutdown` sends it just before the process ends. Without `id` and without `all` it is refused, so a mistake cannot remove everything.
- One direct call stays, on the page "App is shut down": the app is off there, so there is no bus.
- `docs/handoff/00-start-here-working-rules.md`: three notes on when a rule began had been carried along with every version; they say 7.93.0, 7.90.0 and 7.91.0 again.

## 7.94.3 — every notification that was opened is closed in the log

`versionName` 7.94.2 → 7.94.3, `versionCode` untouched. No database change, nothing is deleted. Not compiled for Android here; there is no new compile message against 7.94.2. Run in the JVM on the same stand-in for Android as 7.94.2, with the real service, controller, `notification` endpoint and access rules: all situations again, and eight times 400 quick starts and stops: as many closed as opened (459 of 459), nothing left standing, no broken promise to Android. Also 12 tests of the claims.

- `foreground-service` sends `notification.cancel` for every claim that ends, also when the service itself showed the notification. 7.94.1 had left it out there because Android does not need it; then the log showed a `notification.create` that was never closed. It is a safety net too, should one ever be left standing.
- It is sent and waited for in the same turn as the release, so it can never reach the notification of the next claim, which was possible up to 7.94.0.
- A claim that Android refuses closes its notification as well.
- The bookkeeping of who had shown what, from 7.94.1, is gone again.

## 7.94.2 — the foreground service gets its notification over the bus

`versionName` 7.94.1 → 7.94.2, `versionCode` untouched. No database change. One file is no longer used: `scripts/apply-7.94.2-deletions.sh`. Not compiled for Android here; the remaining compile messages are all names that need Android. Run in the JVM, on a stand-in for Android with its main thread and its rules: the real service, the real controller, the real `notification` endpoint and the real access rules. One claim, two claims, one taking over, the time being up, a notification that cannot be made, Android refusing at once and later, and 400 quick starts and stops: nothing left standing, no broken promise to Android. Also 13 tests of the claims.

- **`notification.create`** makes a finished notification and gives it back. `foreground-service` asks for it before it starts the service, and the service shows it. The call past the bus through `composition` (`ForegroundNotificationFactory`) is gone, so every step is in the bus log.
- The service never waits for the bus: its notification is ready before it starts. When none can be made the claim is refused and the service is not started.
- Claims are taken and released one after another, so a release cannot slip in before its claim.
- When Android refuses the service while a second notification stands, that one is taken away too; it stayed before.
- The answer of `notification.create` is an Android object and stays inside the app; it is the one message that could never leave it.

## 7.94.1 — the timer's notification at once, and no cancel without a post

`versionName` 7.94.0 → 7.94.1, `versionCode` untouched. No database change, nothing is deleted. Not compiled for Android here; the remaining compile messages are all names that need Android. Run in the JVM: 173 tests of the kernel, 13 of the foreground claims (1 new), and the real claim controller with stand-ins for Android: one claim, two claims, one taking over from the other, and 300 quick starts and stops, after which nothing was left standing.

- **Late notification.** Since Android 12 the system may hold the notification of a foreground service back for up to 10 seconds, unless it is asked not to. `NotificationContent.atOnce` asks for it; the countdown, the delayed start, the ended timer and the wake alert do. File jobs and the background sync leave it to Android, as before.
- **Cancel without a post.** Who posts, cancels, and nobody else. `foreground-service` cancels only what `notification` shows; the notification of the service itself, usually the timer's, goes with the service. `alarm-ringer` cancels the "Missed timer" notice only when there was one, not at every start, and no longer cancels the ended timer's id. `task-wake` cancels the notice that it posted itself when Android refused the service; that one could stay before.
- A post and the cancel of the same claim can no longer overtake each other.

## 7.94.0 — notifications on bus v2

`versionName` 7.93.0 → 7.94.0, `versionCode` untouched. `notification` has new build plugins, so Gradle must sync. No database change. Two files are no longer used: `scripts/apply-7.94.0-deletions.sh`. Not compiled for Android here, and Hilt could not run here; the remaining compile messages are all names that need Android. Run in the JVM: 173 tests of the kernel (2 new), 91 of the sync, the shutdown between two users, and the real endpoint with the real manifests and a stand-in for Android's notifications: every sender gets through from its own folder, any other is refused, the same id replaces, and after eight failures the next one is still shown.

- `notification.post` (a `NotificationContent` as flat fields) and `notification.cancel` (the id) take the place of the v1 topics `notification.post-requested` and `notification.cancel-requested`. The sender hears whether it worked. `notification.posted` and `notification.cancelled` are gone: nobody listened, the answer says it.
- Senders: `alarm-ringer` (missed timer; stop), `task-wake` (its notices, and the alert when Android refused the service), `foreground-service` (every claim but the one Android shows for the service). What they show has not changed.
- Both are critical: never queued, and tried even after failures, because a wake never rings without its notice.
- New action `post`, approved: the word Android itself uses.
- `notification` hands itself to the app; nine capabilities do now. Its builder for the foreground service is still joined in `composition`, because a finished notification is an Android object.

## 7.93.0 — how a bus v2 name is made

`versionName` 7.92.0 → 7.93.0, `versionCode` untouched. The build check changed, so Gradle must sync. No database change, nothing is deleted, no logic changed. Not compiled for Android here; the messages of a compile without Android are exactly those of 7.92.0. Run in the JVM: 171 tests of the kernel, 64 of the bus log, 91 of the sync, 32 of the call switch, the simulated phones with the real sync (shutdown; a second way to other devices), and the build check in a small Gradle project.

- **Rules** in `docs/manual/NAMES.md`: `owner.thing.action`, only dots, no repeated owner, listed actions, one explanation for each name, permanent. The build stops with the right spelling when one is broken; the guard also finds a `/` in comments.
- **Renamed** (all in `docs/manual/RETIRED-NAMES.md`): `timer.start`, `timer.pause`, `timer.read`, `timer.task.select`, `timer.backup.wait` (were `list. …`), `foreground.claim.start` / `.stop` (were `service. …`), `sync.start` / `.stop` (were `sync.full-sync. …`), `adb.speed-test.start` (was `adb.users.check`).
- **Bus log**: a report shows where it comes from and who hears it, `alarm.changed → vibration`.
- **Manual**: one name for each command, what to write in the code, and what each capability hears. 54 commands got the explanation they did not have.
- An address as text has dots and no folder (`Address.toString`); the route of a packet still shows files.

## 7.92.0 — five more capabilities hand themselves to the app

`versionName` 7.91.0 → 7.92.0, `versionCode` untouched. Three capabilities have new build plugins, so Gradle must sync. No database change, nothing is deleted, nothing changes on the screen. Not compiled for Android here, and Hilt could not run here; the remaining compile messages are all names that need Android. Run in the JVM: the kernel's tests (171), the build's own check of all manifests, and the card's worker made through its new bindings.

- `accessibility`, `run-history`, `sound`, `timer-card` and `vibration` have a `<name>-bindings.kt` and are no longer named in `all-manifests.kt`, `capability-bindings.kt` and `application-entry.kt`. Their code is unchanged.
- They are made at process start as before, now just before the sync and not after it. They only register there.
- Eight capabilities are on this way now; the other 27 are still named in `composition/`.

## 7.91.0 — the sync has a slot for ways to other devices

`versionName` 7.90.0 → 7.91.0, `versionCode` untouched. `bluetooth` has new build plugins, so Gradle must sync. No database change. One file is no longer used: `scripts/apply-7.91.0-deletions.sh`. Not compiled for Android here, and Hilt could not run here; the remaining compile messages are all names that need Android. Run in the JVM: 171 tests of the kernel (2 new), 91 of the sync (4 new), and simulated phones with the real sync code: three users of one phone and a second phone over Bluetooth, as before. Then the proof: two phones without Bluetooth, linked by a made-up capability that is one file and in no way known to the sync; and two phones with both, which keep one link and go over to the other when Bluetooth is switched off.

- **Slot `sync.connection`.** Whoever can reach other devices plugs in and answers six commands. `bluetooth` does; the sync no longer names it. Nothing changes on the screen.
- **A slot can ask for commands** (`slotCalls` in the manifest, `Plug(answers = …)`): the owner may send exactly those to whoever is plugged in. The build stops when one is missing.
- **The bytes of a connection** come through the kernel's `ConnectionSource`, handed over by `bluetooth` and `adb` themselves. `composition` no longer names either.
- `bluetooth` hands itself to the app, as `adb` and `shutdown` do. It also says which Android permission it needs and where devices are paired, which the sync page knew before.
- A report says who sent it (`Fields.sender`). The bus log's Rules show what may be sent because of a plug.
- The chosen devices stay saved as they were. One of another way is saved as `owner/address`.

## 7.90.0 — slots: a new capability is only a new folder

`versionName` 7.89.0 → 7.90.0, `versionCode` untouched. The build itself changed, so Gradle must sync. No database change, nothing is deleted. Not compiled for Android here, and Hilt and the Android plugin could not run here; the remaining compile messages are all names that need Android. Run in the JVM: the kernel's tests (169), 87 tests of the sync, the shutdown message on the real bus (sync answers, sync hangs), shutdown with the real full sync between two users. The page tests: 96 of 98; the two that fail (wake prompt, bus log page) were already out of date. In a small offline Gradle project without the Android plugin: the build finds the folders and checks them. Adding a capability there with the script changed no existing file (`CAPABILITIES.md` is rewritten by the build), and a wrong slot, a wrong command, an unanswered command and a missing binding each stopped the build with their name.

- **Detection.** Gradle finds each folder in `capabilities/` that has a `build.gradle.kts`. A capability can hand itself to the app with its own `<name>-bindings.kt`; `adb` and `shutdown` now do. The others work as before.
- **Slots.** A page names a slot in its manifest, others plug in. There are four: `settings.toolbar`, `settings.menu`, `settings.page`, `backup.after-restore`. Settings and backup no longer name `shutdown`.
- **Signal** `app.stop` to the group `app`: shutdown tells everyone that the app is stopping, and sync finishes first. Shutdown no longer names sync.
- **Check.** `checkCapabilities` runs before each build and stops it when a command or slot does not exist, with the nearest name.
- **Manual** `docs/manual/CAPABILITIES.md`, written by the build: every command and slot. **Template** `scripts/new_capability.sh`. **Guide** `docs/manual/ADDING_A_FEATURE.md`, new first part.
- On the screen only one text differs: after a restore with the box ticked the app closes without first saying that it is shutting down.

## 7.89.0 — shutdown: hold for three seconds, and a Commands page

`versionName` 7.88.0 → 7.89.0, `versionCode` untouched. No database change, nothing is deleted. Not compiled for Android here; the remaining compile messages are all names that need Android. Run in the JVM: 5 tests of the switch and the commands (2 new); the hold button with stand-ins (a tap, letting go at 2.9 seconds, sliding off, holding); the gate, which lets only the shutdown and Commands pages through; the screen tests (95 of 97, 1 new; the other two were out of date before); the architecture guard.

- The power icon needs three seconds in Settings and on the shutdown page: a red ring fills round it, and one vibration says that it is done. Letting go earlier only shows the hint.
- Both pages have an overflow menu with **Commands**: the commands for a computer that start the app when its own page does not work, or only check whether it is shut down, each with a copy icon. They name this app and this Android user. A release build says that they work only in the debug app.
- `design-system`: the toolbar action kind `hold` is three seconds with a ring; new icon `COPY`. `navigation-routes`: `SHUTDOWN_COMMANDS`.

## 7.88.0 — shutdown: the whole app off and on again

`versionName` 7.87.0 → 7.88.0, `versionCode` untouched. New module, so Gradle must sync. No database change, nothing is deleted. Not compiled for Android here; the remaining compile messages are all names that need Android. Run in the JVM: 3 new tests of the switch; the gate, with stand-ins for Android's parts (while down none of the app's own is built); the shutdown message on the real bus, also with a sync that hangs; the real sync, which sends and takes nothing after its stop; 87 sync tests; the screen tests (94 of 96, the other two were out of date before); the architecture guard.

- New capability `shutdown`. Settings has a power icon in its toolbar: a tap says "Hold to shut down", holding it shuts the app down. Then the app's only page says since when, and holding its red icon starts the app again.
- `ShutdownGate` is the app's `AppComponentFactory`: Android asks it for every part before making it, and while the app is down it hands out empty ones. So no alarm, sound, notification, service, bubble, sync or database, also after a reboot or an update, and features added later are covered.
- The switch is a file outside the settings and the database: only for this app in this Android user, never in sync or a backup.
- Before the app ends, the sync finishes what it is writing (`sync.full-sync.stop`, at most 5 seconds) and the pages save.
- Restoring a backup or a safety copy offers **Shut down after restore**.
- `design-system`: toolbar actions of the kind `hold`, a power icon, and a red icon (`alert`). `accessibility`: an empty service that Android holds on to while the app is down.

## 7.87.0 — hoist level: down or up, with a level from 0 to 7

`versionName` 7.86.1 → 7.87.0, `versionCode` untouched. No database change, nothing is deleted. Not compiled for Android here; no new compile errors except names that need Android. Run in the JVM: 13 ranking tests (3 new); 21431 random lists ordered by the old "sibling" code and by "up 0" and "down 7", all the same, and "up 7" the same as "down 0"; the screen tests (94 of 96, the other two were out of date before); the architecture guard.

- Settings > core > system config > **hoist level**: `root` is now **down**, `sibling` is now **up**. The new level icon chooses 0 to 7; one level for both. The default is down, level 0, which is what root was.
- **down** counts from the top list: level 1 leaves the groups in the top list in their place, level 2 also those one list deeper. **up** counts from the active task: level 1 hoists the group that holds it, level 2 also the group around that.
- An opened group (drill-down) counts from the real top list. The Deadline and Realtime tabs follow the same rule. Which task runs next does not change.
- Rewritten, not added on top: the second copy of the ordering rules that "sibling" used is gone from both list builders, one ranker orders every list. The old saved value is not read; the new ones are `hoist_direction` and `hoist_steps`.

## 7.86.1 — the crash at app start after 7.86.0

`versionName` 7.86.0 → 7.86.1, `versionCode` untouched. Not compiled for Android here; the architecture guard passes. Nothing is deleted.

- 7.86.0 could crash at start with `NoSuchMethodError … fgetprovideAdbEndpointsProvider`. Most likely cause: the generated Hilt class that holds all parts of the app was the same in 7.85.0 and 7.86.0, only the class inside it changed, so the build took the first one from before, and the Gradle build cache gave it back after a clean.
- `provideAdbEndpoints` is now `provideAdb`. That changes the generated class itself, so it is built new. Nothing else changes.

## 7.86.0 — sync between the users of one phone without an SD card

`versionName` 7.85.0 → 7.86.0, `versionCode` untouched. No database change, nothing is deleted. Not compiled for Android here. Run in the JVM: 87 sync tests (1 new: into the app and back to the card, also with files that were written without a full sync, and without the card); the real sync code with three users of one phone and a second phone, also with lost messages, a user that is off, and one user on the card; the speed test of `adb`; the screen tests (94 of 96 pass; the other two, about the wake prompt and the bus log page, were out of date before this version); the architecture guard.

- The card **Sync Folder** has a new icon to choose **SD card** (as before, the default) or **ADB, no SD card**. The arrow still picks the folder on the card. Changing over copies the files first; those on the card stay.
- With ADB each user keeps its sync folder inside the app, and a change goes straight to the other users of the phone. Nothing stays open in between. What arrives over Bluetooth is passed on to the other users, and their changes go out over it.
- `adb` answers `users.read`, `connection.start` and `connection.stop`, and reports `connection.changed`, as `bluetooth` does.
- For the alarm, the clocks and the Bluetooth links the users of one phone are still one phone.
- Every write to the sync folder now tells the linked devices at once; before, a write on leaving the app did not.
- Details lists the other users and when each last exchanged.
- `design-system`: a status card can have more than one icon; new icon `SD_CARD`.

## 7.85.0 — `adb`: a connection between two users of one phone

`versionName` 7.84.2 → 7.85.0, `versionCode` untouched. Gradle must sync (`adb` has tests now). Not compiled for Android here. Run in the JVM: 4 new tests of the connection (both ways at once, closing, a reader that stops; messages late, twice and out of order); the real capability on the real bus with three stand-in users, also with lost messages; the architecture guard. Nothing is deleted. The sync and the database do not change.

- `UserConnection` makes two byte streams out of small messages, as a Bluetooth connection has them. Pieces of 64 KB are put in order, doubles are dropped, and at most four are on their way until the other side has read them. A side that stops reading for 20 seconds ends the connection.
- `UserConnections` opens them between users. Only the speed test uses them so far; the sync comes next.
- The test card **Other users** also sends 1 MB of test data to each user that answered, checks that it arrived whole, and shows the time.

## 7.84.2 — fix: messages reach the other users of the phone

`versionName` 7.84.1 → 7.84.2, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the real capability on the real bus, with a stand-in that handles broadcasts as the log of a realme on Android 12 shows it (7.84.1 is blocked with the same line, this version is answered in both directions); the architecture guard. Nothing is deleted.

- **Fixed: "no other user answered" although both users had the permission.** A message to every user is one broadcast with several copies. Android clears the receiver's name after the first copy; the next one then counted as a message to anybody, and Android does not give those to an app in the background ("Background execution not allowed"). The message names the app's package too now.
- The test goes on when the page is closed. The card shows the result, or the last one, when the page is opened again.
- The card says why nothing came: "Android refused to send", "Android delivered nothing" or "sent, but no other user answered". Sending is written to the log (`AdbUsers`).
- `adb.users.check` takes `start`: without it, it only gives the running or the last test.

## 7.84.1 — fix: `adb` did not build

`versionName` 7.84.0 → 7.84.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the test of 7.84.0 again, without the constant; the architecture guard. Nothing is deleted.

- `Manifest.permission.INTERACT_ACROSS_USERS` is not in the public Android SDK. The permission is written as text in `adb-endpoints.kt`.

## 7.84.0 — new capability `adb`: a test of messages between the users of one phone

`versionName` 7.83.1 → 7.84.0, `versionCode` untouched. A new module, so Gradle must sync. Not compiled for Android here, and whether a real phone delivers the messages is what this version is for. Run in the JVM: the real capability on the real bus with six stand-in users (quick, cold start, not running, no permission, too slow); the manifest and action tests of the kernel; 37 screen file tests; the architecture guard. Nothing is deleted. The database does not change.

- **`adb`** is the only capability that talks to the same app in another user of this phone. It carries messages and knows no tasks, timers or sync. It answers `adb.permission.check` and `adb.users.check` (says hello to every running user and waits 10 seconds for the answers).
- It needs `INTERACT_ACROSS_USERS`, which Android gives only by adb, for each user: `adb shell pm grant --user <n> <package> android.permission.INTERACT_ACROSS_USERS`. Without it nothing else in the app changes.
- Messages go to a receiver that is not exported: only this app, in any user, can reach it. Android starts the app for it when it is closed.
- **New page: Settings → app → event handle service**, with the test card **Other users**. The row had no page before. A tap without the permission shows the command for this user.
- Steps in `DEVICE_TESTS.md`.

## 7.83.1 — one spelling for a report: `screen.changed`

`versionName` 7.83.0 → 7.83.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: 166 kernel tests (four files need a library that is not here); 62 bus log tests; the architecture guard. Nothing is deleted. Nothing changes in how the app works.

- A bus v2 report to everyone (a multicast) was written `screen/changed` where it is sent and `screen.changed` where it is heard. It is `screen.changed` everywhere now, as the bus log's titles already showed it. The dot is for the message, the `/` only for owner and folder.
- The full address in the bus log is `multicast/screen.changed` (was `multicast/screen/changed`).
- Code comments, two log lines, tests and `SYNC-ARCHITECTURE.md` follow; the naming rule is in the working rules. Older entries of this file keep the old spelling.

## 7.83.0 — "Foreground user only" works on Android 12 and 13, and is on by default

`versionName` 7.82.1 → 7.83.0, `versionCode` untouched. Not compiled for Android here, and the answer of a real phone was not checked. Run in the JVM: the check with a stand-in `UserManager`; the architecture guard; no unexpected new compile errors in the three changed modules. Nothing is deleted. The database does not change.

- **Fixed: a user in the background still rang, sometimes.** Android was asked who is in front only from Android 14 on. On Android 12 and 13 the answer was guessed from the user switches the app had heard; an app that Android had closed and started again had heard none, took itself for the one in front, and rang. `UserManager.isUserForeground` exists since Android 12, the oldest version this app runs on, and is now the only thing asked. The guessing is gone.
- In a work profile or a cloned app the alarm rings as before: it is on screen together with its owner, but Android calls it "not in front".
- **"Foreground user only" is on by default.** Someone who switched it on or off keeps that choice.
- `app-foreground` has `minSdk` 31, like the app.

## 7.82.1 — the shared app is named after its package

`versionName` 7.82.0 → 7.82.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: share and export of the real `AboutActivity` with stand-in Android; the architecture guard. Nothing is deleted.

- The APK from Settings → data → about is named `<package>-v<version>.apk`: `com.eevdf.scheduler.debug-v7.82.1.apk` for a debug build, `com.eevdf.scheduler-v7.82.1.apk` for a release build. It was `eevdf-scheduler-v<version>.apk`.

## 7.82.0 — About: share or export the app itself

`versionName` 7.81.1 → 7.82.0, `versionCode` untouched. `gradle.properties` changes, so Gradle must sync. Not compiled for Android here; the APK mark below was not checked on a real build. Run in the JVM: the real `AboutActivity` with stand-in Android (share, export, replace, a folder that cannot be written, no app to share with, a "test only" app); 36 screen file tests; the architecture guard; no unexpected new compile errors in the four changed modules. Nothing is deleted. The database does not change.

- **Fixed: a copy of the installed app could not be installed** ("package appears to be invalid"). The Run button of Android Studio marks its APK "test only", which every installer except adb refuses. `android.injected.testOnly=false` switches the mark off. The app has to be built and installed once more before a copy of it works.
- **New page: Settings → data → about**, with the card **Application**: the version and size, and two icons, as on the backup card. Share hands `eevdf-scheduler-v<version>.apk` to another app. Export saves it with the in-app file manager, which remembers this folder apart from the backup's; the first time it opens Documents/eevdf.
- An app that still has the mark, or was installed in several parts, is not shared: a dialog says why.
- Design system: new icon `SHARE`. Navigation routes: new file manager action `app`.

## 7.81.1 — fix: a pause on one device also stops the timer card on the other

`versionName` 7.81.0 → 7.81.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the real `sync-reconcile-delegate.kt`, old and new, with a stand-in screen and database; the architecture guard; no new compile errors in `task-list-screen`. Nothing is deleted. The screens and the database do not change.

- **Fixed: the timer card kept counting after the timer was paused on another device,** until it expired. The task list showed the pause. A rule meant for a timer started on this device a moment ago ("younger than 3 seconds: ignore a stop") was also used for one that came from another device, whose clock can be ahead. Then the ignored time was longer, and in one direction only. The rule was already in 7.0.0.
- `SyncReconcileDelegate` compares no clocks any more. It waits until a Start or Pause made here is saved, then follows the database.
- **Fixed with it:** a pause made here could be undone when changes from another device arrived before it was saved.

## 7.81.0 — settings and menu options have their own table

`versionName` 7.80.6 → 7.81.0, `versionCode` untouched. **Database 39 → 40** (one new table, nothing existing changes). Three `build.gradle.kts` files change, so Gradle must sync. Not compiled for Android here, and the database upgrade was not run on a device. Run in the JVM: 86 sync tests, 9 settings tests, 166 kernel tests (four files need a library that is not here); the architecture guard; no unexpected new compile errors; a simulation with the real sync and keeper, stand-in Android: two profiles on one card, 21 times tap a menu option, leave 0 to 700 ms later, open the other profile. 7.80.6 lost 12 of 21, this version none. Files that go: `scripts/apply-7.81.0-deletions.sh`. No screen changes.

- **Fixed: a menu option changed just before leaving the app did not reach the SD card.** The settings waited half a second before they were ready to be sent, and the card was already written by then. Now the row is written at once, and what changes while the app is off the screen goes to the card within about half a second instead of up to 5 minutes.
- New table `setting`: `name`, `reach` (all devices, phones, one model), `value`, `changedAt`. One row for each setting, the six menu options included. `settings-storage` owns it.
- `SettingKeeper` replaces `SharedSettingsResponder`. The preferences files stay as the copy in memory that screens read, so no screen had to change.
- The sync has no settings code any more: `settings/` and `settings-line.kt` are gone, and so are the messages `values.read` and `values.apply`. The copies in `shared_setting` are deleted; that table keeps only what the alarms share.
- Settings on a device that still has an older version do not sync with this one. Tasks do. Update every device.

## 7.80.6 — the alarm's start and stop go over bus v2; the sync is off bus v1

`versionName` 7.80.5 → 7.80.6, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 91 sync tests; 166 kernel tests (four files need a library that is not here); the real `sound` and `vibration` handlers with stand-in players and the real manifests: 840 alarms, each stopped at once, never left one sounding; the architecture guard; no unexpected new compile errors in the five other modules. Nothing is deleted. The screens and the database do not change.

- `alarm.ringing` and `alarm.stopped` are one report, `alarm/changed`, with `state`, `task`, `type` and `silent`. One report has one row of numbers, so a listener knows which came last and never starts a sound that was already stopped.
- Heard by `sound`, `vibration`, the task list and the sync. `alarm-ringer` waits for the stop, so the sound is really off before it goes on, as before.
- The task list hears it through `TimerOwnerHost` and acts only while it is visible, as before.
- **`multi-device-sync` uses no bus v1 topic any more.** 45 topics are left in other capabilities.

## 7.80.5 — the alarm remembers whether the app is open, as before 7.80.4

`versionName` 7.80.4 → 7.80.5, `versionCode` untouched. Not compiled for Android here. Run in the JVM: 166 kernel tests (four files need a library that is not here); the simulation of 7.80.4 again, with the alarm's memory (300 changes 1 ms apart, `app-foreground` quarantined; 300 changes in the same instant can leave a wrong value, because the bus takes at most 64 reports of one kind at once); the architecture guard; no unexpected new compile errors. Nothing is deleted.

- When a timer ends, `alarm-ringer` asks nobody whether the app is open. It uses what the last `screen/changed` report said (`AppOnScreen`), as it did with the bus v1 value: no waiting, no missing answer, no fallback. Before the first report the app is not open.
- The question `app.screen.check` of 7.80.4 is removed.
- The reports added in 7.80.4 are not critical any more: they follow the ordinary rules of the bus in `alarm-ringer`, `task-wake` and the sync.

## 7.80.4 — "the app is on the screen" and "service refused" go over bus v2

`versionName` 7.80.3 → 7.80.4, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 91 sync tests; 166 kernel tests (four files need a library that is not here); opening and closing the app in a simulation with the real sync and the real manifests (one card, two phones, 80 quick changes), and the alarm's question with `app-foreground` quarantined and with no answer; the architecture guard; no unexpected new compile errors in the four other capabilities. Nothing is deleted. The screens and the database do not change.

- `app.foreground-changed` is the multicast `screen/changed`, heard by the sync and `task-wake`. How it is right now is `app.screen.check`, which `alarm-ringer` asks when a timer ends. No answer within a second means "not on the screen": the alarm then comes with its banner and full-screen page.
- `foreground-service.refused` is `service-claim/changed` with `owner` and `state`, heard by `alarm-ringer` (which lets go of its "already ringing" guard) and the sync.
- These reports are critical where a missed one would do harm: they are not dropped under load. They are numbered, and one that comes after a later one is ignored, so a quick close and open ends the right way round.

## 7.80.3 — restoring a backup goes over bus v2

`versionName` 7.80.2 → 7.80.3, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 91 sync tests; 166 kernel tests (four files need a library that is not here); restores with the real `RestoreRun`, coordinator and manifests (add missing, replace, a file that is no backup, an asker that goes away); the architecture guard; no unexpected new compile errors in `backup-restore`. Nothing is deleted. The database does not change.

- Three bus v1 topics are gone. `backup.restore-requested` and `backup.restore-finished` are one question, `sync.backup.apply`, whose answer is how it ended; `backup.safety-copies-requested` is `sync.safety-copies.read`.
- A restore belongs to the app and not to the page (`RestoreRun`). Before, leaving the page during a restore lost the settings that were in the backup. Now they are brought in too, and the page shows how it ended when it is opened again, also after the phone was turned.
- If the sync cannot take the restore, the page says so; before, it stayed on "restoring…".
- Inside the sync, the engine's own message is now `sync.backup-rows.apply`, because every title is used once.

## 7.80.2 — the sync's news and "sync now" go over bus v2

`versionName` 7.80.1 → 7.80.2, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 91 sync tests; 166 kernel tests (four files need a library that is not here); the sync with the real manifests of `task-list-screen`, `task-wake` and `task-storage` as listeners; the architecture guard; no unexpected new compile errors in those three. Nothing is deleted. The screens and the database do not change.

- Seven bus v1 topics are gone. `sync.now-requested` is `sync.full-sync.start`; `sync.status-changed` is the multicast `sync-status/changed`, and a screen that opens later asks `sync.status.read`; `sync.remote-applied` is `merged-data/changed`, heard by the task list, `task-wake` and `task-storage`.
- `sync.local-published`, `sync.failed`, `sync.maintenance` and `sync.device-exchanged` had no listener: they are one message for the bus log, `sync-news/changed`, with `what` (written, exchanged, failed, note) and `text`.
- Reports are numbered. The toolbar dot drops one that comes after a later one; a listener that missed a report about merged data looks at everything.
- The task list hears both through `TimerOwnerHost`, which holds the one view model.

## 7.80.1 — sync: the coordinator tells `alarm/` and `settings/` by message

`versionName` 7.80.0 → 7.80.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 91 sync tests, the architecture guard, and the simulation of one card and three phones, old and new (ring mode, the phone in use, settings, menu options, parts switched off and on). Nothing is deleted. The screens and the database do not change.

- `sync-coordinator` no longer names `AlarmSync` or `SettingsSync`. It sends `sync.ring-mode.write`, `sync.ring-owner.write`, `sync.scheduled-run.write`, `sync.shared-alarm.apply` and `sync.settings.apply` (`AlarmLine`, `SettingsLine`).
- `alarm/` and `settings/` have a real door now: `AlarmSwitch` and `SettingsSwitch` make what is inside. Still direct, through the switch: is Handover on, and which phone rings, for the sync page.
- `SyncOptions` (which parts are synced) is in its own file in the top folder, because two folders use it.
- Correction to 7.80.0: of the kernel tests 166 ran; four test files need a library that is not available here.

## 7.80.0 — a `bluetooth` capability

`versionName` 7.79.6 → 7.80.0, `versionCode` untouched. **A new Gradle module: sync Gradle once.** Not compiled for Android here. Run in the JVM: the 91 sync tests, the kernel tests, the architecture guard, and one simulation with the real code of both capabilities on stand-ins for Android's Bluetooth: two and three phones, Bluetooth off and on, a phone that was not chosen, no permission, 15 quick closes and opens. The way two phones talk, the screens and the database do not change. Run `scripts/apply-7.80.0-deletions.sh`.

- `capabilities/bluetooth` is the only one that touches Android's Bluetooth. It answers `bluetooth.radio.read`, `bluetooth.devices.read`, `bluetooth.listening.start` / `.stop` and `bluetooth.connection.start` / `.stop`, and knows nothing about tasks or sync. The "Nearby devices" permission is declared there.
- It reports two things to whoever listens: `radio/changed` (Bluetooth went on or off) and `connection/changed` (a device connected). The sync hears them as `sync.radio.changed` and `sync.connection.changed`.
- The bytes of a connection are a stream and cannot go in a message: the sync opens them by number through its own interface (`DeviceChannels`), which `composition` answers with `BluetoothConnections`, as it does for `foreground-service` and `notification`.
- `multi-device-sync` keeps the decisions: which phone, when, and what to exchange. `bluetooth-link.kt` is gone from it.
- The Bluetooth status on the sync page changes at once when Bluetooth is switched on or off; before, at the next sync.

## 7.79.6 — sync: the name `logic` is gone from the bus

`versionName` 7.79.5 → 7.79.6, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 91 sync tests; `manifest-truth-test`, which failed since 7.79.1; the simulation of one card and two phones; "may this ring?" with the real manifests of `alarm-ringer`, `task-wake` and the sync, also while the sync is quarantined; the architecture guard. The titles in the bus log and the database do not change. Run `scripts/apply-7.79.6-deletions.sh`.

- `multi-device-sync/logic/ring.check`, `wake.check` and `wake.changed` are now in `alarm/`; `settings.changed` in `settings/`; `task.changed` and `exchange.changed` in the top folder. `alarm-ringer` and `task-wake` ask at the new address.
- `alarm/` and `settings/` have their own switch file. `logic-switch.kt` is removed.
- Each folder may send only what it needs (`switchCalls`): only `alarm/` can order `alarm-ringer`, only `settings/` can ask `settings-storage`.

## 7.79.5 — sync: the Bluetooth links are asked over bus v2

`versionName` 7.79.4 → 7.79.5, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 91 sync tests; one simulation with the real link code over a stand-in Bluetooth (link, tasks and a menu option both ways, the other app closed and opened again), same results as 7.79.4; the architecture guard. The Bluetooth protocol and the database do not change. No file moved.

- `link/` has a switch (`LinkSwitch`) and answers three orders: `sync.link.start`, `sync.link.stop`, `sync.exchange.start` (`LinkEndpoints`). `sync-coordinator` asks through `LinkLine`.
- After a round with another device `link/` reports `sync.exchange.changed`; before, the coordinator was called with the link's own class.
- `task-storage/clock-match.write` leaves through the switch `link`, where `clock-report.kt` is.
- Still direct, through the switch: is a link open, is Bluetooth on, and the look every few seconds for a missing device.

## 7.79.4 — sync: the merge engine is asked over bus v2

`versionName` 7.79.3 → 7.79.4, `versionCode` untouched. Not compiled for Android here. Run in the JVM: 91 sync tests, 3 of them new (`engine-endpoints-test.kt`); the old and the new version in one simulation (one card, two phones, restore, tasks switched off and on), same results; the architecture guard. The database does not change. Run `scripts/apply-7.79.4-deletions.sh`.

- `engine/` has a switch (`EngineSwitch`) and answers six messages: `sync.copy.create` (safety copy), `sync.join.start`, `sync.runs.apply`, `sync.backup.apply`, `sync.tasks.start`, `sync.tasks.pause` (`EngineEndpoints`). `sync-coordinator` asks through `EngineLine` and no longer names the engine or its database classes.
- Still direct, through the switch: is something waiting, has this profile joined, and the engine itself for `folder/`, because a sync hands it thousands of lines inside one database transaction.
- `shared-state.kt` moved from `engine/` to `alarm/`: it holds what the alarm shares.
- What every folder needs for a local message is in `local-packets.kt`.

## 7.79.3 — sync: the shared folder is asked over bus v2

`versionName` 7.79.2 → 7.79.3, `versionCode` untouched. Not compiled for Android here. Run in the JVM: 88 sync tests, 4 of them new (`folder-endpoints-test.kt`); the old and the new version in one simulation (two profiles on one card, two phones with the real link code over a stand-in Bluetooth, a card that goes away), same results; the architecture guard. The files in the folder and the database do not change. Run `scripts/apply-7.79.3-deletions.sh`.

- `folder/` has a switch (`FolderSwitch`) and answers four messages: `sync.journal.write`, `sync.round.start`, `sync.devices.read`, `sync.devices.write` (`FolderEndpoints`). `sync-coordinator` and `phone-links` ask through `FolderLine` and no longer name `SyncFolder` or `SyncSession`.
- A folder that cannot be used is an ordinary answer with a reason, so a missing card never counts as a failure of the capability.
- Still direct, through the switch: is the folder there, did it change, who is in it, and the Bluetooth copy (`device-exchange.kt`, now in `folder/`), whose streams do not fit in a message.
- Path code moved out of `sync-coordinator.kt` into `folder/folder-path.kt`. The settings page no longer reads the folder on the screen thread when a folder is chosen or sync is switched.

## 7.79.2 — fix: the build stopped on an old file

`versionName` 7.79.1 → 7.79.2, `versionCode` untouched. No Kotlin code changes. Run `scripts/apply-7.79.2-deletions.sh`.

- `setting-text.kt` moved from `multi-device-sync/logic/` to `settings-storage` in the 7.77 line without a deletion script, so an old copy could stay. It did no harm until 7.79.1 moved `MiniJson` out of that package; then it did not compile. The script removes the whole old `logic/` folder.

## 7.79.1 — sync: one folder per job

`versionName` 7.79.0 → 7.79.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the 84 sync tests, in the old and the new layout; the architecture guard; the same compile errors as 7.79.0. Behaviour and the database do not change. Run `scripts/apply-7.79.1-deletions.sh`: it deletes the old `logic/` folder.

- `multi-device-sync/logic/` is gone. Its 24 files and 10 test files moved to `engine/`, `folder/`, `link/`, `settings/` and `alarm/`; `sync-coordinator` and `logic-switch` sit at the top. The code in them is the same.
- They share one package, `com.eevdf.capabilities.multidevicesync`, as `alarm-ringer` does.
- Bus addresses keep the name `logic` for now (`multi-device-sync/logic/ring.check`).

## 7.79.0 — statistics: open a group inside a card

`versionName` 7.78.6 → 7.79.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: 7 new tests (`stats-tree-test.kt`); the old and the new Overview on a real backup with stand-in views, equal texts for five windows with "Group" off; the architecture guard; no unexpected new compile errors against 7.78.6. Nothing is deleted. The database does not change.

- With "Group" on in the main menu, the Overview cards list groups with everything inside added together. A tap on a group shows its inside in the same card, down to the tasks; ‹ and › in the card's title row go back and forward. Each card moves alone and keeps its place when the window changes. Day-of-week pattern stays as it was (`StatsTree`, `StatsSteps`).
- A percentage is the share of all tracked time at every level, never of the open group. The bar now shows that percentage; before, the biggest row was always full.
- Analysis window (Overview and Charts): the ✓ button is replaced by an arrow inside the field (`EntryControl.onSubmit`); Done on the keyboard does the same. A text without a time shows "Invalid range"; before, it was read as 1 second.
- design-system: `PanelHandle.steps`, `SkeletonCardView.titleIcons`, and `StatRows` rows that open on a tap. Pages that do not use them are the same.

## 7.78.6 — "a task was saved" goes over bus v2

`versionName` 7.78.5 → 7.78.6, `versionCode` untouched. Not compiled for Android here. Run in the JVM: 194 kernel tests; the real sender, the real manifests and the bus with four listeners (one save, ten at once, 30 quick saves, a slow listener); the architecture guard; no unexpected new compile errors against 7.78.5. The database does not change.

- The bus v1 topic `task.saved` is now the bus v2 multicast `task/changed` (`Multicasts.TASK_CHANGED`), sent only by `task-storage`'s new `TaskNews`. The v1 topic is removed; nothing else used it.
- It is heard by the same four: `list.task.changed` (order, INT-A / INT-B), `sync.task.changed`, `wake.task.changed` (next class wake) and `history.task.changed` (compaction). `run-history` got the short name `history`.
- A save no longer waits until the listeners are done. Tasks that wake together, or get a semaphore slot together, are told once with their number, not once each.
- The task list hears it through `TimerOwnerHost`, which holds the one view model, and not through the view model itself.

## 7.78.5 — a closed card builds its fields when it opens

`versionName` 7.78.4 → 7.78.5, `versionCode` untouched. Not compiled for Android here. Run in the JVM with stand-in views: the edit page's cards, opened, closed and loaded in different orders; the architecture guard; no unexpected new compile errors against 7.78.4. Nothing is deleted. The pages look the same.

- In a card with a switch, a field is built the first time it is shown (`SkeletonCardView.partFor`). The edit page built 45 input boxes when it opened, 28 of them in cards that are closed while their switch is off. Values, checks and saving do not need the box: each field's control holds them.
- The previews on the Display settings page use the same card.

## 7.78.4 — the times refresh without rebuilding the list

`versionName` 7.78.3 → 7.78.4, `versionCode` untouched. Not compiled for Android here. Checked: the architecture guard; no new compile errors against 7.78.3. Nothing is deleted. The rows show the same and still update every second.

- Once a second the times are written straight into the visible rows (`TaskAdapter.refreshTimes`). The list was told that these rows had changed, so it laid itself out again, and at times built rows below the screen. In a recording of 7.78.3 (debug) each refresh stopped the screen for 60 to 350 ms.

## 7.78.3 — lists are built once per change

`versionName` 7.78.2 → 7.78.3, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the tests of the new helper with the real order of the lists; the architecture guard; no unexpected new compile errors against 7.78.2. Nothing is deleted. The lists show the same.

- One change of the tasks is reported by the tasks, the links and the hardlinks, and each report built every list again: 21 builds on the main thread for all tasks, where 6 are needed. `RebuildOnce` waits until all have reported (the next main thread message) and builds each list once, a list made from another one after it.
- What a person taps (open a group, a filter, drill down, a view setting) is still built at once.

## 7.78.2 — the edit page builds each field once

`versionName` 7.78.1 → 7.78.2, `versionCode` untouched. Not compiled for Android here. Checked: the old way counts exactly the 129 text boxes a phone recorded on the edit page, the new way 38; the architecture guard; no new compile errors against 7.78.1. Nothing is deleted. The page looks and works as before.

- `SkeletonCardView.addField` adds only the new field. It drew all earlier fields of the card again for each one: 152 input boxes were built for a page that shows 44, most of the 1.1 s (release) to 3.8 s (debug) the page took to open. Every page whose cards hold several fields gains.

## 7.78.1 — Stop saves the order once

`versionName` 7.78.0 → 7.78.1, `versionCode` untouched. Not compiled for Android here. Checked on a copy of a real backup (341 active tasks): 20 simulated stops give the same `tasks` table, every column, the old and the new way; the architecture guard; no new compile errors against 7.78.0. Nothing is deleted. The database layout does not change.

- After a Stop the recalculated order (`lag`, `eligibleTime`, `virtualDeadline`) is saved once for all tasks. It was one full-row save per task, and each told the lists that the tasks had changed. In a recording of an older version a Stop kept the app busy for about a second, in about 5,000 pieces of background work.
- The same for adding a task, putting one to sleep and waking one. `TaskRepository.recalculateAndSave` is the only place that saves these columns after a recalculation.
- An old copy of a task can no longer overwrite a change made at the same moment, because only these three columns are written.

## 7.78.0 — one wake on all devices (B4b)

`versionName` 7.77.4 → 7.78.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: two devices with the real wake, sync and bus code (set, ring in Swarm and Handover, answer, move, cancel, out of reach), wake sync tests, the earlier sync, alarm and wake rule tests, the manifest truth test, the architecture guard; no unexpected new compile errors against 7.77.4. Nothing is deleted. The database layout does not change.

- **A wake set on one device is on all.** Changing, cancelling or answering it (Preempt, Select, Dismiss) does so everywhere; the card closes and the ring stops on the others. Part of the **Tasks** tick. It rings by Swarm / Handover.
- Bus v2: `sync.wake.check` (should a wake ring here?), `wake.changed` (a wake was set or answered here), heard by `sync.wake.changed`.
- **Fixed: a wake could stay silent** when the last timer alarm of the same task had been stopped.
- **Fixed: Handover learned late which device was used last,** for timers too: it went out only with the next change.
- A wake whose task is not here is kept for a day before it is cleared: the task may still be on its way.
- The way back after a wake, class wakes and class ends stay on each device.

## 7.77.4 — short bus titles

`versionName` 7.77.3 → 7.77.4, `versionCode` untouched. Not compiled for Android here. Run in the JVM: all bus log tests, the kernel network tests, the manifest truth test, the settings sync over the real bus, the architecture guard (also shown to fail for a missing short name and a repeated title); no new compile errors against 7.77.3. Nothing is deleted. Only names change; nothing in the database, a backup or between devices uses them.

- **A bus v2 title has at most three parts,** `owner.thing.action`: the owner is one short word (`shortName` in its manifest) and the folder is left out. The full address stays in the row's sheet. Same in the titles, the filter and the Rules tab.
- One kernel test (too many multicasts at once) depended on timing and failed now and then; it no longer does.
- 15 messages got a clearer thing, so no two titles are the same. Address in code → title:
  - `alarm-ringer.delay.start` → `alarm.delay.start`
  - `alarm-ringer.excluded-app.check` → `alarm.excluded-app.check`
  - `alarm-ringer.ring.start` → `alarm.ring.start`
  - `alarm-ringer.ring.stop` → `alarm.ring.stop`
  - `alarm-ringer.ring.countdown.pause` → `alarm.countdown.pause`
  - `alarm-ringer.ring.guard.delete` → `alarm.guard.delete`
  - `alarm-ringer.ring.sound.cancel` → `alarm.sound.cancel`
  - `alarm-ringer.ring.sound.start` → `alarm.sound.start`
  - `alarm-ringer.ring.sound.stop` → `alarm.sound.stop`
  - `alarm-ringer.schedule.cancel` → `alarm.schedule.cancel`
  - `alarm-ringer.schedule.pause` → `alarm.schedule.pause`
  - `alarm-ringer.schedule.start` → `alarm.schedule.start`
  - `alarm-ringer.schedule.saved-timer.cancel` → `alarm.saved-timer.cancel`
  - `alarm-ringer.schedule.saved-timer.plan` → `alarm.saved-timer.plan`
  - `alarm-ringer.screen.delay.show` → `alarm.delay.show`
  - `alarm-ringer.screen.expired.hide` → `alarm.expired.hide`
  - `alarm-ringer.screen.missed.hide` → `alarm.missed.hide`
  - `alarm-ringer.screen.timer.hide` → `alarm.timer.hide`
  - `alarm-ringer.screen.timer.show` → `alarm.timer.show`
  - `app-foreground.user.check` → `app.user.check`
  - `foreground-service.claim.start` → `service.claim.start`
  - `foreground-service.claim.stop` → `service.claim.stop`
  - `multi-device-sync.logic.ring.check` → `sync.ring.check`
  - `multi-device-sync.logic.settings.changed` → `sync.settings.changed`
  - `settings-storage.values.apply` → `settings.values.apply`
  - `settings-storage.values.read` → `settings.values.read`
  - `task-list-screen.backup.wait` → `list.backup.wait`
  - `task-list-screen.timer.pause` → `list.timer.pause`
  - `task-list-screen.timer.read` → `list.timer.read`
  - `task-list-screen.timer.select` → `list.timer.select`
  - `task-list-screen.timer.start` → `list.timer.start`
  - `task-storage.backup-copy.create` → `task.backup-copy.create`
  - `task-storage.call-mode.read` → `task.call-mode.read`
  - `task-storage.call-mode.write` → `task.call-mode.write`
  - `task-storage.clock-match.write` → `task.clock-match.write`
  - `task-storage.press.create` → `task.press.create`
  - `task-storage.timeline.read` → `task.timeline.read`
  - `task-wake.alert.card.hide` → `wake.card.hide`
  - `task-wake.alert.card.show` → `wake.card.show`
  - `task-wake.alert.missed.show` → `wake.missed.show`
  - `task-wake.alert.notice.hide` → `wake.notice.hide`
  - `task-wake.alert.notice.show` → `wake.notice.show`
  - `task-wake.alert.prompt.show` → `wake.prompt.show`
  - `task-wake.alert.ring.start` → `wake.ring.start`
  - `task-wake.alert.ring.stop` → `wake.ring.stop`
  - `task-wake.alert.state.show` → `wake.state.show`
  - `task-wake.class-end.class-end.check` → `wake.class-end.check`
  - `task-wake.class-end.class-end.plan` → `wake.class-end.plan`
  - `task-wake.class-end.class-end.show` → `wake.class-end.show`
  - `task-wake.class-end.class-timer.changed` → `wake.class-timer.changed`
  - `task-wake.class-wake.class-alarm.plan` → `wake.class-alarm.plan`
  - `task-wake.class-wake.class-card.hide` → `wake.class-card.hide`
  - `task-wake.scheduled.task.select` → `wake.task.select`
  - `task-wake.timer.changed` → `wake.timer.changed`

## 7.77.3 — bus log sort, menu order

`versionName` 7.77.2 → 7.77.3, `versionCode` untouched. Not compiled for Android here. Run in the JVM: all bus log tests with the new sort tests, the kernel network tests, the screen file check, the architecture guard; no new compile errors against 7.77.2. Nothing is deleted. The database layout does not change.

- **Main menu:** Settings, Bus log, Timeline; the rest as before.
- **Bus log > sort** (new toolbar icon): Time (default), Size (bytes sent), Process (ms it took); then a line; then Ascending or Descending (default). Rows without that value, such as v1 events, come last in both directions. While sorting by size each row starts with its size.
- A multicast now records its size too.

## 7.77.2 — bus v2 names that say what they do

`versionName` 7.77.1 → 7.77.2, `versionCode` untouched. Not compiled for Android here. Run in the JVM: all bus log tests, the kernel tests that need no Android tools, the settings sync over the real bus, the link code on the simulated radio, the manifest truth test, the architecture guard (also shown to fail for a wrong name); no new compile errors against 7.77.1. Nothing is deleted. Only names change, not what the app does; nothing in the database, a backup or between devices uses these names.

- **One list of actions** (`enum class Action`, kernel): create, read, write, delete, apply, check, start, pause, stop, plan, cancel, show, hide, select, wait; a report is `changed`. Every bus v2 message is `owner.thing.action`. Guard check 14 and `ActionTest` fail for any other word.
- **Bus log:** the titles, the filter and the Rules tab show the same full name for both buses, for example `settings-storage.settings.apply`; no `net:` any more (`MessageName`).
- Bus v1 names stay. Multicast `timer.running-changed` on bus v2 is now `timer.changed`. All 54 messages, old → new:
  - `settings-storage.shared` → `settings-storage.settings.read`
  - `settings-storage.shared-use` → `settings-storage.settings.apply`
  - `task-storage.press` → `task-storage.press.create`
  - `task-storage.timeline` → `task-storage.timeline.read`
  - `task-storage.clock-match` → `task-storage.clock-match.write`
  - `task-storage.backup-copy` → `task-storage.backup-copy.create`
  - `task-storage.call-switch-mode` → `task-storage.call-switch-mode.read`
  - `task-storage.call-switch-mode-set` → `task-storage.call-switch-mode.write`
  - `foreground-service.claim-start` → `foreground-service.claim.start`
  - `foreground-service.claim-stop` → `foreground-service.claim.stop`
  - `app-foreground.user-in-front` → `app-foreground.user.check`
  - `task-list-screen.timer-state` → `task-list-screen.timer.read`
  - `task-list-screen.timer-select` → `task-list-screen.timer.select`
  - `task-list-screen.timer-start` → `task-list-screen.timer.start`
  - `task-list-screen.timer-pause` → `task-list-screen.timer.pause`
  - `task-list-screen.backup-settled` → `task-list-screen.backup.wait`
  - `multi-device-sync.logic.should-ring` → `multi-device-sync.logic.ring.check`
  - `multi-device-sync.logic.setting-changed` → `multi-device-sync.logic.settings.changed`
  - `alarm-ringer.schedule-start` → `alarm-ringer.schedule.start`
  - `alarm-ringer.schedule-pause` → `alarm-ringer.schedule.pause`
  - `alarm-ringer.schedule-cancel` → `alarm-ringer.schedule.cancel`
  - `alarm-ringer.schedule-delay-start` → `alarm-ringer.delay.start`
  - `alarm-ringer.ring-expire` → `alarm-ringer.ring.start`
  - `alarm-ringer.ring-stop` → `alarm-ringer.ring.stop`
  - `alarm-ringer.excluded-app-in-front` → `alarm-ringer.excluded-app.check`
  - `alarm-ringer.schedule.arm` → `alarm-ringer.schedule.alarm.plan`
  - `alarm-ringer.schedule.cancel-for` → `alarm-ringer.schedule.alarm.cancel`
  - `alarm-ringer.ring.ring-now` → `alarm-ringer.ring.alarm.start`
  - `alarm-ringer.ring.stop` → `alarm-ringer.ring.alarm.stop`
  - `alarm-ringer.ring.cancel-scheduled` → `alarm-ringer.ring.alarm.cancel`
  - `alarm-ringer.ring.pause` → `alarm-ringer.ring.countdown.pause`
  - `alarm-ringer.ring.abandon` → `alarm-ringer.ring.guard.delete`
  - `alarm-ringer.screen.show-timer` → `alarm-ringer.screen.timer.show`
  - `alarm-ringer.screen.hide-timer` → `alarm-ringer.screen.timer.hide`
  - `alarm-ringer.screen.show-delay` → `alarm-ringer.screen.delay.show`
  - `alarm-ringer.screen.hide-expired` → `alarm-ringer.screen.expired.hide`
  - `alarm-ringer.screen.cancel-missed` → `alarm-ringer.screen.missed.hide`
  - `task-wake.timer-changed` → `task-wake.timer.changed`
  - `task-wake.alert.show-card` → `task-wake.alert.card.show`
  - `task-wake.alert.hide-card` → `task-wake.alert.card.hide`
  - `task-wake.alert.post-notice` → `task-wake.alert.notice.show`
  - `task-wake.alert.cancel-notice` → `task-wake.alert.notice.hide`
  - `task-wake.alert.post-missed` → `task-wake.alert.missed.show`
  - `task-wake.alert.open-prompt` → `task-wake.alert.prompt.show`
  - `task-wake.alert.open-state` → `task-wake.alert.state.show`
  - `task-wake.alert.ring-wake` → `task-wake.alert.ring.start`
  - `task-wake.alert.stop` → `task-wake.alert.ring.stop`
  - `task-wake.class-wake.yield` → `task-wake.class-wake.card.hide`
  - `task-wake.class-wake.replan` → `task-wake.class-wake.alarm.plan`
  - `task-wake.class-end.alerts-on` → `task-wake.class-end.alert.check`
  - `task-wake.class-end.announce` → `task-wake.class-end.alert.show`
  - `task-wake.class-end.plan` → `task-wake.class-end.end.plan`
  - `task-wake.class-end.run-state-changed` → `task-wake.class-end.timer.changed`
  - `task-wake.scheduled.select-preempting` → `task-wake.scheduled.task.select`

## 7.77.1 — the settings sync asks over the bus

`versionName` 7.77.0 → 7.77.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: two stand-in devices over the real bus v2 with the real manifests, the settings text tests, the earlier sync tests, the settings catalog tests, the manifest truth test, the architecture guard; no new compile errors against 7.77.0. No setting or data is deleted. The database layout does not change.

- **The sync opens no settings file any more.** `settings-storage` is the only one that reads and writes them for it: `settings-storage/shared` (the settings here, and when each was changed), `settings-storage/shared-use` (put these in use), `multicast/settings/changed` (one changed). Nothing else about the sync changes, and what 7.77.0 has shared stays valid.
- **A setting changed here at the very moment another device's value arrives** is no longer overwritten; the two are compared again.
- `setting-text.kt` moved from `multi-device-sync/logic` to `settings-storage`: delete the old file.
- Still direct, on purpose: the merge writes the database itself, because a merge must be saved as a whole or not at all.

## 7.77.0 — settings and menu options sync (B4a)

`versionName` 7.76.0 → 7.77.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the settings rules (four devices with random changes, switched off and on, first device wins), the sync engine with tasks switched off and on, the earlier sync tests, the settings catalog tests, the manifest truth test; the settings sync was type-checked in full with stand-ins; the architecture guard passed. Nothing is deleted. The database layout does not change: the sync's own `shared_setting` table carries the settings.

- **Sync card > icon with the sliders:** a bottom sheet with three ticks: **Tasks**, **Settings**, **Menu**. All on by default, saved per profile with the app's settings (so also in the backup), never synced themselves.
- **Every setting is on every device; each uses what fits it** (`SettingsCatalog.reachOf`): most apply everywhere; bubble, call detection and quick switch on the same type (phone or tablet); positions, sizes and folders on the same model; a sound file where it can be opened.
- **Menu:** Allow Edit, Auto Scroll, Enable Groups, Global Rotate and the two Drill-downs. An open main page follows at once.
- **The newer change wins, per setting.** The first time a device only offers what it has; the device that began first counts, and any later change by the person beats every offer.
- **Switched off** is neither sent nor used here. Changes from both sides wait with their real times and are merged when it is switched on again. While Tasks is off, this profile writes no snapshot.
- `pathToTreeUri` moved from `sync-coordinator.kt` to `folder-path.kt`.

## 7.76.0 — a sync dot that means it (B3c)

`versionName` 7.75.2 → 7.76.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the exchange and sync tests with a new one for the confirmation, the link code on a simulated radio, the architecture guard; no new compile errors against 7.75.2. Nothing is deleted. The database layout does not change.

- **Green:** another device confirmed that it has everything. **Orange:** syncing (turning), or no other device has the newest changes yet. **Red:** a real problem, such as a missing folder. **Grey:** sync is off. Being away from the other devices is not a problem, so it is never red.
- **What counts as confirmed:** the other device's own file list shows every byte of this user's changes. "Sent" alone does not count, so after sending there is one more short round (`Confirmation`).
- Without a chosen Bluetooth device the dot is as before: green when the shared folder is written.
- The Sync card says "waiting for another device" while it is orange, and its help explains the colours.

## 7.75.2 — quick reconnection after Bluetooth was off

`versionName` 7.75.1 → 7.75.2, `versionCode` untouched. The app was not compiled for Android here; the link code ran on a simulated radio. Nothing is deleted. No screen and no database layout changes.

- **Listening starts again by itself.** Android ends it when Bluetooth goes off, and nothing picked it up until the app was reopened or the switch was toggled. It is now checked every 10 seconds, and the chosen devices are dialled at once.
- **A new link replaces a dead one.** After a quick off and on the other device could still hold the old link and refuse the new one; in 7.75.0 each refusal also doubled the waiting time.
- After a lost link the first new attempt comes after 10 seconds instead of 30.
- Only one listener can start at a time. Two starting together lost one of them, and the device could not be reached any more.

## 7.75.1 — build fix

`versionName` 7.75.0 → 7.75.1, `versionCode` untouched. 7.75.0 did not compile: the declaration of `quickPushJob` in `sync-coordinator.kt` was removed together with the link code that moved out. It is back. Nothing else changes and nothing is deleted.

## 7.75.0 — sync with several devices (B3b)

`versionName` 7.74.0 → 7.75.0, `versionCode` untouched. Not compiled for Android here; the Bluetooth links themselves can only be tested on devices. Run in the JVM: devices that never meet, four devices meeting at random over weeks, the link rule with up to ten devices, the settings file, the earlier sync tests, the manifest truth test; the architecture guard passed. Nothing is deleted. The database layout does not change.

- **Settings > Multiuser sync > bluetooth:** "Other phone" is now **Other devices**, a list with ticks. The phone chosen before stays chosen. Each device must be ticked on the other side too.
- **Passing on:** what one device brings goes on to the other linked devices, so two devices that never meet still get each other's changes.
- **Cleaning up:** the rule that assumed exactly two devices is replaced. With the old rule, files their owner had cleaned up stayed forever on a device that never meets it.
- **Links:** one per chosen device, tried one after another, each with its own waiting time. They never form a ring, and a device that waits for a busy one gets its turn after a minute.
- The link code moved from `sync-coordinator.kt` to `phone-links.kt` and `link-table.kt`; `sync-coordinator.kt` is now under 1000 lines and left the size list.
- Two profiles of one phone share the list. A profile still on an older version sees only the first device.

## 7.74.0 — one clock for all devices (B3a)

`versionName` 7.73.1 → 7.74.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the ledger with its real SQL under wrong clocks (up to 90 s apart, one hour set by hand, a restart): 25 of 25 runs matched the true order, 0 of 25 without matching; two real backups (no run and no total changes by the update); the Bluetooth exchange with an updated and a not updated device; the 38 → 39 migration; the manifest truth test; the architecture guard. Nothing is deleted. No screen changes.

- **Database 38 → 39:** two small new tables, both shared by sync. `clock_match` holds how two devices' clocks compared when they met; `place_device` says which device a profile lives on. Room writes the final `39.json` at the first build: commit that file.
- **When two devices connect** they compare the clock nobody can set (time since start). One measurement per pair for every six hours is kept, the most exact one.
- **The timeline, history and totals** put every press on the clock of the device that began (`SharedClock`), directly or through a device both have met. A saved press never changes; only the calculation does, and it corrects itself when a measurement arrives.
- **A clock set by hand** is recognised from the steady clock, and presses made meanwhile get the time they would have had.
- Clocks less than a second apart count as equal. A device that met nobody keeps its own time.
- A device on an older version still syncs; its clock is matched after its update.

## 7.73.1 — the beginning press reaches every device

`versionName` 7.73.0 → 7.73.1, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the sync engine tests, a new test that failed before the fix, and the ledger on two real backups. Nothing is deleted. No screen and no database layout changes.

- **Fault:** after the 7.73.0 update two devices showed a different run time in the calendar. Each had saved its own BEGIN press after the update but before sync started. Sync noted such a row as "here, not shared yet" and never sent it, so each device counted from its own beginning.
- **Fix:** every sync now also sends rows that are still waiting like this, whatever left them behind. The presses that are stuck go out by themselves at the next sync; both devices then use the earlier beginning and work out history and totals again.

## 7.73.0 — history and totals come from the presses (B2b)

`versionName` 7.72.0 → 7.73.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the ledger with its real SQL (update, several devices, late syncs, restore, a year of data), the update on a copy of a real backup, the sync engine and restore tests, the 37 → 38 migration, the manifest truth test; the architecture guard passed. No screen changes. Old history is kept.

- **Database 37 → 38:** new tables `timeline_run` (calculated runs) and `total_base` (each task's total at the shared beginning), new column `presses.door` (the second placement a task was run through). Room writes the final `38.json` at the first build: commit that file.
- **One writer:** `TimelineLedger` is the only place that writes history and totals. A finished timer no longer writes either, and `TaskDao.update` keeps the stored totals, so an old copy of a task can never put an old total back.
- **Beginning:** the first device that starts 7.73.0 saves a BEGIN press and the current totals. History before it stays as it is. When two devices begin before they meet, the earlier one counts everywhere.
- **Late presses** correct the runs and totals they touch. Tested: every device ends with the same numbers, no two runs overlap.
- **Groups** get a run's time when it is first seen; moving a task later does not move its past.
- **Sync:** `presses` and `total_base` are shared; `timeline_run`, `totalRunTime` and `runCount` are calculated on each device. A history row that a device on an older version still sends is replaced when the presses know the run.
- **Sync fix:** rows written into a new table before sync woke up at the first start after an update were never sent. They are now; without this the starting totals would have stayed on one device.
- **Restore:** a Replace from an older backup keeps that backup's totals and begins again from there.
- **Removed, replaced by the above:** `RunLogRepository.recordRun` and the 7.71.0 comparison in Logcat. Unchanged: load, quota, deadline and scheduling figures.
- Update every device and profile. Runs on a device below 7.71.0 have no presses and do not count in the totals of the others.

## 7.72.0 — Timeline page

`versionName` 7.71.0 → 7.72.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the day log, the timeline rules, the screen file, the manifest truth test; the architecture guard passed. Nothing is deleted. The database layout does not change. The page only reads.

- **Main menu > Timeline** (new capability `timeline-screen`): one day at a time, with previous and next. The chart has one row per device and profile used that day; the log lists every run with its times, task, place, length and, when another device ended it, which one. Tapping a bar shows its line. Times without a run are listed as "Nothing recorded".
- **Data:** `task-storage/timeline` (bus v2) answers with the runs calculated from the presses. Only presses since 7.71.0 are there.
- **Design system:** `DayChart`, drawn in the saved theme's colors and sizes from dimens.xml.
- B2b (history and totals from the presses) moves to 7.73.0.

## 7.71.0 — every Start / Stop press is saved (B2a)

`versionName` 7.70.3 → 7.71.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the timeline rules, the 36 → 37 migration against the exported schema, the manifest truth test; the architecture guard passed. Nothing is deleted. No screen changes, and no number the app shows changes yet.

- **Database 36 → 37:** one new table, `presses`. Existing tables are untouched. Room writes the final `37.json` fingerprint at the first build: commit that file.
- **What is saved:** Start or Stop, the task, wall clock, a second clock nobody can set (time since the device started, and which start), slice length, device name, profile, and a number per device + profile. Never changed after it is written. The place id lives in no-backup storage, so a copied backup never makes two places one.
- **Not a press:** a slice that ran out (calculated from its length) and a run that another device stopped.
- **`Timeline`** calculates the runs: the last button pressed on any device wins, a slice never counts past its end, a Stop of a task that is not running changes nothing.
- **Comparison:** after each press, the runs of the last 48 hours are compared with the old history. Differences go to Logcat, tag `Timeline`.
- **Backup and sync** carry the new table by themselves. A device still on an older version keeps the presses it receives and uses them after its update.

## 7.70.3 — build memory

`versionName` 7.70.2 → 7.70.3, `versionCode` untouched. Nothing is deleted. Only `gradle.properties` changes how the project builds; no app code changes.

- Gradle and Kotlin each get their own limit (2.5 GB heap, 1 GB metaspace). Before, Kotlin copied Gradle's 4 GB, so the two could take about 10 GB.
- Gradle returns unused memory while idle and closes after 10 idle minutes instead of 3 hours. At most 4 build workers run at once.

## 7.70.2 — complete backup and restore (B1)

`versionName` 7.70.1 → 7.70.2, `versionCode` untouched. Not compiled for Android here. Run in the JVM: the settings catalog, backup check and device-table restore tests, the existing sync engine tests and the manifest truth test, all passing, and the architecture guard passed. Nothing is deleted. No screen and no database layout changes.

- **Settings:** the backup finds every preferences file on the phone instead of a list of four. `SettingsCatalog` (settings-storage contract) says what each file is: SHARED, DEVICE or TEMPORARY. Temporary state (a ringing alarm, the last call state, the selected task, the sync identity) is left out. An unlisted file is still backed up, and `SettingsCatalogTest` fails until it is listed.
- **Replace** makes all settings in the backup equal to it. **Add missing** now adds settings never set on this phone and overwrites none.
- **Database:** `task-storage/backup-copy` (bus v2) makes one consistent copy (`VACUUM INTO`), runs an integrity check and hands it over. The finished zip is read back and its database compared. Any failure is shown as a failed export.
- **Running timer:** the export waits for `task-list-screen/backup-settled` (bus v2), which answers once the paused run is saved.
- **Restore brings back** scheduled wakes, their return stack (Replace only), the call mode and task numbers, in the same transaction as the tasks. A wake whose time has passed comes back switched off. task-wake sets the future ones again.
- **Old backups:** still restore. Their wakes, call mode and task numbers are recovered; settings they never held cannot be.

## 7.70.1 — call-autoswitch: say why a phone call is ignored

`versionName` 7.70.0 → 7.70.1, `versionCode` untouched. Not compiled for Android here (syntax checked). Nothing is deleted. No behaviour changes.

A phone call that reached the app but never started a switch left no trace, and one that did not reach it left none either (reported on the device: a call came in, only the saved-mode row appeared in the bus log, and no `phone.call-state-changed` row). The receiver's logic is the same as in 6.80.0, so this step only makes the cause visible.

- **Logcat, tag `CallState`:** a line for every phone broadcast that reaches `CallStateReceiver`, a line for each reason it stops (call detection off, no INT slot, no state in the broadcast), the state change it saw (`IDLE -> RINGING: call started`, or "no new start or end"), and whether the switch finished or ran out of its 8 s.
- **README:** the root `README.md` is rewritten as a project README: what the app is and does, requirements, build and install, permissions, how the code is organised and an index of the docs. It still described the old `:feature`/`:core`/`:data` modules. Docs only.
- **Handoff docs:** `docs/handoff/` (README, working rules, architecture decisions, progress and next steps) so a new session can continue from the repository alone. Docs only.
- **Reading it:** no `CallState` line at all when a call comes means Android did not deliver the broadcast to the app (a phone permission, battery or auto-start restriction). A line that says "ignored" names the setting. "no new start or end" means a stale remembered state is hiding the start.

## 7.70.0 — call-autoswitch asks the timer owner over bus v2

`versionName` 7.69.0 → 7.70.0, `versionCode` untouched. Not compiled for Android here. Run in the JVM harness: the kernel and bus log (225 tests), the existing call-switch flow tests (29) and 3 new ones over bus v2, all passing, and the architecture guard passed. Nothing is deleted. 7.69.0 was tested on the device: all working.

- **`TimerOwner` link (new file `timer-owner-link.kt`):** the four things the call switch asks of the timer owner (state, select, pause, start) go through one small interface. `PortTimerOwner` sends them as unicasts to `task-list-screen/timer-state`, `timer-select`, `timer-pause` and `timer-start`; `BusTimerOwner` is the old bus v1 way, kept as the default of `CallSwitchFlow` so its 29 tests run unchanged.
- **The app uses bus v2:** `CallSwitchHandler` hands the flow a `PortTimerOwner`, and the hover bubble's "is the call task current?" question (`OverlayCommandHandler`) goes by the same link (`CallSwitchHandler.timerState()`).
- **Order:** each request is answered when the owner has done it, and the calls run one after another under the call switch's lock, so "select, then pause, then start" happens in that order. An owner that does not answer leaves a request unanswered and gives no state, so nothing is started, as before.
- **Manifest:** call-autoswitch declares the four addresses in `calls`.
- **Bus v1 timer requests are now unused by the app** (the owner still answers them). They can be removed in a later step once you say so.

## 7.69.0 — task-wake sends select and pause to the timer owner over bus v2

`versionName` 7.68.0 → 7.69.0, `versionCode` untouched. Not compiled for Android here (kernel and bus log: 225 tests in the JVM harness, architecture guard passed). Nothing is deleted. 7.68.0 was tested on the device: all working, and the multicast shows in the bus log.

- **Owner serves three more unicasts:** `task-list-screen/timer-select`, `timer-start` and `timer-pause`, doing exactly what the bus v1 requests do (same code path). The v1 requests are still answered, for `call-autoswitch` and the on-device test.
- **task-wake uses them:** the wake preempt and the return after it (`scheduled/scheduled-wakes.kt`) send `timer-select`, and a class-end card's Pause (`class-end/class-ends.kt`) sends `timer-pause`. They are sent without waiting, as the bus v1 publishes were, so the wake's lock is not held longer. A failed send shows in the bus log.
- **Manifests:** task-list-screen serves the three; task-wake calls them, and its `scheduled` and `class-end` switch lists carry them.
- **Not moved yet:** `call-autoswitch` (start, pause, select, state), in its own step because its flow has tests written against the bus.

## 7.68.0 — the timer owner on bus v2: `timer-state` as unicast, `running-changed` as multicast

`versionName` 7.67.0 → 7.68.0, `versionCode` untouched. Not compiled for Android here (the kernel was compiled and run in the JVM harness: 225 tests, including the manifest truth test, and the architecture guard passed). Nothing is deleted. This is the first real use of multicast.

- **Unicast, `task-list-screen/timer-state`:** the timer owner answers "what is current, is it running" over the packet network. task-wake asks it this way (`wake-state.kt`, `class-end/class-ends.kt`, from the folder's switch as its manifest now declares). If it does not answer in time the callers do what they did before for an unanswered question (keep what was known, or read the database).
- **Multicast, `timer/running-changed`:** the owner sends it when the timer starts, stops or moves to another task, with fields `running` and `task`. task-wake joins it (endpoint `task-wake/timer-changed`) and no longer subscribes to the bus v1 topic. It is a hint: task-wake asks `timer-state` every time it hears one, so a missed copy is repaired by the next copy or question. The name is agreed in one place, `Multicasts.TIMER_RUNNING_CHANGED`.
- **Bus v1 is kept on purpose:** the owner still publishes `timer.running-changed` and answers `timer.state-requested` on bus v1, because the timer screen's own view model and call-autoswitch read them. Nothing is removed.
- **Not moved yet:** the three requests (start, pause, select) and call-autoswitch. Its flow is written against the bus and has its own tests, so it should change in its own step. Membership rounds are not started (a member leaves when its capability stops); starting them needs the members to report, which comes later.
- **Manifests:** task-list-screen `serves` the answer and `multicastPublishes` the name; task-wake `calls` the answer (also in the class-end folder's switch list), serves its endpoint and `multicastSubscribes`.

## 7.67.0 — bus v2: multicast sequence numbers, gap detection and repair

`versionName` 7.66.0 → 7.67.0, `versionCode` untouched. Not compiled for Android here (the kernel and the bus log were compiled and run in the JVM harness: 224 tests, and the architecture guard passed). Nothing is deleted. Nothing in the app uses multicast yet, so the app behaves exactly as before.

A multicast is a hint and unicast is the truth. A member that misses a copy can now find out, and the plan is that it then asks the owner for the real state with an ordinary call.

- **Numbers:** every multicast send gets a number, counted per publisher and group (1, 2, 3 …). A refused send uses none. A late joiner is not told it missed what came before it joined.
- **Copies carry them:** a flat-field payload arrives with `fields.sequence` (the send's number) and `fields.missedCopies` (how many copies this member missed just before, because they failed, it was suspended, or they were lost). The names start with `multicast.` and are not listed as "ignored fields".
- **`SequenceWatch`:** for a member that wants to check itself. `accept(fields)` says how many were skipped and whether a copy is old or a repeat, so it can be ignored.
- **Repair:** the member sees a gap and asks the owner by unicast (for the timer, `timer/state`, in 7.68.0). The core does not repair for it, because only the member knows what its state is.
- **Bus log:** the sheet shows the send's number and, for a member that missed copies, "(missed N before)". Typed payloads get a number in the log but cannot carry it.
- **Scope:** only this app exists as a scope for now, so no scope switch is added; the hop limit already bounds how far a packet goes. Other apps come with the link phase.

## 7.66.0 — bus v2: multicast membership that looks after itself

`versionName` 7.65.0 → 7.66.0, `versionCode` untouched. Not compiled for Android here (the kernel and the bus log were compiled and run in the JVM harness: 219 tests, and the architecture guard passed). Nothing is deleted. Nothing in the app uses multicast yet, so the app behaves exactly as before.

A multicast group now cleans up after members that disappear or break, and one group cannot crowd the others. The numbers are in one place, `MulticastRules`.

- **Membership is a lease (like IGMP):** `CoreRouter.report(group, member)` renews it. `membershipRound()` runs one round; a member that did not report since the last round misses it, and the third miss in a row drops it. A delivered copy counts as a report. `startMembershipRounds()` runs a round every 30 s; nothing starts it yet.
- **Suspend after 3:** a member whose last 3 copies failed is skipped (no copy sent, shown as "suspended" in the bus log) until it reports again. A success in between resets the count. It touches only that group; the member's other work is unchanged.
- **Limits per group:** at most 32 members (the next `subscribe` returns false, the group goes on as it was) and at most 64 sends still being delivered (the next is refused as Busy, shown as an orange row).
- **Bus log:** a Busy refusal reads "Busy: too many sends of … are still being delivered"; a suspended member appears in the Members list.
- **Still to come:** sequence numbers and repair for a missed copy (7.67.0).

## 7.65.0 — bus v2: a true multicast, apart from unicast

`versionName` 7.64.0 → 7.65.0, `versionCode` untouched. Not compiled for Android here (the kernel and the bus log were compiled and run in the JVM harness: 212 tests, and the architecture guard passed). Nothing is deleted. Nothing in the app sends or joins a multicast yet, so the app behaves exactly as before; the timer owner moves onto it in 7.68.0.

Bus v2 now has two kinds of sending, as IP has: **unicast** (`Port.call`, one address, one reply) and **multicast** (one name many endpoints can join, no reply). The old "group" API (`broadcast`, `join`, `joins`) is untouched and unused; it goes away once multicast is seen working.

- **`Multicast(domain, name)`:** its own type, not an `Address`, so a unicast call to a multicast name or a multicast to one endpoint does not compile. Shown as `multicast/timer/running-changed`.
- **`Port.multicast(group, payload, timeoutMillis)`:** fire and forget. It returns a `MulticastReceipt` at once (packet id, how many copies, `refused` if not allowed, `await()` for each member's ending). The sender never learns who the members are.
- **One isolated copy per member:** each copy has its own slot and time limit, so a member that is slow, busy, quarantined or throws loses only its own copy. Nothing is thrown at the sender.
- **Membership at run time:** `CoreRouter.subscribe / unsubscribe / unsubscribeAll(service) / membersOf`. A capability that stops leaves everything. Joining twice is the same as once.
- **Declared publisher and subscriber:** manifest fields `multicastPublishes` and `multicastSubscribes` (empty by default), checked in `AccessRules`. A sender that is not the publisher is answered Not allowed; a join without the declaration fails at start-up.
- **Bus log:** one row for the send, `● v2 running-changed`, metric `Multicast · 3 of 3 · 4 ms · sender`, orange when a member missed its copy, red when refused. The sheet has a Members list with each member's ending. The Version filter and the problems filter count these rows.
- **Not yet (planned):** members that stop answering are dropped by a periodic check and per-group limits (7.66.0); sequence numbers and repair for a missed copy (7.67.0).

## 7.64.0 — bus v2, phase 3c: the retry rule per endpoint

`versionName` 7.63.0 → 7.64.0, `versionCode` untouched. Not compiled for Android here (the kernel and the bus log were compiled and run in the JVM harness: 204 tests, and the architecture guard passed). Nothing is deleted. Nothing in the app asks for a retry or declares a rule yet, so the app behaves exactly as before; this is the mechanism the next steps use.

A call may now ask to be sent again, and the endpoint that knows what repeating it does decides whether that is allowed.

- **`Repeat` (declared by the endpoint, `serve(address, file, handler, repeat)`):** `SAFE` (doing it twice is the same as once), `ONCE` (doing it twice is harmful, so a retry needs the call's idempotency key and a repeat is answered from memory) and `NEVER`, the default, so an endpoint that says nothing is never retried.
- **`Retry(times, delayMillis)` (asked by the caller, `Port.call(…, retry = Retry())`):** 1 to 5 more attempts, waiting the delay times the attempt number between them; the call's time limit is for each attempt.
- **When a retry happens:** the call asked for it, the reply is one a retry can help (Busy, Unavailable, No answer) and the endpoint allows it. Failed, Not allowed, Bad request, Not recognized, Incompatible and No route are never retried. Alarm endpoints are unchanged: the ring still never depends on the network and nothing retries a ring.
- **Bus log:** every attempt is its own row, `Ok · retry 2 · 3 ms · …`, and the packet sheet says `Attempt  2 of 3`.
- **Tests (+8):** a safe endpoint retried after a timeout with each attempt in the log, no retry unless asked, never and the default, once-only needs a key, a reply a retry cannot help, a call that works first time, and the limit on the number of retries.

## 7.63.0 — bus v2, phase 3b: the packet's own limits are enforced

`versionName` 7.62.0 → 7.63.0, `versionCode` untouched. Not compiled for Android here (the kernel and the bus log were compiled and run in the JVM harness: 196 tests, and the architecture guard passed). Nothing is deleted. Real packets are not affected: the longest route is 7 hops and the limit is 16.

The header has carried "hops allowed" and "time allowed" since 7.57.0, shown but not read. They are read now.

- **Hops allowed:** before a packet leaves, the network counts the hops its route needs (the sender's folder switch, router, core, the destination's router and folder switch, and the endpoint). A route longer than the packet allows is refused with `Failed`, "hop limit: the route needs 6 hops and the packet allows 4". Nothing runs and no service is blamed. `CoreRouter(hopsAllowed = …)` sets the limit; the default is 16.
- **Time allowed:** a call with no time at all (0 or less) answers `No answer` at once, "no time allowed", before anything is sent. The time a call may take was already enforced by its time limit: the handler is cancelled when it runs out, and the time spent waiting for a slot is taken off it. Nothing in that path changed.
- **Cancelling the caller:** a test now pins that cancelling the caller cancels the work the endpoint is doing and is not counted as a failure.
- **Bus log:** a packet refused before it left says "Failed before sending: …" or "Timed out before sending: …", not "at an unknown hop".
- **Tests (+5):** too many hops refused with nothing run, a short route and the default fit, no time, cancellation, and the row text.

## 7.62.0 — bus v2, phase 3a: a repeated call is answered from memory

`versionName` 7.61.0 → 7.62.0, `versionCode` untouched. Not compiled for Android here (the kernel and the bus log were compiled and run in the JVM harness: 191 tests, and the architecture guard passed). Nothing is deleted. No sender uses the new key yet, so nothing changes in the app until a later step opts a call in.

A call can now carry an idempotency key, so a retry cannot run the same work twice (a ring, a timer start).

- **`Port.call(to, request, timeoutMillis, key)`:** `key` is optional. The key is part of the packet header (the header bytes carry it, so it travels with the packet).
- **Per endpoint memory (`Repeats`, in `router.kt`):** the last 256 answers, each kept 60 s, scoped to the sender (the same key from another file is a different call). A call whose key the endpoint has already answered gets the same answer, takes no slot and does not run the handler again.
- **Only an answer that worked is kept.** A call that failed, timed out or was cancelled is forgotten, so the retry runs for real. A repeat that arrives while the first is still running waits for it (at most its own time limit) and gets its answer.
- **Bus log:** the row says `Ok · repeat · 0 ms · …`; the packet sheet shows `Key` and `Repeat  answered from memory (packet #41)`, and the log text says the handler did not run again.
- **Tests (+7):** same key runs once, no key or another key or another sender runs for real, a failure is not remembered, a repeat waits for a slow first, the window and the capacity, the key in the header bytes, and the sheet and row.

## 7.61.0 — bus v2: the ring-expire request travels as flat fields

`versionName` 7.60.0 → 7.61.0, `versionCode` untouched. Not compiled here (184 JVM tests and the architecture guard ran; the ring is checked on the device). Nothing is deleted.

`alarm-ringer/ring-expire`, the request that makes an expired timer ring, carried a Kotlin object. It now carries flat fields: `task` and `type` (the names `ring/ring-now` already reads; `type` falls back to `DEFAULT`, `task` is required). With this, every alarm request that carries data is flat fields.

- **Sender:** `alarm-line.kt` (task-list-screen), used by the countdown's expiry and the wait notice. **Receiver:** the handler in `alarm-command-handler.kt` reads the fields and then runs the same steps in the same order (hide the timer, cancel the saved schedule, cancel the missed notice, ring now). The ring never depends on the network and a ring never sounds without its notification, as before.
- **A request without `task`:** `Bad request` naming the field and nothing rings from this packet. The timer's own expiry path and the AlarmManager alarm are separate and unchanged.
- **Test (+1):** round trip, through bytes, the default and the missing field.

## 7.60.0 — bus v2: the timer-arming alarm requests travel as flat fields

`versionName` 7.59.0 → 7.60.0, `versionCode` untouched. Not compiled here (183 JVM tests and the architecture guard ran; the alarm is checked on the device). Nothing is deleted.

`alarm-ringer/schedule-start` and `schedule-delay-start` carried Kotlin objects. They now carry flat fields. The ring-expire request (`AlarmTimerExpireRequest`) is not part of this change; it follows in its own zip.

- **`payload-fields.kt`:** `AlarmTimerStartRequest.toFields()` / `Fields.toAlarmTimerStartRequest()` (`task`, `remainingSecs`, `type`, `alarmSecs`) and `AlarmDelayStartRequest.toFields()` / `Fields.toAlarmDelayStartRequest()` (`task`, `delaySecs`). The names are the ones alarm-ringer already uses inside its folders. `type` and `alarmSecs` fall back to the typed defaults; `task`, `remainingSecs` and `delaySecs` are required, and a request without them is a `Bad request` naming the field. Layout number `ALARM_REQUEST_SCHEMA = 1`.
- **Senders:** `alarm-line.kt` (task-list-screen, used by the timer start, the resume after a sync and the wait notice) and `alarm-sync.kt` (multi-device-sync).
- **Receiver:** the two handlers in `alarm-command-handler.kt` read the fields and then run their code exactly as before: the alarm is still armed through AlarmManager and the ring never depends on the network.
- **Test:** `alarm-sync-test.kt` serves the fields instead of the object. Kernel tests (+3): round trip, through bytes, defaults and the missing-field cases.

## 7.59.0 — bus v2: the foreground claim travels as flat fields

`versionName` 7.58.2 → 7.59.0, `versionCode` untouched. Not compiled here (180 JVM tests and the architecture guard ran; the claims are checked on the device). Nothing is deleted. The kernel ceiling in the architecture guard goes from 14 to 15 files, a deliberate decision for the one new kernel file, `network/payload-fields.kt`.

`foreground-service/claim-start` carried a Kotlin object, which cannot be written as bytes. It now carries flat fields, so the busiest packets between capabilities can later leave the process. The address, the reply (`HELD` or `REFUSED`), the priority and the controller's logic are unchanged.

- **`payload-fields.kt`:** `ForegroundServiceRequest.toFields()` and `Fields.toForegroundServiceRequest()`. A nested part has a dotted name (`content.title`, `content.action.label`, `content.fullScreen.extra.<key>`, `launch.className`); enums travel by name; a part or value that is not set is left out and the reader uses the typed default. A missing required field or an unknown enum name is a `Bad request` naming the field, not a failure of the controller. Layout number `FOREGROUND_CLAIM_SCHEMA = 1`.
- **Senders:** alarm-ringer (`claim-line.kt`), task-wake (`alert-wakes.kt`), file-manager (`file-jobs.kt`) and multi-device-sync (`sync-coordinator.kt`, line count unchanged) send the fields. **Receiver:** the foreground-service controller reads the fields and builds the same object as before.
- **Bus log:** a claim now shows its Size in bytes and schema 1 in the packet sheet instead of "typed object".
- **Tests (+6):** round trip with and without every optional part, through the byte codec, left-out parts, typed defaults for an older sender, malformed field and enum, and a claim over a real router.

## 7.58.2 — bus log: the Size row says what it means

`versionName` 7.58.1 → 7.58.2, `versionCode` untouched. Not compiled here (JVM tests and the architecture guard ran). Nothing is deleted. Wording only; no behaviour changes.

The Size row said "not flat fields" for every packet that is not flat fields, including one that carries nothing, and the words did not say what to do.

- **"no payload"** for a packet that carries nothing (`Unit`).
- **"typed object, can't leave this app yet"** for a packet that carries a Kotlin object or a single value. These are converted to flat fields in the next zips, one capability at a time, before the app-to-app link.
- Flat fields still show `N bytes encoded`.

## 7.58.1 — bus log: the packet header is shown as short rows

`versionName` 7.58.0 → 7.58.1, `versionCode` untouched. Not compiled here (JVM tests and the architecture guard ran; the sheet is checked on the device). Nothing is deleted.

On the device the packet sheet showed the header as one long line with no "Header" label, and no Size row. A row gives its label whatever width the value leaves, and the header value was long enough to squeeze the label away.

- **Header:** five short rows in the packet sheet: Bus version, Schema, Packet, Hops allowed, Time allowed.
- **Size:** always shown for a packet with a header. It says how many bytes the packet would weigh when it is flat fields, and "not flat fields" for a typed payload (for example `claim-stop`), which cannot be written as bytes yet.

## 7.58.0 — bus v2, phase 2: the payload schema and the codec

`versionName` 7.57.0 → 7.58.0, `versionCode` untouched. Not compiled here (174 JVM tests and the architecture guard ran; the sheet lines are checked on the device). Nothing is deleted; the kernel stays at 14 files because the new types live in `endpoint.kt`.

A packet can now be written as bytes and read back, which is what leaving the process (a call to another app) needs. Callers are unchanged: `Fields.of(...)` works as before and the in-process path still hands the object over directly.

- **Schema:** `Fields.withSchema(n)` names the layout of a payload (starts at 1) and the header carries it. It is not the bus version: a sender bumps it when it changes a payload's fields.
- **`PayloadCodec`:** `encode(header, fields)` writes the fixed envelope, the header and the fields (text, whole number, decimal, yes/no); `decode(bytes, speaks)` reads them back. Bad bytes never throw: not a bus packet, cut off, a trailing byte, an unknown field type and too big all answer `Decoded.Invalid(reason)`, and a packet in a version this side does not speak answers `Decoded.Incompatible(version)` after reading only the envelope.
- **Size limit:** `MAX_PACKET_BYTES` is 512 KB, below Binder's roughly 1 MB. Larger data is handed over as a file, not inside a packet.
- **Same-version rules, tested:** a reader ignores fields it does not know and uses defaults for the ones that are missing, so a newer and an older build that share a bus version read each other.
- **Bus log:** the packet sheet's Header line has the schema (`bus v2 · schema 1 · packet #41 · …`) and a Size line says how many bytes the packet would weigh if it left the process. Not shown for a payload that is not flat fields.

## 7.57.0 — bus v2, phase 1: the packet header, the envelope and the Incompatible reply

`versionName` 7.56.3 → 7.57.0, `versionCode` untouched. Not compiled here (165 JVM tests and the architecture guard ran; the log lines are checked on the device). Nothing is deleted; the kernel stays at 14 files because the new types live in `endpoint.kt`.

First step of the bus-version work: each packet now says which bus version it is written in, and a side that does not speak that version says so instead of guessing.

- **`PacketHeader`:** bus version, packet id, reply-to (0 for a packet that starts a conversation), hops allowed (16) and the time the sender allows. `BUS_VERSION = 2` (bus v1 is the event bus, bus v2 is the packet network). Only the version is acted on in this phase; the other fields are carried and shown, and the later phases (dedupe, deadlines, hop limit) will read them.
- **`Envelope`:** the fixed four bytes at the front of every packet in every bus version: `E`, `V`, then the version in two bytes. It never changes, so a side that speaks another version can still read "bus packet, version N" and answer.
- **`Reply.Incompatible(speaks)`:** the core reads the version of a packet that leaves a capability. If the receiving side does not speak it, the packet stops at the core and the reply lists the versions that side does speak, so a sender that speaks one of them can send again in it. Nothing is delivered and the receiving service is not blamed (no quarantine). `CoreRouter(speaks = …)` defaults to this build's version, so today nothing changes for the app.
- **Bus log:** the new reply is orange, "Incompatible", with the note "Peer speaks v3, v4; this packet is v2". The packet sheet has a Header line: `bus v2 · packet #41 · hops allowed 16 · time allowed 5000 ms`.
- **Tests:** envelope bytes and round trip, a newer layout still shows its version, Incompatible stops at the core, two-version receiver takes either, no quarantine, header in the log and in the sheet (+9).

## 7.56.3 — timer: `timer.running-changed` only when something changed

`versionName` 7.56.2 → 7.56.3, `versionCode` untouched. Not compiled here (JVM tests and the architecture guard ran; the behaviour is checked on the device). Nothing is deleted.

While a timer ran, the bus log showed `timer.running-changed` and two `timer.state-requested` every second, and it stopped when the timer was paused. The timer owner announced the change on every refresh of the timer card, and the card refreshes once a second as the countdown ticks.

- **Fix at the source:** `TimerOwnerHost` now remembers what it last announced (running or not, and the current task id) and publishes `timer.running-changed` only when one of the two differs. The task id is part of the comparison because task-wake uses the topic to learn that the timer moved to another task while still running.
- **Effect:** one announcement per start, pause or task switch. task-wake no longer asks `timer.state-requested`, re-plans the class end and evaluates the wakes every second, which also saves battery.
- Bus v1 stays as it is; moving the timer owner to bus v2 waits until the packet protocol has the missing parts.

## 7.56.2 — bus log: status circles are coloured

`versionName` 7.56.1 → 7.56.2, `versionCode` untouched. Not compiled here (156 JVM tests and the architecture guard ran; the colours themselves are checked on the device). Nothing is deleted.

Every status in the bus log was black and white. The circle that starts a row now has a colour, in every tab.

- **One meaning for each colour:** green worked or healthy, orange needs attention, red failed or refused or quarantined, blue an event (v1) that is fine. The shape is a filled circle for every packet (v2) and the hollow one for an event (v1), as before; the triangle and the cross are gone. The reply word, the note line and the router counters stay in text, so a colour is never the only signal.
- **Traffic:** a packet's circle is coloured by its reply (`TrafficRowText.toneOf`: Ok green; Busy, No answer, Not recognized, Bad request and No route orange; Not allowed, Unavailable and Failed red). A v1 event is blue, or orange when it carries a problem. The "Last 5 minutes" row has a circle too, orange when something did not go through.
- **Map:** the circle moved from the second line to the start of the title, as in Traffic, coloured by the router's state (green fine, orange needs attention, red quarantined).
- **Rules:** a circle before each topic, green when the manifests, receivers and senders agree and orange when they disagree.
- **Sheets:** the status line and the hop where a packet stopped, and the Map's router and core sheets, show the same coloured circle.
- **Design system:** `ListRow` takes an optional `tone` and `FormSheet.note` and `line` take one; with none, text looks exactly as before. `RowTone` (pure), `ToneColors` and eight named colours (`app_tone_*`): a darker shade for a light page and a lighter one for a dark page, chosen by the look's page colour.
- **Help texts** of the three tabs describe the colours instead of `● ▲ ✕ ○`.

## 7.56.1 — bus log: the capability is renamed, and the status dot comes first

`versionName` 7.56.0 → 7.56.1, `versionCode` untouched. Not compiled here (154 JVM tests, including the manifest truth test, and the architecture guard ran). The old files are removed by `scripts/apply-7.56.1-deletions.sh` (24 files, safe to run twice). Nothing else is deleted.

The goal is one name for the page and one for the two buses, so no later change has to rename them again.

- **`event-log` is now `bus-log`:** the folder `capabilities/bus-log`, the package and namespace `com.eevdf.capabilities.buslog`, `BusLogActivity` (`bus-log-activity.kt`), `BusLogManifest` with the capability id `bus-log`, and the screen file `bus-log.screen.yaml`. The Gradle module path, the composition list, `AppRoutes.BUS_LOG` / `busLog()` and the main menu item (`action_bus_log`) follow.
- **The kernel's log store follows the same words:** `BusEventLog` is `BusLog` and `BusEventRecord` is `BusRecord` (`bus-log.kt`, `bus-log-test.kt`). It holds the records of both buses, so "event" in its name was the confusing part. The file count of the kernel is unchanged.
- **Every remaining "event log" in comments and manual pages now reads "bus log"**, except past CHANGELOG entries and old deletion scripts, which record history.
- **The row title reads icon, version, name:** `● v2 claim-start`, `○ v1 app.foreground-changed`.

## 7.56.0 — bus log: a bus version on every row, and a version filter

`versionName` 7.55.1 → 7.56.0, `versionCode` untouched. Not compiled here (JVM tests for the filter and the row text ran; the screen engine and the sheet are built on the device). Nothing is deleted.

The two buses now have one name each, everywhere the app shows them: **bus v1** is the events (a fact published to everyone who listens) and **bus v2** is the packets (a request to one address, with a reply). The event log is called the **bus log**.

- **Every row says its version** (`traffic-row.kt`): `v2 ● claim-start` for a packet, `v1 ○ app.foreground-changed` for an event. A v1 row has no result, so it keeps the hollow dot.
- **A version filter** on the bus log's toolbar (`event-log.screen.yaml`, `event-log-activity.kt`): a new button with a count badge opens a bottom sheet with `v1 · Events` and `v2 · Packets`. Nothing chosen shows both, and choosing both is stored as nothing chosen, the way the topics work. It narrows first; the existing filter then narrows what is left. The "Last 5 minutes" row counts only the versions shown. The sheet has no title, like the other option sheets.
- **`traffic-filter.kt`:** `Version`, `versionOf` (a row with a packet is v2), `versions` in `Choice`, and the sheet helpers, with tests.
- **Screen engine** (`screen-parser.kt`, `toolbar-menu.kt`, `badge-action-view.kt`): a toolbar `action` can take an optional `icon` (`filter`, the default, or `layers`, the project's existing layers drawable). The badge button takes its icon and its accessibility text from the screen file. No icon was added or changed.
- **Names:** the screen title, the Clear dialog and the main menu entry now read "Bus log". Code names (the `event-log` folder, package and capability id) are unchanged; renaming them is its own later change. The Traffic tab keeps its name.
- **Not part of this change:** the Rules tab still lists v1 topics only; showing v2 addresses there comes later.

## 7.55.1 — task-wake: a wake ring never sounds without its notification

`versionName` 7.55.0 → 7.55.1, `versionCode` untouched. Not compiled here. Nothing is deleted.

- **Why:** on the device a scheduled wake with the app closed rang with no notification, although its foreground-service claim was held (the Event Log showed the claim released with id 3101 and no failed claim).
- **`alert/alert-wakes.kt`:** the alert now reads the answer to its claim. If the claim did not hold, the same notification is posted through `notification/post-requested`. If it held, 1.5 s later the alert asks Android which notifications are up; when its id is missing it logs why (notifications on or off, channel importance) and posts the same content as an ordinary notification. The ring itself is not delayed.
- **Log lines** (`TaskWakeAlert`): `claim held`, `claim did not hold (...)`, `app shown, no notice needed`, `notice 3101 is showing` or `is NOT showing: ...`.

## 7.55.0 — task-wake: the last calls between the folders go over packets (phase B3b-2)

`versionName` 7.54.0 → 7.55.0, `versionCode` untouched. Not compiled here (150 tests ran on a JVM, including the manifest truth test; the architecture guard passes; the syntax check is clean). Nothing is deleted. Behaviour is meant to be unchanged.

The 7 remaining calls from one task-wake folder into another became packets. Now no folder calls another folder's code; they talk through packets, and only the coordinator (the front door) and `WakeState.evaluate` (the order in which the folders are asked) still call the folders' switch files.

- **`class-end/` serves four endpoints** (new `class-end-endpoints.kt`): `alerts-on` (yes/no), `plan {now}` (when the next end comes, or 0), `announce` and `run-state-changed`. Senders: `class-wake/` (the first three) and `scheduled/` (the last).
- **`class-wake/replan`** (in `class-wake-endpoints.kt`), sent by `class-end/` when what is running changes.
- **`scheduled/select-preempting {task}`** (new `scheduled-endpoints.kt`), sent by `class-wake/` when a card is answered with Preempt or Select. It sends the task's id; `scheduled/` reads the task itself.
- **A send that does not get through** is logged and the sender goes on: `alerts-on` then counts as **on** (so a plan is kept and an alarm is never cancelled by a glitch), `plan` then counts as none this round (the next plan tries again), the others are simply not repeated. Each packet has a 10 second limit.
- **Locks:** `plan`, `announce` and `replan` take the `WakeState` lock inside, and none of their senders holds it; `select-preempting` runs under its sender's lock and does not take it; `run-state-changed` answers at once and does its work in the background, as before.
- **Interfaces:** `endAlertsOn`, `planEnds` and `selectPreemptingLocked` left the switch interfaces (nothing else used them); the coordinator's calls (`announceEnds`, `onRunStateMaybeChanged`, `replan`, ...) are unchanged.
- **Manifest:** `serves` has the six; `switchCalls` lists what `scheduled`, `class-wake` and `class-end` send.
- **Check on device:** the three wake checks as before; with deadline or realtime tasks, a class-wake card still appears when a window opens and an end card when it closes while that task runs.
- **Next:** the alarm-ringer slices, and the missing notification for a scheduled wake with the app closed.

## 7.54.0 — task-wake: the card and ring calls between folders go over packets (phase B3b-1)

`versionName` 7.53.0 → 7.54.0, `versionCode` untouched. Not compiled here (150 tests ran on a JVM, including the manifest truth test, which fails if an address is missing; the architecture guard passes; the syntax check is clean). Nothing is deleted. Behaviour is meant to be unchanged.

`scheduled/`, `class-wake/` and `class-end/` no longer call `alert-wakes.kt` for the card and the ring; they send packets to `alert/`, which owns the slot and the ring. 24 direct calls became packets.

- **Four new endpoints in `alert/alert-endpoints.kt`:** `show-card` (the card and whose it is; answers true when shown or refreshed, false when another card holds the slot), `hide-card {kind, id}`, `ring-wake {key, task, name, title, text, profile, pause}` and `stop`. They do not take the `WakeState` lock, which the sender holds while it waits.
- **`AlertSwitch` is now only the reads:** `slot()`, `holds(kind, id)` and `current()`. The four write calls (`showCardLocked`, `hideCardLocked`, `stopAlertLocked`, `alertLocked`) are no longer in the interface; `createAlertWakes` registers the endpoints, so the coordinator no longer calls `serveAlert`.
- **Senders:** each folder uses its own port through four small helpers in the switch file (`showCard`, `hideCard`, `stopAlert`, `ringWake`). The card travels as the typed `CardSpec` the app already uses on `card.show` (a local packet inside task-wake; its row reads `CLASS_WAKE x: <title>`).
- **Time limit:** a ring asks three questions of other capabilities (one second each) and claims the foreground service, so the four calls and the notices get a 10 second limit instead of the default.
- **A failed send is logged** (`Log.w` and a row in the event log). A card that does not get through leaves its wake pending, as a refused card does; a ring that does not get through is not repeated.
- **Diagnostic added for the missing wake notification:** `alertLocked` now writes a `Log.w` line when its foreground-service claim does not get through. Nothing about the claim itself changed.
- **Manifest:** `serves` has the four; `switchCalls` of `scheduled`, `class-wake` and `class-end` list what each sends.
- **Still direct:** the coordinator's calls into each folder (the front door) and 7 calls between `class-wake/`, `class-end/` and `scheduled/` (B3b-2).
- **Check on device:** the same three checks as for 7.53.0.

## 7.53.0 — task-wake: one card slot, owned by alert (phase B3a)

`versionName` 7.52.0 → 7.53.0, `versionCode` untouched. Not compiled here (150 kernel, rules and task-wake tests ran on a JVM, 5 of them new for the slot; the manifest truth test and the architecture guard pass; the syntax check is clean). Nothing is deleted.

Three folders each kept their own marker for "my card is up" (`shownCard`, `shownClass`, `shownEnd`) in `WakeState`, and the others read them to decide what may show and who answers a button. Now `alert/` owns one card slot and the three markers are gone.

- **The slot rule:** a card is shown only into an empty slot, or by the card that already holds it (a refresh of its text). Any other card is refused, and the sender keeps its wake or end pending; it is looked at again when the slot frees (every answer already runs the evaluation). Only the holder frees the slot.
- **`alert/card-slot.kt`** is the rule on its own (no Android), tested with five tests. `AlertSwitch` now has `showCardLocked(kind, id, card)` (true when shown), `hideCardLocked(kind, id)` (does nothing when another card holds the slot), `slot()` and `holds(kind, id)`; `WakeCard` and `WakeSlot` are declared in the switch file.
- **`WakeState`** lost `shownCard`, `shownClass` and `shownEnd`. `evaluateLocked` asks the slot (a scheduled wake is tried when the slot is empty or holds a scheduled card). The coordinator's `answerShown` and the alert screen's "Yield" label read the slot's kind.
- **Order inside a card's show:** a class wake or end is now marked shown (and saved) after its card is accepted, not before. A crash between leaves it unshown, so it alerts again after a restart (the safe side).
- **The one deliberate tightening:** a class end's card can no longer be put up over a scheduled wake's card; it waits until that card is answered. The normal flow never did this (`evaluateLocked` tried scheduled first). A class wake's card still gives its place to an end's through `class-wake/yield`, which runs before the end's card is shown; if that packet fails the end waits until the wake card is answered.
- **Still direct calls (B3b):** `showCardLocked`, `hideCardLocked`, `stopAlertLocked` and `alertLocked` between the folders; they become packets next.
- **Check on device:** see the notes with the delivery.

## 7.52.0 — task-wake: each folder keeps its own live state (phase B1 and B2)

`versionName` 7.51.0 → 7.52.0, `versionCode` untouched. Not compiled here (145 kernel and rules tests ran on a JVM, including the manifest truth test; the architecture guard passes; the syntax check is clean). Nothing is deleted. Behaviour is meant to be unchanged.

The live values of task-wake were shared by four folders under one lock, and three folders wrote values that belonged to another. This removes those writes.

- **B1: `alert/` keeps its own notes.** `alerting` (which wake is ringing), `bgAlert` (an alert begun with the app closed still holds the process) and `shownSpec` (the card that is up) were fields of `WakeState`, but only `alert/` used them. They are now private to `alert-wakes.kt`. The alert screen reads the card through one read-only call, `AlertSwitch.current()`, and `WakeState` no longer has the three fields.
- **B2: no folder clears another folder's marker.**
  - `alert/` no longer clears `shownCard`, which is `scheduled/`'s. `scheduled/` clears it itself when it clears the wake.
  - `class-end/` no longer clears `shownClass` or edits the waiting class wakes, which are `class-wake/`'s. When a class end's card takes the place of a class wake's card, it sends `task-wake/class-wake/yield` and `class-wake/` gives the card up itself (the same code it already used when the current task changed under its card, now one function).
- **New `class-wake/class-wake-endpoints.kt`** serves `yield`, registered by `createClassWakes`; `ClassWakeCalls` in the switch file holds the address. The handler does not take the `WakeState` lock, which the sender holds while it waits, so it cannot freeze.
- **Manifest:** `serves` has `class-wake/yield`; `switchCalls` has `class-end` with it.
- **Removed:** `ClassWakeSwitch.saveClassPendingLocked` (only `class-end/` used it; now private to `class-wake/`).
- **One difference to know:** a `yield` packet is now sent each time a class end's card is put up, even when no class card is up; it does nothing then, and the row shows under "Show packets inside one capability".
- **If the yield does not get through** it is logged and the end's card shows anyway; the class wake's card stays marked up until its own next evaluation takes it back.
- **Still direct, by design, until B3:** `showCardLocked`, `alertLocked`, `hideCardLocked`, `stopAlertLocked`, and the card order (which card may show) in `WakeState.evaluateLocked`.
- **Check on device:** see the notes with the delivery.

## 7.51.0 — task-wake: the wake notices and dialogs go over packets (phase A)

`versionName` 7.50.0 → 7.51.0, `versionCode` untouched. Not compiled here (145 kernel and rules tests ran on a JVM, including the manifest truth test, which fails if an address is missing from the manifest; the architecture guard passes). Nothing is deleted.

Eight calls between the folders of task-wake that touched no shared state now go over the packet network, so `scheduled/`, `class-wake/` and the coordinator no longer call `alert/` directly for them. Behaviour is meant to be unchanged.

- **New `alert/alert-endpoints.kt`**: serves five endpoints, each with flat fields: `post-missed {task, name, at}`, `post-notice {task, title, text}`, `cancel-notice {task}`, `open-prompt {task}`, `open-state {task}`. The notification content and the Intent are built here, so the senders know neither.
- **`alert/alert-switch.kt`**: `AlertCalls` holds the five addresses and `serveAlert(...)` registers them; `postMissed`, `postNotice`, `cancelNotification`, `startPromptHost` and `startStateHost` are gone from the `AlertSwitch` interface and from `alert-wakes.kt` (nothing else used them).
- **Callers:** `scheduled-wakes.kt` (4 sites), `class-wakes.kt` (2) and `wake-coordinator.kt` (2) send a packet with their own port. None of the five takes the `WakeState` lock, so sending them from inside it cannot freeze.
- **Manifest:** `serves` lists the five; `switchCalls` gained `scheduled` and `class-wake` with what each sends.
- **A failed send** is logged (`Log.w` and a row in the event log); the notice is lost and nothing else stops, as for the alarm.
- **Still direct, by design, until Phase B:** `showCardLocked`, `alertLocked`, `hideCardLocked`, `stopAlertLocked` (the card and ring state in `WakeState`) and all calls into `class-end/`, `class-wake/` and `scheduled/`.
- **Check on device:** a wake set for the near future shows its card and rings; its "missed" notice appears when the app was closed past the time; opening the wake prompt and the state dialog from a task still works; a Traffic row `post-missed`, `cancel-notice` or `open-prompt` appears (inside one capability, so under "Show packets inside one capability").
- **Next:** Phase B (alert owns the card and ring state).

## 7.50.0 — Map tab: the packet network as a monitor

`versionName` 7.49.0 → 7.50.0, `versionCode` untouched. Not compiled here (145 kernel, rules and Traffic tests ran on a JVM here, 9 of them new; the architecture guard passes). **Removed:** the old Map rows ("sends N topics · receives M topics"); nothing else shows those counts now. No files are deleted.

The Map tab now shows the network the way a network monitor does: the core, then each capability's router, with switches and nodes one tap deeper.

- **List:** the core first, then the routers with problems, then the rest by name. Each row has three lines: its name and what it is (`core`, `router`); the metric with a dot (`● 612 in · 0 refused · 0 waiting`; the core says `passed` and `refused`); and its size (`3 switches · 17 nodes`, with `critical` or `bulk, 4 at once` when its manifest sets one). ● is fine, ▲ needs attention (refused as busy, packets waiting, nodes that failed, never answered or got bad requests), ✕ is quarantined. An orange line says why.
- **Router sheet:** its health, counters, priority (critical is never queued or refused), slots and waiting room, then each switch with its counters and under it every node with `got · failed · lost` (and `bad` for requests that did not fit). A troubled node gets a ▲. **Show its traffic** opens the Traffic tab with only the packets this capability sent or received, including the routine ones inside it. Copy puts the sheet on the clipboard as text.
- **Core sheet:** passed and refused, and every router with its counts.
- **Kernel:** one read-only addition, `CoreRouter.profileOf(service)`, so the screen can show a capability's priority and slots. Nothing else in the kernel changes.
- **Counters run from the start of the app**; the Map help says so.
- **The new code:** `network-map.kt` is pure (counters in, rows and sheet parts out) and tested; the activity only draws.
- **Check on device:** the first row is `core`; alarm-ringer says `critical`; a quarantined or busy capability sorts to the top with an orange line; tap a router and see its switches and nodes; Show its traffic lands on Traffic with a filter badge; the old per-capability rows are gone.
- **Next:** update the project doc with 7.32.0–7.50.0, then the remaining alarm-ringer conversion slices.

## 7.49.0 — Traffic tab, phase 4: tap a row for its sheet, with a traceroute

`versionName` 7.48.0 → 7.49.0, `versionCode` untouched. Not compiled here (134 kernel, rules and Traffic tests ran on a JVM here, 8 of them new or rewritten; the architecture guard passes). Nothing is deleted.

Tapping a Traffic row now opens a sheet instead of expanding the row in place. The list stays three lines; the detail is here.

- **Packet sheet:** the endpoint and its result (`▲ No answer`), then `From`, `To`, `Sent` (to the millisecond), `Took` and `Kind` (between capabilities, or inside one capability, with a line saying it used no router, no core and no quarantine check). Then the route, what was **Sent**, the **Answer** (or why there is none), and any fields the receiver ignored.
- **The route reads like a traceroute:** `Route to should-ring`, a summary (`7 hops · 2 ms`, or `stopped at hop 7 · 1000 ms`), then one numbered line per hop: its number, what it is (`node`, `switch`, `router`, `core`), **its own name only** (`alarm-expiry.kt`, `ring`, `alarm-ringer`, never the whole path, so a deep tree stays one short line per hop), and the time the packet reached it in milliseconds with two decimals (`0.09 ms`, since the quick hops take microseconds). The node line also says how long its code ran (`0.33 ms · ran 41 ms`), which is where a packet's `Took` time goes. A hop that held the packet and never answered shows `* * *`. A hop that stopped it says why on its line (`✕ denied`, `✕ not recognized`, `✕ busy`, `✕ failed`). The hops it should have passed and did not stay on the list as `not reached`.
- **Kernel:** each hop now records what it is (`kind`), how many microseconds after sending the packet reached it (`atMicros`) and how long it held it (`heldMicros`). `PacketHop` gained both with defaults, so nothing else changes. The Copy text keeps its old per-hop lines.
- **Bus event sheet:** the topic, who sent it, how many receivers, and the payload; a group send with a lost or stopped member names it.
- **Copy** on the sheet copies everything the log holds for the row. Close is the sheet's own button.
- **The sheet is the design system's `FormSheet`**: no new layout and no new sizes. Its wording is built by `packet-sheet.kt`, which is pure and tested.
- **Removed:** the in-row expand and its Copy button (the sheet replaces them). The Map and Rules rows still expand as before.
- **Check on device:** tap a packet row (for example `claim-start`) and see a numbered route with times and `Route to claim-start`; tap a packet that stayed inside the capability and see 3–4 hops with no router or core; tap a bus event row and see its payload; Copy gives the full text. The hop lines are one text label each, so check they do not wrap on a narrow screen.
- **Next:** the Map tab as the network monitor (router, switch and node counters).

## 7.48.0 — Traffic tab, phase 3: a summary row, "Only problems", and routine inside packets hidden

`versionName` 7.47.0 → 7.48.0, `versionCode` untouched. Not compiled here (125 kernel, rules and Traffic tests ran on a JVM here, 8 of them new; the architecture guard passes). Nothing is deleted. Only the event-log capability changes.

- **Summary row** at the top of Traffic: `Last 5 minutes`, then `128 packets · 2 with a problem · 90 inside one capability hidden`. With a problem, an orange line says to open the filter and choose Only problems. It is worked out when the log changes, so with no new traffic it shows the count as of the last event.
- **Routine packets are hidden by default:** a packet that went through and stayed inside one capability (the alarm's own steps) no longer fills the list; one that did not go through always shows. The summary says how many are hidden.
- **Filter sheet:** two choices come first, above the topics. `Only problems` keeps only what did not go through (a packet that was busy, got no answer, was not recognized, was malformed, had no route, was refused or failed, and a group send with a lost or failed member) and drops bus events and good packets. `Show packets inside one capability` brings the routine ones back. The topics work as before and combine with both. The filter button's number counts the narrowed topics plus Only problems; showing inside packets does not count.
- **Empty list:** says `Nothing matches the filter` when the log has rows but none pass.
- **Check on device:** with a timer running, Traffic shows the summary row and only the packets between capabilities (for example `claim-start`); choose the inside choice to see `arm` and `show-timer`; choose Only problems with no problems and see the empty message; the filter button shows 1.

## 7.47.0 — Traffic tab, phases 1 and 2: one row per packet, in three lines

`versionName` 7.46.0 → 7.47.0, `versionCode` untouched. Not compiled here (117 kernel, rules and Traffic tests ran on a JVM here, 15 of them new; the architecture guard passes). Nothing is deleted and no kernel file was added. Phases 3 (Problems only filter, the "last 5 minutes" line) and 4 (the tap view with the route) and the Map tab as a network monitor come next.

The Traffic list showed each packet as two rows (the request, then the ending) with file paths in the body, so you had to read every line to learn whether it worked. Now a packet is one row, and its result is data.

- **Kernel:** `PacketInfo` (address, endpoint, from and to capability, local or not, result, milliseconds taken, what was sent, the network's note, every hop, and the hop that stopped it) is stored on the log record (`BusEventRecord.packet`, `BusEventLog.recordPacket`). `PacketResult` has one value for each kind of reply (`OK`, `BUSY`, `NO_ANSWER`, `UNRECOGNIZED`, `MALFORMED`, `NO_ROUTE`, `DENIED`, `UNAVAILABLE`, `FAILED`). The core writes one row per packet, when it ends; the row's text still holds the request, the ending and the hops, for Copy. Group sends keep their old rows.
- **Tests changed:** four old tests expected two text rows per packet. They now expect one row that holds both parts.
- **Rows (`traffic-row.kt`, pure and tested):** line 1 is the dot and the endpoint with the time at the end (● worked, ▲ needs attention, ✕ failed or refused, ○ a bus event). Line 2 is the metric: `Ok · 12 ms · alarm-ringer → foreground-service`, or `inside alarm-ringer` for a packet that stayed in one capability. Line 3 is what was sent, cut to one line. The orange line appears only for a problem, or for a receiver that ignored fields, and names a capability and folder, never a file.
- **Opened row:** shows the whole text (request, ending and every hop with its file) with Copy, as before.
- **Not in this phase:** coloured dots (the row's colours belong to the design system; the shapes carry the meaning for now), the tap sheet, the filter, and the Map tab.
- **Check on device:** open Event log, start a timer, and see one row per packet (`arm`, `show-timer`, `claim-start`) with `Ok` and `inside alarm-ringer` or `alarm-ringer → foreground-service`; a bus event shows `○` and its sender and receivers; tap a packet row to see its route and Copy.

## 7.46.0 — alarm-ringer, slice 1: the command handler talks to its folders by local packets

`versionName` 7.45.0 → 7.46.0, `versionCode` untouched. Not compiled here (102 kernel and rules tests ran on a JVM here, including the manifest truth test and the folder-switch test; the architecture guard passes). Nothing is deleted and no kernel file was added. Three redundant functions of the 7.41.0 switch files are removed (listed below).

The handler (`alarm-command-handler.kt`) used to call the folders' classes through their switch objects. Now it sends a packet and each folder answers with its own file, so a change inside `ring/`, `schedule/` or `screen/` cannot break the handler, and the Event log shows each step.

- **New endpoint files**, each registered by its folder's switch file (`ScheduleSwitch.serve`, `RingSwitch.serve`, `ScreenSwitch.serve`):
  - `schedule/schedule-endpoints.kt`: `schedule/arm` {task, secs, type}, `schedule/cancel-for` {task}.
  - `ring/ring-endpoints.kt`: `ring/ring-now` {task, type}, `ring/pause`, `ring/stop`, `ring/cancel-scheduled`, `ring/abandon`.
  - `screen/screen-endpoints.kt`: `screen/show-timer` {task, secs}, `screen/show-delay` {task, secs}, `screen/hide-timer`, `screen/hide-expired`, `screen/cancel-missed`. The notification content is built here and the claims on `foreground-service` now leave from `screen/screen-switch.kt` (the manifest's `switchCalls` gained `screen`).
- **All 12 are critical** (the manifest's `serves`): a local packet skips the core, the router, quarantine and the slot limits of 7.44.0, so the alarm path does not depend on the rest of the app.
- **The handler's six commands** (timer start, pause, cancel, delay start, expire, stop) send these packets in the same order as before. A step that does not get through is logged (the Event log row shows where it stopped, and `Log.w`) and the next steps still run, as before. The one exception: if `schedule/arm` fails, the start is reported as failed, as an exception from the scheduler used to be.
- **Not changed:** restore after a boot, the excluded-app question, and every call from a receiver or service in `ring/` to `schedule/`, `screen/` or `decide/`. These need an answer at once inside an Android callback and stay direct for now. Intent action names and receiver classes still come from the switch objects (they are names, not calls).
- **Removed from the switch files** (the handler was the only user): `ScheduleSwitch.schedule`, `ScreenSwitch.delay`, and `RingSwitch.pauseTimer`, `stopRing`, `cancelScheduledAlarm`, `abandonRing`.
- **Check on device:** a timer starts and shows its countdown notification; pausing removes it; a delay shows its notification; expiry rings with banner, sound and vibration, and the countdown claim is replaced by the expired one; Stop silences it and clears the notification; a ring while the app is closed. In the Event log each of these shows `net:alarm-ringer/<folder>/<name>` rows with `local`.

## 7.45.0 — Phase 2 of the cluster model: a request the receiver does not know is dropped and logged, and payloads can be flat

`versionName` 7.44.0 → 7.45.0, `versionCode` untouched. Not compiled here (102 kernel and rules tests ran on a JVM here, 9 of them new; the architecture guard passes). Nothing is deleted and no kernel file was added. No capability uses `Fields` yet; this is the part of the network they will use when the cross-folder calls become packets.

If node A starts asking for something node B has never heard of, only node A's file changes. B drops the packet, the log says what was asked, and A uses its own fallback.

- **`Reply.Unrecognized(at)`** (new): the destination service and folder exist but nothing answers that endpoint name. Before this it was `NoRoute`. `NoRoute` now means nobody is there at all (no service, or no such folder). The packet stops at the folder's switch (or the router, for the top folder) and the log reads `unrecognized: 'storage' does not know 'mode-v2'; it answers: mode`. Nothing in the service is touched and it is not blamed.
- **`Fields`** (new): a flat payload of named values (text, whole number, decimal, yes/no), with no class that both ends must share. `Fields.of("task" to "Tea", "secs" to 300)`; the receiver reads `string`, `long`, `double`, `boolean`, or `stringOr`, `longOr`, `booleanOr` for optional ones. An object, list or any other value is refused when the packet is built.
- **`Reply.Malformed(field, reason)`** (new): a field is missing or of the wrong type. It is the sender's mistake: the endpoint counts it (`RouteStats.malformed`), the supervisor is not told of a failure, and the service is never quarantined by it (tested with 12 in a row). An exception the handler throws itself is still `Failed` and still blamed.
- **Ignored fields are logged:** when the receiver answers without ever reading a field the sender put in, the log adds `(ignored fields: colour)`. This is how a sender that is ahead of its receiver shows up while the packet still works.
- **Tests changed:** three old tests expected `NoRoute` for a missing endpoint; they now expect `Unrecognized`. Nothing in the app branched on `NoRoute`.
- **Not in this phase:** converting any real call to `Fields`, a truth test that checks the sender's field names against the receiver's, crash-loop safe mode, and the separate alarm process.

## 7.44.0 — Phase 1 of the cluster model: each capability has a resource profile, and a full one answers `Busy`

`versionName` 7.43.0 → 7.44.0, `versionCode` untouched. Not compiled here (93 kernel and rules tests ran on a JVM here, 14 of them new; the architecture guard passes). Nothing is deleted and no kernel file was added (the kernel is still at its 14-file ceiling).

One slow or flooding capability could hold every caller waiting for the full timeout. Now each capability declares what it may use, and the network enforces it at the destination.

- **`profile` in the manifest** (defaulted, so every other manifest is unchanged): `ResourceProfile(priority, maxConcurrent = 16, queue = 32, budgetMillis = 0)`. `priority` is `CRITICAL`, `NORMAL` or `BULK`.
- **Slots.** A packet from another capability takes one of the destination's `maxConcurrent` slots. When all are busy it waits in a bounded lane, at most for the call's own timeout. A free slot goes to the oldest normal waiter first, then to a bulk waiter. A bulk service's lane is a quarter of `queue`, so bulk is shed first.
- **`Reply.Busy(at)`** (new): the lane was full, or the packet waited its whole time. The endpoint never saw the packet, the service is not blamed (no quarantine), and the sender decides: retry later, skip, or use a cached or default value. The log says `busy: '<service>' is at its limit: N running, M waiting`, and the hop that held the packet shows as stopped.
- **Critical is never queued or refused:** an address in the manifest's `critical` set, or a service whose profile is `CRITICAL`, skips the slots, like it skips quarantine. A packet inside one capability (the local path) is never held back by its own limit either, so the alarm path is as before.
- **`budgetMillis`:** the longest one handler may run for a packet from another capability. When it is shorter than the caller's timeout, the caller gets `TimedOut(budget)` and the slot comes back. A slow handler therefore cannot hold a slot until the caller gives up.
- **Slots always come back:** after a normal answer, an exception, a timeout, or a caller that cancelled while waiting.
- **Counters:** a router's traffic row now also reports `queued` (waiting now) and `busy` (refused); the hop that held the refused packet counts it as dropped. No screen shows these yet; they are in `CoreRouter.levels()`.
- **Set now:** `alarm-ringer` is `CRITICAL`; `multi-device-sync` is `BULK` (4 at once, 8 waiting). The two alarm questions that reach it already fail open (only an explicit "no" silences), so a `Busy` there still rings. Every other capability keeps the defaults.
- **Not in this phase:** one thread pool per capability, `Unrecognized` and `Malformed` replies, crash-loop safe mode, replacing the switch-file calls with packets, and the separate alarm process.

## 7.43.0 — task-wake's 1168-line coordinator is split into four folders

`versionName` 7.42.0 → 7.43.0, `versionCode` untouched. Not compiled here (79 kernel and rules tests ran on a JVM here, including the manifest truth test and the new folder-switch test; the architecture guard passes). **Files moved:** run `scripts/apply-7.43.0-deletions.sh` once to remove the 14 old flat copies (safe to run twice). `wake-coordinator.kt` is rewritten in place (1168 → 226 lines) and leaves the size baseline.

`WakeCoordinator` was one class with about 20 shared fields under one lock. Its code was cut by responsibility; the bodies are unchanged, only where they live and how they reach each other.

- **Top folder:** `wake-coordinator.kt` (subscriptions, the OS and activity entry points; same public functions as before), `wake-state.kt` (`WakeState`: the shared fields and the lock, plus `evaluate`, `evaluateLocked`, `refreshCurrentIfUnknown`, `isInside`, `isWithin`; and `WakeIds`, the shared names), and the shared rules and store (`wake-rules`, `class-wake-rules`, `class-wake-planner`, `class-end-rules`, `class-wake-store`).
- **`scheduled/`:** `ScheduledWakes` (arm, disarm, due, accept, dismiss, the return stack, restore of scheduled wakes), the AlarmManager scheduler and its two receivers.
- **`class-wake/`:** `ClassWakes` (a deadline / realtime task that became runnable, the one class alarm, replanning, accept, dismiss), the class alarm scheduler and receiver.
- **`class-end/`:** `ClassEnds` (a spent deadline budget or a closed realtime window while that task runs: plan, announce, pause, dismiss).
- **`alert/`:** `AlertWakes` (the card, the ring, the notifications, the ring decisions and the foreground-service claim) and the screens, receivers, wake lock, policy and notification content.
- **Switch files:** `scheduled-switch.kt`, `class-wake-switch.kt`, `class-end-switch.kt`, `alert-switch.kt`. Each declares an interface (the only thing another folder may name) and a factory; the class behind it is hidden. The four parts reach each other only through them, held in `WakeState`. A function named `...Locked` must be called with `WakeState.lock` held, as before; the others take it themselves.
- **Network:** the alert's sends (`should-ring`, `excluded-app-in-front`, `user-in-front`, `claim-start`, `claim-stop`) now leave from `Node("task-wake", "alert", "alert-wakes.kt")`, so each goes out by `task-wake/alert/alert-switch.kt` first; the manifest declares `switchCalls` for `alert`.
- **Folder-switch test** now counts only top-level names.

## 7.42.0 — Architecture guard: no source file past 1000 lines

`versionName` 7.41.0 → 7.42.0, `versionCode` untouched. Only a script and a list change; no app code, nothing is deleted. The guard passes, and fails when a listed file grows (tried here).

- **Rule 13** in `scripts/check_architecture.sh`: a main source file (capabilities, app, composition, kernel) may not pass 1000 lines. A file this long is one wrong edit away from breaking everything it holds, so it is split by responsibility into a sub-folder with a switch file, as `alarm-ringer` was.
- **Ratchet.** The 7 files already over are in `scripts/file-size-baseline.txt` with their line count: `task-repository` 1440, `list-builder-delegate` 1358, `file-manager-activity` 1223, `sync-coordinator` 1181, `sync-engine` 1169, `wake-coordinator` 1168, `main-activity` 1076. A listed file may never grow; once it is split under 1000 its line must be deleted (the guard says so).

## 7.41.0 — alarm-ringer is sorted into four folders, each reached only through its switch file

`versionName` 7.39.0 → 7.41.0 (this zip holds 7.40.0 and 7.41.0 together), `versionCode` untouched. Not compiled here (79 kernel and rules tests ran on a JVM here; the architecture guard passes). **Files moved:** run `scripts/apply-7.41.0-deletions.sh` once to remove the 18 old flat copies (nothing else is deleted; the script is safe to run twice).

The goal is containment: a wrong change in one part must not be able to reach the others. Folders are not Gradle modules, so a compile error still stops the module build; what the split limits is where wrong behaviour can spread and how much has to be re-tested.

- **Four folders** under `capabilities/alarm-ringer/.../alarmringer/`, packages unchanged (so the Android manifest, Hilt and the YAML card are untouched):
  - `schedule/` — `alarm-scheduler`, `alarm-state`, `timer-restore-plan`, `alarm-ringing-query-impl`, and `schedule-switch.kt`.
  - `ring/` — `timer-alarm-receiver`, `alarm-expiry`, `alarm-foreground-service`, `alarm-stop-receiver`, `alarm-ring-handoff`, `alarm-wake-lock`, `alarm-delivery-log`, `timer-expiry-handler`, and `ring-switch.kt`.
  - `screen/` — `alarm-activity`, `alarm-screen-host`, `alarm-overlay-tracker`, `alarm-notification-content`, and `screen-switch.kt`.
  - `decide/` — `alarm-notification-policy`, `foreground-app-detector`, and `decide-switch.kt`.
  - The top folder keeps `manifest.kt` (the router), `alarm-command-handler.kt` (the input) and `claim-line.kt`.
- **Switch files.** `ScheduleSwitch`, `RingSwitch`, `ScreenSwitch` and `DecideSwitch` are the only files of their folder another folder may use; each holds the few functions and constants the others need (for example `ScheduleSwitch.ringingTimer(context)`, `RingSwitch.requestRing(...)`, `ScreenSwitch.expired(...)`, `DecideSwitch.decide(...)`). The cross-folder calls in the command handler, the expiry, the foreground service, the stop and alarm receivers, the scheduler, the alarm page and the notification content now go through them. They are plain in-process calls, not network packets: most callers are Android callbacks that need the answer at once, and the ring must never wait on a timeout.
- **Restore** is decided in `schedule/` (`ScheduleSwitch.planRestore`); `RestoreAction` moved out of `TimerRestorePlan` into `schedule-switch.kt` (the unit test is updated).
- **Real hops on the network.** The files of `ring/` that send (`alarm-expiry`, `alarm-foreground-service`, `alarm-stop-receiver`) are nodes of the `ring` folder, so their packets leave by `alarm-ringer/ring/ring-switch.kt` first, and the manifest declares `switchCalls` for `ring`. `ClaimLine(net, "ring", "alarm-expiry.kt")` takes the folder.
- **New test** (`FolderSwitchTest`): no file may name a class, object or alias that lives inside another folder with a switch file, except what that switch file declares. `multi-device-sync` is on an explicit not-sorted-yet list (its `logic/` folder was made in 7.39.0 for one endpoint); the list may only shrink.

## 7.40.0 — Packets inside one capability stay inside it

Shipped together with 7.41.0.

- **Local path in the kernel.** A send whose destination service equals the sender's service goes sender switch → destination switch → endpoint: no router, no core and no quarantine check, and the log says `local`. The sender's switch still applies its `switchCalls` rule; a file in the top folder leaves with no rule. Inside one folder the switch is passed once.
- **Endpoint hop names** are the real path: `service/file.kt` in the top folder, `service/folder/file.kt` in a sub-folder.
- **`Receipt.accepted`** is also true for a local packet that reached its endpoint.
- **Truth test:** an address of the capability's own service needs no `calls` entry in `switchCalls`; `ClaimLine`/`AlarmLine` may name a folder.
- **Tests:** five new core-router tests (switch to switch with no core, top folder to sub-folder and back, the sender's switch rule with quarantine ignored, a missing endpoint, one folder passed once).

## 7.39.0 — The network's hops are real files; senders name only the destination

`versionName` 7.38.0 → 7.39.0, `versionCode` untouched. Not compiled here (73 kernel and rules tests ran on a JVM here, including the manifest truth test; the architecture guard passes). Nothing is deleted and no file is moved.

The protocol had become overhead at the call sites: every sender carried a node with a made-up switch name, and every manifest a `switchCalls` map. Now the route follows the folder tree and the sender writes the source file and the destination, nothing else.

- **Hops are real files.** A packet's trace names `<service>/manifest.kt` for a router, `<service>/<folder>/<folder>-switch.kt` for a switch, and the endpoint's file. A stop reads, for example, `STOPPED alarm-ringer/manifest.kt`.
- **A switch exists only for a real sub-folder.** A file in a capability's top folder has no switch and leaves straight through its router; a destination in the top folder is reached the same way. Only `multi-device-sync/logic/` has one today, and `logic/logic-switch.kt` is the new file for it.
- **Addresses** are `Address(service, endpoint)`, or `Address(service, folder, endpoint)` for a real folder. Renamed: `alarm-ringer/schedule-start`, `-pause`, `-cancel`, `-delay-start`, `ring-expire`, `ring-stop`, `excluded-app-in-front`; `app-foreground/user-in-front`; `foreground-service/claim-start`, `claim-stop`; `task-storage/call-switch-mode`, `call-switch-mode-set`; and `multi-device-sync/logic/should-ring`.
- **Senders** are `Node(service, file)`, or `Node(service, folder, file)` for a file in a sub-folder. `task-wake` has one port instead of two.
- **Endpoints** name the file whose code answers: `net.serve(address, "alarm-command-handler.kt", handler)`.
- **`switchCalls`** is gone from every manifest except `multi-device-sync`'s `logic`.
- **Truth test:** every node, endpoint file and switch must be a real file or folder, a sender in a sub-folder must name that folder, and an address with a switch needs the destination's `<folder>/<folder>-switch.kt`.
- **Kernel:** `Hop` knows whether it is the endpoint (`Receipt.delivered` no longer reads a name prefix). Three new tests.

## 7.38.0 — Foreground-service claims move onto the packet network

`versionName` 7.37.1 → 7.38.0, `versionCode` untouched. Not compiled here (the kernel and rules tests, 70, ran on a JVM here, including the manifest truth test; the architecture guard passes). Nothing is deleted.

Phase 4 of the alarm plan, claims only (notifications stay on the bus).

- **Two critical endpoints** served by `foreground-service`: `foreground-service/claim/start` (payload `ForegroundServiceRequest`, reply `ForegroundClaimResult` = `HELD` or `REFUSED`) and `foreground-service/claim/stop` (payload: the owner id, reply `Unit`). `REFUSED` is the case where Android refuses at once; the claim is dropped, as before.
- **Outcomes stay events:** `foreground-service.started`, `.stopped` and `.refused` are still published (the service becoming foreground is asynchronous, and a later refusal can still come), so every existing subscriber is unchanged.
- **Senders** are nodes on a `claim` switch: `alarm-ringer` (through the new `ClaimLine`, used by `AlarmExpiry`, `AlarmCommandHandler`, `AlarmForegroundService` and `AlarmStopReceiver`), `task-wake` (`WakeCoordinator`), `multi-device-sync` (`SyncCoordinator`) and `file-manager` (`FileJobs.start` now takes the network, not the bus).
- **Removed topics:** `FOREGROUND_SERVICE_START_REQUESTED`, `FOREGROUND_SERVICE_STOP_REQUESTED`. `ForegroundServiceController` takes the `CoreRouter`; `AlarmForegroundService`, `AlarmStopReceiver` and `FileManagerActivity` have it injected.
- **Manifests:** `serves`/`critical` on `foreground-service`; `calls`/`switchCalls` with a `claim` switch on the four senders. The three that also had other switches list their addresses inline, because the truth test reads them as text.

## 7.37.1 — Compile fix for 7.37.0

`versionName` 7.37.0 → 7.37.1, `versionCode` untouched. Not compiled here. Nothing is deleted.

`AlarmSync` took `net` as a plain constructor parameter, so `start()` could not use it to serve `multi-device-sync/handover/should-ring`; it is now a property, and the `SHOULD_RING` address constant is in its companion.

## 7.37.0 — Ring decisions move onto the packet network

`versionName` 7.36.0 → 7.37.0, `versionCode` untouched. Not compiled here (the kernel and rules tests, 70, ran on a JVM here, including the manifest truth test; the architecture guard passes). Nothing is deleted.

Phase 3 of the alarm plan. The three questions asked just before an alarm or a wake alert rings are no longer bus request topics. Each is a Boolean endpoint:

- `multi-device-sync/handover/should-ring` (payload: the task name): should this phone make a sound? Served by `AlarmSync`.
- `app-foreground/state/user-in-front` (payload: `Unit`): is this Android user the one in front? Served by `AppForegroundTracker`.
- `alarm-ringer/state/excluded-app-in-front` (payload: `Unit`): is an Exclude App list app in front? Served by `AlarmCommandHandler`.

All three are `critical`, so they are answered even while their capability is quarantined.

- **Askers:** `alarm-ringer` (`AlarmExpiry`, node on its `ring-decision` switch) and `task-wake` (`WakeCoordinator`, same switch name). Each waits at most 1 s, as before.
- **Fail open, unchanged:** a lost, refused, failed or late packet is no answer. No answer to should-ring or user-in-front means ring; no answer to excluded-app means show the banner. The ring never depends on the network; AlarmManager still fires on its own.
- **`TimerAlarmReceiver`** now has the network injected, for the app-closed path.
- **Removed topics** (`topics.kt`): `ALARM_SHOULD_RING_REQUESTED`, `EXCLUDED_APP_IN_FRONT_REQUESTED`, `USER_FOREGROUND_REQUESTED`.
- **Manifests:** `serves`/`critical` on the three answerers, `calls`/`switchCalls` on the two askers; `asks`/`answers` lose the old topics. Constructors: `AppForegroundTracker(bus, net)`, `WakeCoordinator(..., net)`, `AlarmExpiry.requestRing(context, bus, net, ...)`.

## 7.36.0 — Alarm commands move onto the packet network

`versionName` 7.35.0 → 7.36.0, `versionCode` untouched. Not compiled here (the kernel and rules tests, 70, ran on a JVM here; the architecture guard passes). Nothing is deleted.

Phase 2 of the alarm plan. The six one-way alarm commands are no longer bus topics.

- **Served by `alarm-ringer`** as critical endpoints (never quarantined): `alarm-ringer/schedule/start`, `/pause`, `/cancel`, `/delay-start` and `alarm-ringer/ring/expire`, `/stop`. `AlarmCommandHandler` now takes the `CoreRouter` and `serve`s them.
- **Senders** are real nodes on an `alarm` switch: `task-list-screen` (through the new `AlarmLine`, used by the timer lifecycle, sync reconcile, overrun and notice delegates) and `multi-device-sync` (`AlarmSync`). A command that is lost or refused is logged with the hop where it stopped; the ring itself still never depends on the network.
- **Removed topics** (`topics.kt`): `ALARM_TIMER_START_REQUESTED`, `ALARM_TIMER_PAUSE_REQUESTED`, `ALARM_TIMER_EXPIRE_REQUESTED`, `ALARM_STOP_REQUESTED`, `ALARM_CANCEL_SCHEDULED_REQUESTED`, `ALARM_DELAY_START_REQUESTED`. Their payload classes stay.
- **Manifests** declare `serves`, `calls`, `switchCalls`, `critical` for these; the truth test enforces them.
- **Tests:** `alarm-sync-test` serves the three endpoints on a `CoreRouter`; the two task-list-screen androidTests pass a `CoreRouter` to `TaskViewModel`/`TimerOwnerHost`.

## 7.35.0 — Network groups, receipts, critical addresses

Group addresses with retained replay (`join`, `broadcast`, `lastValue`); `post` returns a `Receipt`; `critical` addresses skip the quarantine check; manifests gain `joins` and `critical`. Not compiled here. Nothing deleted.

## 7.34.0 — Hop trace and lost packets

Packet ids, a `Trace` per packet, `Reply` as a sealed class (`TimedOut`, `Denied`, `Unavailable`…), `RouteStats.lost`, and the orange note on Traffic rows for lost, stopped or failed packets. Not compiled here. Nothing deleted.

## 7.33.0 — Real hops

A packet really passes node → switch → router → core router → router → switch → endpoint, with per-hop rules and counters (`switchCalls`, `Node`, `Port`). Not compiled here. Nothing deleted.

## 7.32.0 — Packet network core

Four kernel files (`endpoint`, `router`, `access-rules`, `core-router`), `calls`/`serves` in the manifest, kernel ceiling 10 → 14, and the call-switch mode requests moved to `task-storage/call-switch/mode` and `/mode-set`. Not compiled here. Nothing deleted.

## 7.31.0 — Request failures logged

`bus.request` logs when the answerer threw or timed out; the Rules tab flags a request with askers but no answerer. Nothing deleted.

## 7.30.0 — Rules tab from manifests

`EventBus.declare/declared()`, `AllManifests` in composition, and the Rules tab built from the declared manifests. Nothing deleted.

## 7.29.0 — Manifests tell the truth

`versionName` 7.28.1 → 7.29.0, `versionCode` untouched. Not compiled here (the new test and the kernel tests ran on a JVM here). Nothing is deleted.

First step of addressing on the old bus: before senders name destinations, each capability's manifest has to say what its code really does.

- **Contract (`bus.kt`):** `CapabilityManifest` gains `asks` and `answers` (sets of `RequestTopic`), both defaulting to empty, so no other manifest has to change. Request topics could not be declared before.
- **Manifests:** 11 of the 31 `manifest.kt` files were missing topics their code uses: 15 publishes, 2 subscribes, 13 asks, 9 answers (accessibility, add-task-screen, alarm-ringer, app-foreground, backup-restore, call-autoswitch, multi-device-sync, settings-screens, task-list-screen, task-storage, task-wake). Declarations only; no behaviour changes.
- **Test (`manifest-truth-test.kt`):** reads each capability's code (comments ignored) and fails when it publishes, subscribes, asks or answers a topic its manifest does not declare. `report(...)` counts as a publish and `trackedOn(bus, ...)` as a subscribe. A declared topic that is not used yet is allowed. A second test fails if a request topic is declared as an event or the reverse.
- Kernel stays at 10 files; the architecture guard passes.

---

## 7.28.1 — Compile fix for 7.28.0

`versionName` 7.28.0 → 7.28.1, `versionCode` untouched. Not compiled here. Nothing is deleted.

- **`list-rows.kt`:** the row's Copy button was given its gravity as the third argument of `LinearLayout.LayoutParams`, which is a weight (a Float); the gravity is now set on the params instead. This was the one compile error reported for 7.28.0 (`list-rows.kt:178`).

---

## 7.28.0 — Screen engine: `toolbar` and `list`; the Event log back in its old style

`versionName` 7.27.0 → 7.28.0, `versionCode` untouched. Not compiled here. Nothing is deleted. One new drawable (`ic_copy_24`) and one new dependency (`androidx.recyclerview` in design-system).

- **New in the screen engine:**
  - **`toolbar`** (a screen file's action bar menu): `- action: { id, kind, label }` is a button in the bar (`kind: filter` = the filter icon with a count badge) and `- item: { id, label }` is an entry under the overflow icon. Code: `screen.action(id).onClick { }` / `.count = n`, `screen.menuItem(id).onClick { }`. Icons and the badge take the bar's text colour from the look or the picked bar colour (a plain look keeps its light bar and dark icons), so no screen sets one.
  - **`list`**: a scrolling list of full-width rows that fills its tab (it is the only item of its tab, not a card): a bold monospace title, a time or state at the end, a smaller line, a body (two lines until the row is opened, then all of it and an optional action such as Copy) and a hairline, on the look's page colour. Code: `screen.list(id).rows(listOf(ListRow(...)), emptyText)`; rows are keyed, so a redraw changes only what changed. The scroll area is hidden while a list tab shows.
  - `BadgeActionView` can take the bar's colours from its caller. SCREENS.md has a `### list` section and a "The toolbar" section; the parser checks both (an unknown `kind`, a repeated id, a list that shares its tab or sits in a section).
- **Event log, as you asked:** the three tabs (Traffic, Map, Rules) all use the old row style. The filter is back in the toolbar, with its count badge; Clear log is back in the overflow menu, and so is "About this tab", which shows the tab's explanation (a list has no card, so no info icon). The bottom bar and the cards of 7.27.0 are gone. Rows are drawn as a real scrolling list again, so all 500 events show (the 200-row cap is removed); tap a row to open it and use its Copy button (hold-to-copy is gone).
- **Not changed:** the data (log, routes, health), the topic filter sheet, the Clear log confirmation, `AppRoutes.EVENT_LOG`, the layout ceiling (10). `PanelRow`'s `onClick`/`onLongClick` and `ButtonHandle.label` from 7.27.0 stay, since they are general.

---

## 7.27.0 — Event log page: Traffic, Map and Rules tabs

`versionName` 7.26.1 → 7.27.0, `versionCode` untouched. Not compiled here. Deletions (run `scripts/apply-7.27.0-deletions.sh`): `activity_event_log.xml`, `item_event_log_entry.xml`, `menu_event_log.xml` of the event-log capability. The layout ceiling goes 12 → 10. The six small drawables in event-log's `res/drawable` are no longer used and were left in place.

- **The Event log is now a screen file** (`event-log.screen.yaml` + `EventLogActivity : ScreenActivity`), same frame as the other pages: toolbar, tab bar, cards and a fixed bar. `AppRoutes.EVENT_LOG` is unchanged, so every way into the page still works.
- **Traffic tab:** the same live list, newest first. A row shows the topic, the time, who sent it and how many receivers it had ("→ 3 receivers"), then the payload. Tap a row for the whole payload; hold a row to copy it (these two used to be a Copy button on an opened row). The topic filter (the searchable sheet) and Clear log (with its confirmation) are the two buttons of the bottom bar, and the Filter button shows the count ("Filter (2)") where the toolbar badge used to be, because the screen engine has no toolbar menu. At most the newest 200 rows are drawn, with a line counting the rest; the log still holds 500.
- **Map tab:** one row per capability the bus has seen: topics it has sent (counted from the log), topics it receives, and "available" or "quarantined" from the supervisor.
- **Rules tab:** read only. One row per topic: who has sent it (seen in the log) and who receives it now; a request topic shows its one answerer. Senders come from what the log has seen, not from declared manifests (there is no registry of manifests yet).
- **Kernel:** `EventBus.routes()` (topic, receivers, whether it is a request topic) and `EventBus.health()` are read-only views, added to `bus.kt` (no new kernel file). New test `bus-routes-test.kt`.
- **Design system:** `PanelRow` takes `onClick` and `onLongClick` and its second line may have several lines; `ButtonHandle.label` sets a button's text. Both documented in SCREENS.md.
- **Not in this release:** sync/async, time taken, timeouts and "dropped by a rule" — they need the new packet layer, which does not exist yet.

---

## 7.26.1 — Kernel size decided: FakeBus out of the kernel, ceiling 10

`versionName` 7.26.0 → 7.26.1, `versionCode` untouched. Not compiled here. No screen or behaviour change. One file moves (old copy deleted by `scripts/apply-7.26.1-deletions.sh`: `kernel/src/main/.../testing/fake-bus.kt`); nothing else is deleted.

- **`FakeBus` moved** from `kernel/src/main` to `kernel/src/testFixtures` (same package, `com.eevdf.kernel.testing`). It is a test helper nothing in the app uses, so it no longer ships in the kernel. It stays available to any capability's tests as `testImplementation(testFixtures(project(":kernel")))`; `kernel/build.gradle.kts` adds the `java-test-fixtures` plugin and the coroutines dependency for it.
- **Kernel ceiling 9 → 10, decided.** What stays in the 10 shipped files: the bus (`bus`, `topics`, `bus-event-log`), the supervisor (`supervisor`, `health-monitor`), `clock`, crash isolation (`crash-isolation`, `run-isolated`), the alarm-ringing contract, and `LatestValue`. `LatestValue` stays because it is the replacement for state shared between capabilities (a capability's own copy of a topic's latest value), which is a kernel-level rule, not one capability's helper. The reason is written beside `KERNEL_CEILING` in the guard.
- **Guard:** `bash scripts/check_architecture.sh` should now PASS with no failures.

---

## 7.26.0 — Boundary clean-up: no capability imports another's logic or state

`versionName` 7.25.0 → 7.26.0, `versionCode` untouched. Not compiled here. No screen changes. Two files move (old copies deleted by `scripts/apply-7.26.0-deletions.sh`: `taskstorage/logic/sort-tasks.kt`, `settingsstorage/state/app-preferences.kt`); nothing else is deleted.

- **`SortHelper` moved** from `taskstorage.logic` to the capability's public package `taskstorage` (next to `Task`, which every caller already imports). It is a pure name-ordering utility used by the task list, links, add-task and task-storage itself, so it belongs to the public surface and not to the internals. Four importers changed their import; task-storage's own two users dropped theirs.
- **`AppPreferences` moved** from `settingsstorage.state` to `settingsstorage.contract` as a real class (a Hilt qualifier cannot be a typealias). Three importers changed their import. Guard rule 12 loses its one exception.
- **`BackupCheckpointHandler` stays** in `taskstorage.logic`: only the app and the composition root import it, to wire it into the bus, and rule 3 does not apply to wiring.
- **Guard:** rule 3 now reports no imports into another capability's logic, state or input package (was 47 before 7.25.0, 6 after it). A new test checks that nothing outside task-storage imports `taskstorage.logic`. Only the kernel-size failure (11 files, ceiling 9) is left.

---

## 7.25.0 — Settings contract: other capabilities no longer import settings storage

`versionName` 7.24.0 → 7.25.0, `versionCode` untouched. Nothing is deleted. Not compiled here. No screen changes.

- **New package `settingsstorage.contract`** is the one place other capabilities import settings from. It holds the ten preference groups under their old names (`AutoSwitchPrefs`, `DisplayPrefs`, `WakePrefs`, `VibrationPrefs`, `NotificationPrefs`, `SoundPrefs`, `HardwareKeyPrefs`, `ForegroundUserPrefs`, `QuickActionPrefs`, `HoistPrefs`), and the two value types callers name: `HoistLevel` and `CalibrateProfile`.
- **30 files** (alarm-ringer, accessibility, boot-receiver, call-autoswitch, sound, vibration, stats-screens, settings-screens, task-list-screen, task-wake, app) changed only their imports; `DisplayPrefs.CalibrateProfile` is now `CalibrateProfile`. No call changed.
- **`HoistLevel` and `CalibrateProfile` moved** out of their prefs files into `contract/settings-types.kt`, so a typealias is never needed for a nested type.
- **New guard rule 12:** code outside settings-storage may not import `settingsstorage.state` (the Hilt qualifier `AppPreferences` is the one exception). `bash scripts/check_architecture.sh` now reports 12 rules; the guard's rule 3 (imports into another capability's logic, state or input package) falls from 47 to 6: `taskstorage.logic` (5) and the `AppPreferences` qualifier (1). The kernel-size failure (11 files, ceiling 9) is unchanged.
- **What this does not do yet:** the contract still exposes every member the objects had, so it is a stable address, not yet a narrower API. Splitting each group into a read interface for readers and keeping setters for settings-screens is the next step, and it only touches `contract`.

---

## 7.24.0 — Color presets on the Theme tab

`versionName` 7.23.0 → 7.24.0, `versionCode` untouched. Nothing is deleted. Not compiled here.

- **New card "Color preset"** on Display > Theme, under the Theme card (a `status` card: title, info icon, a line naming the active preset, a palette icon button). The button opens a sheet of radio-marked rows, each with a strip of four swatches (toolbar, accent, page, timer card). A tap applies the preset at once and the sheet stays open, so presets can be tried one after another; the screen is built again when the sheet closes, in the new colours, on the Theme tab.
- **Presets, in order:** Theme default (clears every colour, so the look's own apply), Material native (the app's own colours: Azure 800 toolbar, Orange 500 accent, Grey 100 page, Azure 800 timer card, usable by any look), then Forest, Ocean, Sunset and Graphite. Every swatch is a palette token. A preset sets the page for light mode only, so dark mode keeps the look's own dark page.
- **What a preset writes** is the same storage the Color screen uses, so the Color screen's UI tab shows the preset's swatches afterwards and each can be changed by hand; the card then reads "Custom" until a preset is tapped again.
- **Icons:** the Material version button on the Theme card now uses the layers icon (it was the palette icon); the palette icon belongs to the Color preset card. No new drawables.
- **New in the design system:** `ColorPresets` (the list, `apply`, `active`, `activeLabel`), `PresetSheet`, dimen `app_preset_chip`.

---

## 7.23.0 — Theme colors: Display > Render > Color

`versionName` 7.22.1 → 7.23.0, `versionCode` untouched. Not compiled here. Deletions: `color-matrix-activity.kt` and `activity_color_matrix.xml` (run `scripts/apply-7.23.0-deletions.sh`); the layout ceiling stays 12 (one layout replaced by another).

- **The Color screen has two tabs.** "UI" holds one colour card for each part of the app a person can colour: Toolbar and tabs, Accent, Page background and Timer card. Each card is a skeleton card: the title with its info icon, a line naming the colour ("Azure · 800" or "Look's own") and a button showing the colour. The page is `color.screen.yaml`, bound by `ColorActivity`. "Palette" is the colour matrix, moved over from the old screen with its grid, swatch tap and detail line unchanged (its layout is now `section_color_palette.xml`, inflated into the tab's custom slot by `ColorPaletteTab`, a class apart from the activity: a deliberate, temporary exception to "activities never inflate views", until the matrix is converted).
- **Palette only.** The button opens a sheet with the 13 x 7 palette, Light / Dark / Both chips, "Use look's color" and a line with the pick's name and text contrast. There is no free colour, no hex field. Text on a picked toolbar, accent or timer card turns white or dark by itself (WCAG 4.5 : 1 or the better of the two); the page's pick shows its contrast against the look's own text and says "hard to read" below 4.5.
- **Apply and Reset all.** Picks are staged; Apply saves them (light and dark) and builds the screen again in the new colours; Reset all clears every role. Quick Action has no card: it follows the toolbar colour.
- **Where the colours show.** The main screen's toolbar, tabs, stats bar and page; every screen file's toolbar, tab bar and page; the accent in the add button and its speed dial, the look's switches, sliders, buttons and tab line; the running, expired and wake faces of the timer card; Quick Action. All read `ThemeColors` through the same few places each look already used, so a look still decides everything a pick does not touch.
- **New in the design system:** `PaletteColors` (the 91 swatches, written out so a missing colour is a compile error), `ThemeColors` and `ThemeRole`/`ThemeMode`, `ColorSheet`, `SkeletonSmallInput.ColorButton`, the `color` screen component with `ColorHandle`. New dimens: `app_swatch_height`, `app_swatch_label_width`, `app_swatch_gap`, `app_swatch_corner`, `app_swatch_picked_stroke`.
- **Not covered yet:** a view whose colour the XML fixes (the main screen's text colours on the page, the old layouts that still read `colorPrimary`) keeps it. Material 2's buttons and cards keep the app's own styles; the accent shows in M2 on the add button, speed dial and Quick Action but not on its outlined buttons.

---

## 7.22.1 — Fix: Quick Action takes the look

`versionName` 7.22.0 → 7.22.1, `versionCode` untouched. Nothing is deleted. Not compiled here.

- The Quick Action button kept its layout colour in every look; only the add button was styled. It now takes the look's bar colour and its corners (rounded square in Bootstrap) each time the screen comes to the front, through a new `SpeedDial.styleSecondary`. In Material 2 it keeps the app's primary colour as before.

---

## 7.22.0 — Quick Action moves to the left of the add button

`versionName` 7.21.2 → 7.22.0, `versionCode` untouched. Nothing is deleted. Not compiled here.

- The Quick Action button now sits on the add button's row, to its left, instead of stacked above it. The speed dial opens above the add button and has that column to itself, so nothing overlaps.
- With no add button (Allow Edit off, or a compact window) Quick Action takes the right corner where the add button would be.
- The list's bottom room is one named value (`app_fab_clearance`, 80dp) whether one or both buttons show; the old 152dp stacked padding is gone. New dimens: `app_fab_size` 56dp, `app_fab_gap` 8dp, `app_fab_clearance` 80dp.
- Icon, colour and tap behaviour are unchanged; Quick Action still hides while the speed dial is open.

---

## 7.21.2 — Fix: speed dial labels were not showing

`versionName` 7.21.1 → 7.21.2, `versionCode` untouched. Nothing is deleted. Not compiled here.

- **Cause:** the label card was made with the default `MaterialCardView(context)`. The app theme's default card style (`App.Card.Md`) pads the content on every side, unlike the `App.Card` style the old layout used. That padding made the label taller than its button before 7.21.1 and, with the height fixed at 40dp, pushed the text down and sideways until it was clipped.
- **Fix:** the label card sets its content padding to zero; the text keeps its own side padding and is centred in the 40dp height.

---

## 7.21.1 — Speed dial: label as tall as its button, rows spaced like cards

`versionName` 7.21.0 → 7.21.1, `versionCode` untouched. Nothing is deleted. Not compiled here.

- **Same height:** the label card and the round button of a speed dial row now take their height from one named size (`app_speed_dial_size`, 40dp, the mini button's own size). The label's text is centred vertically and it has no vertical padding, so it can no longer grow taller than its button.
- **Spacing:** the rows are spaced as two cards are: each row has the card gap (`TaskCardStyler.gapPx`, which follows the density setting) above and below it, instead of a fixed 8dp. The label-to-button gap is unchanged.
- Icons, colors, the dimmed Clone row and the animation are unchanged.

---

## 7.21.0 — The main screen's speed dial, toolbar buttons and tab menu follow the look

`versionName` 7.20.1 → 7.21.0, `versionCode` untouched. **Five files are deleted:** `capabilities/task-list-screen/src/main/res/layout/section_main_speed_dial.xml`, `menu_action_sync.xml`, `menu_action_schedule_next.xml`, `item_tab_menu.xml` and `item_tab_menu_status.xml`. Run `scripts/apply-7.21.0-deletions.sh` after unzipping; the layout ceiling drops 17 → 12. Not compiled here.

- **No icon changed.** The speed dial still uses `ic_speed_dial_link`, `_fork`, `_clone` and `_task`; the toolbar still uses `ic_sync` and `outline_skip_next_24`; the add button keeps its plus. Only color, corners and shadow come from the look.
- **Speed dial (`SpeedDial`):** the four rows (Links, Fork, Clone, Task) are built in code into the `speedDial` stack that stays in `activity_main.xml`. Labels take the look's card surface, corners and text color; the round buttons take its accent and the text color on it; Bootstrap draws its buttons as rounded squares. The add button itself follows the same accent (`SpeedDial.styleMain`). Material 2 keeps today's colors. Clone is still dimmed and only says it is not ready. The open and close animation, the scrim and Back are unchanged.
- **Toolbar buttons (`StatusActionView`):** Sync and Schedule next are built in code with the same size, icon, ripple and corner dot (the dot is a circle drawn in code; the sync and timer colors that tint it are unchanged). Their ids are gone, `main_menu.xml` no longer names a layout and the delegate hands the views to the items.
- **Tab menu (`TabMenu`):** the rows of the Queue, Schedule and Completed pop-ups are built in code, with the label colors and hairline from the look; the Schedule rows keep their status column.
- New named sizes: `app_status_dot`, `app_status_dot_inset`, `app_status_dot_lift`, `app_fab_square_corner` and the dimmed alpha of a disabled dial row. Nothing is typed in code.
- One new test (95 in all).

---

## 7.20.1 — Fix: the fork screen crashed on open

`versionName` 7.20.0 → 7.20.1, `versionCode` untouched. Nothing is deleted. Not compiled here.

- **Cause:** the "Will get" preview card in `fork.screen.yaml` had no `value`, and the value card refuses a blank one even while hidden, so opening the fork screen threw `ValueCardView.value must not be blank`.
- **Fix:** the card starts with a dash (`value: "-"`); it stays hidden until a source is picked.
- **Guard:** `value` is now a required field of the `value` item, so a screen file without it fails the unit test over all screen files before it can crash a phone. No other screen file uses a `value` item.

---

## 7.20.0 — Links and fork are screen files, in the task edit frame

`versionName` 7.19.0 → 7.20.0, `versionCode` untouched. **Four files are deleted:** `capabilities/links-screen/src/main/res/layout/activity_links.xml`, `item_link_entry.xml`, `capabilities/links-screen/src/main/res/drawable/ic_close_modern.xml` and, from 7.19.0, `capabilities/design-system/.../output/form-page.kt`. Run `scripts/apply-7.20.0-deletions.sh` after unzipping; the layout ceiling drops 19 → 17. Not compiled here.

- **The 7.19.0 code builder is gone.** `FormPage` built the fork page in code, which broke the rule that a page is defined in a file. Links and fork are now `links.screen.yaml` and `fork.screen.yaml`, run by `ScreenActivity`, with the same frame as the task edit page: toolbar, tab bar, cards, and a fixed bar with Cancel and the main action.
- **Fork:** a Create tab (a "Fork of" card holding the picker field with the description behind its `i`, a Name card, and a "Will get" preview card shown once a source is picked) and a Recent tab listing the last forks (at most 50). Bar: Cancel, Create fork. Errors show under the field they belong to.
- **Links:** a Create tab (a Type choice, a Target card, a Place inside card, and "Hide new children by default" for a hardlink only) and an Existing tab with a delete button per link. Bar: Cancel, Create link. The two descriptions of symlink and hardlink moved into the Type card's `i`.
- **Tabs** read "Create" and "Recent" / "Existing" without a count.
- **Design system:** `screen.panel(id).rows(items, emptyText)` with `PanelRow`; `screen.pick(id).error`. Nothing else in the catalog changed.
- **Behaviour unchanged:** the picker is the group picker sheet; the fork name is suggested as "name (fork)" and never over a typed one; links still refuse a target that would nest a group inside itself.
- **Differs from the mock:** the bar is the same on both tabs, so the Recent and Existing tabs also show Cancel and the main action.
- One test replaces 7.19.0's (93 in all).

---

## 7.19.0 — The fork screen is built by the design system

`versionName` 7.18.0 → 7.19.0, `versionCode` untouched. **Two files are deleted:** `capabilities/fork-screen/src/main/res/layout/activity_fork.xml` and `item_fork_entry.xml`. Run `scripts/apply-7.19.0-deletions.sh` after unzipping; the layout ceiling drops 21 → 19. Not compiled here.

- **New design-system builder `FormPage`** (`output/form-page.kt`): a toolbar over a scrolling column of cards, built in code. A card (`FormCard`) has a title, an `i` icon for its description, and fields (`field`, `pickerField`), message lines (`line`), a button and a list of rows. Cards take the look's surface, corner, border and header (Bootstrap's tinted strip, a hairline, or none); fields draw as the look arranges them; the page and toolbar take the look's colors through `ScreenChrome`. Material 2 keeps the app's own colors.
- **The fork screen** now uses it: a "Create a fork" card (the source field that opens the group picker, the name field, the preview line, the error line, Create fork) and a "Recent forks" card. Behaviour is unchanged: the copy lands in the same group, the name is suggested as "name (fork)" and never over one you typed, the error and preview texts are the same.
- **The description** of "Create a fork" moved behind the `i` icon (it was a paragraph on the card).
- **Recent forks** is a plain list of rows (at most 50) instead of a `RecyclerView`.
- One new test (93 in all).

---

## 7.18.0 — The group picker is a bottom sheet

`versionName` 7.17.3 → 7.18.0, `versionCode` untouched. **Four files are deleted:** `capabilities/group-picker/src/main/res/layout/dialog_group_picker.xml`, `item_group_picker_entry.xml`, `item_group_picker_header.xml` and `item_group_picker_divider.xml`. Run `scripts/apply-7.18.0-deletions.sh` after unzipping; the layout ceiling drops 25 → 21. Not compiled here.

- **The picker (Parent Group, link target and fork target) is now a bottom sheet** drawn by a new design-system builder, `ListSheet`, in the look's surface, corner and colors (Material 2 keeps the app's own). From the top: the drag handle, a title row, the search, the list and Close. It was a full-screen dialog with typed colors and sizes in its layouts (`#212121`, `#E0E0E0`, 17, 15 and 11sp), which are gone.
- **Title row and back arrow:** the title is the caller's ("Select Parent Group", or the links and fork screens' own); the ← shows only while you are drilling into a repeated name, and the title is then that name. The arrow, and the system Back key before it closes the sheet, go up one step.
- **Search** is the same size as Close (as in the event log's topic sheet), empties at each level and filters only that level's rows, as before. It takes the keyboard when the sheet opens, as the full-screen picker did.
- **Closing:** picking a row closes the sheet; otherwise only Close (or Back at the top level). It cannot be dragged and a tap outside does nothing.
- **Unchanged:** the Recent and All Groups sections (Recent hidden when empty or while searching), the None entry, the drill-down for names that several groups share, the radio mark on the current choice, and the caller API (`allGroups`, `pathContext`, `currentGroupId`, `title`, `showNoneOption`, `noneLabel`, `onGroupSelected`).
- The list is a `RecyclerView` capped at 60% of the screen's height, so a long group list scrolls in a smaller area than the full-screen picker did. `OptionSheet` gained shared helpers (`sheetRoot`, `closeButton`, `addSearch`) and `OptionRows` a `rowView`. `ic_picker_back` and `bg_group_picker_button` in group-picker are left in place, unused.
- One new test (92 in all).

---

## 7.17.3 — The topic sheet: search back on top, and it no longer slides off the Close button

`versionName` 7.17.2 → 7.17.3, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- **The search is on top again**, under the drag handle (handle, search, rows, Close). It is still the same size as Close (height, text size, corner and border width taken from it).
- **A swipe down no longer slides the sheet down and cuts off Close.** 7.17.2 made the sheet not hideable, but a drag still settled it at the short collapsed height, so Close went out of view and the search was stuck at the edge. The sheet now cannot be dragged at all (`isDraggable = false`); it stays at full height, the rows still scroll inside it, and the tap outside still does nothing. Back still closes it.
- The test now checks the search is the header and the sheet is not draggable (91 in all).

---

## 7.17.2 — The event log's topic sheet: search above Close, same size, closes only with Close

`versionName` 7.17.1 → 7.17.2, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- **The search field moved to the bottom of the sheet**, just above the Close button (the rows scroll above it). It takes the Close button as its reference: the same drawn height (the button's height less its transparent top and bottom inset), the same text size, corner radius and border width, and the same 16dp side margins, so the two controls match in every look. The sheet is lifted above the keyboard while you type.
- **The sheet closes only with the Close button:** a swipe down no longer dismisses it (it is not hideable) and a tap on the dimmed area does nothing. **Back still closes it**; say so if Back should be blocked too.
- This is the topic sheet only (`OptionSheet.showManySearchable`). The other option sheets keep their swipe, outside tap and Back, and have no search.
- One new test (91 in all).

---

## 7.17.1 — Compile fix for the filter badge

`versionName` 7.17.0 → 7.17.1, `versionCode` untouched. **No file is deleted in this release.**

- `BadgeActionView` did not compile: inside `GradientDrawable().apply { }` its `colors` property resolved to the drawable's own `colors`, so `colors.onBar` was unresolved. The property is now `palette`. Nothing else changed.

---

## 7.17.0 — The event log's topic filter is a searchable bottom sheet with a badge button

`versionName` 7.16.0 → 7.17.0, `versionCode` untouched. **Two files are deleted:** `capabilities/event-log/src/main/res/layout/dialog_event_log_filter.xml` and `item_event_log_filter_topic.xml`. Run `scripts/apply-7.17.0-deletions.sh` after unzipping; the layout ceiling drops 27 → 25. Not compiled here.

- **The filter moved to the toolbar.** A filter icon sits next to the overflow menu (`BadgeActionView`, built in code). Its badge shows how many topics are marked, and is hidden when none is marked or every topic is (nothing is left out). The "Topic: All" bar under the toolbar is gone, and with it its typed 20dp icon and its own height.
- **The topic list is a bottom sheet** (the one the Exclude App v2 card opens, `OptionSheet`) with a search field fixed under the drag handle: typing narrows the rows, an X clears it, "No match" shows when nothing fits. A mark on a row hidden by the search is kept. Every tap applies at once; Close, a swipe down or Back closes it. The old dialog's separate "All" row is gone: no mark means All, so unmark everything to show everything again (the "Clear filter" link in the empty state still works).
- **The event log follows the look** (`ScreenChrome`): the page, toolbar, title, back arrow and menu icons, the rows' surface and text, the dividers and the Copy link take the look's colors; Material 2 keeps the app's own. The badge is drawn inverted (the bar's text color with the bar's own color as the number) so it reads on every bar.
- **The sheet follows the look too, but only where asked:** `OptionSheet.showManySearchable` takes the look's surface, corner, handle, marks and Close button. The other option sheets are unchanged (they still use the app's own colors in every look); making them follow the look is one more argument away.
- Two icons (`ic_filter_24`, `ic_search_24`) and two dimens (`app_badge_size`, `app_badge_offset`) are new. The row divider's typed 1dp in the layout is now `app_hairline`. `ic_circle_checked`, `ic_circle_unchecked` and `ic_arrow_drop_down` were only used by the old dialog and bar; they are left in place.
- One new test (90 in all).

---

## 7.16.0 — The wake prompt dialog follows the look

`versionName` 7.15.2 → 7.16.0, `versionCode` untouched. **Two files are deleted:** `capabilities/task-wake/src/main/res/layout/dialog_wake_prompt.xml` and `dialog_wake_title.xml`. Run `scripts/apply-7.16.0-deletions.sh` after unzipping; the layout ceiling drops 29 → 27. Not compiled here.

- **The wake prompt** (the dialog that sets a task's wake: the Alarm | Timer switch over Day, Month, Year, Hour, Min, Sec) was stock Material in every look. It is now built in code by a new design-system builder, `NumberGridBuilder`, so the six boxes are drawn the way the look draws number fields (label above, floating outline, accent underline or tonal box), the Alarm | Timer switch takes the look's button corner and colours, and the dialog takes the look's surface and corner. Material 2 keeps the stock dialog and the app's own colours.
- **Unchanged:** what the dialog does. The same ids, the same limits (5, 5, 4, 6, 7, 9 digits), Next on every box and Done on Sec, select-all when a box gets focus, the prefill, the validation messages, the info icon in the title and the Clear button. `WakePromptDialog` keeps all its rules; it only asks the builder for the views.
- **Not changed:** the Cancel, Set and Clear buttons at the bottom are still the dialog's own, in the app's colours.
- A label-beside or icon-prefixed number field (which would be too narrow three across) falls back to a bordered box with the label above. One new test (89 in all).

---

## 7.15.2 — No file types a size into its code any more

`versionName` 7.15.1 → 7.15.2, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- **The file manager** (screen, row list and dialogs) reads every padding, height, divider and text size from `dimens.xml` instead of typing it in (28 places). It reuses the spacing and text-size dimens where the value matched (4, 8, 12, 16 and 24dp; 12, 14 and 16sp) and adds nine `app_fm_*` ones for the rest (20dp dialog padding, 10dp row padding, 6dp chip padding, 40dp icon width, 1dp divider, 24, 15 and 13sp text). Its toolbar uses the existing `app_actionbar_height`. Text sizes are read in pixels from the sp dimen, so they still follow the user's font scale. Nothing should look different.
- **The main screen's last two typed-in sizes** (the speed dial's 24dp rise and the 10dp class-filter dot) are now `app_speed_dial_rise` and `app_filter_dot`.
- **`scripts/literal-size-baseline.txt` is now empty**: no file may type a size into code. It still listed three files (`notice-segments`, `task-adapter`, `phase-strip`) that earlier releases had already cleaned.
- One new test (88 in all).

---

## 7.15.1 — The timer card's outer margin follows the density gap

`versionName` 7.15.0 → 7.15.1, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- **The timer card now sits one margin away from its neighbours and the screen edges**, the same rule the task cards use (`TaskCardStyler.gapPx`: half the outer margin on each side, so the card above and the card below add up to one margin). Before, `activity_main.xml` gave it a fixed 10dp on every side, so it ignored the density setting. The layout file keeps 10dp only as a starting value; `DisplayScaleDelegate` sets the real margin each time the display settings are applied.
- One new test (87 in all).

---

## 7.15.0 — The main screen's page, toolbar and tabs follow the look

`versionName` 7.14.0 → 7.15.0, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- **The main screen takes the look's page and bar colors**, as the settings screens already did (`MainChrome`): the page behind the cards, the toolbar and its title, the tab strip (dimmed text, the look's selected line), the stats bar and its three texts, and the toolbar's icons, including the icons inside the Sync and Schedule Next buttons and the overflow icon (a light bar such as Material 3 or Bootstrap's needs dark icons, not white). The palettes already had these colors for Material 1 and 3, Bootstrap, Argon and Carbon; Material 2 has none and gets the app's own colors back when it is picked, so a change in Settings shows on return. It runs every time the screen comes to the front, and again after the menu is inflated.
- **Not changed:** the floating buttons keep the app's colors, the status bar above the toolbar is the theme's own, and the status dots on the Sync and Schedule Next buttons keep their own colors.
- One new test (86 in all).

---

## 7.14.0 — The expiry alarm and the wake alert screens from card files

`versionName` 7.13.0 → 7.14.0, `versionCode` untouched. **One file is deleted:** `capabilities/alarm-ringer/src/main/res/layout/activity_alarm.xml`. Run `scripts/apply-7.14.0-deletions.sh` after unzipping; the layout ceiling drops 30 → 29. Not compiled here.

- **The full-screen alarm** (the expired timer over the lock screen, `AlarmActivity`) is built from `assets/cards/alarm-screen.card.yaml` instead of `activity_alarm.xml`: the "TIMER EXPIRED" label, the task name, the counter, "elapsed since expiry" and the big Stop button, with the same ids. Its sizes are named dimens (the 240dp button width, the 32dp corner and the label's letter spacing were typed into the layout).
- **The wake alert** (`WakeAlertActivity`) is built from `assets/cards/wake-screen.card.yaml` by the same builder; its typed-in sizes and colours (24dp padding, 26sp, 16sp, 12 and 32dp, `#8E1B1B`) are gone. **It changes slightly:** it now shares the alarm's red (`expiredCardBackground`, not `#8E1B1B`), its padding (32dp, was 24dp) and its title style (22sp medium, was 26sp bold), and Dismiss and Pause are the alarm's big buttons (white pill and outlined) in place of the default ones. Its theme is now the app's own (`AppTheme`), which the Material buttons need.
- **Look:** both screens stay red in every look; the look gives the big buttons their corner (Material 2 keeps the round pill). The vocabulary gains the text roles `kicker`, `headline`, `counter`, `caption`, `lead`, the button roles `big-light` and `big-outlined` (standing alone in the column) and a `label` on a text for fixed words. `alarm-ringer` now depends on the design system.
- Three new tests (85 in all). The literal-size baseline drops the wake alert's 4 lines.

---

## 7.13.0 — Timer card, phase C: the wake face from a card file; all three faces done

`versionName` 7.12.0 → 7.13.0, `versionCode` untouched. **No file is deleted in this release** (the wake face is removed from `view_timer_card.xml`, which is now only the home the three faces are put in). Not compiled here.

- **The wake (preempt) face is built from `assets/cards/wake.card.yaml`** by `TimerFaceBuilder`, on the card's red, with the same view ids as the XML face: the wake's name, under it what it asks (up to two lines, the new text role `notes`), Dismiss (outlined) and Preempt/Yield (filled, tinted by the card as before). The invisible strip space keeps the card's height equal to the other faces'.
- It is dressed like the alarm face: the app's colors in every look, the look's corner, stroke, strip thickness and arrangement; Bootstrap puts the name in a darker red head strip and the buttons in a footer.
- `TimerCardView.refreshLook()` builds all three faces again when another look was picked. Two new tests (82 in all). The typed-in 5dp spacer is gone from the layout.

---

## 7.12.0 — Timer card, phase B: the alarm face from a card file, in every look

`versionName` 7.11.0 → 7.12.0, `versionCode` untouched. **No file is deleted in this release** (the alarm face is removed from `view_timer_card.xml`; only the wake face stays there for phase C). Not compiled here.

- **The expired-timer face is built from `assets/cards/alarm.card.yaml`** by the same `TimerFaceBuilder` (name and "Time slice complete" on the left, the overrun counter on the right, Stop), with the same view ids as the XML face. New in the vocabulary: the text role `alert` (the pink subtitle) and the button role `light` (the white Stop button); the elapsed counter reuses `clock`.
- **The card stays red in every look**; its text and Stop button keep the app's colors. The look gives it its corner, stroke and lift, the Stop button's corner (a typed-in 8 dp in the XML; Material 2 now reads the named dimen `app_stop_button_corner`, the other looks their own corner) and the thickness of the strip space that keeps the card's height equal to the timer face's. **Bootstrap** puts the head in a darker red strip and Stop in a footer, edge to edge (new colors `expiredStripBackground` and `expiredRule`).
- `TimerCardView.refreshLook()` now builds both faces again when another look was picked. Two new tests (80 in all).

---

## 7.11.0 — Timer card, phase A: the running-timer face from a card file, in every look

`versionName` 7.10.4 → 7.11.0, `versionCode` untouched. **No file is deleted in this release** (the timer face is removed from `view_timer_card.xml`; the alarm and wake faces stay there for phases B and C). Not compiled here.

- **The running-timer face is built from `assets/cards/timer.card.yaml`** (name, priority, countdown, the 7-segment strip, Next, Start/Pause, INT) by `TimerFaceBuilder`, with the same view ids the XML face had, so `TimerCardView`, its tick and the button wiring work as before. The card vocabulary gains the parts `button` (roles `outlined`, `filled`, `tonal`) and `strip`, the text role `clock` and the row role `buttons`; `SCREENS.md` and `CardSpecTest` cover them (4 new tests, 78 in all).
- **Material 2 is drawn as before:** the dark card, white text, green Start/Pause. Its corner now follows the corner setting (square at the lowest level), as the task card does.
- **The other looks** draw the face on their own surface, in their own text colours, with their corner, stroke and lift. The strip is as thick as the look's task bars (Material 1, Bootstrap, Carbon 4 dp square; Material 3 and Argon 6 dp, the two outer ends round); the gap between its segments is the named dimen `app_bar_segment_gap` (it was a typed-in 2 dp) and its Material 2 thickness is `app_phase_strip` (5 dp). Material 3 and Argon round the buttons by the look's corner. **Bootstrap** puts the head in a tinted strip and the buttons in a footer, edge to edge (`TimerFaceStyler.alignEdges`, called by the display scale code with the face's padding).
- **The alarm and wake faces are red in every look** and not yet dressed per look.
- `TimerCardView.refreshLook()`, called from the main screen's `onResume`, builds the face again when another look was picked.
- New: `TimerFaceBuilder` / `TimerFaceStyler` (design system), `timer-card-host.kt`, the ids of the face in the timer card's `ids.xml`, the id `timer_face_edges`.

---

## 7.10.4 — One bar size and edge style per look

`versionName` 7.10.3 → 7.10.4, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- Every bar on the task card (task, notice, quota) now has the same thickness and edge style, taken from the look (`TaskCardStyler.barDimen` / `barRounded`): Material 1, Bootstrap and Carbon 4 dp square; Material 2 6 dp square; Material 3 and Argon 6 dp round. **Bootstrap changes from 6 dp round (7.10.3) to 4 dp square.** Material 2's quota bar changes from 4 dp to 6 dp.
- The notice bar's parts take the look's thickness (they were a typed-in 4 dp) and its gap is a named dimen (`app_bar_segment_gap`, 1.5 dp). In a round look only the outer ends of the whole bar are rounded; the joins between parts stay square.

---

## 7.10.3 — Bootstrap: thinner task bar

`versionName` 7.10.2 → 7.10.3, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- The Bootstrap task progress bar is now `app_bar_notice` (6 dp), the same as Argon's, instead of `app_bar_thick` (10 dp). The `app_bar_thick` dimen stays in `dimens.xml`, unused.

---

## 7.10.2 — Task card: same gap, corner and side padding as the other cards

`versionName` 7.10.1 → 7.10.2, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- **Gap between cards** is now half the outer margin on each side (`TaskCardStyler.gapPx`), so two cards sit one margin apart, as on the Display page. It was the full margin on top and bottom, twice the gap.
- **Corners** of the plain (Material 2) look follow the corner setting (square at the lowest level) instead of a fixed 12dp. The other looks keep their own corners.
- **Right edge:** the content's end padding is the density padding but never less than the running bar's width (`endPaddingPx`), so text no longer touches the right edge when padding is 0. Bootstrap strips follow it (`alignEdges` now takes start and end).
- **Nesting indent** is a named dimen (`app_depth_indent`, 10dp) instead of numbers typed into the adapter; the start margin is the gap plus one indent per level.

---

## 7.10.1 — Task card: margins, Bootstrap alignment, Carbon back to the usual button places

`versionName` 7.10.0 → 7.10.1, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- **Cards ran to the right edge of the screen (every look).** The card's margins were set as left and right; the list then sets the start margin for each row (its depth), which dropped the right one. They are now start, end, top and bottom, as the old layout had them.
- **Bootstrap: the title no longer sits to the right of the text below it, and the strip is not inset.** The head strip and the action footer now run edge to edge across the card, the running bar and the content sit between them, and the strips' side padding is the content's (the density setting) plus the running bar's width on the start side, set on every bind (`TaskCardStyler.alignEdges`, called from `applyCardScale`). In Bootstrap the green running bar now runs beside the body only, not the strip.
- **Carbon: the action buttons are back in the places the other looks use** (moon and alarm at the left, the rest at the right). The evenly spread footer bar of 7.10.0 is removed; Carbon keeps its flat tile and thin square bars.

---

## 7.10.0 — The task card follows the look

`versionName` 7.9.0 → 7.10.0, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- The main list's task card is now drawn in the chosen look. Material 2 is unchanged (same card, same colors). The other looks (shape, surface, corner, border and lift come from the same table as every other card):
  - **Material 1**: white card, 2 dp corners, a small shadow, a thin progress bar.
  - **Material 3**: tonal card with 12 dp corners, rounded progress bars, the action icons on round tonal buttons.
  - **Bootstrap**: the head row (rank, name, category, priority, pills) is a tinted strip across the top; the action row is a footer under a hairline; thick rounded bars.
  - **Argon**: soft card with a shadow, rounded bars, the action icons on soft squares.
  - **Carbon**: flat square tile, thin square bars, the action icons spread evenly across a footer bar under a hairline.
- Text colors follow the look (name, category, time and scheduler figures); the pills take the card's corner; the bar's fill follows the look's accent. The state colors (running, deadline, RT, quota, group, jump highlight) still show over the look's surface, and the colors the adapter sets per task (priority, remaining time, quota text, quota fill) are unchanged.
- The row's surface and lift are set by `TaskCardStyler.paint` on every bind (the two copies of that code in `TaskAdapter` and `bind-helpers.kt` call it). Material 2 gets exactly the colors and lift it had.
- Picking another look in Settings now rebuilds the cards when you come back to the main screen (`TaskCardStyler.signature`).
- New dimen `app_bar_thick` (10 dp, Bootstrap's bar) and the id key `task_card_paint` (design-system `ids.xml`).
- Not in this release: the main screen's page and toolbar colors (Material 1 and 3 give other screens a grey or tinted page and a colored bar); the timer card; the expiry alarm. The Bootstrap strip and footer and the Carbon footer keep their own padding, so the density settings change the card's middle but not those.

---

## 7.9.0 — The task card is built from a card file

`versionName` 7.8.0 → 7.9.0, `versionCode` untouched. **One file is deleted: `item_task.xml`** (run `scripts/apply-7.9.0-deletions.sh`). Not compiled here.

- The task card on the main list is no longer a layout. `assets/cards/task.card.yaml` says which parts it has and in what order (rank, name, category, link badge, priority, the DL / RT / quota pills, the three bars, the time and scheduler rows, the eight action buttons); `TaskCardBuilder` in the design system draws each kind of part from `dimens.xml` and `colors.xml`. Same views, same ids and the same Material 2 look as the layout drew, so nothing should look or behave differently. This release changes only how the card is made.
- New: `card-spec.kt` (the card vocabulary and its checker), `task-card-builder.kt`, `task-card-host.kt` (the module's ids, pill shapes and icons), `ids.xml` (the 31 view names the layout used to declare), and the dimen `app_running_bar` (5 dp, the running task's edge bar, which the layout typed in).
- `TaskAdapter.onCreateViewHolder` builds the card instead of inflating the layout and gives it the list's gap. The density settings (padding, gaps, corner) still apply on top of it for every row, as before.
- `CardSpecTest` checks the file: the 31 names are the layout's, in its order; they are exactly what the view holder looks up and what `ids.xml` declares; the same parts start hidden; the same eight buttons; the host has every icon and pill; and SCREENS.md describes every kind of part. A card file that says a size, margin or colour is refused.
- The layout ceiling goes 31 → 30. The docs gain a "Cards" section.
- Not in this release: the other looks (Material 1 and 3, Bootstrap, Argon, Carbon) still draw this card as Material 2. They come next, on top of the card file.

---

## 7.8.0 — The iOS look is removed

`versionName` 7.7.1 → 7.8.0, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- The iOS grouped theme is gone: the Theme picker on Display offers Material, Bootstrap, Argon and Carbon. A phone that had iOS saved starts on Material (an unknown saved theme already falls back to Material); nothing else is lost.
- Removed with it, because only iOS used them: the "rows" card chrome, the value-right text and number arrangement with its "− | +" chip, the three-wheel time picker, the iOS green switch, the iOS palette (light and dark), its chart colors and the `rowPadDp` field of the theme table. The dimens `app_text_stat_row`, `app_radius_chip` and `app_hairline_thin` went with them.
- The stat figures now have two arrangements: cards two a row (Material, Bootstrap, Argon) and joined square tiles (Carbon).
- Older changelog entries still mention iOS; they describe what those releases did.

## 7.7.1 — Changelog correction

`versionName` 7.7.0 → 7.7.1, `versionCode` untouched. **No file is deleted in this release.** Documentation only; no code changed.

- The 7.7.0 entry said the ON/OFF pill knob padding change was in Bootstrap. The pill is Argon's switch; the entry now says Argon.

## 7.7.0 — Shared inputs, cards, sheets and the model diagram read their sizes from dimens.xml

`versionName` 7.6.0 → 7.7.0, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- No Kotlin file in the design system types a size any more: `themed-inputs.kt` (51 lines), `themed-chrome.kt`, `model-diagram-view.kt`, `option-sheet.kt`, `option-dialog.kt`, `info-sheet.kt`, `info-icon-view.kt` and `screen-builder.kt` read `app_spacing_*`, `app_card_gap`, `app_hairline` and new named dimens (switch and pill sizes, slider sizes, step button widths, sheet handle, diagram metrics, action bar height, text sizes).
- The guard (rule 11) now also catches `setTextSize(COMPLEX_UNIT_SP, 12f)`. The baseline is down to 8 files and 39 lines, all in screens that are converted later: the file manager (28), the wake alert (4), the main list (6) and the timer card phase strip (1).
- Visible changes (you chose to snap to the scale):
  - the gap between the parts of a time or duration field, and a few small paddings: 6dp → 8dp (this includes the number field's bottom padding and the "ON/OFF" state label margin);
  - the knob padding in the Argon ON/OFF pill: 3dp → 4dp;
  - the icon-to-figure gap on a card's metric line (dot badge look): 6dp → 4dp.
  Everything else keeps its exact size. Text sizes are unchanged (11sp stays as `app_text_size_caption`).
- Left as they are on purpose: the per-look numbers in the theme table (`cornerDp`, `strokeDp`, `elevationDp`, `rowPadDp` in `card-theme-entity.kt`) are the theme's own definition, not typed-in sizes, and `Look.dp(Int)` stays for them.

## 7.6.0 — No typed-in sizes: statistics read every size from dimens.xml

`versionName` 7.5.4 → 7.6.0, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- Every size in the statistics rows, tiles, calendar and charts is now a named dimen. New: `app_hairline`, `app_stat_*`, `app_text_stat_*`, `app_calendar_*`, `app_text_calendar_*`, `app_chart_height_*`, `app_chart_text_*`. The gap between tiles and the page edge is `app_card_gap`, the same token the sibling cards use.
- `Look.px(@DimenRes)` and `Look.size(view, @DimenRes)` read them. `StatRows.chartText(context, ChartText)` does the same for chart text. `Look.dp(Int)` stays for older code and is covered by the guard below.
- `panel` has a `chart: standard|tall` field; the tab no longer sets chart heights. New `calendar` component and `CalendarGrid`: the month grid is drawn by the design system and `StatsCalendarTab` only supplies the days. `StatRows.session` and `runLines` draw the day detail.
- New field kind `CHOICE` (a word from a list), validated by the screen parser.
- New architecture rule 11 fails on a typed-in size in any Kotlin file; files that had them before are listed in `scripts/literal-size-baseline.txt` (15 files, 125 lines) and may not go above their count. The statistics files have none.
- Visible changes, all 1 to 2dp: iOS list rows (side padding 14 → 12dp, vertical 11 → 12dp), Carbon tile bottom padding 14 → 12dp, small gaps in rows 6 → 4dp (rule under a row, heading margins), the calendar run-time indent 18 → 16dp. Text sizes are unchanged.

## 7.5.4 — Statistics tiles: no doubled padding

`versionName` 7.5.3 → 7.5.4, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- The stat tiles inherited the theme's default card style, which adds 16dp of content padding, and 7.5.3 added compat padding on top; together they made the gap between tiles large. Content padding is now 0 and compat padding off, so the margins alone set the gap (10dp between tiles, 10dp to the page edge). All looks.

## 7.5.3 — Material 2 statistics tiles use the app's card style

`versionName` 7.5.2 → 7.5.3, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- The stat tiles and the iOS list card in `stat-tiles.kt` took library-default corners and shadow in Material 2, and the shadow was clipped by the grid. They now read the same corner, elevation, stroke and color as `App.Card`, add room for the shadow, and the grid no longer clips it. Other looks are unchanged.

## 7.5.2 — Build fix for 7.5.1

`versionName` 7.5.1 → 7.5.2, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- `stats-charts-tab.kt`: the theme colors are named `pal`; inside a chart data set's `apply` block `colors` meant the data set's own color list.

## 7.5.1 — Build fix for 7.5.0

`versionName` 7.5.0 → 7.5.1, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- `stat-tiles.kt`: the stat cards use the one-argument `MaterialCardView(context)` (the four-argument form does not exist); `ThemedChrome.shape` styles them.
- `screen-handles.kt`: `PanelHandle` names `android.widget.LinearLayout` in full (missing import).

## 7.5.0 — Statistics is a screen file, and every look draws it its own way

`versionName` 7.4.0 → 7.5.0, `versionCode` untouched. **Files are deleted: run `scripts/apply-7.5.0-deletions.sh` after extracting** (the four stats layouts, the three stats fragments, the pager adapter and `page-theme.kt`; layout ceiling 35 → 31). Not compiled here.

- The Statistics screen is now `stats.screen.yaml` (tabs Overview, Charts, Calendar) and a `ScreenActivity`, like the other screens. It replaces the 7.4.0 `PageTheme` stop-gap, so it can no longer drift from the theme.
- New catalog components `panel` (a card holding rows or a chart) and `stat` (a figure; consecutive ones form a tile grid).
- iOS: the four figures are one inset list of rows. Carbon: joined square tiles with a 2dp gap.
- Bootstrap, Argon, iOS and Carbon get their own page, bar and bar text colors. **This also changes every settings screen in those looks.**
- Chart lines, bars, stat values and the calendar take a per-look palette; Material 2 in daylight keeps the old colors.
- Material 2: statistics cards now match the settings cards (card title style instead of the small all-caps caption). The Overview window field is a row with a check icon; the Calendar month has previous/next icons.
- Next phases: main-screen task card, then timer card, expiry alarm and preempt.

## 7.4.0 — Statistics screen follows the theme (phase 1)

`versionName` 7.3.2 → 7.4.0, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- New `PageTheme` (design-system) gives a hand-written layout the saved theme. The three Statistics tabs call it; **Material 2 is unchanged**.
- Cards take each theme's shape. Card titles: sentence case in Material 3, Bootstrap and Carbon; a tinted strip in Bootstrap; a hairline in Argon.
- Material 1 and 3 also restyle the page, toolbar, back arrow and tab strip. Text fields and the Apply button follow the theme.
- Left as they were: chart lines and bars, the colored stat values, the bar rows drawn in code, the calendar grid.
- Next phases: main-screen task card, then timer card, expiry alarm and preempt.

## 7.3.2 — Material 3 switch without the check mark

`versionName` 7.3.1 → 7.3.2, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- The Material 3 switch no longer shows a ✓ on the knob when on; the knob is a larger plain circle. Other themes are unchanged.

## 7.3.1 — Load factor label restored to "Cognitive"

`versionName` 7.3.0 → 7.3.1, `versionCode` untouched. **No file is deleted in this release.** Not compiled here.

- The task editor's load-factor scale was labelled "Thinking" since 7.0.19, a rename nobody asked for. It reads "Cognitive" again, as in 6.80.0,
  in both the Isolated and Merged pages (label and info text).

## 7.3.0 — Material versions 1, 2 and 3

`versionName` 7.2.0 → 7.3.0, `versionCode` untouched. **No file is deleted in this release.**
**Not compiled here** (no Android SDK): the JVM tests (61 screen and theme tests) pass; type errors, if any, show up in the Android Studio build.

- The Material theme now has three versions. **Material 2 is the default and is exactly today's look**, so nothing changes until another is picked.
- Settings > Platform > Display > Theme: a new palette icon in row 3, beside the hamburger, shown only while Material is selected.
  It opens a "Material version" sheet (Material 1, Material 2, Material 3); picking one saves it and redraws. Row 2 reads "Material · version 2".
- A version changes the whole UI: card surface, text, number and time fields, switch, buttons, sliders, page background and toolbar.
  Material 1 and 3 have their own light and dark palettes.
- Not restyled in any version: drop-down boxes, day chips, tab strip colors.
- New: `MaterialVersion`, `ButtonLayout`, `SliderLayout`, `Chrome.SHADOW_CARD/TONAL_CARD`, new field/duration/switch layouts,
  `ThemedChrome.page/tintNavigation/button/slider`, `CardThemePrefs.materialVersion`, `SkeletonIcon.PALETTE`, `ChoiceHandle.onExtra/extraVisible/note`.

## 7.2.0 — Isolated task editor, variant setting, theme "Default" renamed "Material"

`versionName` 7.1.0 → 7.2.0, `versionCode` untouched. **No file is deleted in this release.**
**Not compiled here** (no Android SDK): the JVM tests (59 screen and theme tests, 2 task-input tests) pass and every changed file parses;
type errors, if any, show up in the Android Studio build.

### Changed
- The theme **Default** is now called **Material** (it is Material Design: outlined cards, floating-label fields). A value saved as
  "default" by 7.1.0 still reads as Material.
- **The task editor opens as Isolated by default**, for everyone, including those who had the 7.0.19 sheet-based page. Pick Merged to get
  that page back.

### Added
- **Variant** card on Settings > Platform > Display > Theme (below the theme picker): **Isolated** (default) or **Merged**. It is read
  when the editor opens, so no restart is needed.
  - **Isolated** (`task-edit-isolated.screen.yaml`): the editor as it was before 7.0, inline, one card per group of settings, in the
    original order: Task detail (name, description, parent group), Time slice, Priority, Load factor (switch, three sliders), Group,
    Interrupt task (switch, slot), Task config (profile, start delay, wait, repeat, resume), Realtime share, Quota limit, Sleep,
    Semaphore (groups only), Wake profile, Scheduler class (class, then Deadline or Realtime fields), Identity (kind). Cancel and Save
    in the bar; the ACL tab as before. A card with a switch is closed while the switch is off.
  - **Merged**: the 7.0.19 page, unchanged.
  - Both are screen files, so **every theme applies to both**. Both fill the same draft and run the same checks and the same Save; only
    how a value is entered differs. A Save that finds a problem scrolls to the card (Isolated) or opens the sheet (Merged).
- Five screen components that live inside a card, each with `of: <toggle or menu id>`: **`text`** (`keys: number` for decimals),
  **`pick`** (a read-only field whose tap runs code), **`select`**, **`scale`** (labelled slider) and **`chips`**. `number` and `duration`
  may now also use `of` with a menu. A card can hold any number of fields. `screen.visible(id, on)` hides a whole card; every field
  handle has `.visible`; `screen.reveal(id)` scrolls to a card. Documented in `docs/manual/SCREENS.md` (new sections and "Variants of a
  screen").

### Files
- Design system: `entities/card-theme-entity.kt` (`MATERIAL`, `EditVariant`), `entities/skeleton-card-entity.kt` (`Stack`, `Pick`, `Select`,
  `Scale`, `Chips`, their controls, `FieldControl`), `output/skeleton-card-view.kt`, `output/card-theme-prefs.kt` (`variant`),
  `output/themed-chrome.kt` and `output/themed-inputs.kt` (comments), `screens/screen-{catalog,parser,builder,handles}.kt`.
- Add-task: `task-edit-isolated.screen.yaml` and `isolated-section.kt` (new), `add-task-activity.kt` (picks the page),
  `save-handler.kt`, `identity-section.kt`, `load-factor-section.kt`, `scheduler-section.kt`.
- Settings: `display.screen.yaml`, `display-settings-activity.kt`. Tests: `card-theme-test.kt`, `screens-test.kt`, `pilot-screens-test.kt`.

### Check on a device
- Display > Theme > Variant: Isolated shows the long page; flip to Merged and reopen a task: the sheet page.
- Isolated: parent group field opens the group picker; switching a card's switch off closes it; Quota/Realtime share/Sleep switches follow
  their values when editing an existing task; Deadline and Realtime fields swap when the class changes; the Period start field asks
  before overwriting; a Save with a missing time slice scrolls to that card.
- Try each theme on the Isolated page (the new fields use the theme for text, number and time; the drop-downs, sliders and day chips
  keep one look in every theme for now).

---

## 7.1.0 — Themes (Settings > Platform > Display > Theme)

`versionName` 7.0.19 → 7.1.0, `versionCode` untouched. **No file is deleted in this release.**

### Added
- **Theme picker** on the Display screen, new tab `theme`: Default, Bootstrap, Argon, iOS grouped, Carbon. Picking one saves it and the
  screen redraws on the same tab. Under the picker a **preview** shows a text field, a time, a number, and two toggle cards (one off,
  therefore closed; one on, showing its field) in the chosen theme. Nothing in the preview is saved.
- A theme is not only colors and corners; it decides how each component is **arranged**:

  | | Default | Bootstrap | Argon | iOS grouped | Carbon |
  |---|---|---|---|---|---|
  | Card | as before | header strip | hairline under the title, soft shadow | one group of rows | square flat tile |
  | Text field | outlined, floating label | label left, field right | label above, icon prefix | label left, value right | label above, underlined fill |
  | Number | outlined, suffix | field + suffix box | icon prefix | value + − / + chip | field with − and + |
  | Time | three outlined fields | one group with h m s | three labelled fields | wheels | three fields with steppers |
  | Switch | Material, last row | form switch, header | ON/OFF pill, header | green switch, header | switch + On/Off text, header |
  | Line under title | as before | muted | dot badge | muted | muted |

  Default draws exactly what the app drew before (its switch stays in the card's last row). The table lives in
  `entities/card-theme-entity.kt` (`CardThemes.spec`, `CardPalettes.of` for light and dark) and is unit-tested (`CardThemeTest`);
  `output/themed-inputs.kt` draws fields and switches, `output/themed-chrome.kt` draws the card.
- Two screen components, **`number`** and **`duration`** (`screen.number(id)`, `screen.duration(id)`), so a screen file can name a field
  and the theme arranges it. Written with `of: <toggle id>` the field sits inside that earlier toggle's card and the card **closes it
  while the switch is off**. Documented in `docs/manual/SCREENS.md` (new `### number`, `### duration` and a "Themes" section).
- `CardThemePrefs` (design system) stores the choice; every card view (skeleton, nav, value, dropdown, toggle) takes its corner, border,
  shadow and surface from the theme.

### Changed
- `SkeletonCardView` reads the theme once when built. Its text field moved into `ThemedInputs` (the Default path is the same outlined
  field as before). Its input row is hidden while the card's own switch is off.
- `view_skeleton_card_internal.xml`: the title row gained an id (`skeletonTitleRow`). No layout added or removed (ceiling stays 35).

### Not yet
- The Add / Edit task screen still uses the 7.0.19 sheet-based fields; moving its inputs into `number`, `duration` and `menu entry`
  rows (so every theme arranges them) is the next release.
- Screens that are not drawn from a screen file keep the Default look.

---

## 7.0.19 — Task edit screen converted to a screen file (phase 13)

`versionName` 7.0.18 → 7.0.19, `versionCode` untouched.

### Changed
- **Add / Edit task** is `capabilities/add-task-screen/src/main/assets/screens/task-edit.screen.yaml`; `AddTaskActivity` extends
  `ScreenActivity` (still Hilt). Tab `config` has seven cards, tab `acl` holds the hardlink ACL (the tab bar shows only when the screen
  is opened from a hardlink row, as before). Cancel and Save Task sit in a fixed bar at the bottom.
  - **Task**: name field; icons for description, parent group (the same group picker), identity (kind, number preview) and type
    (group switch, interrupt switch and INT-A/INT-B slot).
  - **Timing**: icons for time slice (Auto = the parent's), sleep, and run cycle (task profile, Notice delay / wait / repeat, resume type).
  - **Priority** slider; locked and shown as "(auto)" while a pinned share is set.
  - **Load Factor**: Auto (inherit) switch plus the three scales in one sheet.
  - **Limits**: quota (empty = no quota, period starts at 1d), pinned share, slots (dimmed unless the task is a group).
  - **Scheduler class**: switch, hamburger for the class, settings icon for Deadline / Realtime settings (RT Sync keeps its overwrite warning).
  - **Wake profile** choice (greyed for groups).
- Time slice, sleep, quota and the other durations are one field each ("1h30m"), checked as you type; every rule is shared by the sheets
  and Save (`task-input.kt`, unit-tested). A problem at Save shows a message and opens the sheet that holds it.
- `scripts/layout-ceiling.txt` 52 → 35. 17 add-task layouts are deleted (**delete them by hand**, list below). The ACL layout stays, now
  inflated into the `acl` slot; its outer scroll view is gone (the page scrolls).

### Added (design system)
- `menu` (a card with a line, optional name field and icon buttons that code adds) and `button` components; a screen-level `bar:` for
  fixed bottom buttons; `ScreenHandle.tabs` (`visible`, `onSelect`, `select`); `SliderHandle.enabled/refresh`; `FormSheet`;
  11 icons (description, folder, person, tune, clock, moon, repeat, hourglass, percent, layers, settings).

### Delete
Run `scripts/apply-7.0.19-deletions.sh` after extracting the zip. It removes the 17 add-task layouts, the unused `bg_edit_text.xml`, and
every layout retired by earlier screen conversions (safe to run twice).

---

## 7.0.18 — Accessibility icon turns green

`versionName` 7.0.17 → 7.0.18, `versionCode` untouched.

### Changed
- **Hover Bubble:** the accessibility (service) icon is drawn green while the Scheduler service is on. New in the design system:
  `SkeletonSmallInput.IconButton(positive = true)` and `ToggleHandle.mark(icon, good)`.

---

## 7.0.17 — Auto Switch converted to a screen file (phase 12)

`versionName` 7.0.16 → 7.0.17, `versionCode` untouched.

### Changed
- **Settings → auto switch** is `capabilities/call-autoswitch/src/main/assets/screens/auto-switch.screen.yaml`;
  `AutoSwitchActivity` extends `ScreenActivity` (still Hilt). `activity_auto_switch.xml` is deleted (**delete it by hand**); the layout
  ceiling is 52. The preferences, the bubble service, the phone-permission flow and the accessibility disclosure are unchanged.
- **Three cards.** *Call Detection*: switch plus a hamburger that opens INT-A / INT-B; the line reads `enabled · task INT-A`, or
  `enabled · phone not allowed` if the permission was taken away (the separate permission badge and the Call task card are gone).
  *Quick Switch*: switch (turning it off still turns the bubble off). *Hover Bubble* (shown while Quick Switch is on): switch plus
  three icons, dimmed while it is off, each with its own sheet: **service** (the Scheduler service state, with *Set up* opening the
  same disclosure dialog), **position** (Fixed / Draggable, then Portrait and Landscape rows with a record button that opens the
  calibration screen; dimmed with `not used` while Draggable) and **apps** (tick the apps the bubble shows on; saved at every
  tick; nothing ticked means all apps). The line reads `enabled · fixed · all apps`.
- **Every explanation** (the call and quick-switch text, the bubble colours and tap behaviour) is behind the card's `i`.
- **Status colours are gone** (the red and green permission and service badges).
- New in the design system: `.onIcon(icon) { }` on the toggle handle, `SkeletonIcon.ACCESSIBILITY / MOVE / APPS` (three drawables),
  `OptionSheet.showChoiceActions` (radio rows, a hairline, record rows) and `OptionSheet.showStatus` (a line, a note, an optional button);
  `ActionRow` gained `showMark` and `showClear`.

---

## 7.0.16 — Multiuser Sync: one Sync card

`versionName` 7.0.15 → 7.0.16, `versionCode` untouched.

### Changed
- **The switch card is now called *Sync*** (was *Enable Multiuser Sync*), and *Sync Now* is merged into it: a sync icon beside the
  switch syncs right away, and it is hidden while sync is off. The separate *Sync Now* card is gone.
- New in the toggle handle: `.onAction(icon) { }`, and a `SkeletonIcon.SYNC` icon (`outline_sync_24.xml`).

---

## 7.0.15 — Multiuser Sync converted to a screen file (phase 11)

`versionName` 7.0.14 → 7.0.15, `versionCode` untouched.

### Changed
- **Settings → multiuser sync** is `capabilities/multi-device-sync/src/main/assets/screens/multiuser-sync.screen.yaml`;
  `MultiUserSyncActivity` extends `ScreenActivity` (still Hilt). `activity_multiuser_sync.xml` is deleted (**delete it by hand**);
  the layout ceiling is 53. The sync logic, the folder picker, the join dialog, the Bluetooth permission and the phone list are unchanged.
- **Two tabs.** `config`: *Enable Multiuser Sync* (its line carries the sync state: `enabled · up to date`), *Sync Folder* (the path
  on the line, arrow opens the file manager), *When a timer ends* (Swarm / Handover, greyed with a reason while sync is off),
  *Sync Now* (shown only while sync is on; line `last sync 2m ago`) and *Details* (arrow opens a sheet with the member list,
  bytes written, data on the card and which phone rings). `bluetooth`: *Sync with another phone*, *Other phone*,
  *Keep syncing when the app is closed* and *Bluetooth status* (arrow opens a sheet with the full status, last exchange and clock warning).
- **Every explanation** (the old notes block, the pairing text, the ring-mode texts) is behind the card's `i` icon.
- **Switches that used to be dimmed** (Bluetooth sync while sync is off, keep-alive while Bluetooth is off) now show a short
  dialog explaining what to switch on first, and stay off.
- **Status colours are gone**: a status is plain text on every screen.
- `OptionSheet.showActions` draws no hairline when it has no rows (the two new sheets are info only).

---

## 7.0.14 — Data & Backup split into auto and manual tabs

`versionName` 7.0.13 → 7.0.14, `versionCode` untouched.

### Changed
- **Data & Backup has two tabs.** `manual` (first, so the screen opens on it) holds *Export Database* and *Import Database*; `auto` holds *Safety copies*. Only
  `backup.screen.yaml` changed; the activity binds the same three cards by id.

---

## 7.0.13 — Data & Backup converted to a screen file (phase 10)

`versionName` 7.0.12 → 7.0.13, `versionCode` untouched.

### Changed
- **Settings → data → data and backup** is `capabilities/backup-restore/src/main/assets/screens/backup.screen.yaml`;
  `DataBackupActivity` extends `ScreenActivity`. `activity_data_backup.xml` is deleted (**delete it by hand**); the layout ceiling
  is 54. The export, import and restore logic, the file manager, the bus topics and the dialogs are unchanged.
- **Three cards:** *Export Database* (download button), *Import Database* (arrow, then the same Add missing / Replace dialogs) and
  *Safety copies* (arrow, then the same list; its line shows how many are kept). Every description, including the import warning,
  is behind the card's `i` icon.
- **Progress and results:** while a card's work runs its line says what it is doing (`exporting…`, `reading backup…`,
  `restoring…`) and all three buttons are dimmed; this replaces the progress bar. When it ends the line says the outcome in a few
  words (`exported 120 tasks + settings`, `export failed`, `restored`, `restore failed`). A failure, and the restore report
  (including the settings note), are shown in a dialog with OK; the status text under the cards is gone.

### Added
- `StatusHandle.enabled` and `.onClick(icon) { }` (a card button with another icon). Documented in SCREENS.md.

---

## 7.0.12 — Display settings converted to a screen file (phase 9)

`versionName` 7.0.11 → 7.0.12, `versionCode` untouched.

### Changed
- **Settings → platform → display** is `assets/screens/display.screen.yaml` (tabs `ui` and `render`); `DisplaySettingsActivity`
  extends `ScreenActivity` and only binds data. `activity_display_settings.xml` is deleted (**delete it by hand**); the layout
  ceiling is 55. The render tab keeps its two rows (layout, color), which open the Layout demo and Color matrix screens.
- **Dark Mode** is a card with the current mode as its line and a hamburger that opens the option sheet (Light, Dark, System),
  replacing the three-button strip. **Simple Mode**, **SI Unit Format** and **Window Calibrate** show `enabled` / `disabled`;
  every description is behind the `i` icon.
- **Window Calibrate is one card.** Its switch turns the feature on; its hamburger (dimmed while off) opens a sheet with the live
  window (size, multi-window, picture-in-picture) on top, a hairline, then FLOAT / NORMAL / MINI, each with its saved size, a
  **record** button (saves the current window size into it) and a **clear** button. The sheet stays open and redraws after each,
  and while the window is resized. The card's line reads `enabled · 411 × 842 · NORMAL` (the profile that matches, if any).
  This replaces the live-stats banner, the three profile cards and press-and-hold. Saved sizes are kept when the switch is off.
- The pale blue / grey profile card tints are gone; the matching profile has its mark filled in the sheet.

### Added
- `ToggleHandle.detail` and `.onMenu { }` (a hamburger beside the switch) and `OptionSheet.showActions` (info lines, hairline,
  rows with record and clear buttons). Documented in SCREENS.md.

---

## 7.0.11 — Task type profiles converted to a screen file (phase 8)

`versionName` 7.0.10 → 7.0.11, `versionCode` untouched.

### Changed
- **Sound & vibration → Profile Settings** is `assets/screens/profile-settings.screen.yaml`: four tabs (Default, Notice, Alert,
  Custom), each with six cards — Timer Sound, Sound Timeout, Default Volume, Gradual Volume Increase, Vibration Pattern,
  Vibration Timeout — and three more on Notice (Execute Sound, Wait Sound, Action Volume). `ProfileSettingsActivity` extends
  `ScreenActivity` and binds every card in one loop over the four profiles. `activity_profile_settings.xml` is deleted
  (**delete it by hand**); the layout ceiling is 56.
- **Sound cards** show the tone's name as the line under the title; their arrow opens Android's ringtone picker (it replaces the
  "Choose" button).
- **Slider cards** show the value as the line under the title; the end captions ("No timeout", "15 min", "0%", "100%") are gone.
- **Vibration Pattern** is a card with the pattern as the line and a hamburger that opens the option sheet; a play icon beside it
  previews the pattern (it replaces the dropdown box and its Preview link).
- Descriptions are behind the `i` icon: Sound Timeout, Execute Sound, Wait Sound and Action Volume.

### Added
- Catalog component **`slider`** (`id`, `label`, `min`, `max`, `step`, `help`). `screen.slider(id).bind(get, set) { text }`.
- `choice` code can add a preview icon (`.onPreview { }`). Both are documented in SCREENS.md.

---

## 7.0.10 — Permission settings converted to a screen file (phase 7)

`versionName` 7.0.9 → 7.0.10, `versionCode` untouched.

### Changed
- **Settings → platform → permission** is `assets/screens/permission.screen.yaml`: one `status` card per permission
  (Notifications, Full screen intents, Alarms & reminders, Battery optimization, Usage access, Display over other apps), each with
  the title and `i`, a `granted` / `not granted` line and an arrow button that opens the matching Android settings page.
  `PermissionsActivity` extends `ScreenActivity`; the checks and the settings launchers are unchanged, and the state is re-read
  every time you return to the screen.
- Each permission's description is behind its card's `i`. The intro paragraph is gone, and so is the green / red status colour
  ("Not granted — tap to fix" is now plain `not granted`; the arrow is the fix).
- `activity_permissions.xml` and `item_permission_row.xml` are deleted (**delete both by hand**); the layout ceiling is 57.

---

## 7.0.9 — Hardware keys converted to one screen file (phase 6)

`versionName` 7.0.8 → 7.0.9, `versionCode` untouched.

### Changed
- **Control → Hardware Keys** is `assets/screens/hardware-keys.screen.yaml`: one card per key (Volume Up, Volume Down, Power
  Button), each with the title and `i`, the bound action as the line under it and a hamburger that opens the actions in the
  bottom sheet. Picking one saves it and closes the sheet. The old key list and the per-key option page are merged into this screen.
- An action already bound to another key is shown greyed as "Stop (used by Volume Up)" and cannot be picked, as the radio page
  did. The Power button offers only None and Stop.
- Every explanation is behind the `i` icon: the intro, the Stop / Stop and Start text, and the Power button warnings (the Power
  card's `i`). The "Action on timer expiry" heading is gone.
- `HardwareKeyActionActivity` extends `ScreenActivity`. `HardwareKeyOptionActivity` and its manifest entry are removed. Layouts
  `activity_hardware_key_action.xml` and `activity_hardware_key_option.xml` and `hardware-key-option-activity.kt` are deleted
  (**delete all three by hand**); the layout ceiling is 59.

### Added
- `choice` code can replace its options (`.options`) and mark some as not pickable right now (`.disabled`, option → reason).
  The option sheet and page show those rows greyed with the reason in brackets. Documented in SCREENS.md.

---

## 7.0.8 — Sound & vibration converted to a screen file (phase 5)

`versionName` 7.0.7 → 7.0.8, `versionCode` untouched.

### Changed
- **Settings → platform → sound and vibration** is `assets/screens/sound-vibration.screen.yaml`; `SoundVibrationActivity` extends
  `ScreenActivity` and only binds the haptic switch. `activity_sound_vibration.xml` is deleted (**delete it by hand**); the layout
  ceiling is 61.
- **Profile Settings** is a NavCard (title and arrow) that opens the Profile Settings screen. The "Configure Profiles" button and
  the description line are gone; no new catalog component was needed.
- **Haptic Feedback on Buttons** shows `enabled` / `disabled`; its description is behind the `i` icon.

---

## 7.0.7 — Control settings converted to a screen file (phase 4)

`versionName` 7.0.6 → 7.0.7, `versionCode` untouched.

### Changed
- **Settings → app → control** is `assets/screens/control.screen.yaml`; `ButtonActionActivity` extends `ScreenActivity` and only
  binds the Quick Action switch. `activity_button_action.xml` is deleted (**delete it by hand**); the layout ceiling is 62.
- The screen title is **Control** (was "Button Action"), the name on the Settings hub.
- **Quick Action** shows `enabled` / `disabled`; its description is behind the `i` icon.
- **Hardware Keys** is a NavCard (title and arrow) that opens the Hardware Keys screen. Its one-line description is gone: the
  card has no `i` icon and no description line.

---

## 7.0.6 — Option sheet: long lists scroll properly, Close stays put

`versionName` 7.0.5 → 7.0.6, `versionCode` untouched.

### Fixed
- With a long list (Exclude App), scrolling down closed the sheet and a second swipe was needed. The rows now scroll as a
  nested scroller that the sheet hands touches to, so scrolling down scrolls the list and only a swipe on the handle (or on
  a list already at its top) closes the sheet.

### Changed
- The **Close button is fixed** at the bottom of the sheet; only the rows scroll (up to 60% of the screen height).

---

## 7.0.5 — Notification settings converted to a screen file (phase 3)

`versionName` 7.0.4 → 7.0.5, `versionCode` untouched.

### Changed
- **Settings → notification** is `assets/screens/notification.screen.yaml`; `NotificationSettingsActivity` extends `ScreenActivity`
  and only binds data. `activity_notification.xml` is deleted (**delete it by hand**); the layout ceiling is 63.
- **Lock Screen Overlay** keeps its switch and now shows `enabled` / `disabled`; its description is behind the `i` icon. Turning
  it on without the full-screen permission still shows the "Full-screen access needed" dialog.
- **Exclude App** is the v2 card: title with `i`, the chosen apps as the line under it, a hamburger. It opens the bottom sheet
  (radio-marked rows, Close button, stays open while you tick, saved on every tap) instead of the Save / Clear all / Cancel dialog.
  Its paragraph is behind the `i` icon. Without Usage Access the "Usage access needed" dialog still comes first.
- Two installed apps with the same name are listed with their package in brackets, so they stay separate.
- There is no Clear all any more: un-mark apps one at a time.

### Added
- Catalog component **`multichoice`** (`id`, `label`, `help`): options supplied by code. `screen.multichoice(id).summary`,
  `.onOpen { }`, `.choose(options, selected) { }`. Documented in SCREENS.md.

---

## 7.0.4 — Alarm settings converted to a screen file (phase 2)

`versionName` 7.0.3 → 7.0.4, `versionCode` untouched.

### Changed
- **Settings → platform → alarm** is `assets/screens/alarm.screen.yaml`; `AlarmSettingsActivity` extends `ScreenActivity` and only
  binds data. `activity_alarm_settings.xml` is deleted (**delete it by hand**); the layout ceiling is 64.
- **Every description is behind the `i` icon** (a rule for every screen from now on): *Restore alarms after reboot* no longer
  prints its text on the card, and *Foreground user only* loses its subtitle line (its text was already in the `i`).
- The toggles now show the `enabled` / `disabled` line like the Rules page.
- **Scheduler service** shows its state as the metric line (`enabled` / `disabled`) instead of "On" / "Off: restore needs automatic
  start allowed for this app"; that sentence is now in its `i` text. The arrow still opens Android's Accessibility settings.

### Added
- Catalog component **`status`** (`id`, `label`, `help`): a title, the info icon, a state line that code sets and an arrow button
  whose action code sets. `screen.status(id).state`, `.onClick { }`. Documented in SCREENS.md.

---

## 7.0.3 — Option sheet: the hoist level and Exclude App v2 pick from a bottom sheet (phase 1 closed)

`versionName` 7.0.2 → 7.0.3, `versionCode` untouched.

### Changed
- **System config → hoist level** opens a **bottom sheet** instead of the 7.0.2 radio dialog. The card keeps its three rows
  (title with the `i` icon, current value, hamburger); the hamburger or the card opens the sheet. The sheet is a drag handle,
  the options as a radio mark and a name each, and a Close button at the bottom: no title, no lines between rows, rows as
  tall as a standard list item. Tapping a row saves it and closes the sheet; Close, swiping down, tapping outside and Back
  close it unchanged.
- The sheet comes from one place, `OptionSheet` (design system), built in code like `InfoSheet` — no layout file, no
  manifest entry. Every `choice` in every screen file uses it.

### Added
- `OptionSheet.show` (pick one) and `OptionSheet.showMany` (pick several; every tap is saved at once, no Save), and
  `OptionDialog`, the same rows as a full-screen page with a close button. Both are built from the same row function, so they
  cannot drift apart. `ChoiceHandle.STYLE` (`SHEET`, `PAGE`, `CLASSIC`) chooses which one a `choice` opens; `SHEET` is the
  default and `CLASSIC` is the 7.0.2 radio dialog.
- Layout demo → template tab: **Exclude App v2** (bottom sheet, radio marks, `i` icon, Close button) next to the original
  Exclude App card, which is unchanged.
- `outline_close_24` icon.

### Why
Research behind the choice (see the chat that produced this release): options should be visible, one action, with the
result visible at once; a hidden menu behind an unlabelled icon is the weak form. The sheet shows every option on open.

---

## 7.0.2 — Every screen has the tab bar; hoist level is a `choice` card

`versionName` 7.0.1 → 7.0.2, `versionCode` untouched.

### Changed
- **The tab bar is always there.** A screen without `tabs` gets the blank tab bar under the toolbar, as the old layouts had, so
  Rules and System config sit under the toolbar like every other screen. Rules' cards are unchanged.
- **System config → hoist level** no longer uses a dropdown. It is the Exclude App style: a skeleton card with the title and an
  `i` icon (the explanation) at the top, the current value under it, and a hamburger icon in the control row.
  Tapping the card (or the icon) opens a bare list of radio buttons: no title, no Cancel or Save. Picking an option saves it and
  closes the list.

### Added
- Catalog component **`choice`** (`id`, `label`, `options`, `help`) and `screen.choice(id).bind(get, set)`.
  `dropdown` stays in the catalog, unused for now.

---

## 7.0.1 — System config converted to a screen file (phase 1)

`versionName` 7.0.0 → 7.0.1, `versionCode` untouched.

- `system-config.screen.yaml` (one `dropdown`, the hoist level); `SystemConfigActivity` extends `ScreenActivity` and binds the
  preference (47 → 25 lines). `activity_system_config.xml` is deleted; layout ceiling 66 → 65.
- First on-device use of the `dropdown` component (written and unit-tested in 7.0.0, never drawn by a pilot screen).

---

## 7.0.0 — Screens are defined in YAML; the design system draws them

`versionName` 6.88.0 → 7.0.0, `versionCode` untouched. Read `docs/manual/SCREENS.md`.

### Why
Look and feel was spread over 68 hand-written layouts (328 raw text views, 236 hard-coded sizes and colours). A screen now
says only what is on it; one set of renderers in the design system decides how it looks, so a design change is made once.

### Added
- **Screen files**: `assets/screens/<name>.screen.yaml`. Catalog: `section`, `divider`, `nav`, `toggle`, `dropdown`, `value`,
  `note`, `custom`, plus `tabs`, and `showIf` on any item. A screen cannot state sizes, colours or styles (it is refused with a reason).
- **`ScreenActivity`** (design-system): reads the file, builds the page (toolbar, tabs, scrolling content) and the items,
  then calls `onScreen(handle)` so the activity can bind data and actions by id: `screen.toggle("id").bind(get, set)`,
  `dropdown`, `value`, `nav(...).onClick`, `slot`. Handles touch data only, never looks.
- **A YAML reader** with no library (`Yaml`), the catalog (`Catalog`), the validator (`Screens`). All plain Kotlin, unit-tested.
- **Guards**: `ScreensTest` validates every `.screen.yaml` in the repository (unknown component or field, missing field,
  duplicate id, bad `showIf`, file name ≠ `screen:`); `CatalogDocsTest` requires every component in SCREENS.md;
  `check_architecture.sh` rule 10 forbids a ScreenActivity from building views and ratchets down the number of hand-written
  layout files (`scripts/layout-ceiling.txt`, now 66).

### Changed
- **Settings** (4 tabs) and **Rules** are the first two screens converted. Same rows, order, texts and cards as before.
  `settings-activity.kt` 150 → 25 lines, `rules-settings-activity.kt` 117 → 40; `activity_settings.xml` and
  `activity_rules_settings.xml` are deleted.
- design-system now depends on appcompat and has unit tests (junit).

### Not yet (later batches)
`text`, `number`, `slider`, `time`, `button`, `chips`, `banner`, `progress`, `list`, `empty`; the other ~60 layouts.

---

## 6.88.0 — In-app file manager (no more system file dialogs)

`versionName` 6.87.1 → 6.88.0, `versionCode` untouched.

### Why
The system picker remembers one folder for the whole app, while sync, export and import use different folders, so it had to
be re-pointed every time. Each action now opens the app's own file manager on **its own remembered folder**.

### Added
- **New capability `file-manager`** (one screen, no tab list; the title and bottom bar follow the action):
  - *Export backup* — name field and **Save here** (asks before replacing a file).
  - *Import backup* — tap a `.zip` / `.db` to choose it ("Show all file types" in the menu).
  - *Sync folder* — **Use this folder**; starts in the folder already chosen.
  - *Files* (Settings → data → files) — plain file manager.
- Operations, everywhere: open / view (text, image, zip contents), share and open-with, copy, move, rename (batch too), new
  folder / file, delete, zip, extract, properties with folder size and SHA-256, recursive search, sort, hidden files,
  storage list with free space, bookmarks, recent folders, multi-select, conflict dialog (replace / keep both / skip, for all),
  progress with Cancel. Large jobs hold the foreground service so leaving the app does not stop them.
- Delete goes to an in-app trash (`.eevdf_trash` per volume, purged after 30 days) with Undo; "Delete permanently" is offered.
  Move and rename also have Undo.
- The app's own data is browsable but read-only, except the safety-copies folder.
- Needs "All files access" (already used by sync); the manager shows an **Allow access** screen if it is missing.
- `FileManagerRoute` + `AppRoutes.FILE_MANAGER` in navigation-routes: capabilities open the manager by Intent and get the
  chosen path back as the activity result. The bus is used only for the foreground-service claim.

### Changed
- **Data & Backup**: Export and Import open the file manager instead of the system dialogs. The backup code is unchanged; it is
  given a file URI.
- **Multiuser sync**: the folder is chosen in the file manager. The chosen path is stored in the same tree-URI form as before,
  so existing setups keep working. `SyncCoordinator` gains `folderPath()` / `setFolderPath()`. Changing the folder only points
  sync at the new one; data already in the old folder is not moved.
- Settings → data gets a **files** row.

---

## 6.87.1 — End card: "Pause" is now "Yield", in orange

`versionName` 6.87.0 → 6.87.1, `versionCode` untouched.

### Changed
- The end card's second button, its alert screen button and its notification action read **Yield** instead of Pause. What it does
  is unchanged: it pauses the running task if it still belongs to the class task that ended.
- On the card that button is orange (the Pause button's colour on the timer card) instead of green. The wake card's second button
  now takes the tint its card names, and goes back to green for a card that names none (Preempt / Select).

---

## 6.87.0 — Class END has its own topic: `scheduler.class-task-closed`

`versionName` 6.86.2 → 6.87.0, `versionCode` untouched.

### Added
- **Kernel topic `scheduler.class-task-closed`**, payload `ClassClose(taskId, cause, atEpochMs)`, `cause` a `ClassCloseCause`
  (`RT_WINDOW_CLOSED`, `DL_BUDGET_SPENT`). It is the right endpoint of the interval whose left endpoint is
  `scheduler.class-task-woke`; the causes mirror each other: `RT_WINDOW_OPENED` ↔ `RT_WINDOW_CLOSED`,
  `DL_PERIOD_STARTED` ↔ `DL_BUDGET_SPENT`.

### Changed
- The end alert is announced on that topic and handled from it. An end is taken out of "planned" only when the handler has made
  it pending, so a lost announcement (alarm late or cancelled, process killed, handler failed) is made again by the next
  alarm, re-plan or return to the app, and a duplicate is harmless (one episode is kept once). An end that is moot (nothing of
  it runs any more) is remembered as settled, so a late duplicate cannot bring it back.

---

## 6.86.2 — End alert: an end that came due was lost when the next plan cancelled its alarm

`versionName` 6.86.1 → 6.86.2, `versionCode` untouched.

### Fixed
- The end alarm was planned correctly, but a plan made a moment after the end (plans come every second while a timer runs)
  found nothing ahead and cancelled the alarm before it was delivered, so the end was never announced and no card came up.
  A plan now announces any end that is already due itself, instead of relying on the alarm.

---

## 6.86.1 — End alert: a run the timer reports without a start time no longer plans nothing

`versionName` 6.86.0 → 6.86.1, `versionCode` untouched.

### Fixed
- When the timer's owner said "running" but gave no start time for the run (Start heard a moment before the engine held
  the run), the end alert took it as "nothing runs" and planned no alarm, and nothing corrected it later. The start is now
  read from the saved timer state, or taken as now.

### Added
- Debug log lines under the tag `ClassEnd` (run state, planned ends, announce, present), to trace a missing card in logcat.

---

## 6.86.0 — End alert: a card when a deadline budget is spent or a realtime window closes while it runs

`versionName` 6.85.0 → 6.86.0, `versionCode` untouched.

### Added
- **The end card.** When the runtime budget of a deadline task is used up (a 6 minute budget: at the 6th minute of running), or a realtime task's window closes, **while that task — or a task inside it, at any depth — is running**, a card like the preempt card appears with **Dismiss** (does nothing) and **Pause** (pauses the running task, which belongs to that class task; for a group it is the running child). Title "Deadline budget spent: X" / "Realtime window closed: X", second line `budget used up · "Draft" is running`.
- **It never appears when nothing of that task runs.** An end is only planned from what is running, and the card is taken back the moment nothing of that task runs any more (paused, or another task selected). A window that closes, or a budget that was already spent when the run began, with nothing running raises nothing.
- Same alert as the class wake: the wake profile rings, and with the app closed the alert holds the process, lights the screen and posts the alert notification — whose button is **Pause** here — and the lock-screen page has Dismiss and Pause. One card at a time: an end takes the place from a class-wake card (which comes back after it) and queues behind a scheduled wake's.
- **Settings → core → rules:** `DL end alert` and `RT end alert`, both on by default.
- `ClassEndRules` (pure, tested): the end of a deadline budget is `run start + budget left at the start`; no end when the budget was already spent or would outlast the period; the end of an RT window is its closing, rounded a second past like the wake planner.
- `TimerStateSnapshot.runStartEpochMs` (kernel) and `TimerEngine.runStartEpochMs`: when the current run began, so the end can be planned — run time is credited to the budget only when the run stops.

### Rules
- The one class alarm also fires for the next end; any start, pause or switch of the running task plans it again. Planned ends are kept (`ends_armed`) so a cold process started by the alarm still knows what it stood for, and an end more than 2 minutes late (phone off) is dropped — nothing is left to pause.
- Answered ends are remembered per episode (`END_<kind>:<task>:<time>`), so a catch-up never asks twice. Dismiss does not pause; Pause is ignored if the running task no longer belongs to the class task (the person switched meanwhile) — the card just closes.

### Notes
- Not compiled or run in the environment this was written in (no Android SDK). New tests: `ClassEndRulesTest`. Device check: start a DL task with a short budget and let it run out; open an RT window's last seconds with a task inside running; pause before it ends and confirm no card.

---

## 6.85.0 — Hoist level: DL/RT hoisting can climb to the root again

`versionName` 6.84.2 → 6.85.0, `versionCode` untouched.

### Added
- **Settings → core → system config → hoist level** (design-system DropdownCard; the "system config" card is navigable now, it said "no settings available yet"). Options:
  - `sibling` — the behaviour 6.30.0 / 6.32.0 shipped: a DL/RT task only moves to the top of its own group; a group's place among ITS siblings is decided by its own class alone.
  - `root` — **the default.** The hoist propagates through every ancestor: a group holding an active DL budget or open RT window anywhere beneath it ranks as DL/RT itself, so each ancestor lands at position 1 of its own level, up to the top. Same rule `TaskRepository.selectNextCgroup` already uses to pick, so the Schedule tab and the picker agree.
- `HoistRanker` (task-storage, pure): rank = (tier, urgency) where tier is DL < RT < fair; DL urgency = soonest remaining period, RT = higher priority first, fair = the entry's own virtual deadline. A group's rank is the best of its own and all its descendants', computed once per rebuild.
- Rows hoisted only because of something inside them show a dimmed `DL ↑` / `RT ↑` pill (`TaskDisplayItem.isDlHoistedByDescendant` / `isRtHoistedByDescendant`), distinct from the solid DL/RT pill a group with its own class shows.

### Changed
- At `root` the default Schedule tab, the drill-down level and every class-filtered tab order by that rank. On a class tab, entries holding something ACTIVE of that class sort ahead of those holding only an inactive one, then by the existing urgency. Changing the setting re-orders the tab at once.
- This reverses the 6.30.0 "descendant-hoisting removed" decision as the default; `sibling` keeps that behaviour exactly.

### Rules
- Hardlink placements hoist per path (a placement is a door); children hidden through the active door never count.
- **Symlinks never hoist their host**: a symlink is a display-only pointer, the picker never runs anything from it.
- Which rows are listed is unchanged: an exhausted DL / closed RT leaf is still not shown on the Schedule tab.

### Notes
- Existing installs switch to `root` on update (the default). Pick `sibling` for the old ordering.
- Not compiled or run in the environment this was written in (no Android SDK). New tests: `HoistRankerTest`.

---

## 6.84.2 — the call task is treated like any other task when a call starts

`versionName` 6.84.1 → 6.84.2, `versionCode` untouched.

### Fixed
- When the call task (the task on the INT slot) was already the current, running task and a call started, the call end paused it and closed the card: the call switch remembered "nothing to return to" for it. It was the same through the bubble's green → blue tap.

### Changed
- The call task is now remembered like any other task. **Call start:** remember what is current and whether it ran (the call task too), select the call task, then **pause, then start**. **Call end:** pause the call task, select the remembered task again, start it only if it was running. So an already-running call task ends the call running and selected; an already-paused one ends paused and selected; nothing selected still closes the card.
- The pause comes after the select check, so a missing call task (no INT task on the slot) still pauses nothing.
- No restart handling or run-history changes: the already-running call task is simply paused and started again, so its run history shows a short split at the call start and end.
- `CallSwitchRules.hasSomethingToReturnTo` no longer takes the slot. The "call task already running, so ask nothing" shortcut is gone.
- Tests: `CallSwitchFlowTest` and `CallSwitchRulesTest` updated; new cases for an already running and an already paused call task, and for the green → blue tap on a running call task.

### Notes
- A call that is already in progress when you update keeps the old behaviour for that call.
- Not compiled or run in the environment this was written in (no Android SDK). Device check: "Call task already current" under "Bubble tap" in `DEVICE_TESTS.md`.

---

## 6.84.1 — fix: the 6.84.0 kernel field rename hit the wrong class

`versionName` 6.84.0 → 6.84.1, `versionCode` untouched.

### Fixed
- 6.84.0 renamed `callTaskRunning` to `switchOn` in `kernel/.../topics.kt` on the wrong data class (`TimerRunningState`, whose field is the timer's own and must keep its name) instead of `BubbleWanted`. The build failed in `accessibility`, `call-autoswitch` and `task-list-screen`. `TimerRunningState` is back exactly as in 6.83.0 and `BubbleWanted.switchOn` is in place. Only `topics.kt` changed in code.

---

## 6.84.0 — the hover bubble is a saved green / blue switch for call switching

`versionName` 6.83.0 → 6.84.0, `versionCode` untouched.

### Changed
- **Green (the default): calls switch as before.** A call start switches to the call task (the task on the INT slot chosen in Auto Switch) and starts it; a call end switches back to the earlier task, resuming it if it was running.
- **Blue: calls switch nothing.** A call start and end only show and hide the bubble, so it can be tapped.
- **A tap flips the mode** (it no longer pauses / resumes the call task). Green → blue puts the earlier task back at once, like a call end; the later call end then does nothing. Blue → green switches to the call task at once, remembering the task that is current at the tap; it stays blue if no task holds the call slot.
- The mode is **saved and kept** for every later call, across restarts, until the next tap.
- The dot colour is now the saved mode, not "the call task is running". With the bubble switched off in Auto Switch the saved mode is ignored and calls switch as green does.

### Added
- Database 35 → 36: table `call_switch_mode` (one row; no row = green). Device-local: `SyncSchema` excludes it. `MIGRATION_35_36` only creates the table.
- Bus topics `call-switch.mode-requested` and `call-switch.mode-set-requested`, answered by task-storage (`CallSwitchModeResponder`), so `call-autoswitch` never touches the database. A mode that cannot be read counts as green.
- `CallSwitchHandler.onBubbleTapped`: a tap runs under the same lock as the call events. Tests in `CallSwitchFlowTest` for blue, tap switching, a kept mode and the no-call-task case.
- `BubbleWanted.callTaskRunning` is now `switchOn`; `call-autoswitch` no longer listens to `timer.running-changed` / `task.current-changed` for the dot.

### Notes
- **Schema file:** `capabilities/task-storage/schemas/.../36.json` is not in this zip. Room writes it on the first build; commit it (until then `scripts/check_architecture.sh` step 7 reports the missing 36.json).
- Not compiled or run in the environment this was written in (no Android SDK). Run "Bubble tap: green / blue call switching" in `DEVICE_TESTS.md`.

---

## 6.83.0 — one accessibility service for the whole app: the `accessibility` capability

`versionName` 6.82.0 → 6.83.0, `versionCode` untouched.

### Why
After 6.82.0 the alarm restore on a phone that blocks the boot broadcast (realme, autostart off) only worked if the hover-bubble accessibility service happened to be on. Restore now has its own independent fallback: one app-wide service that does nothing but get started at boot.

### Added
- New capability `accessibility`. It owns the app's **one** accessibility service, shown as **"Scheduler service"** in Android's Accessibility list (**"Scheduler service (debug)"** in the debug build, from `app/src/debug/res`, so both builds can sit side by side). It works like `notification`: other capabilities send it plain data over the bus, it does the Android work.
- It holds all the mechanics of the bubble: the window, drag, snapping to the edge, rotation, the saved position, the calibration screen, the keyboard / app-in-front checks and the show-or-hide rule. It knows nothing about calls, tasks or timers.
- Four topics: `accessibility.bubble-wanted` (retained; the call logic's whole wish, published only on a change), `accessibility.bubble-tapped`, `accessibility.bubble-visible-changed` (only on a change) and `accessibility.status-requested`. Drag, keyboard and app-in-front never use the bus. With no bubble wanted and none shown the service ignores window events.
- Settings → Platform → Alarm: a "Scheduler service" status card (On / Off, info text, button to Android's Accessibility settings).
- `scripts/check_architecture.sh` step 9: no `AccessibilityService` subclass outside `capabilities/accessibility`.
- `scripts/apply-6.83.0-deletions.sh` removes the superseded files (a zip cannot delete); run it after extracting the zip.

### Changed
- `call-autoswitch` is now only the bubble's brain (`OverlayCommandHandler`): call start / end, the timer state for the dot colour and the bubble settings go in, `accessibility.bubble-wanted` comes out; a tap and "bubble appeared" come back and it runs what a tap does and announces `overlay.shown`. The service, window controller, position, screen, visibility rule, calibration screen and their layouts, strings and tests moved to `accessibility`. The dot no longer polls once a second; it follows the wish.
- `AppRoutes.bubbleCalibration(context, landscape)` opens the calibration screen in its new home.

### You must
- Enable **Scheduler service** once (Settings ▸ Accessibility). The old "Hover Bubble (call task)" entry is gone, because the service's component name changed; until the new one is on the bubble does not appear.
- Run `scripts/apply-6.83.0-deletions.sh` (also removes `wake-boot-receiver.kt` from 6.82.0 if it is still there).

### Notes
- Not compiled or run in the environment this was written in (no Android SDK). The first Android Studio build is the first real compile. Check the bubble during a call (shows, dot colour, tap, drag, calibration, rotation, keyboard) and a reboot with autostart off and only the Scheduler service on.

---

## 6.82.0 — `boot-receiver`: alarms and wakes come back after a reboot

`versionName` 6.81.2 → 6.82.0, `versionCode` untouched.

### Fixed
- After a reboot the timer alarm was gone (AlarmManager forgets alarms on reboot, app update and force-stop, and nothing put the timer back), and a running timer was not re-armed after in-app recovery. Wakes were only re-armed by accident, whenever the process happened to start, and ignored the settings switch.

### Added
- New capability `boot-receiver`. It publishes one event, `system.restore-requested`, with the reason `BOOT` (after the first unlock), `APP_UPDATED` or `PROCESS_START` (every app process start, so a phone whose autostart blocks the boot broadcast is still covered through the accessibility-bound bubble service). Participants rebuild their alarms from their own saved state and report on `system.restore-reported`.
- `task-wake` (scheduled and class wakes) and `alarm-ringer` (the timer) subscribe. `WakeBootReceiver` is removed; the wake manifest keeps `WakeClockReceiver`.
- A future timer or wake is set again with its original time (the timer's countdown notification is posted again). Up to 2 minutes late: rings as a normal alarm. More than 2 minutes late: a silent "Missed timer / Missed wake" notice, nothing else; the item stays pending, and opening the app finishes it and rings once. The 2 minutes are one constant, `RestoreRequest.MISSED_AFTER_MS`.
- The existing switch (key `rearm_on_boot`, default on) is relabelled "Restore alarms after reboot" and is the main switch: off = nothing published, restored or announced.
- `scripts/check_architecture.sh` step 8: a capability that calls `setAlarmClock` / `setExact*` must reference `SYSTEM_RESTORE_REQUESTED`. `ADDING_A_FEATURE.md` checklist line added.
- `AlarmScheduler.onAlarmFired` is now synchronized, so an alarm broadcast and a restore of a just-due timer cannot both ring it.
- Tests: `RestoreRequestTest`, `TimerRestorePlanTest` (alarm-ringer gets a test source set), topics catalogue.

### Not covered
- The locked-boot window before the first unlock. Clock and timezone changes (a later build; `WakeClockReceiver` is unchanged).

### Notes
- Not compiled or run in the environment this was written in (no Android SDK). The first Android Studio build is the first real compile; run the new section in `DEVICE_TESTS.md` on the realme and the Android 12 phone.

---

## 6.81.2 — "Clean Project" no longer fails on `:capabilities:clean`

`versionName` 6.81.1 → 6.81.2, `versionCode` untouched. Build file only; no app code or behaviour change.

### Fixed
- After 6.81.1, *Build → Clean Project* failed on the next project with `Cannot locate tasks that match ':capabilities:clean' as task 'clean' not found in project ':capabilities'`. `:capabilities` is only the parent folder of the capability modules (created implicitly by `include(":capabilities:…")`) and had no build file, so no `clean` task. Added `capabilities/build.gradle.kts` with `plugins { base }`. The capability modules are untouched.

### Notes
- `:app`, `:kernel` and `:composition` have their own build files, and the root project is expected to get `clean` from the detekt plugin (not checked), so `:capabilities` and `:build-logic` looked like the only projects without it. If Clean Project reports another project, it is the same cause.
- Not run in the environment this was written in (no Android SDK). Check that *Clean Project* now completes.

---

## 6.81.1 — "Clean Project" no longer fails on `:build-logic:clean`

`versionName` 6.81.0 → 6.81.1, `versionCode` untouched. Build file only; no app code or behaviour change.

### Fixed
- Android Studio's *Build → Clean Project* failed with `Cannot locate tasks that match ':build-logic:clean' as task 'clean' not found in project ':build-logic'`. It runs `clean` on every included build, and the root project of `build-logic` had no build file, so no `clean` task. Added `build-logic/build.gradle.kts` with `plugins { base }`, which adds the standard `clean`, `assemble` and `build` tasks. The `:convention` plugin project is untouched.

### Notes
- `build-logic` stays: it holds the `com.eevdf.android-library-convention` plugin used by every capability module.
- Not run in the environment this was written in (no Android SDK). Check that *Clean Project* now completes.

---

## 6.81.0 — "Foreground user": a user that is not in front stays silent

Includes everything in 6.80.0. `versionName` 6.80.0 → 6.81.0, `versionCode` untouched. No database change.

### Added
- **Settings → Platform → Alarm → "Foreground user only"** (skeleton card, toggle shape, with the info icon; off by default, saved per Android user in `ForegroundUserPrefs`, `settings-storage`). When on, and this Android user is not the one in the foreground, an expired timer, a scheduled wake and a class wake take the same silent path as multi-device Handover: the notification is posted, with no sound, vibration, banner or full-screen page. The timer, wake, sync and the alarm itself carry on as before; it stays silent until the app is opened (decided when it fires).
- **`app.user-foreground-requested`** (`Topics.USER_FOREGROUND_REQUESTED`, request topic): "is this Android user the one in front?", answered by `app-foreground` (`ForegroundUserProbe`) and asked by `alarm-ringer` (timer expiry) and `task-wake` (`alertLocked`, which covers task wake, class wake and the preempt card) only when the setting is on. 1 s timeout; no answer or an error means yes, so the alarm rings.
- **The check is a live ladder, never remembered:** an Activity of this app on screen (certain yes) → `UserManager.isUserForeground` (Android 14+) → the platform's current user asked by name and compared with this process's user (Android 12/13; a hidden but long-standing call) → the user-switch broadcasts heard since this process started → unknown = yes. A "no" is never saved to disk: it would go stale if the person switched into this user while its process was not running, and would silence the user in front. Which step answered is logged (`AppForeground`: `user in front: … (via …)`).

### Notes
- If the user in front does not have the app, nobody is alerted until the person switches back: the app cannot see another user's apps, and 6.80.0 has no link between users. The info sheet says so.
- With the setting on and the user not in front, the Handover question is skipped (the answer is already silent). Sound and vibration are skipped through the existing `silent` flag; the screen wake lock behaves as for a Handover-silent alarm (unchanged).
- Not part of the settings backup (`wake_prefs` is not either): it describes this phone's users.
- On Android 12/13 the answer depends on a hidden call and on broadcasts; if a vendor blocks the call and no switch has happened since the process started, the setting does nothing (rings) rather than silencing the wrong user. Check on an Android 12 phone with two users (`DEVICE_TESTS.md`).
- Not compiled or run in the environment this was written in (no Android SDK): checked for structure only. Your Android Studio build is the first real compile.

### Fixed
- **Build → Clean Project** no longer fails with `Cannot locate tasks that match ':build-logic:clean'`: the included build's root project now applies the `base` plugin (`build-logic/build.gradle.kts`, new), which provides `clean`. Nothing else in `build-logic` changed.

---

## 6.80.0 — deadline / realtime wakes that came due while the phone was off arrive as "missed wake" notices

Includes everything in 6.79.0. No database change, `versionCode` untouched. Last of the three fixes.

### Why
AlarmManager forgets its alarms when the phone is switched off or the app is force-stopped. A class-wake transition that passed meanwhile was never announced; a wake you armed yourself did get a "missed wake" notice after boot.

### Changed
- **The scheduler remembers when it last armed the class-wake alarm** (`ClassWakeStore.armedAt`, kept up to date by `ClassWakeScheduler`; 0 when none). At boot and at the start of a process, an armed time that is already past means the alarm was
  missed (`ClassWakeRules.missedAlarmTarget`): what came due since is handled through the same path as a late alarm (`catchUpOrReplan`), and the next alarm is planned. An armed time still ahead is just planned again.
- **A wake that is long past is a notice, not an alarm** — exactly as for a scheduled wake: with the app closed and more than 2 minutes late (the existing rule, `WakeRules.isMissed`) a class wake posts the "missed wake" notice, with no sound,
  vibration, wake lock or lock-screen page. The card waits in the app and, like any wake, rings the profile when the app is opened. A window that already closed meanwhile is dropped silently, as always. This also covers an alarm that fires late.
- **A sleep wake is dated by when the wake time passed**, not by when someone noticed (`ClassWakeTiming`, task-storage): a sleeper that expired hours ago, with the phone off, would otherwise look fresh at boot and ring.
- **Answering a class wake is remembered** like a dismissal, so a catch-up cannot ask the same wake again; settling one takes its "missed wake" notice with it.

### Tests
- `ClassWakeRulesTest`: 4 more (a missed alarm target). `ClassWakeTimingTest` (new, 6): the date of a sleep wake — own time, the nearest woken group above, fallback, zero, loop.

### Notes
- Transitions that passed while the phone was off are announced one per task (the first one after the armed time), not one per missed period.
- Not compiled or run in the environment this was written in (no Android SDK): the rules and the dating ran their tests on the JVM; the coordinator, scheduler, store and repository changes were only checked for structure. Your Android Studio build is the first real compile.

---

## 6.79.0 — the wake alert respects "exclude app", as the expired timer does

Includes everything in 6.78.0. No database change, `versionCode` untouched. Second of three fixes (next: wakes missed while the phone was off).

### Why
An expired timer posts its notification without the heads-up banner while an app on the Exclude App list (a video player, the camera) is in front. The wake alert did not look at that list, so its banner
popped over those apps.

### Added
- **`Topics.EXCLUDED_APP_IN_FRONT_REQUESTED`** (kernel, `RequestTopic<Unit, Boolean>`): "is an excluded app in front right now?". `alarm-ringer` answers it with the foreground-app read and the Exclude App list it already
  uses for the timer; any failure (no usage access, a failed read) answers no. `task-wake` asks it — never imports the detector — with a one-second limit; no answer means no, so the banner shows (fail-open, as for the timer).
- **`WakeAlertPolicy`** (task-wake, pure): the banner is suppressed when another phone rings instead (Handover) OR an excluded app is in front; the full-screen page follows the Lock Screen Overlay setting, except on a phone that stays
  silent. An excluded app never affects the full-screen page, as for the timer. **Tests:** `WakeAlertPolicyTest`.

### Changed
- With the app closed, the wake alert (class wakes and alarm / timer wakes alike) is posted by that policy. Sound, vibration and the wake lock are unchanged: the profile still rings, as the timer's alarm does while its banner is off.
  `WakeNotificationContent.alert`'s `silent` parameter is now `suppressBanner`.

### Notes
- It needs the usage-access permission the Exclude App feature already asks for; without it nothing matches and the banner shows.
- A wake with the app on screen is unchanged (no notification, the card is the alert).
- Not compiled or run in the environment this was written in (no Android SDK): the policy ran its tests on the JVM; the coordinator, notification content, alarm-ringer answer and kernel topic were only checked for structure. Your Android Studio build is the first real compile.

---

## 6.78.0 — a wake whose realtime window closes is withdrawn

Includes everything in 6.77.0. No database change, `versionCode` untouched. First of three fixes (closed windows; next exclude-app for the wake alert, then wakes missed while the phone was off).

### Why
A preempt card for a realtime window that closed before it was answered stayed up, its alert kept ringing, and pressing Preempt still selected a task that was no longer realtime.

### Changed
- **The class-wake alarm also watches the close of a waiting wake's window.** For each task (or group) with a wake still waiting for an answer whose realtime window is open, the planner adds a closing
  alarm — the second the window ends, rounded to the whole second and one second past it, so a look then finds the window closed (`ClassWakePlanner.nextCloseAfter`). The one alarm is set for the earlier of the next
  transition and the next closing. A closing is not a transition: no wake is announced for it.
- **When the alarm fires, what is pending is looked at again** (`onClassTransition` always evaluates). A wake whose window is over is withdrawn: its card goes, its alert (sound, vibration, wake lock, notification) stops,
  nothing is shown. It is not dismissed for good: the next opening of the window is a new wake and asks again.
- **The alarm is planned again whenever what is waiting changes** (debounced, never from inside the coordinator's lock).
- **Preempt checks the wake is still valid when pressed** (`acceptClass`): if the task is no longer acting as its class (window closed, an alarm that fired late), nothing is selected and the card just closes.

### Not changed
- Deadline wakes need no closing alarm: a waiting task cannot spend its budget, only a running one does.
- Scheduled (alarm / timer) wakes: unchanged.

### Tests
- `ClassWakePlannerTest`: 10 more (closing alarm: watched / unwatched / not realtime / finished or asleep / window not open / earliest of several / always after the asked instant / earlier of transition and closing / none).

### Notes
- Not compiled or run in the environment this was written in (no Android SDK): the planner ran its tests on the JVM; the coordinator changes were only checked for structure. Your Android Studio build is the first real compile.

---

## 6.77.0 — switching tabs during a located preempt: restore on the old tab, locate again on the new one

Includes everything in 6.76.0. No database change, `versionCode` untouched. Last of the three builds of the group wake.

### Why
Groups open and close per tab. A preempt located on one tab left that tab's groups open and the other tab untouched; switching tabs should do on the new tab what Preempt did on the first.

### Changed
- **The main screen tells the located preempt about every tab change** (`LocateSessionDelegate.onTabChanged`, the logic and its tests came with 6.76.0):
  - to the other of **Queue / Schedule**: the old tab's groups are put back from their snapshot, then the woken task is snapshotted, opened and located again on the new tab,
    with that tab's own rule (Queue: the group's last remembered leaf, else the first; Schedule: the first leaf). A leaf that woke is the same leaf on both tabs.
  - to a tab with **no cards (Completed)**: the old tab's groups are put back, nothing is located; switching back to Queue or Schedule locates again.
  - to the tab that is already open (the saved tab restored at start-up, for example): nothing.
- **The swap.** Locating again can pick another leaf of a woken group (Queue remembers a last leaf, Schedule takes the first). Selecting is what tapping a row does, so a task already
  started is paused with its time saved and the other is selected, not started; a leaf that is already the current one is left alone. Moving between leaves of the woken group
  does not end the preempt: the return to the old task and the restore still wait for the current task to leave the group.
- **No leaf on the new tab:** the current task is kept, nothing is shown (no toast), and that tab's groups are left as they were; the next switch tries again.

### Not changed
- Everything else of 6.76.0, and the five held fixes.

### Notes
- Not compiled or run in the environment this was written in (no Android SDK): the decisions are the pure rules tested since 6.76.0; this build adds one call in `MainActivity`, checked only for structure.
  Your Android Studio build is the first real compile.

---

## 6.76.0 — a group (or a leaf in a closed group) that wakes preempts through the leaf locator

Includes everything in 6.75.0. No database change, `versionCode` untouched. Second of three builds of the group wake (cards-by-tab was 6.75.0; the tab switch is next).

### Why
A group with its own deadline / realtime class never woke (nothing planned, nothing announced), and Preempt on a woken group would have selected the group
itself, which the app never runs. A leaf inside a closed group could not be shown either. The wake logic is unchanged; the woken task is now put on screen by the locator.

### Added
- **Groups wake like tasks (class wake):** a group with its own class gets an alarm for its realtime window opening / deadline period starting, and its sleep and
  slot wakes are announced, like a leaf's. It is compared with the current task flat, by its own class and priority — the same rules as before.
- **Preempt locates.** `TaskSelectRequest.locate` (new, default false): `task-wake` sets it on a preempt, for class wakes AND scheduled (alarm / timer) wakes.
  The timer owner then runs the locator on the tab in use: it opens what the woken task needs, selects the leaf (a leaf in a closed group is selected itself), and
  the toast says which task was selected (`{task}`). Without a leaf: "can't find leaf", the groups are put back, nothing else happens. The return select ("back to the old
  task") is a plain select, as before.
- **`LocateSessionDelegate` (task-list-screen):** one located preempt at a time. It ends — groups restored from the snapshot — when the current task is no longer the
  woken task or something inside it (the card closed, or another task picked). A preempt pressed while one is running ends the first first. The session is saved
  (`locate_session`), so a restart cannot strand open groups: after startup recovery, a saved session whose task is no longer current is ended at once.
- **Tests:** `LocateSessionRulesTest` (when it ends, tabs, saved form), 6 more `LeafPickTest`, 4 more `ClassWakePlannerTest` (groups).

### Changed
- **A woken group stands for everything inside it.** `WakeCoordinator` ends the wake and goes back to the old task when the current task LEAVES the woken group — not when it
  moves to another leaf inside it (the swap the tab switch will cause). The same subtree rule ends the snapshot session, so the return and the restore always happen together.
  Before, the return was keyed on the woken task's own id, which a group is never current as, so it would never have fired.
- **No second card for the same group.** A wake whose task is the current one, or inside the current woken group, is already answered; answering a group's card also settles the
  pending wakes of tasks inside it (a group and its own leaf waking together ask once).
- The scheduled wake's "the wake task is already current" also counts the current task being inside the woken group.
- `isClassWakeCandidate` (task-storage) and the planner no longer skip groups; a sleeping group with a class of its own is worth an alarm.

### Not in this build
- **Switching tabs during a located preempt** (restore on the old tab, locate again on the new one): the next build. Until then a switch leaves the session as it is.
- The five held fixes.

### Notes
- With no leaf under a woken group, Preempt does nothing but show "can't find leaf"; the wake card is already closed, so the wake is over.
- Not compiled or run in the environment this was written in (no Android SDK): the pure rules ran their tests on the JVM; the coordinator, session delegate, timer owner and
  repository changes were only checked for structure. Your Android Studio build is the first real compile.

---

## 6.75.0 — cards only on the Queue and Schedule tabs; the lock-screen alert page has Dismiss only

Includes everything in 6.74.0. No database change, `versionCode` untouched.

### Why
The timer card, the expired-alarm card and the preempt card sat above every tab, including Completed, where there is nothing to run or preempt.
And the lock-screen alert page offered Preempt / Select, which answers a preempt without the app open; a preempt is answered on its card, in the app.

### Changed
- **Cards are drawn only on the Queue and Schedule tabs.** `TimerCardView.allowedOnThisTab` (new, default true) is set by the main screen on every tab change:
  true on Queue and Schedule, false on Completed. A hidden card is not dismissed: the controller still describes it, and it is back the moment a tab that
  may show it is selected. Sound, vibration and notifications are not affected by the tab.
- **The lock-screen alert page (`WakeAlertActivity`) has one button, Dismiss.** The Preempt / Select button is gone, so a wake is only dropped from there; the notification
  already had Dismiss only. `WakeCoordinator.AlertData` loses `primaryLabel`, which nothing draws any more.

### Not changed
- The wake itself, the card's Dismiss / Preempt buttons, the alert (sound, vibration, notification, wake lock) and everything the locator does.

### Notes
- Not compiled or run in the environment this was written in (no Android SDK); the changed files were only checked for structure. Your Android Studio build is the first real compile.

---

## 6.74.0 — the leaf locator takes any task: a leaf or a group

Includes everything in 6.73.0. No database change, `versionCode` untouched. Still nothing calls the locator (the wake wiring is a later build), so nothing changes on the phone.

### Why
In 6.73.0 the locator only knew groups. A leaf that wakes inside a closed group needs the same thing — be put on screen and selected — without a leaf search.

### Changed
- **`LeafLocator.locate(taskId)` / `locate(taskId, tab)`** (was `groupId`): the task may be a leaf or a group.
  - **A leaf:** opens every group above it and selects the leaf itself, through the place (door) its row on this tab has (its own place when it has no row).
  - **A group:** as before — opens every group above it, the group and every group below it, then selects a leaf: the Queue tab's last remembered leaf (else the first leaf under the group), the Schedule tab's first leaf under the group.
  - Only the groups the task needs are opened; no other group is touched.
  - A task that is gone, finished, asleep or hidden: "can't find leaf", nothing opened, no snapshot taken (as before for a group).
- **A task that is already current is not selected again.** Selecting pauses the running task, so selecting the one that is already current would stop a running timer for nothing; in that case only the groups are opened, and the result is still `Selected`.

### Added
- `LeafPick.groupsToOpen` (what must be open for a leaf / a group) and `LeafPick.rowIndexOfLeaf` (the row of a leaf itself, its own place preferred over a link). **Tests:** 8 more in `LeafPickTest`.

### Notes
- The snapshot, the Queue / Schedule rules and the no-leaf behaviour (restore, then the toast) are unchanged.
- Not compiled or run in the environment this was written in (no Android SDK): `LeafPick` ran its tests on the JVM; `LeafLocator` was only checked for structure. Your Android Studio build is the first real compile.

---

## 6.73.0 — leaf locator: opens a group on the tab in use and selects its leaf, snapshotting the groups first

Includes everything in 6.72.0. No database change, `versionCode` untouched. Second of two builds; nothing calls it yet (the group wake is wired in a later build), so there is nothing to see on the phone.

### Why
A group that wakes has no leaf to select, and a leaf inside a closed group is not on screen. The locator opens what is needed, selects the leaf, and
leaves a snapshot behind so the groups can be closed again afterwards.

### Added
- **`leaf-locator`** (task-list-screen, package `…tasklistscreen.leaflocator`): `LeafLocator.locate(groupId)` (the tab in use) / `locate(groupId, tab)`.
  1. Captures a screen snapshot of the tab's groups.
  2. Opens the group and every group inside it, recursively — and the groups the group sits in, since a group in a closed group is not on screen.
     No other group is touched.
  3. Finds the leaf and selects it the way tapping a row does (the running task is paused; nothing is started):
     **Queue tab** — the group's last remembered leaf (the Queue tab's own memory), or the first leaf under the group when there is none;
     **Schedule tab** — the first leaf under the group.
  4. No leaf: restores the snapshot, shows "can't find leaf", does nothing else. A leaf: the groups stay open and the snapshot id comes back in
     `LocateResult.Selected`, for whoever closes them again.
- **Only the tab in use is called.** The tab is the last one selected (saved on every change, so it is right with the screen closed). Groups open and close per tab;
  the other tab is not touched, and when the user switches tabs the next call works on that tab. On the Completed tab (no groups) it does nothing: `LocateResult.NoTab`.
- **Drift-free by construction:** "the first leaf under the group" is read from the list builder's own outline of that tab (`flatActiveTasks` / `flatScheduleOrder`,
  the lists the screen is drawn from), not worked out again. The outline only rebuilds while something observes it, so it is observed for that one read; this
  also makes it work with no screen open. The row's own placement (symlink / hardlink door) is used when selecting.
- **`LeafPick`** (pure): the first selectable leaf under a group's row, and a group's ancestors. **Tests:** `LeafPickTest` (JVM).
- `TaskViewModel.leafLocator`.

### Notes
- A group that is gone, finished or hidden: "can't find leaf", nothing opened, no snapshot taken.
- The toast goes through the screen's toast channel, so with no screen open there is nobody to show it.
- Not compiled or run in the environment this was written in (no Android SDK): `LeafPick` ran its tests on the JVM; `LeafLocator` and the view-model line were
  only checked for structure. Your Android Studio build is the first real compile.

---

## 6.72.0 — screen snapshot: remembers which groups are open and closed, and puts them back

Includes everything in 6.71.0. No database change, `versionCode` untouched. First of two builds (snapshot, then the leaf locator that uses it); nothing calls it yet, so there is nothing to see on the phone.

### Why
Something is going to open groups temporarily (the leaf locator, for a group that wakes) and must leave the screen as it found it.
Opening is not the hard part; remembering the state it started from, across a closed app, is.

### Added
- **`screen-snapshot`** (task-list-screen, package `…tasklistscreen.screensnapshot`):
  - **`ScreenSnapshot.capture(tab)`** keeps the open / closed state of every group of one tab (Queue or Schedule) — read from the same
    state the list renderer reads — and returns the snapshot's id. It captures nothing else.
  - **`ScreenSnapshot.restore(id)`** puts those groups back and forgets the snapshot. Only groups that still exist, and whose state
    differs now, are touched (one prefs write, one list rebuild); a group created since is left alone; the other tab is never touched.
  - **Last 8 different states** are kept (`SnapshotHistory`). A state that is already held — same tab, same groups in the same state —
    is discarded and the id of the one held comes back; when full, the oldest goes.
  - What is kept is saved in the app preferences (`screen_snapshot_history`), so a snapshot survives the app being closed.
- **`GroupExpandDelegate.isGroupExpanded(tab, id)` / `setGroupsExpanded(tab, states)`**: the by-tab read and the batch write the snapshot uses.
- `TaskViewModel.screenSnapshot`.
- **Tests:** `SnapshotHistoryTest`, `SnapshotCodecTest` (JVM) — the module had no JVM test setup, so `build.gradle.kts` gets the same two lines
  `task-wake` has (`src/test/kotlin`, `testImplementation(libs.junit)`).

### Notes
- The limit of 8 is over all snapshots, both tabs together.
- A snapshot restored first makes any snapshot taken after it stale; restoring a stale one would put its (older-than-now) state back.
- Not compiled or run in the environment this was written in (no Android SDK): the history and storage format ran their tests on the JVM; `ScreenSnapshot`,
  the delegate additions and the view-model line were only checked for structure. Your Android Studio build is the first real compile.

---

## 6.71.0 — Settings ▸ core ▸ rules: the wake switches, and an optional Linux rule for alarm and timer wakes

Includes everything in 6.70.0. No database change, `versionCode` untouched.

### Why
The class-wake switches (6.69.0) had preferences and no screen, and the alarm / timer wake kept a rule Linux does not use: an
equal priority may preempt. The "rules" card in Settings ▸ core was a placeholder.

### Added
- **Settings ▸ core ▸ rules** (`RulesSettingsActivity`): three switches, each the skeleton toggle-shaped card (title, state line
  "enabled" / "disabled", switch) with its description behind the info icon in the title row, which opens a bottom sheet for that card only:
  - **DL wake** (default on) and **RT wake** (default on) — whether a deadline / realtime task that wakes by itself asks to preempt.
  - **linux preemption rule** (default OFF) — for alarm and timer wakes. On: inside a class a realtime wake needs a STRICTLY higher
    priority and a deadline wake a STRICTLY earlier deadline. Off: an equal priority may preempt, as before.
- **`WakeRules.canPreemptLinux`** (task-wake, pure): class order as before; realtime strictly higher; deadline strictly earlier absolute
  deadline; fair / idle / stop keep the original rule, equal priority included. The original `canPreempt` is unchanged.
- **`WakePrefs.isLinuxWakeRuleEnabled` / `setLinuxWakeRuleEnabled` / `registerChangeListener`.**
- **Tests:** `WakeRulesLinuxTest` (JVM).

### Changed
- The **rules** card in Settings ▸ core is now tappable, with the subtitle "wake preemption: DL, RT, linux rule".
- `WakeCoordinator` decides a scheduled wake through `canPreemptScheduled` (the original rule, or the Linux rule when the switch is on)
  and, when a wake setting changes, plans the class-wake alarm again and re-checks what is pending: switching DL wake or RT wake off
  withdraws a waiting card of that class, and switching one back on while the alarm was cancelled sets it again.

### Notes
- A scheduled wake compares the classes the tasks are DECLARED as, so a wake someone armed is not dropped because a deadline budget is
  spent or a realtime window is closed. A class wake, which nobody armed, still treats such a task as fair.
- Switching the Linux rule affects the next decision; a card that is already up stays until answered.
- Not compiled or run in the environment this was written in (no Android SDK): the new rule's tests ran on the JVM; the page, layout,
  manifest and coordinator changes were only checked for structure / well-formed XML. Your Android Studio build is the first real compile.

---

## 6.70.0 — the skeleton card can keep its description behind an info icon that slides up a bottom sheet

Includes everything in 6.69.0. No database change, `versionCode` untouched. Design-system step; the Settings ▸ core ▸ rules page that uses it follows in the next build.

### Why
A settings row's description is read once and then takes room on every visit. The skeleton card could only show it as a subtitle. A
card now keeps its description off the card and shows it, on request, on a page of its own that belongs to that card alone.

### Added
- **`InfoSheet`** (design-system): a page that slides up from the bottom with a title and text — `InfoSheet.show(context, title, body)`.
  Drag handle, the card's colours and text sizes from the design tokens (light / dark and the live token scale follow), blank line =
  new paragraph. It opens fully, is as tall as its text, scrolls when the text is longer than the screen, and closes by swiping down,
  tapping the dimmed area or going back. No button, nothing to answer.
- **`SkeletonCardEntity.info`** (and `SkeletonCardView.info`, `renderSkeletonCard`): optional. When set, the title row ends with the
  universal info icon, and tapping it opens an `InfoSheet` with THIS card's title and text — one sheet per card by construction.
  Null (the default) leaves a card exactly as it was.
- **Demo:** "Skeleton — toggle-shaped with info" on Settings ▸ display ▸ render ▸ layout ▸ template, next to the existing toggle demo
  (which is unchanged).

### Changed
- `view_skeleton_card_internal.xml`: the title now sits in a row with the (hidden-by-default) info icon.
- `UI-TYPED-ENTITY-RENDERER-STATUS.md`: records the `info` slot, and that the toggle-shaped skeleton is no longer demo-only (it is
  used on a real page from the next build).

### Not changed
- `InfoIconView` and the round `InfoBubble` stay as they are; the wake prompt dialog still uses the bubble. The four catalog templates
  and the other skeleton shapes are untouched.

### Known limits
- No automated test: there is no test setup in `design-system`, and the sheet is a view. It is checked by hand on the demo page
  (`DEVICE_TESTS.md`).
- Not compiled in the environment this was written in (no Android SDK); the new files were only checked for structure and the layout
  for well-formed XML. Your Android Studio build is the first real compile.

---

## 6.69.0 — a deadline or realtime task that wakes by itself can preempt, with the app closed

Includes everything in 6.68.0. No database change, `versionCode` untouched.

### Why
Only a wake someone ARMED (the alarm / timer on a task) could raise the preempt card. A deadline or realtime task that became
runnable on its own — its sleep ran out, a semaphore slot reached it, its realtime window opened, a new deadline period began —
changed the Schedule tab's order and nothing else: the person was never asked, and with the app closed not even a sound. And a
scheduled wake that came due with the app closed only posted a silent-until-opened notice.

### Added
- **Class wake** (kernel topic `scheduler.class-task-woke`, payload `ClassWake`: task, cause, instant). `task-storage` announces
  sleep wakes (the task itself or a child of a woken group) and semaphore admissions of deadline / realtime tasks; `task-wake`
  announces realtime-window openings and deadline-period starts from its own alarm.
- **One AlarmManager entry for the whole app** (`ClassWakeScheduler`, `setAlarmClock` like the task timer), always set for the
  soonest transition (`ClassWakePlanner`) and planned again after every task change (debounced), after boot, when the app
  comes to the foreground and when the clock or time zone changes. Realtime openings are planned on their whole second.
- **Linux wakeup-preemption rules** for class wakes (`ClassWakeRules`): the class decides first (stop > deadline > realtime >
  fair > idle); inside realtime only a STRICTLY higher priority preempts (equal never does); inside deadline the EARLIER
  absolute deadline wins. A deadline task without budget, or a realtime task outside its window, acts as a fair task (Linux's
  throttling). Only tasks VISIBLE in the task list can wake — asleep, finished, queued behind a semaphore or hidden by a
  sleeping group never preempt. The current task blocks whatever does not outrank it, running or paused; a blocked wake waits
  and is looked at again when the current task changes.
- **Cold-process current task:** a process an alarm starts now asks the timer's owner (`timer.state-requested`) what is current
  instead of assuming nothing is, falling back to the running task in the database.
- **Pending class wakes and dismissals** are kept in `task-wake`'s own preferences (`class_wake_state`), so a card that was up
  returns after a restart and a dismissed wake is not asked again.
- **Settings:** `WakePrefs.isClassWakeEnabled` / `setClassWakeEnabled` per class, on by default. There is no screen for them yet.
- **Tests:** `ClassWakeRulesTest`, `ClassWakePlannerTest`, `ClassWakeCodecTest` (JVM). Device checklist in `DEVICE_TESTS.md`.

### Changed
- **The alert with the app closed** is now the whole alert, for class wakes AND scheduled (alarm / timer) wakes: a screen-on wake
  lock, a claim on `foreground-service` that keeps the process alive, the wake profile rung through `sound` / `vibration`
  (it used to ring only with the app open), an ongoing notification with a Dismiss button, and — when the existing "lock screen
  overlay" setting is on, as for the expired timer — `WakeAlertActivity` over the lock screen. A wake that is already long past
  ("missed") still only posts a notice. In Handover mode a phone that is not the one in use stays silent.
- `WakeCoordinator`: dismissing a scheduled wake now looks at waiting class wakes; `WakeNotificationContent.due` is gone (replaced
  by the alert).

### Known limits
- A class wake is announced when something transitions, not when a task is configured: making a task deadline / realtime while
  its budget or window is already open raises nothing until the next period or window.
- A card for a realtime window that closes before it is answered stays until answered; Preempt still selects the task.
- Transitions that pass while the phone is off are not announced after boot.
- The user-armed wake keeps its old preemption rule (`WakeRules.canPreempt`, equal priority may preempt); aligning it with
  Linux is left for a later build.
- Not compiled or run in the environment this was written in (no Android SDK): the rules, planner and codec were compiled and their
  tests run on the JVM; the Android parts (coordinator, receivers, activity, manifests) were only checked for structure.

---

## 6.68.0 — the phone-call switch and the bubble ask the timer over the event bus; the timer has one owner that lives for the whole process

Includes everything in 6.67.0. No database change, `versionCode` untouched.

### Why
A task started by the call switch could expire with nobody counting: the sound rang and the card had no Stop button. The call
service switched tasks by writing the database itself and scheduling the alarm itself, behind the back of the timer (the view
model), which owns the countdown, the card and the expiry. Two writers, drifting apart. The rule now: a capability does its one
job and ASKS the capability that owns the rest, over the bus. `call-autoswitch` detects calls and asks; it never touches tasks,
the database, run time or alarms.

### Added
- **Timer requests** (kernel topics): `timer.start-requested`, `timer.pause-requested` (what the Start / Pause buttons do) and
  `timer.state-requested` (a question: what is current, is its timer running — answered from memory). `scheduler.task-select-requested`
  now also names a task by **INT slot** or asks for **none**, and `{task}` in its message becomes the task's name.
  `scheduler.current-task-changed` carries the task's INT slot.
- **`TimerOwnerHost`** (task-list-screen): the timer's one owner, kept for the whole process and answering those requests with
  **or without a screen**. The answers are registered when the process starts; the owner (the view model) is built the first time a
  request or a screen needs it. Requests wait (up to 3 s, under the bus's 5 s hang limit) for start-up recovery, so they act on the
  recovered state. It publishes `timer.running-changed` for the whole process (the screen used to, so it went quiet with no screen).
  `MainActivity` now attaches to it instead of creating its own view model.
- **`CallSwitchFlow`** (call-autoswitch, pure): the call switch as requests — start: state, select INT slot, check it took, start;
  end: pause, select what the call interrupted (or none), start it only if it was running. **`CallSwitchHandler`** is Android's side;
  **`PrefsCallReturnStore`** keeps what the call interrupted in call-autoswitch's own preferences; **`CallSwitchRules`** are its yes/no decisions.
- **Tests:** 27 JVM tests run on the real event bus (`CallSwitchFlowTest`, `CallSwitchRulesTest`); `TimerOwnerRequestsTest` (device) drives the real owner
  through the bus, including the requests of a whole call.

### Changed
- **The call switch** no longer needs the app open **or Quick Switch**: the receiver holds the broadcast open (`goAsync`, bounded to 8 s) while
  the requests are made. Quick Switch now only gates the hover bubble (its text says so).
- **The bubble tap** is the same decision table, now as requests, and finds the call task by its **INT slot**. (It used to look up a stored task
  id that nothing ever stored, so on a fresh install a tap only buzzed.) The bubble's dot colour follows `timer.running-changed` and
  `scheduler.current-task-changed`, and is read from the owner when the bubble appears.
- `call-autoswitch` no longer depends on `task-storage` or `run-history`.

### Removed
- `CallSwitchService`, `CallServiceClaims` and its foreground-service claim ("Handling call…" notification), `CallSwitchDelegate` and its
  Path A / Path B guesswork, `BubbleTapDelegate`, `TaskViewModel.syncFromDb()` (it reconciled the screen with writes the service made behind
  its back; with one writer it could only race), and the screen's own publishing of `timer.running-changed`.
  The four Kotlin files are shipped as empty stubs so a zip of changed files cannot leave an old class behind.
  `scripts/apply-6.68.0-deletions.sh` removes them after extracting the zip — and also the leftovers of v6.66.4 (`bg_link_badge.xml`
  in links-screen) and v6.67.0 (`bubble-overlay-service.kt`), which had no script.

### Fixed
- **A task started or resumed by a call switch expires with the Stop card and sound together**: the owner counts it like any other timer.
- A call now switches the task with Quick Switch off, and with the app closed.
- A bubble tap now does something on a fresh install.

### Needs checking on the phone
- A call with the app **closed** (force-stop it, then call): the process starts, the owner recovers, the switch happens, the task expires with a Stop card.
- The countdown's foreground notification is requested after the start; on Android 12 it may be refused from the background. The phone's alarm timer
  still rings at expiry — confirm the Stop card appears when you open the app.
- The owner now lives as long as the process (it already did while a timer ran); memory use is the view model's, held a little longer.

### Verified / not verified
**Android code not compiled, not run.** Run here: all 27 JVM tests pass (the real event bus and kernel, a stand-in owner); every edited Kotlin file has
no syntax or redeclaration errors; the kernel and the pure call-switch files compile with zero errors.

## 6.67.0 — the hover bubble is drawn by an accessibility service (quick-control's float-bubble approach)

Includes everything in 6.66.10. No database change, `versionCode` untouched. **How the bubble is created and interacts with Android changes; how it
looks and what a tap or drag does does not.**

### Unchanged
- **Look:** the same `overlay_bubble` layout and `bubble_background`, green `#4CAF50` / blue `#1565C0` dot, tinted from the same timer-state event.
- **Behaviour:** a tap pauses / resumes / switches to the call task with the same decision table, haptic and run-time credit (the code moved,
  unchanged, to `BubbleTapHandler`); **Draggable** still drags; **Fixed** is still a tap. The app-list rule ("only these apps", hidden while this
  app is in front) and the "needs Quick Switch" rule are unchanged.

### Changed
- **Window:** `TYPE_ACCESSIBILITY_OVERLAY` from the new `BubbleAccessibilityService`, not-focusable and not-touch-modal, positioned in screen
  coordinates. Every add / remove / update of the window is guarded, so a refused window cannot crash the service.
- **Permissions for the bubble:** one — the Accessibility service switched on in Android settings. It no longer needs "draw over other apps" or
  usage access (the manifest keeps both: the alarm feature still uses them). Auto Switch ▸ Hover Bubble shows one badge and, on enabling, a
  plain-language disclosure before opening Accessibility settings.
- **Foreground app:** from window events (active application window), debounced 200 ms — not a 1 s usage-stats poll. This also fixes the
  "hidden while this app is in front" check in the **debug** build (it compared against the release package name).
- **Keyboard:** the bubble hides while the keyboard is showing.
- **No more "call bubble active" notification:** an enabled accessibility service needs no foreground-service claim, so the bubble no longer
  holds one (the call-switch claim and its notification are unchanged).
- **Position:** stored as the bubble's centre as a **fraction of the screen, per orientation** (clamped on screen), not raw pixels. Rotating
  moves the bubble to that orientation's spot; an orientation never set uses the right edge, vertically centred (it was the top left). A position
  saved by an older version is converted once into the current orientation.
- **Fixed position is calibrated:** Auto Switch ▸ *Set portrait* / *Set landscape* open a translucent screen (tap, then Save — one stray tap never
  commits). Draggable saves where it was dropped, as a fraction for the current orientation.
- **Settings apply live** while the bubble is showing (position, Fixed ↔ Draggable, app list, on / off).
- **When the app in front cannot be determined:** an empty app list still shows the bubble (before, it hid it); a non-empty list hides it.
- Info-box legend in Auto Switch said "Amber"; the dot is blue — corrected.

### Removed
- `BubbleOverlayService`, its foreground-service claim (`OWNER_BUBBLE`, `requestBubble`) and the usage-stats foreground code. The file
  `bubble-overlay-service.kt` is shipped as an empty stub so a zip of changed files cannot leave the old service behind;
  `scripts/apply-6.68.0-deletions.sh` removes it.

### Added
- `BubbleAccessibilityService` (+ `res/xml/bubble_accessibility_config.xml`: window events and the window list only; no gestures, no accessibility
  button), `BubbleWindowController`, `BubbleTapHandler`, `BubbleCalibrationActivity`, and the pure `BubblePosition` / `BubbleVisibility` /
  `BubbleCallState` / `BubbleScreen`.
- `OverlayCommandHandler` now records whether a call is in progress (`BubbleCallState`) instead of starting a service; it is built when the
  process starts, so a call-started event cannot be missed if the accessibility service connects a moment later.
- 22 JVM unit tests (`BubblePositionTest`, `BubbleVisibilityTest`).

### Needs your attention
- **Play policy:** an accessibility service needs the in-app disclosure (added) and a matching declaration in Play Console. The service asks only
  for window events and the window list (`canRetrieveWindowContent` is required by the platform for the window list); it never dispatches gestures.
- If the bubble sits a few pixels off its calibrated spot on a phone with a camera cut-out, say so: the window uses `FLAG_LAYOUT_IN_SCREEN` and
  `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` so the numbers match the calibration tap, but that is device-dependent.

### Verified / not verified
**Android code not compiled, not run** (no Android SDK / Kotlin Android here). **Run here:** the two unit-test files compile and all 22 tests pass on
the JVM (against a JUnit stand-in, since JUnit itself is not reachable here); the other new / edited Kotlin has no syntax errors. Phone checks: see
`docs/manual/DEVICE_TESTS.md` ▸ Hover bubble — enable the service, calibrate both orientations, take a call over another app, rotate, open the
keyboard, switch Fixed ↔ Draggable mid-call, and take a call right after force-stopping the app (the service reconnects and the bubble still appears).

## 6.66.10 — the call switch follows on screen; the Edit screen's interrupt assignment sticks

Includes everything in 6.66.9. No database change, `versionCode` untouched. Bug fixes (four causes behind two reports).

### Fixed
- **The open screen never reacted to a call (Quick Switch on: the notification switched but the screen did not until reopened; Quick Switch off:
  nothing switched at all).** `MainActivity.onStop()` removes every subscription under `task-list-screen`, but the call-state subscription
  was made once in `onCreate()` (`ObserverDelegate.setupObservers`) and never again, so after the screen had stopped even once (Settings, another
  app, the lock screen) every call event went unheard. It is now `subscribeCallEvents()`, called from `onStart()` every time.
- **The call handler used stale data.** `CallSwitchDelegate` read the call task from `vm.interruptTask` / `interruptTaskB` — snapshots taken at
  start-up or when *that* view model assigned the task — so an interrupt assigned on the Edit screen (a different view model) read as "not
  assigned", and the snapshot's `isRunning` was never current, so "did the background service already switch?" always answered no (the screen
  would then switch a second time and credit run time twice). Both events now read the database: the call task by slot (the same lookup
  `CallSwitchService` uses), and the task to restore by id.
- **Assigning an interrupt on the Edit screen did not stick (fresh install).** Two causes: (1) the assignment ran in the Edit screen's
  `viewModelScope`, which `finish()` cancels right after Save — now it runs in its own scope (`InterruptDelegate.persistScope`; same remedy as
  `changeIdentityKind`); (2) the screen's full-row save carried a stale `isInterrupt = false` and could land after the assignment and undo it
  (a new task was also inserted without its flag, while the assignment ran against a row that was not there yet). The saved row now carries the
  toggle's state.
- **The main screen did not learn of an interrupt assigned elsewhere** (it only read INT-A / INT-B at start-up). `task.saved` now also re-reads both
  from the database.

### Changed (tests)
- `InterruptReturnMemoryTest.setUp` waits briefly after seeding, for the new INT re-read above.

### Verified / not verified
**Not built, not run.** Phone checks, on a fresh debug install: (1) Edit a task, switch on "Assign as interrupt", Save, reopen it — still on, INT button
shows a task; (2) Quick Switch **off**, a task running, app open, call → switches to the INT task, and back when the call ends; (3) Quick Switch **on**,
app open, call → the screen switches too; (4) open Settings and come back, then call again (the case that used to fail); (5) app in the background,
Quick Switch on → reopening shows the INT task running. Run time is credited once per switch.

## 6.66.9 — the install-time permission grant applies to device-test runs only

Includes everything in 6.66.8. No database change, `versionCode` untouched. **No change to the app itself.**

### Changed
- **`installOptions("-g")` is now applied only when the Gradle run contains a connected test task** (`runningDeviceTests` in
  `app/build.gradle.kts`: a requested task name containing `AndroidTest`). Before, it applied to every Gradle install of `:app`
  (`installDebug` and `installRelease` too). Install flags cannot grant a single permission, so a device-test run still grants all of the
  debug app's declared permissions; everything else installs as before.
- **`docs/manual/DEVICE_TESTS.md` cut down to what is needed:** how to run each suite, the `realCall` = `true` value (Android Studio and
  Gradle), the two prompts, and three notes.

### Verified / not verified
**Not built, not run.** It relies on the test run being started through Gradle with a task name like `:app:connectedDebugAndroidTest`
(your runs are). If a test run ever installs through Android Studio's own installer instead, `-g` does not apply and the test falls back
to its own `pm grant`.

## 6.66.8 — a how-to page for the device tests

Includes everything in 6.66.7. No database change, `versionCode` untouched. **Documentation only.**

### Added
- **`docs/manual/DEVICE_TESTS.md`**: what the two device-test suites check, how to run them (Android Studio and Gradle), how to turn on the
  real-call test (`realCall=true` under *Instrumentation extra params*, optional `callTestWaitSeconds`), why the Phone permission is granted
  at install (`-g`), what is not covered, and a short troubleshooting table. Until now this lived only in the test file's header and in the
  6.66.5 / 6.66.6 entries below.

## 6.66.7 — the call bubble service no longer crashes the app when it starts

Includes everything in 6.66.6. No database change, `versionCode` untouched. Bug fix.

### Fixed
- **The app crashed whenever `BubbleOverlayService` was created** — found by `RealCallSwitchTest` the moment a real call ended:
  `UninitializedPropertyAccessException: lateinit property bus has not been initialized` at `bubble-overlay-service.kt` `onCreate`.
  The service is `@AndroidEntryPoint`, so Hilt injects `bus` / `clock` / `repository` inside `super.onCreate()`, but `onCreate()` used `bus`
  (`timerState.trackedOn(bus, …)`) on its first line and called `super.onCreate()` after it. `super.onCreate()` is now first.
  The service is created in two cases, both affected: a call starts with the bubble enabled (the foreground-service claim starts it), and a
  call ends (`overlay-command-handler` sends it a stop request, which creates it if it is not running).
- Every other `@AndroidEntryPoint` class's `onCreate` was checked: they already call `super.onCreate()` first.

### Not changed (noted)
At call end with the bubble disabled, `overlay-command-handler` still creates the service only to tell it to stop (it stops itself at once).
Harmless now; skipping the start when it isn't running would be a small tidy-up but changes behaviour in a start/end race, so it is left alone.

### Verified / not verified
**Not compiled, not run.** Re-run `RealCallSwitchTest`: it should now get past the hang-up and finish the second phase.

## 6.66.6 — test installs grant the Phone permission; the real-call test says why a grant failed

Includes everything in 6.66.5. No database change, `versionCode` untouched. **No behaviour change** to the app.

### Fixed
- **`RealCallSwitchTest` stopped with "READ_PHONE_STATE is not granted".** Every test run reinstalls the debug app, which wipes its runtime
  permissions, and on the test phone the test's own `pm grant` was refused. `app/build.gradle.kts` now has
  `installation { installOptions("-g") }`, so Gradle grants every permission the manifest declares at install time.
- When the test's own `pm grant` still fails, the failure message now includes the command's output (the reason), instead of only
  saying the permission is missing.

### Verified / not verified
**Not compiled, not run.** The `installation { installOptions(...) }` DSL is as documented for AGP 8.x; if the sync rejects it,
the fallback is granting the Phone permission by hand in Settings after the install (the test waits for the call).

## 6.66.5 — a real-call test for the call auto-switch

Includes everything in 6.66.4. No database change, `versionCode` untouched. **No behaviour change** — one test file, no build change.

### Added
- **`RealCallSwitchTest`** (`app/src/androidTest/.../call/real-call-switch-test.kt`). Semi-automatic: it seeds task-a (running) and an INT-A
  task, sets the call settings, then waits for a person to phone the device. The real system broadcast reaches the real `CallStateReceiver`
  → `CallSwitchService`; nothing is faked. It then asserts, from the database, that INT-A is running and task-a paused while the call is on,
  and — after the person hangs up — that task-a is running again and INT-A paused. On a timeout it reports whether the receiver ever saw the
  call (last call state) or saw it and did not switch.
- Runs in the **debug** app (`com.eevdf.scheduler.debug`), so it never touches the release app's data; it deletes its tasks and restores the
  call settings and the previous INT-A afterwards. It grants itself READ_PHONE_STATE with `pm grant`.
- **Off by default** (it blocks until a human calls): pass the instrumentation argument `realCall=true`. Optional `callTestWaitSeconds`
  (default 120). Prompts go to Logcat (tag `CALL_TEST`) and to a toast.

### Not covered
A call arriving while the app process is dead (the test lives in the app's process, so it is alive). The Quick-Switch-OFF path (the
Activity-driven one) and the call bubble are not exercised — Quick Switch is forced on and the bubble off.

### Verified / not verified
**Not compiled, not run.** Likely first-run snags: READ_PHONE_STATE not granted (the test says so), or a phone-maker background restriction
on the debug app stopping the broadcast (the failure message tells that apart from a service problem).

## 6.66.4 — the link-badge drawable moves into the module that uses it

Includes everything in 6.66.3. No database change, `versionCode` untouched. **No behaviour change.**

### Fixed
- **`:task-list-screen:connectedDebugAndroidTest` failed to build** with `AAPT: error: resource drawable/bg_link_badge not found`.
  `task-list-screen`'s `item_task.xml` used `@drawable/bg_link_badge`, but the file lived in `links-screen`, which `task-list-screen` does not
  depend on. The app build never noticed (it packs every module together); a module's own test APK packs only its declared dependencies.
  The drawable is now in `task-list-screen/src/main/res/drawable`, next to `bg_dl_badge` and `bg_rt_badge`. It is a plain square shape and
  nothing else referenced it.

### Left over
`capabilities/links-screen/src/main/res/drawable/bg_link_badge.xml` is now dead there (the resource exists twice, harmlessly). A zip cannot
delete a file; `scripts/apply-6.68.0-deletions.sh` removes it.

## 6.66.3 — device tests for the INT-A / INT-B return-to memory

Includes everything in 6.66.2. No database change, `versionCode` untouched. **No behaviour change** — tests and test build config only.

### Added
- **`InterruptReturnMemoryTest`** (`task-list-screen/src/androidTest`). Builds the real `TaskViewModel` on an in-memory Room database and
  drives `InterruptDelegate` through its real entry points (`jumpToInterruptA/B`, `toggleInterruptSlot`, `assignInterruptTask`), so every
  save / clear / lookup goes through the real repository. Eight tests: the reported repro (task-a → INT-A → INT-B → INT-B twice, card stays
  open, nothing copied or cleared); return + consume; a sleeping remembered task (card stays, memory kept, toast, works again when awake);
  a completed one (memory kept); a deleted one (memory cleared, "no saved task"); a tap on an empty card (memory untouched); a tap after an
  expiry (expired task remembered); and a "reboot" (new ViewModel on the same database still returns).
- Not covered: a task *waiting* for a group-semaphore slot (needs a semaphore group set up) — it takes the same not-in-the-visible-pool
  path as sleeping, which is covered.

### Changed
- `task-list-screen/build.gradle.kts`: `testInstrumentationRunner` (AndroidJUnitRunner), the `androidTest` source set, and the
  `androidTestImplementation` dependencies the test needs (JUnit, AndroidX test core / runner / ext-junit, Room runtime + ktx — Room is
  `implementation` in `task-storage`, so it is not transitive). No new coordinates; all already in the version catalog.

### Run
`./gradlew :capabilities:task-list-screen:connectedDebugAndroidTest` with a device or emulator connected, or the green arrow next to
`InterruptReturnMemoryTest` in Android Studio. It runs inside the test APK, so it never touches the installed app's data.

### Verified / not verified
**Not compiled, not run** (no Android SDK / Kotlin compiler here). Likely first-run snags: a wrong constructor argument name for
`TaskViewModel` or `TaskRepository` if they changed, and the 5 s `waitUntil` timeout on a very slow emulator.

## 6.66.2 — INT-A / INT-B keep their own return-to; an INT tap never closes the card

Includes everything in 6.66.1. No database change, `versionCode` untouched. Bug fix.

### Fixed
- **Tapping INT-B twice after switching from INT-A closed the card.** Repro: task-a on the card → tap INT-A → switch to INT-B → tap INT-B →
  tap INT-B again. Cause: the jump from INT-A to INT-B tried to remember "the card's task" for B, but that was an interrupt task, and
  saving an interrupt task **cleared** B's memory. The second tap then found nothing to return to and emptied the card.
- **The memory is forgotten after a task expires.** Tapping INT on the emptied card after an expiry saved "nothing", which cleared the
  memory the same way.

### Changed (behaviour)
- **Each slot owns its own memory.** INT-A remembers what was on the card when INT-A was last used; INT-B likewise. Switching A ↔ B
  neither copies nor clears anything.
- **Saving nothing (or an interrupt task) no longer clears.** It leaves the existing memory alone. The memory is removed only when a
  successful INT-back consumes it, when the remembered task is deleted, or (as before) when it has since become an interrupt task.
- **An empty card because the task just expired** now remembers the expired task (read before `pauseTimer()`, which would otherwise
  re-seat and clear it), but only while the expiry alarm is still up.
- **INT-back never closes the card.** If nothing is remembered: the card stays on the INT task and a toast says
  "INT-x has no saved task to return to". If the remembered task is not visible (completed, sleeping or waiting): the card stays, the
  memory is **kept**, and a toast says "INT-x's saved task "…" is completed/sleeping/waiting — nothing to return to". Visibility is
  re-checked on every tap, so a task that wakes up is returnable again.
- **Completing a task no longer clears the memory** (`markCompleted`). Delete still does (`forceDelete`).

### Files
`interrupt-delegate.kt` (task-list-screen), `task-repository.kt` (task-storage, one line), `app/build.gradle.kts` (versionName).

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here) and no new tests: `task-list-screen` has no test setup. Phone checks:
the repro above; INT-A with task-a, put task-a to sleep, tap INT-A twice (toast, memory kept), wake it, tap again (returns); delete the
remembered task (toast "no saved task"); expire task-a, then tap INT-A. Also check that tapping INT while the expiry alarm is ringing
shows the INT task (not the expired one) — `pauseTimer()` re-seats the expired task asynchronously; that path is unchanged.

## 6.66.1 — foreground-service no longer imports notification

Includes everything in 6.66.0. No database change, `versionCode` untouched. **No behaviour change** — a structural change only.

### Changed
- **`foreground-service` imports no other capability.** It used to call `NotificationContentBuilder.build` (the `notification` capability) to get
  the finished `Notification` that Android requires `startForeground()` to receive. It now declares an interface,
  `ForegroundNotificationFactory`, and asks that. The composition layer (`provideForegroundServiceController`) is the one place that
  connects the two capabilities: it answers the interface with `NotificationContentBuilder.build`. The Gradle dependency of
  `foreground-service` on `notification` is removed.
- Why a call and not a bus message: a `Notification` is an Android object and the kernel has no Android types; Android also requires the
  service itself to hand it over, in-process. Everything else about notifications still goes over the bus.
- If the factory is somehow missing when the service needs it, the claim is refused (`foreground-service.refused`) instead of crashing.

### Not changed
`alarm-ringer` and `task-list-screen` still import `NotificationHelper` (an elapsed-time formatter) from `notification`; that is a
separate, older dependency and is untouched.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). Same phone checks as 6.66.0 — a countdown, an expiry and a call still show
`foreground-service.start-requested` / `started`; the notification text and behaviour are identical.

## 6.66.0 — The "Timer expired" notification goes over the event bus

Includes everything in 6.65.0. No database change, `versionCode` untouched. **Step 3 of 3.** After this, no capability other than
`notification` and `foreground-service` calls the platform notification API.

### Changed
- **`AlarmForegroundService` is no longer a foreground service and posts, builds and promotes nothing.** It is the alarm *worker*: it holds
  the ringing alarm's long wake lock, announces the alarm (`alarm.ringing`, the ALARM_ALERT broadcast, the full-screen fallback check) and
  ends it. It is declared as a plain service in the manifest.
- **The "Timer expired" notification is a claim on `foreground-service`** (owner `alarm-expired`), requested over the bus by the new
  `AlarmExpiry`: `foreground-service.start-requested` (with the full notification content: title, task name, Stop button, full-screen
  target, silent flag), then `foreground-service.started`, with `launched: AlarmForegroundService/...` — the worker is started inside the
  claim. Tapping Stop or stopping from the alarm screen releases it (`foreground-service.stopped`, `notification.cancel-requested` 3001).
  **This notification is persistent**: ongoing, until Stop.
- **Both ways an alarm expires use the same path.** `TimerAlarmReceiver` (AlarmManager, works from a dead process) is now a Hilt receiver:
  it checks the ghost-alarm guard and, holding the broadcast open with `goAsync`, hands over to `AlarmExpiry`. The app's own
  `alarm.timer-expire-requested` does the same. `AlarmExpiry` makes the ring decision that used to be made inside the service, **unchanged**
  (app on screen, Exclude App, another phone rings instead — asked over the bus with the same 1 s limit —, lock-screen overlay setting),
  then makes the claim. Only the first expiry rings; the "already ringing" guard moved out of the service (`AlarmRingHandoff`) so both
  entry points share it.
- **Wake lock.** There is now a short hop between the alarm firing and the worker starting, so the screen-on wake lock is taken first
  thing in `AlarmExpiry` (15 s, self-releasing) and replaced by the worker's 1 h lock when it takes over (`AlarmWakeLock`). The lock
  flags are the ones the service used.
- When the expired alarm replaces the countdown, the countdown claim is released and the expired claim made in the same step, so the
  expired notification becomes the service's own at once.
- Behaviour unchanged: ids 3000 / 3001, channels, texts, Stop button, full-screen intent, silent/banner rules, delivery log, `alarm.ringing`
  with the `silent` flag, the ALARM_ALERT / ALARM_DONE broadcasts, pause-while-ringing still ends the alarm.
- If Android refuses the claim (`foreground-service.refused`), the "already ringing" guard and the wake lock are released so a later expiry
  can still ring, and a line is logged.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). **Check the alarm on the phone before trusting it** — it is the path
that must work with the phone asleep and the app closed: (1) start a short timer, close the app, lock the phone, let it expire — the
screen wakes, the alarm rings, the notification and full-screen screen appear, Stop works from both; (2) same with the app open and on
screen (banner suppressed, as before); (3) pause and restart timers around expiry; (4) with Handover sync, the silent phone shows no sound.
In the event log you should see, for an expiry: `foreground-service.start-requested` (owner `alarm-expired`),
`foreground-service.started` (with `launched`), `alarm.ringing`, and on Stop `alarm.stopped` and `foreground-service.stopped`.

## 6.65.0 — The call-switch and bubble notifications go over the event bus

Includes everything in 6.64.0. No database change, `versionCode` untouched. **Step 2 of 3.**

### Changed
- **`CallSwitchService` and `BubbleOverlayService` are no longer foreground services and build no notification.** Whoever wants one to run
  (the call receiver, the overlay handler, and the call-switch service when it starts the bubble) sends a claim on `foreground-service`
  over the bus, with the notification as plain data (`CallServiceClaims`). The process becomes foreground first, then `foreground-service`
  starts the worker service inside it — so Android's background-start rules never apply to the worker. The worker releases its claim when
  it is destroyed, which takes the notification down.
- **In the event log:** `foreground-service.start-requested` (owner `call-switch` or `call-bubble`, including which service it will
  start), then `foreground-service.started` (notification id, title, text and `launched: CallSwitchService/...`), and
  `foreground-service.stopped` when the worker ends. Ending the bubble from the call-switch service now goes over the bus too
  (`overlay.call-ended-requested`) instead of a direct `startService`.
- **Persistence:** the call-switch notification ("Handling call…", lowest importance, silent) is shown only while the service runs, a
  few seconds at call start and at call end. The bubble notification is ongoing for as long as the call bubble is active.
  Channel ids, names, notification ids 9003 / 9002, wording and importance are unchanged.
- **A claim can now carry a worker service to start** (`ServiceLaunch` on `ForegroundServiceRequest`); launches run once each, in the
  order requested, right after the claim is showing. Every request is now announced with `foreground-service.started`, not only the
  first for an owner, so repeated updates are visible in the log.
- `BubbleOverlayService` returns `START_NOT_STICKY` (was `START_STICKY`): after a process kill nothing keeps it alive and the call
  state it needs is gone; the next call starts it again. The two services no longer declare a foreground-service type in the manifest.

### Not changed (still posts directly)
The expired alarm's own `startForeground()` (`AlarmForegroundService`) — step 3.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). Check on the phone: with Quick Switch on, receive a call with the app
closed — the task switches as before, the "Handling call…" notification flashes, and the event log shows the claim, `started` with
`launched`, and `stopped`; with the bubble on, the bubble appears and its notification stays until the call ends. The registry tests
(`ForegroundServiceRegistryTest`) were updated for the new announce/launch rules.

## 6.64.0 — Scheduled-wake notices go over the event bus

Includes everything in 6.63.0. No database change, `versionCode` untouched. **Step 1 of 3** in removing every direct use of the platform
notification API outside the `notification` / `foreground-service` capabilities (next: the call services, then the expired alarm).

### Changed
- **The "wake due / missed / skipped" notice is requested over the bus.** `WakeCoordinator` sends plain-data content
  (`WakeNotificationContent`) as `notification.post-requested` and takes it down with `notification.cancel-requested`; both show in the
  event log with `task-wake` as the publisher, and `notification.posted` follows when it is really shown. **It is not a persistent
  notification:** it goes away when tapped and when the wake is cleared.
- Channel `task_wake` ("Scheduled wake", with its description), the notification id (the task id's hash), wording, alarm category,
  high importance and the channel's default sound are unchanged.
- `NotificationContent` gains `autoCancel`, `alarmCategory`, `publicOnLockScreen`, `channelDescription` and `channelAudible` (replacing
  `alarmStyle`, which meant category + lock-screen visibility together; the expired alarm sets both, so it is unchanged).
  `NotificationIconKind` gains `ALARM`.

### Removed
- `WakeNotifier`. `scripts/apply-6.64.0-deletions.sh` removes the file.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). Check on the phone: set a wake, close the app and let it come due — the
notice appears (with the same sound as before), tapping it opens the app and the preempt card; the event log shows
`notification.post-requested` from `task-wake`, then `notification.posted`; clearing the wake shows `notification.cancel-requested`.

## 6.63.0 — The timer notification goes over the event bus; no more "Starting…"

Includes everything in 6.62.1. No database change, `versionCode` untouched. **Stage 2** — fixes the notification that sometimes
showed "Starting…" instead of the task name and countdown.

### Fixed
- **"Starting…" instead of the task name and countdown.** `AlarmForegroundService` posted a "Starting…" placeholder in `onCreate()` with
  `startForeground()`, then posted the real notification a moment later by a *different* route (`NotificationManager.notify`). Android
  delivers the first through the system and the second straight from the app, so on some starts the placeholder arrived last, replaced
  the real notification, and stayed until the next update. On Android 13 and below the same placeholder also stayed next to the expired
  alarm. **There is no placeholder now**, and the countdown no longer has two routes to the screen.

### Changed
- **The countdown and delay notifications are claims on `foreground-service`** (owner `alarm-timer`), sent over the bus by
  `AlarmCommandHandler` with plain-data content (`AlarmNotificationContent`). Start/resume sends the claim, a delay turning into a
  countdown re-sends it (the notification updates in place), pause and expiry release it. **In the event log you will see
  `foreground-service.start-requested` (with the full notification content), then `foreground-service.started` (id, title, text) when it
  is really showing, `foreground-service.stopped` on pause/expiry, and `notification.cancel-requested` for the notification id.**
  `foreground-service.refused` appears if Android will not run it.
- **`AlarmForegroundService` builds and posts nothing itself.** The expired alarm is described as plain data and built by the
  notification capability's builder; the service only makes the one `startForeground()` call Android requires of it. It stops with
  `stopSelf(startId)`; a plain command (stop, pause) never creates an instance, so it can never owe Android a `startForeground()`.
  Channels, icons and tap actions come from `NotificationContentBuilder`. Channel ids and names, notification ids 3000 / 3001, text,
  Stop button, full-screen intent, silent / banner rules and the ring decision are unchanged.
- Kernel: `NotificationContent` can carry a chronometer, silent flag, alarm style, one broadcast action and a full-screen target;
  `foreground-service.started` now carries id, title and text (`ForegroundServiceStarted`).
- Tapping a notification built by `notification` opens the main screen with `SINGLE_TOP` (the alarm's behaviour); the sync notification,
  which used the package launch intent, now does the same.

### Not changed (still posts directly)
`CallSwitchService`, `BubbleOverlayService` and `WakeNotifier` — and the expired alarm's own `startForeground()` call, which stays in
`AlarmForegroundService` because that service must start itself from a dead process (AlarmManager → `TimerAlarmReceiver`). Those do not
appear as notification events in the log yet.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). Check on the phone: start a timer — the event log shows
`foreground-service.start-requested` and `foreground-service.started` for it, and the notification shows the task name and countdown
every time; start/stop/restart timers quickly, switch tasks, and let one expire (the expired alarm, Stop button and full-screen screen
behave as before; the countdown notification is gone).

## 6.62.1 — Fix: foreground-service did not compile

Includes everything in 6.62.0. No database change, `versionCode` untouched.

### Fixed
- `ForegroundServiceController` (public) implemented the module-internal `ForegroundServiceHub.Listener`, which Kotlin rejects
  ("Function 'public' exposes its 'internal' parameter type 'Snapshot'"). The listener is now a private object inside the controller.
- The controller registers its listener and bus subscriptions in an `init` block placed after the properties it uses, so none of them can
  be registered before it exists.
- `ForegroundServiceRegistry` uses labelled `return@synchronized` instead of bare `return` inside its expression-bodied functions.

### Verified / not verified
**Not built** (no Android SDK / Kotlin compiler here); this fixes the one compile error reported from Android Studio and the same class of
problem found by reading the module again. Other errors, if any, will only show on the next build.

## 6.62.0 — Shared foreground-service capability; notifications can be requested over the bus

Includes everything in 6.61.1. No database change, `versionCode` untouched. **Stage 1 of 2** — the timer's "Starting…" notification is
fixed in stage 2 (the alarm service is not touched here).

### Added
- **`foreground-service` capability** — owns the app's one Android foreground service and every `startForeground` / `stopForeground` call.
  A feature sends a claim (`foreground-service.start-requested`: owner, type, plain-data notification content) and hears back `started`,
  `refused` or `stopped`. The service runs while any claim is held; sending the same owner again updates its notification.
  There is **no placeholder notification**: every `startForeground` carries real content, and it stops with `stopSelf(startId)` so a
  release followed straight by a new claim (pause-then-start) cannot destroy the new one.
- **`notification.post-requested` / `notification.posted`** — a feature asks `notification` to show or update a notification with plain
  data (`NotificationContent`); `notification` builds the channel, icon and tap action and posts it. `NotificationContentBuilder` is the
  one place that builds a notification; `NotificationPostHandler` is the bus handler.
- Kernel: `NotificationContent`, `ForegroundServiceRequest` and their enums; five `foreground-service.*` topics and two `notification.*` topics.
- Unit tests for the claim rules (`ForegroundServiceRegistryTest`).

### Changed
- **The background sync link is now a claim on `foreground-service`** instead of its own `SyncLinkService`. Notification id, channel id,
  text and tap behaviour are unchanged; "could not start" now arrives as `foreground-service.refused`.
- `NotificationChannelManager.ensureChannel` takes `showBadge` (default false, as before).

### Removed
- `SyncLinkService` (and its manifest entry). `scripts/apply-6.62.0-deletions.sh` removes the file.

### Behaviour change
The shared service is not sticky: if Android kills the process, the sync link is not restarted by the system; it comes back when the app
next opens (the coordinator asks again). The old service was sticky, but its in-memory peer name did not survive a kill either.

### Not changed (stage 2 / later)
`AlarmForegroundService`, `CallSwitchService`, `BubbleOverlayService` and `WakeNotifier` still post directly; the old
`BannerNotificationBuilder` / `FullScreenNotificationBuilder` are still unused and in place.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). Check on the phone: turn on "Keep syncing when the app is closed" and
confirm the "Syncing with …" notification appears, stays when the app is closed, and goes when the setting is turned off; with the app
in the background, turning it on from elsewhere should report "Background sync could not start". Run `ForegroundServiceRegistryTest`.

## 6.61.1 — Group picker drill-down keeps the original picker structure

Includes everything in 6.61.0. No database change, `versionCode` untouched.

### Changed
- **The drill-down keeps the full original picker structure at every level:** the title bar, the **search bar (always shown)**, a
  **Recent** section and an **All Groups** section. In 6.61.0 a drill step replaced all of that with a bare list.
- **The "‹ Back" row is gone.** While you drill, the title bar shows **←** before the title (`←  process1        ✕`); it goes up one step.
  The system Back key still does the same. At the top level there is no arrow.
- **The title at a drill level is just the name** (`process1`) — "which one?" is removed.
- **Recent is per level:** at a drill level it shows the rows of THAT level that stand for something you chose recently — a recently chosen
  item inside `pgroup1` shows as the `pgroup1` row at the pgroup level — most recent first, and nothing if none of them is here. **All Groups**
  is every row of the level.
- **Search filters the current level's rows only** and starts empty at every level.
- Top-level behaviour (distinct names, Recent items labelled with their path, "None") is unchanged.

### How
One render path for every level (`showLevel` / `applyFilter`); new `btnPickerBack` in `dialog_group_picker.xml` with a back-arrow icon
(`ic_picker_back.xml`); `PickerDrill` titles are the bare name.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler); the XML was checked for well-formedness, bracket balance was checked, and the
architecture guard shows the same three failures as before and nothing new. The `PickerDrillTest` title assertion was updated. Check on the
phone: pick a repeated name — the bar reads `←  process1 ✕`, the search bar is still there, "Recent" (when one of your recent choices is among
them) and "All Groups" are shown; type to filter that level; tap ← (or Back) to go up; pick from the top level again to confirm nothing changed.

## 6.61.0 — The group picker drills down when names repeat

Includes everything in 6.60.0. No database change, `versionCode` untouched. Applies **everywhere the shared picker is used**:
the Add / Edit parent group, Links (target and "place inside") and Fork.

### Changed
- **The picker lists each distinct name once** (names compared by exact text), however many tasks or groups have it. Picking a name only
  one task has chooses it at once, nothing extra. Search filters the distinct names; "None" and "Recent" work as before.
- **Picking a name several share shows WHERE they are:** a list of the groups that hold them, one row per group name, titled
  "process1: which one?". Pick one and that is your choice. If several of those groups share a name too, that row leads to a list one
  level higher (their sessions, and so on) — every level is shown, even one with a single row — until the path is unique. A "‹ Back" row
  (and the system Back key) goes up one step; the search box is hidden while choosing a position.
- **Two with the same name in the same place** (two top-level `process1`, or two in one group) cannot be told apart by climbing, so the
  last list shows them separately, each with its identity: `process1 · 104.process`, `process1 · 105.process`.
- **The field shows the path as identity badges**, outermost first, up to the level that made the choice unique:
  `104.pgroup › process1`, or `201.session › 104.pgroup › process1`. A name that is already unique stays plain (`process3`); an item at the
  root next to a nested one of the same name stays plain too. An ancestor with no kind yet reads `101.undefined`.
- **Recent** shows the exact item that was chosen, labelled with its path when its name is repeated, and picks it directly (no drill).
- The 6.60.0 kind filter is applied first, so only the groups a kind may sit in are counted as duplicates.

### How
`PickerDrill` (new, pure, in `task-storage`): `nameRows`, `next` (choose or ask again, one level per call), `label` (the field text) and
`badge`. `PickerDialog` gained `pathContext` — the full task list used only to find ancestors — and the drill steps; Add/Edit, Links and Fork
pass their lists and show `PickerDrill.label` in their fields. The task chosen is still one specific task: nothing is renamed or saved
differently.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler), including the new `PickerDrillTest` (13 cases: distinct names, a unique name, a
repeated name, climbing, same-position ties, root-vs-nested, unknown parent, a parent cycle). The architecture guard shows the same three
failures as before this change and no new one. Check on the phone: make `pgroup1 { process1, process2 }` and `pgroup2 { process1, process3 }`
(kinds set), open a parent picker for a new thread — each name appears once; process3 chooses straight away; process1 asks which group;
choosing pgroup1 fills the field with `104.pgroup › process1` (your numbers); Back returns; two groups both named pgroup1 climb to their
sessions; two top-level `process1` list with their identity numbers.

## 6.60.0 — The parent-group picker follows the task's kind

Includes everything in 6.59.0. No database change, `versionCode` untouched.

### Changed
- **On Add / Edit Task, the "parent group" picker now offers only the groups a task of its kind may sit in**, and the list changes when
  you change the kind. A group's kind is read from its identity (a group of kind Undefined counts as Undefined).

  | Task kind | Parent group must be kind |
  |---|---|
  | Undefined | any (no filter) |
  | User | Group |
  | Process | User, Group or Process Group |
  | Thread | Process |
  | Process Group | Session |
  | Group, Session | any (no rule says what contains them) |

  From: a user belongs to groups; a user or group owns processes; a process belongs to one process group and contains threads; a
  process group belongs to one session, which holds process groups.
- **Changing the kind clears a parent it no longer allows:** the task goes back to the root, as if "None" were picked (inherited time
  slice and load factor reset the same way), with a short note.
- A task has ONE parent, so "a user can belong to several groups" uses the app's existing way of placing a task in more than one
  group (hardlinks), not a second parent.
- Note: existing groups are all kind Undefined after the identity migration, so a User, Process, Thread or Process Group offers no
  group until you give groups a kind (Edit the group → Kind). Undefined and Group / Session tasks still see every group.

### How
`IdentityRules.allowedParentKinds` / `canBeParent` / `kindOf` (pure, unit-tested); `group-section.kt` filters the picker with them and
its selection logic moved out of the click lambda into `applyParentChoice`, which `revalidateParentForKind` (run on a kind change) reuses.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler), including the new `IdentityRulesTest` cases. Check on the phone: give a group
kind Group, open a task, set its kind to User → the picker lists only that group; set the kind to Thread → it lists none (until a
Process group exists); with the task inside a group, change its kind to one that disallows it → the parent resets to the root.

## 6.59.0 — Fork: copy a task or group into the same group

Includes everything in 6.58.3. **Database change: version 34 → 35** (one new table). `versionCode` untouched.

### Added
- **Fork** in the add button's speed dial now works. It opens a **Fork page**, built the same way as the Links page: a toolbar, a
  "Create a fork" card, and a list of what has been made. Pick **any task or group** (the same list picker the Links page uses), give
  the copy a name (it starts as "original (fork)"), tap **Create fork**. The page shows what it will do before you tap: the identity
  the copy will get, what it was forked from, and the group it lands in.
- **The copy lands in the SAME group as the original** — always. There is no second "place inside" picker, because a forked process
  starts in its parent's cgroup. At the top level it stays at the top level.
- **What is copied** (it IS the original's settings): description, priority, time slice, colour, task type and notice settings,
  scheduler class with its Deadline / Realtime settings, quota limits, load factor (including its side-table sliders), default sleep
  length, semaphore settings, whether it is a group, and a non-default wake profile.
- **What starts fresh** (a fork has done nothing yet): run time and run count, the timer (a full time slice again), scheduling position,
  quota and Deadline budgets used so far, load averages, sleep, semaphore slot, creation time, and a new id. A fork is placed like
  any new task — **at the back of its group**, queued behind a full semaphore, hidden with a sleeping parent.
- **What is not copied:** the interrupt slot (only one task can hold it), a **pinned CPU share** (a copy could push its siblings past
  100%; the priority is kept, so it floats), an armed wake (only the profile is carried over), and — for a group — **its children**:
  a fork copies the one task it was called on, as `fork()` copies one process.
- **Identity:** the copy gets the same kind as the original, numbered with the smallest free ID of that kind. An original with no kind
  yet (Undefined) makes a **Process**, since fork creates a process. If a kind's pool is full the page says so and nothing is created.
- **Recent forks** lists each fork, newest first: its name and identity, what it was forked from (`forked from process:142`, or
  "removed" if that task is gone) and its group. Read-only — a fork is an ordinary task afterwards.
- **Clone** stays shown but not wired.

### How
- **New capability `fork-screen`** (own module, `ForkActivity`, manifest fragment, route `AppRoutes.FORK`), built like `links-screen`.
- **`task-storage`:** `ForkRules` (pure — what a fork copies, resets and drops; unit-tested), `ForkRepository` (does the copy through
  `TaskRepository.insert`, then records the link and hands a wake profile to task-wake over the bus) and the `task_fork` table.
- **`task_fork`** (`taskId`, `parentTaskId`, `createdAt`) holds the "forked from" link — the process tree's PPID. A table of its own,
  so `tasks` does not get wider (TaskSchemaFreezeTest) and a full-row write of a task can never touch it. **Migration 34 → 35** only
  creates the table; no existing row changes. It syncs between devices like any small record (task ids are shared), unlike
  `tasks.identity`, which is a per-device number.
- `ForkRepository` is a separate class, not a method of `TaskRepository`, so no constructor that tests build by hand changes.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here), including the new `ForkRulesTest`. The XML was checked for
well-formedness, every token and every member the new code calls was confirmed to exist, and `scripts/check_architecture.sh` was run:
it fails the same three checks it already failed before this change (kernel file count, 35 cross-capability imports, no exported schema
for the database version) and Fork adds no new violation. **Build it once and commit `schemas/…/35.json`** — Room writes it during the
build, and the schema check stays red until then (it was already red for 34.json). Check on the phone: tap + → Fork → pick a task →
the preview shows `process:N`, "forked from …" and the group → Create fork → it appears in the Queue, in the same group, at the back,
with a full time slice and no run time; fork a group (empty copy, no children); fork something inside a full semaphore group (the copy
waits); delete the original and see "removed" in Recent forks.

## 6.58.3 — Fix: the add (+) button's shadow was still cut off square

Includes everything in 6.58.2. No database change, `versionCode` untouched.

### Fixed
- **The add button still showed a square-cut shadow after 6.58.2, although the dial's labels and round buttons were fixed.**
  6.58.2's explanation was incomplete. A view's shadow is clipped at the edge of the container that holds it, and that edge is
  governed by the container's PARENT (here the full-screen layout, which clips its children), not by flags on the container
  itself. The dial's rows sit well inside the stack, so turning clipping off for them was enough. The add button sits right at the
  stack's edge — the stack hugs it when the dial is closed — so its shadow was still cut off there.
- **The stack now has room around the button:** the 16dp the button used to have as a layout MARGIN is PADDING of `addFabStack`
  now, so the button is exactly where it was (16dp from the right and bottom edges) but its whole shadow falls inside the stack.
  The padding is transparent and the stack is not clickable, so touches in it pass through to what is underneath. The layout
  change is the one attribute (`layout_margin` → `padding`) plus a comment; no Kotlin changed.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here); the XML was checked for well-formedness. Check on the phone: with
the dial closed and open, the add button should show a soft round shadow with no square edge, and sit where it did before. If a
square edge is still visible, a screenshot (with the Quick Action button on or off) will show whether it comes from the add button
itself or from something else drawn near it.

## 6.58.2 — Fix: square shadows on the speed dial labels and on the add button

Includes everything in 6.58.1. No database change, `versionCode` untouched.

### Fixed
- **Every speed-dial label showed a square shadow, and the add (+) button showed one too.** Cause: 6.58.1 put the add button and
  the dial into stacked containers that hug their contents. A container clips its children to its own edge by default, and an
  elevation shadow is drawn OUTSIDE the view that casts it — so each container cut its children's shadows off at its boundary,
  leaving a hard square edge. The add button had been fine before because it was a direct child of the full-screen layout.
- **Every container in the stack now has `clipChildren` and `clipToPadding` turned off:** the `addFabStack` that holds the add button
  and the dial, the dial container, and each of the four rows. Their children's shadows are drawn in full again, rounded as the
  card / button casts them. Layout only: nothing moves, and no Kotlin changed.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here); the XML was checked for well-formedness. This is fixed from the
cause, not from your screen, so please check it: tap + — the labels and the round buttons should show soft, rounded shadows, and so
should the add button, with no square edge. Two things to watch: (1) the greyed Fork / Clone rows are drawn at reduced opacity, which
also lightens their shadow — that is intended; (2) while the dial fades in or out (about 0.16s) a row is drawn through a temporary
layer, so a square edge could flash for that instant — if you see it, tell me and I will remove the fade on the rows.

## 6.58.1 — Fix: the add button covered the speed dial's Task row

Includes everything in 6.58.0. No database change, `versionCode` untouched.

### Fixed
- **The main add (+) button was drawn on top of the speed dial's bottom option (Task).** 6.58.0 positioned the dial relative to the
  add button with a CoordinatorLayout anchor. That is fragile — if the anchor is not applied, or the button is rotated (it turns 45°
  when the dial opens) or scaled by the display settings, the dial's bottom row ends up under the button. (Nothing else in the project
  positions a view that way; the Quick Action button uses plain margins.)
- **The dial and the add button are now one vertical stack** (`addFabStack`, bottom-right): the dial's four rows first, the add button
  last. The layout itself puts the rows above the button, so they cannot overlap it at any size, rotation or display scale. The stack
  carries the margin the button used to have, so the button sits exactly where it did, and when the dial is closed the stack is just
  the button. The rows still end on the button's right edge, with the end padding centring the small buttons over it and an 8dp gap
  above the button.
- `section_main_speed_dial.xml` is now only the four rows (no `<merge>`, no anchor); the dimming scrim moved into `activity_main.xml`.
  No Kotlin change: the ids, the open / close animation and the actions are as in 6.58.0.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here); the XML was checked for well-formedness and every id the code binds is
still present. This was fixed by reasoning about the layout, not by seeing your screen, so please check it: tap + — the four buttons
should stack straight up from the add button with a small gap, Task nearest to it and fully visible, the + turning into a ✕; close it
and the add button should be exactly where it was. If it still overlaps, send a screenshot with the Quick Action button on or off and
your display scale / orientation, and I will fix the real cause.

## 6.58.0 — The add button opens a vertical speed dial (Links · Fork · Clone · Task)

Includes everything in 6.57.0. No database change, `versionCode` untouched.

### Changed
- **Tapping the add (+) button now opens a vertical speed dial** instead of going straight to Add Task. Four small round
  buttons stack up above it, each with its label on the left, top to bottom: **Links**, **Fork**, **Clone**, **Task** (Task
  nearest the main button). The main button turns 45° (the + becomes a ✕) and the list behind is dimmed.
  - **Task** opens the regular Add Task screen — what a tap used to do.
  - **Links** opens the Links page (symlinks / hardlinks) — what a long-press used to do.
  - **Fork** and **Clone** are shown but **not wired yet**: greyed, and a tap only says "… isn't available yet".
- **Holding the add button no longer does anything.** Links is no longer behind a long-press; it is the first action of the dial.
- **Closing it:** tap the main button again, tap the dimmed area, or press Back (Back closes the dial before anything else).
  It also snaps shut when you pick Task or Links, so it is closed when you come back, and when the add button is hidden by the
  display settings (Allow Edit off, compact window) so it can never be left open on its own.
- **The Quick Action button hides while the dial is open** (it sits exactly where the dial opens) and returns when it closes.
  It is hidden by transparency, not visibility, so the display settings still own whether it shows.
- The add button's accessibility label is now "Add" (it opens a menu rather than adding a task directly).

### Added
- `section_main_speed_dial.xml` (scrim + the four rows, anchored to the add button's top-end corner so it follows the button
  wherever display scaling puts it) and four plain vector icons `ic_speed_dial_{link,task,fork,clone}.xml`. No emoji, design-system
  tokens only. Built with the app's own views, not a speed-dial library, so no new dependency.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). The XML was checked for well-formedness and every token it uses
was confirmed to exist. Check on the phone: tap + → four buttons rise, the list dims, + becomes ✕; Links and Task open their
screens and the dial is closed when you return; Fork / Clone are greyed and only toast; tap outside, tap ✕ and Back each close
it; hold + does nothing; with the Quick Action button enabled it disappears while the dial is open; turn Allow Edit off while it
is open — the dial goes with the button. If a mini button is not centred over the main one, or the gap above the main button
looks wrong with your display scale, the dial container's end / bottom padding in `section_main_speed_dial.xml` is the knob.

## 6.57.0 — Queue identity filter shows the parent groups up to the root

Includes everything in 6.56.2. No database change, `versionCode` untouched.

### Changed
- **The Queue tab's identity filter now keeps the way up.** Open the Process tab and it shows **every Process task, plus the
  groups above each one all the way up to the root — even when those groups are not Process kind.** Before, only the matching
  rows were listed, so a task inside a group appeared on its own with no sign of where it lives.
  ```
  1      A            ← group above a match (any kind)
    1.1  A1           ← Process
    1.2  B            ← group above a match (any kind)
      1.2.1  B1       ← Process
  2      D            ← Process (a group whose own kind is Process)
  3      E            ← group above a match
    3.1  E1           ← Process, shown even if E is collapsed in the normal Queue
  4      P            ← Process
  ```
  This is the same way the Deadline filter on the Schedule tab keeps the path to the root.

### Rules
- **Still strict.** A task is a match only if its OWN kind is the picked one. A non-matching sibling or child is never listed
  (and a group with no match anywhere below it is not shown at all). Only the groups on the path above a match are added.
- **Every match is always shown.** While a kind is picked the groups above a match are open whatever their collapsed state in
  the normal Queue, so no Process task is hidden under a collapsed group. There is nothing to collapse in this view, and a tap on
  a group does nothing; there is also no drill-down (it is this outline whichever list style is set).
- **Same rows as the normal Queue:** numbered 1, 1.1, 1.2… with no gaps (rows left out are removed before numbering), the real
  group counts, CPU shares and quota colours. Parent rows are flagged `isFilterContextOnly`, so Next skips them as on the
  Schedule tab. Hardlink / symlink placement rows are still not listed (each task shows once, at its real place). With Groups
  turned off in Settings only the matching tasks show, with no parents.
- View-only and not saved, as before.

### How
`buildQueueList` takes an optional `kindFilter` instead of the separate flat builder of 6.54.0, which is removed: it collects the
matching tasks, climbs `parentId` from each to the root to find the groups to keep, drops every other row before numbering, and
descends into every kept group regardless of its collapsed state.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here; `task-list-screen` has no unit-test source set). The selection
logic was checked with an independent model on a tree with: a match two groups deep, a group of another kind in the path, a
matching group whose children do not match, a group with no match at all, and a match under a collapsed group — all as drawn
above. Check on the phone: pick Process on a Queue with nested groups — every Process task appears with its parent groups up to
the root; a Process task under a group you collapsed in the normal Queue is still shown; non-Process siblings are not; pick
Process again to clear and the Queue is back, with your collapsed groups still collapsed.

## 6.56.2 — Fix: the identity kind never changed on larger tasks and groups (the save was cancelled)

Includes everything in 6.56.1. No database change, `versionCode` untouched.

### Fixed
- **After choosing a kind and tapping Save, the card still read "undefined".** 6.56.1 fixed one real cause (a stale copy of a
  row writing the old identity back) but not this one, so some tasks and groups still never took a new kind.
- **Root cause: the kind change was cancelled before it ran.** Save did "update the task, wait for it, THEN move it to the new
  kind" inside the Add / Edit screen's own view model, and then called `finish()`. That view model is cleared the moment the
  screen is destroyed. The update is the slow part (it propagates to child tasks, re-syncs pinned weights and refreshes the
  schedule); when it took longer than the screen's closing animation — a group with many children, a large tree — the screen
  was destroyed first, the second step was cancelled and the kind silently never changed. Small tasks finished in time, hence
  "works for a few, never for others, however many times". The recorded log fits: Save at 23:59:30.5, screen destroyed at
  23:59:31.5, no error anywhere.
- **The kind change now runs FIRST, in a scope of its own** (`TaskViewModel.changeIdentityKind`), not behind the update and not
  in the screen's view model. It is a short database write, so it completes before the screen goes. Order no longer matters:
  `TaskDao.update` (6.56.1) keeps the stored identity, so the update can neither undo it nor be undone by it. This is the same
  trap and the same remedy the save handler already uses for the wake-profile publish.
- `updateTaskAndKind` is removed (its wait-then-change shape was the bug).

### Added (diagnostics)
- Two log lines under the tag **`EEVDF-Identity`**: the save handler logs the stored identity, the kind selected and whether it
  will change it; the repository logs the identity it actually wrote ("kind changed <id>: undefined:101 -> process:101").
  If a kind ever fails to stick again, `adb logcat -s EEVDF-Identity` during Edit → Save shows which step did not happen.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here). The cause was established from the recorded log's timing and the
code (the screen's view model is `by viewModels()`, i.e. screen-scoped; `finish()` follows the save), not reproduced on a
device. Check on the phone, on the cases that failed: a GROUP with many children, a large tree, a running task — change the
kind, Save, and the card should show the new `kind:id` at once and still after reopening. Filter logcat by `EEVDF-Identity`
and you should see a "save … change kind" line followed by a "kind changed …" line for each change.

## 6.56.1 — Fix: an identity would not stick on some tasks and groups

Includes everything in 6.56.0. No database change, `versionCode` untouched.

### Fixed
- **Changing a task's or group's identity kind worked on some and never on others, however often it was repeated.**
  Root cause: many paths write a WHOLE task row from an in-memory copy that can be old — the run timer keeps its own copy
  of the running task, the interrupt assignment run by every edit-save of an interrupt task writes a copy of the edited task,
  the schedule refresh and the group-parent accounting read rows and write them back. A copy taken before the change still
  carries the previous identity, so writing it back put the previous identity back. Tasks that were running, interrupt tasks and
  groups being accounted lost the new identity every time; idle ones kept it — hence "works for a few, not for others".
- **The guard is in one place: `TaskDao.update` and `TaskDao.updateAll`.** A full-row write now reads the stored identity inside
  the same transaction and keeps it (and stamps it onto the caller's object, so that copy is current too). The identity changes
  only through its own column writes (`setIdentity`) and an insert — so no present or future caller can revert it. The rest of any
  such write goes through unchanged. (This is the same class of bug as the old stale-`virtualDeadline` revert and the DAO's
  column-targeted sleep / semaphore writes; identity now has the protection by construction.)
- `TaskDao` is now an `abstract class` instead of an `interface` so `update` / `updateAll` can be real transactional methods. Room
  generates it the same way and no caller changes; `updateRow` / `updateAllRows` are the raw writes for those two only.

### Added
- `IdentityStaleWriteRegressionTest` (androidTest) — changes a kind, then writes a stale copy of the row / a stale batch / an edit
  with an old copy, and asserts the identity stays; also that the rest of the stale write still goes through.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here — this includes the new androidTest). The cause was found by reading
every full-row write site in `TaskRepository` and the edit-save path, not by reproducing it on a device. Check on the phone: on a
task that is currently RUNNING, on an interrupt task, and on a group that contains a running task, change the kind, save, reopen —
it must now keep the new kind and number, and keep it after the task runs or the timer ticks. Then confirm ordinary edits (name,
priority, time slice) still save.

## 6.56.0 — Third tab: a Wake mode listing tasks with an armed wake

Includes everything in 6.55.0. No database change, `versionCode` untouched.

### Added
- **A fourth mode on the third tab: Wake.** Tap the third tab again and the menu is now Completed · Sleep · Wait · Wake;
  choosing Wake renames the tab to "Wake" and lists every task whose scheduled wake is **armed** — a wake waiting for its
  time, or one that has fired and whose preempt card is waiting for an answer (the same tasks whose wake icon blinks on
  their card). Soonest due first, so a wake already waiting for an answer comes first.
- **Each row's status line** is live, from the wake table: **"Wake in 12m 30s"** until it is due; once due, **"Waiting
  for your answer"** if the preempt card is up, or **"Due · waiting for the running task"** while a more important
  running task still outranks it.

### Rules
- **Kept simple, like Sleep and Wait:** flat rows, view-only, no wake icon and no Run / Complete / Revert / Sleep buttons
  on the rows (the third tab never shows the wake icon), long-press Edit / Delete as on every row. No new icons.
- **Only leaf tasks** are listed (a wake is set on a task, never a group); a wake whose task is deleted or completed is
  skipped.
- **Nothing is hidden or changed.** Unlike Sleep and Wait, an armed wake hides nothing: the task stays where it is in
  Queue and Schedule, and this tab only lists it. The overflow menu on Wake is the same as on Sleep / Wait (Settings and
  Event Log), so the 3-dot button stays.
- The empty list shows the same "No tasks yet" as the other modes.

### How
`TaskViewModel` now receives the (already Hilt-provided) `TaskWakeDao` and exposes `wakes`, read-only — task-wake still
owns every write. `buildWakeList` (new `wake-list-builder.kt`) filters `TaskWake.isArmed`, sorts by due time and
keeps leaf tasks; the adapter's new `isWakeView` / `wakeInfo` draw the status line and tick it every second.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here); `task-list-screen` has no unit-test source set, so nothing
was added there. Check on the phone: arm a wake on a task, tap the third tab again → Wake: the task is listed with "Wake in
…" counting down, and is still in Queue; let it fire → the row reads "Waiting for your answer"; Dismiss / Preempt → the row
leaves; clear the wake → it leaves; with none armed the tab is empty; the 3-dot button is present on Wake.

## 6.55.0 — Schedule menu: status in its own column; centred, larger menu text

Includes everything in 6.54.3. No database change, `versionCode` untouched.

### Changed
- **The Schedule tab's class menu now keeps the status apart from the text.** The coloured active-count dots
  (blue 1 · green 2 · red 3+ active Deadline / Realtime tasks) are in a narrow **status column on the left** — as wide
  as the dot needs, separated from the labels by a hairline — and the labels sit in their own cell, **exactly as wide as
  the Schedule tab**. The column hangs off the tab's left edge (the window is made wider by the column and shifted left
  by the same amount), so the label cell still lines up with the tab. Dot and label share one row view, so they cannot
  misalign. The dots are display-only; a tap anywhere on a row picks the class, as before.
- **Menu labels are centred** (Queue, Schedule and Completed menus share the row layout), like the tab's own label.
- **Menu font is larger: 16sp, medium weight.** The tab label is 14sp (the Material tab style, not scaled at runtime) —
  the menu was already 14sp, so a literal "match" would have changed nothing. Per the fallback, it moves one step up the
  design-system size scale (`app_text_size_lg`) and takes the tab's medium weight. Side padding on a row is reduced to the
  small spacing token so a centred "Process Group" has the room.

### Added
- `item_tab_menu_status.xml` — the Schedule menu's two-part row (status column + label).

### Verified / not verified
**Not built, not run.** Check on the phone: tap Schedule again — the dots are in a narrow column on the left with a
hairline before the labels, each level with its label; the label cell lines up with the Schedule tab; labels are centred
and larger; create Deadline / Realtime tasks and confirm the dot colours; check the Queue and Completed menus (centred,
larger, still tab-width). "Process Group" at 16sp is the longest label — if it is cut with "…" on a narrow screen, the side
padding in `item_tab_menu.xml` can shrink further. The popup's own background adds a few dp of inner padding, so the label
cell can be a few dp narrower than the tab.

## 6.54.3 — Overflow menu no longer disappears on the Sleep and Wait tabs

Includes everything in 6.54.2. No database change, `versionCode` untouched.

### Fixed
- **The toolbar's 3-dot overflow menu vanished when the third tab was switched to Sleep or Wait.** Every overflow item
  is `showAsAction="never"`, and Android removes the 3-dot button when none of them is visible. On the third tab the
  menu hid all the settings-style items, and in Sleep / Wait it also hid Clear Completed (correctly — it would clear
  tasks you cannot see), leaving nothing — so the button disappeared. On Completed it only survived because Clear
  Completed is visible there.
- **Sleep and Wait now keep Settings and Event Log** in the overflow menu. They are app-wide and not tied to any list.
  The list toggles (Allow Edit, Auto Scroll, Enable Groups, Global Rotate) stay hidden there, as on Completed, and
  Clear Completed stays hidden. Completed, Queue and Schedule are unchanged.
- Every tab and mode now has at least one visible overflow item, so the button can no longer disappear. A side
  effect: the button's long-press "collapse / expand all groups" handler is attached once and used to be lost when
  the button was removed and rebuilt; that no longer happens.

### Verified / not verified
The visibility rules were checked with a table of every tab × mode × groups on/off (none is empty). **Not built, not
run.** Check on the phone: open the third tab, choose Sleep, then Wait — the 3-dot button stays, and shows Settings and
Event Log; choose Completed — it shows Clear Completed; Queue and Schedule look as before.

## 6.54.2 — Schedule and Completed menus: exactly as wide as their tab

Includes everything in 6.54.1. No database change, `versionCode` untouched.

### Fixed
- **The Schedule tab's class menu and the Completed tab's mode menu are now exactly as wide as the tab you tapped,**
  dropping straight down from it with left and right edges aligned — the same as the Queue menu (6.54.1). They used
  to be a plain `PopupMenu` floating centred at its own width.
- **One shared `showTabMenu` builds all three menus** (Queue identity kinds, Schedule classes, Completed modes), so the
  width rule lives in one place and the menus cannot drift apart again. Rows are one line and ellipsized.
- The Schedule menu **keeps its coloured status dots** (blank at 0, blue at 1, green at 2, red at 3+ active Deadline /
  Realtime tasks), drawn before each label with the design-system dot-gap spacing. Picking a row, the tab label
  renaming itself, and the badge are unchanged.

### Changed
- `item_queue_kind_menu.xml` is renamed `item_tab_menu.xml` (it is the row for all three menus now). Run
  `scripts/apply-6.54.2-deletions.sh` after extracting the zip.

### Verified / not verified
**Not built, not run.** Check on the phone: tap Schedule again, then Completed again — each menu lines up with its own
tab and is as wide as it; the Schedule rows still show their dots, with the labels aligned; picking a row still
changes the tab. "Completed" is the longest label there; if a label is cut with "…" on a narrow screen, the row
padding in `item_tab_menu.xml` can shrink.

## 6.54.1 — Queue filter menu: no radio marks, exactly as wide as the tab

Includes everything in 6.54.0. No database change, `versionCode` untouched.

### Fixed
- **The identity menu no longer shows radio buttons.** The tab's own label already names the current kind
  ("Process"), so the rows are plain text. Picking the kind that is already selected still clears the filter.
- **The menu is exactly as wide as the Queue tab** and drops straight down from it, left edges aligned, instead of
  floating centred at its own width. A plain `PopupMenu` cannot be given a width, so the Queue menu is now a
  `ListPopupWindow` anchored to the tab view, sized to the tab's measured width. Rows are one line and ellipsized,
  so a long label can never widen the menu. The Schedule and Completed menus are unchanged.

### Added
- `item_queue_kind_menu.xml` — one menu row, design-system tokens only.

### Verified / not verified
**Not built, not run.** Check on the phone: tap Queue again — the menu has no radio marks and its left and right
edges line up with the Queue tab. On a narrow screen, "Process Group" may be cut with "…" (the tab is about a third
of the screen wide); if you would rather it fit, the row padding in `item_queue_kind_menu.xml` can shrink.

## 6.54.0 — Queue tab: filter by identity kind

Includes everything in 6.53.0. No database change, `versionCode` untouched.

### Added
- **Tap the Queue tab again while it is selected** to open a menu of the identity kinds — Undefined, User,
  Group, Process, Thread, Process Group, Session — the same gesture as the Schedule tab's class menu. Picking a
  kind narrows the Queue to tasks of exactly that kind: under **Process** only `process:…` tasks show. The tab
  label becomes the kind ("Process"), and a radio mark in the menu shows the current choice.
- **No "All" row and no counts.** With no filter the tab simply reads "Queue" and shows everything (the starting
  state). Choosing the kind that is already selected clears the filter.
- An empty kind shows "No process tasks" (etc.) instead of "No tasks yet".

### Rules
- **Strict:** a row shows only if the task's OWN kind matches. A matching task inside a collapsed group, or inside
  a group of another kind, is still listed; a group that does not match is not. The result is one flat list,
  numbered 1, 2, 3… and sorted by name, in both list styles (flat outline and drill-down).
- While a filter is on, the drill-down breadcrumb and the back-press that pops a drill level step aside (there is
  no level to name), and tapping a group row opens nothing. Hardlink / symlink placement rows are left out: each
  task is listed once, as itself.
- **View-only,** like the Schedule filter: it never changes a task's identity, its scheduling, or what Next picks.
  Not saved — it resets when the app restarts. The Schedule and Completed tabs are unchanged.

### Verified / not verified
**Not built, not run** (no Android SDK / Kotlin compiler here), and `task-list-screen` has no unit-test source
set, so nothing was added there. Check on the phone: add tasks of different kinds, tap Queue again, pick Process
→ only process tasks, label reads "Process"; pick Process again → everything is back and the label reads "Queue";
put a process task inside a collapsed group and confirm it is listed; pick a kind with no tasks → "No … tasks".

## 6.53.0 — Category becomes Identity (kind:id, system-generated)

Includes everything in 6.52.0. **Database change: version 33 → 34.** `versionCode` untouched.

### Changed
- **The free-text Category field is replaced by Identity** on the Add / Edit Task screen: a **Kind** dropdown and
  a read-only, generated **ID**. Kinds: Undefined (default), User (UID), Group (GID), Process (PID),
  Thread (TID), Process Group (PGID), Session (SID). The ID row is labelled for the chosen kind. Stored and
  shown as `kind:id`, e.g. `process:101`.
- **The ID is never typed** — like a PID. It is the smallest free number in that kind's own pool, so a freed
  number is reused first. Every kind has its own pool (`user:101` and `process:101` can coexist). Changing a
  task's kind gives it a fresh number in the new pool (the screen shows it before Save; picking the original
  kind again shows the original number).
- **IDs 1–100 are reserved** for the system; assignment starts at 101. The ceiling is 4,194,304 (the Linux PID
  maximum) for every kind. A full pool blocks Save with "No free ID left for this kind".
- The task card's info line and the timer card's subtitle show the identity (`G: 2 | T: 5 | process:101`,
  `Priority 4 · process:101`) instead of the category. A task is never without one.
- Backup / restore carry the identity. Restoring an older backup (which has only `category`) gives each task
  an `undefined:N`; reserved or duplicate numbers in any restore are renumbered, the older task keeping a
  contested one.

### Database (33 → 34)
`tasks.category` is replaced by `tasks.identity` — one column for one column, so `tasks` does **not** get wider
(`TaskSchemaFreezeTest` only swaps the name). The table is rebuilt, as MIGRATION_14_15 did. Every existing task
and group becomes `undefined:N`, numbered 101, 102, … in creation order. The old category text is dropped.

### Why uniqueness is not a database index
Multi-device sync writes rows with `INSERT OR REPLACE`; a unique index would let a remote row silently delete a
*different* local task. Numbers are handed out by `TaskRepository` under one lock instead. `identity` is a
**local-only** sync column (like `lag`): each device numbers its own tasks, as a machine does its PIDs, and a task
arriving from another phone is numbered by `repairIdentities()` right after the merge.

### Removed
- `category-priority-section.kt` (the priority slider moved, unchanged, to `priority-section.kt`),
  `section_add_task_category.xml`, the category autocomplete query / `distinctCategories`.
  Run `scripts/apply-6.53.0-deletions.sh` after extracting the zip.

### Verified / not verified
The 33 → 34 SQL was run against SQLite with sample rows: numbering, creation order, tie-break and the 66-column
result all check out. The allocation rules (`IdentityRules`) have unit tests, and their expected values were
cross-checked with an independent re-implementation. **Not built, not run** (no Android SDK / Kotlin compiler
here): compile it, run `IdentityRulesTest` and `TaskSchemaFreezeTest`, and open the app on a 33-schema database.
Room writes `schemas/…/34.json` during that build — commit it. Check on the phone: Add Task shows
`Undefined` / `101`; a second task shows `102`; switch it to Process → `101`; delete the first and add another →
the gap is reused.

## 6.52.0 — Wake popup: each box selects its value when it gets focus

Includes everything in 6.51.1. No database change, no layout change, `versionCode` untouched.

### Added
- **Fast entry in the wake popup.** Whenever one of the six boxes (Day, Month, Year, Hour, Min, Sec) receives
  focus — a tap, the keyboard's Next / Enter moving in, an arrow or D-pad move — its whole value is selected,
  so the first digit you type replaces it; nothing has to be cleared first. Only the box that gained focus is
  selected. Example: tap Hour, type 3, Enter, 4, Enter, 0, Enter → 3 h 4 m 0 s (the keyboard already moved
  Day → Month → Year → Hour → Min → Sec, and Done on Sec; the last Enter still just closes the keyboard).
- Tapping a box that ALREADY has focus places the cursor where you tapped, so a single digit can still be
  fixed; select-all happens only on arrival.
- After switching Alarm ↔ Timer the boxes are refilled, and if one has focus its new value is selected too.

### How
The selection is made in code (`EditText.selectAllSoon`), one loop turn after the focus change, rather than
with `android:selectAllOnFocus`: a tap's touch-up lands after the focus change and places the cursor, which
collapses a selection made inside the focus callback on some Android versions. It is skipped if focus has
moved on in the meantime. Wake popup only; the semaphore and sleep fields are unchanged.

### Verified / not verified
Nothing to unit-test (it is focus behaviour on a real keyboard); the UI geometry guard passes. **Not built,
not run:** check on the phone with the example above — tap Hour, 3 Enter 4 Enter 0 Enter — and that a second
tap on the same box puts the cursor instead of selecting everything.

## 6.51.1 — Wake: the icon and Select / Preempt no longer die after the screen stops

Includes everything in 6.51.0. No database change, `versionCode` untouched.

### Fixed
- **After switching apps or locking the screen and coming back, a newly set wake showed as "not armed"
  and the card's Select / Preempt selected nothing** — until the app was closed and reopened. The card
  itself still appeared and its buttons still reached the wake, which is why it looked inconsistent.
  Cause: `MainActivity.onStop()` calls `bus.unsubscribeAll("task-list-screen")`, which removes EVERY
  subscription under that id — including the two the ViewModel had registered once, when it was created,
  for the wake (`wake.armed-changed` → the icon, `scheduler.task-select-requested` → the selection). The
  ViewModel never registers again, so from the first stop on both links were dead for the rest of the
  process. It only shows after a stop, hence "works on a fresh start, then sometimes not".
  Fresh start → set a wake → fine; switch app / lock → come back → set a wake → icon not armed, Select
  does nothing: exactly the reproduction.
- **The same flaw hit older ViewModel subscriptions**, which also stopped working after the first stop:
  refreshing the schedule stats when a task is saved elsewhere, pausing the timer and clearing the
  selection before a backup export, the call-bubble state, and the timer-running snapshot that mirrors
  what call-auto-switch publishes. Multi-device sync's two subscriptions had a related bug: they shared one
  fixed id, and the app runs TWO `TaskViewModel` instances (main screen and Add screen), so clearing the
  Add screen's ViewModel removed the main screen's sync subscriptions too.

### Changed
- **`WakeLinks`** (new, task-list-screen): the two wake links now belong to the main SCREEN, under an id
  of their own (`task-list-screen.wake`). Registered when the screen is created — reading the retained
  armed set so the icon is right at once — and removed only when it is DESTROYED, never on a stop. One
  instance listens at a time, so a recreated screen does not leave two, and the Add screen's ViewModel no
  longer answers selection requests as well. `TaskSelectDelegate` is gone; `setWakeArmedIds` feeds the
  ViewModel's LiveData (which still survives a rotation).
- **Every ViewModel subscription uses a per-instance id** (`task-list-screen.vm.<uuid>`), removed in
  `onCleared` — only that instance's. An id is a unit of fate (removal and quarantine), so this also keeps
  one instance's failure from silencing another's.
- `EventBus.unsubscribeAll` documents the rule: never register something that must outlive a screen under an
  id the screen tears down.
- Run `scripts/apply-6.51.1-deletions.sh` after extracting the zip (removes `task-select-delegate.kt`).

### Tests
New `bus-subscription-ownership-test.kt` (kernel, 7): `unsubscribeAll` removes only its id; an own-id
subscription survives the screen tearing down its capability id; sharing an id shares fate; two instances
with their own ids do not remove each other's; re-registering leaves exactly one; a retained topic lets a
late subscriber read what it missed; a failing subscriber is quarantined under its own id without silencing a
neighbour. The end-to-end harness (89 scenarios, +8) replays the reported sequence on the real wake
coordinator: with the old registration the icon update is lost and Preempt selects nothing after the stop;
with the new one both still work, and a screen created afterwards reads the current armed set.

### Verified / not verified
- **Run:** the 7 new and the 17 existing kernel bus tests (24); the end-to-end harness (89), including the
  exact stop-and-return reproduction, old vs new. UI geometry guard passes; architecture guard unchanged.
- **Not built, not run** (no Android SDK here): `WakeLinks`, the ViewModel changes, the real stop / start
  of the activity. Check on the phone: set a wake; switch apps or lock and come back; set another — the
  icon must blink and the card's Select / Preempt must select; also open the Add screen and return.
- **Left as it was, flagged:** `ObserverDelegate.observeCallEvents` subscribes to the phone-call state under
  the screen's id when the screen is created, so after the first stop it is not registered again (it keeps
  the ViewModel's in-memory call state in step while the screen is visible; call-auto-switch's own service
  does the actual switching). It looks like the same flaw, but it is call-switching logic I cannot test
  here, so I did not change it.

## 6.51.0 — Wake popup: remembers each task's mode, explanations move behind an info icon

Includes everything in 6.50.0. No database change, `versionCode` untouched.

### Added
- **The popup opens in the mode the task was last set with.** Alarm or Timer is remembered **per task**,
  not for the whole app: setting task A with a Timer and task B with an Alarm, each opens in its own mode
  next time. "Last set" means the mode you pressed **Set** with — toggling without setting does not
  count, and neither do the numbers you typed. It is also what an armed wake opens in, and it survives the
  wake firing, being answered or being cleared. A task that never had a wake opens in Alarm. It is stored
  in the `mode` column the task's `task_wake` row already had, so there is nothing new to migrate.
- **Universal info icon** (`InfoIconView`, in design-system): a small circled "i" that explains something
  when tapped. Give it text (`infoText`) and it shows it in an `InfoBubble` anchored under the icon, in the
  card look, closing on a tap anywhere. The text can be reassigned at any time; empty text makes the icon do
  nothing. It follows light / dark mode through the design tokens. The bubble is its own window, so it works
  over a dialog.

### Changed
- **The wake popup**: the two explanation lines ("Fires on this date and time (24 h)" and "Fires this long
  from now — Day, Month, Year are how many, not a date") are gone from the body. An ⓘ sits at the top right
  of the popup, in the title row (new `dialog_wake_title.xml`), and explains the mode currently selected —
  its text changes when you switch Alarm and Timer. Same wording as before.

### Tests
`wake-rules-test.kt` 27 (+4: initial mode, unknown stored mode, per-mode explanation). 81 end-to-end
scenarios on the real coordinator and controller (+8: the mode is per task, survives clearing and a fired
and answered wake, is independent between tasks, and a profile change does not reset it).

### Verified / not verified
- **Run:** the rules and the per-task persistence through the real `WakeCoordinator` on the real bus. The UI
  geometry guard passes; the architecture guard is unchanged from 6.50.0.
- **Not built, not run** (no Android SDK here): `InfoIconView`, `InfoBubble`, the custom dialog title and
  the popup layout. Nothing was tried on a device — check that the ⓘ sits top right, the bubble opens under
  it over the dialog and closes on a tap, its text follows the Alarm / Timer toggle, and the popup opens in
  each task's own last mode.

## 6.50.0 — timer-card: one capability draws the card above the list (timer, expired alarm, wake)

Includes everything in 6.49.1. No database change, `versionCode` untouched. New capability
`:capabilities:timer-card`.

### Why
The card above the list was drawn by several independent code paths that did not know about each
other — `renderTimerCard`, the menu's hide toggle setting `cardTimer.visibility` directly, display
scaling that padded only two of its blocks, and (from 6.49.0) a wake override. A wake card could lose to
any of them, and a card could stay up because the answer that was meant to take it down never arrived
("preempt card not visible, only sound and vibration"; "Dismiss stops the sound but the card stays").
Now exactly one thing draws the card, and what it draws arrives as a card spec on the event bus.

### Changed
- **One view, three faces, unchanged look.** The card's layout moved byte for byte from
  `activity_main.xml` into `timer-card/view_timer_card.xml`; `TimerCardView` only toggles which face
  shows, sets the card colour and writes text, as before. Timer · alarm · wake faces, the 7-segment
  strip, the fonts, colours, paddings and the display-scale padding are all as they were.
- **Card specs over the bus.** `card.show` (a card), `card.hide` (by id), `card.action` (a button
  press, back to the publisher), `card.user-hide` (the hand-hide, retained). Several cards can wait at
  once; the highest priority is on screen — **expired alarm over wake over timer** — and a lower card
  comes back when the higher one is hidden. Publishing the same id replaces the card in place.
- **`closeOnPress`.** A button marked so removes its card from the screen the instant it is pressed,
  before the press is announced, so a card can never stay up because an answer was slow or lost. The
  wake card's Dismiss and Preempt/Select use it.
- **The card counts for itself.** A spec carries the instant the countdown ends (or the alarm began),
  and the card ticks it once a second on its own, aligned to the second. Nothing is published per
  second; the task list republishes only when a spec really changed (a clock instant must move by more
  than 0.7 s).
- **7-segment status strip.** Which states are active (quota exhausted, notice delay, notice wait) and
  how badly quota is exceeded are still decided in the task list; the strip's 7 segments, ping-pong
  colours and blinking (normal / fast) are now drawn by timer-card from a `CardStrip` in the spec.
- **The controller is process-wide** (built at app start like every bus subscriber), so a card
  published while no screen is open is waiting when one opens, and a rotation loses nothing.
- **Hand-hide.** Holding key1 still hides / reopens the timer card; the flag is persisted as before and
  now also published, so selecting a task (which clears it) reopens the card immediately. Alarm and wake
  cards ignore it.
- **task-wake** publishes its card as `card.show` and receives `card.action`; its `wake.card-*` topics,
  the host activity's preempt mode and `PreemptCardView` are gone (6.49.1's floating-card leftovers).

### What stayed in task-list-screen, and why
The timer / notice-phase / expired-alarm state machine, the overrun counter and what every button does
(`TimerCardPublisher` calls the same ViewModel functions the old listeners did). Specifically the
**expired-alarm card is published by the task list**, not derived by timer-card from `alarm.ringing`:
that topic is retained but there is no retained "stopped" state, so after an app restart the card could
not know whether an alarm was still ringing, while the task list already owns that state (and
`stopAlarmSound()`'s re-seat-the-task logic). The card still counts the overrun by itself.

### Removed
`TimerCardDelegate`, the card views and their `findViewById`s in `MainActivity`, the card-writing
observers in `ObserverDelegate`, and the strip's drawing code in `phase-status-bar.kt`.
Run `scripts/apply-6.50.0-deletions.sh` after extracting the zip (`timer-card-delegate.kt`, and
`res/values/ids.xml`, which held only the strip's blink tag).

### Tests
`timer-card-test.kt` (20): card stack order and replacement, hand-hide rules, clock formatting and
rounding, strip ping-pong. `wake-rules-test.kt` unchanged (23).

### Verified / not verified
- **Run:** the new capability's pure code and `TimerCardController` compile against the real kernel;
  the real `WakeCoordinator` and real `TimerCardController` run together on the real `EventBus` — 73
  scenarios, including card shown, Dismiss and Preempt/Select pressed on the real controller and
  delivered back to the wake, the card removed synchronously on press even with no owner listening,
  stacking (alarm over wake over timer, and back), hand-hide for each kind (also for a controller built
  after the flag), long-press and ignored presses. The UI geometry guard passes (6/6); the architecture
  guard shows nothing new from timer-card (the two `WakePrefs` findings are from 6.49.0).
- **Not built, not run** (no Android SDK here): `TimerCardView`, the strip drawing and blinking, the
  moved layout's resource references (every one was checked to exist in design-system), `TimerCardPublisher`
  and its LiveData wiring, Hilt for the controller, the activity changes. Nothing was tried on a
  device. This release replaces all three cards at once — the timer card especially needs a careful look
  on the phone: Start / Pause / Cancel, the countdown, Next / Auto and INT (tap and hold), hold-Start
  to pause and close, the status strip (quota, delay, wait, blink), an expired alarm and Stop, hold
  key1 to hide, and a wake card.

## 6.49.1 — Wake: card in the timer card, Select / Preempt really select, equal tasks may preempt

Includes everything in 6.49.0. No database change, `versionCode` untouched.

### Fixed
- **The preempt card floated on top of the screen** (a see-through activity). It now takes the **timer
  card's own place**, exactly like an expired alarm: same card, alarm colour, same structure, same
  height, Dismiss + Preempt / Select. An expired alarm still wins the card; the wake card waits behind
  it. It is shown even if the timer card was hand-closed. Over the bus: task-wake publishes
  `wake.card-changed` (retained), the task list renders it and answers with `wake.card-answered`.
  The old `PreemptCardView`, its layout and the host activity's preempt mode are gone — run
  `scripts/apply-6.49.1-deletions.sh` after extracting the zip to remove the two retired files.
- **Tapping Select or Preempt selected nothing visible.** The select handler set the current task
  directly and skipped what a selection has to do. It now calls `TaskViewModel.setCurrentTask` — the very
  function a tap on a task's row uses — so the running timer is paused with its time saved, the notice
  state is reset, a hand-closed timer card is reopened and the selection is remembered. `TaskSelectRequest`
  lost its `pauseCurrent` flag (selecting always pauses first).
- **Preempt rule.** A wake may now preempt when its class is higher, OR the class is the same and its
  priority is the same or higher (a wake may take over from an equal). The current task is protected
  only by a higher class or, inside the same class, a higher priority. "Priority" is `rtPriority` for
  realtime and the task's own `priority` (its EEVDF weight, higher = more important) otherwise.
  `WakeRules.outranks` became `canPreempt` / `effectivePriority`.
- A pending card whose task was deleted is dropped instead of waiting forever.

### Changed
- The wake alert (sound + vibration) is started by task-wake when the card goes up and the app is on
  screen, refreshed text never re-rings it, and answering or clearing the wake stops it. In the
  background the notification stands in and the alert starts when the app opens.

### Verified / not verified
- **Run:** 23 unit tests of the rules (new `canPreempt` cases: equal, higher and lower priority per class)
  and the real `WakeCoordinator` on the real kernel `EventBus` with in-memory fakes — 53 scenarios,
  including the card being published and hidden, answered through `wake.card-answered`, refreshed (not
  re-rung) when the current task changes, background then open, and the new rule for fair and realtime.
- **Not built, not run** (no Android SDK here): the new card block in `activity_main.xml`, its rendering in
  `TimerCardDelegate`, and the call into `setCurrentTask` (which is what the row tap already runs). Nothing
  was tried on a device.

## 6.49.0 — Scheduled wake: a task can preempt the current one at a set time

Includes everything in 6.48.1. **Database change: version 32 → 33** (two NEW tables, nothing added to
`tasks`; migration `MIGRATION_32_33`). `versionCode` untouched. New capability `:capabilities:task-wake`.

### Added
- **Wake icon** (alarm clock) on every leaf task card, right of the moon. **Tap** opens the prompt,
  **hold** shows the wake's state (mode, due time, time left, profile, and whether it is waiting on the
  running task). It **blinks** orange while a wake is armed or waiting for an answer. Not shown on groups,
  links, hardlink placements or the third tab.
- **Prompt** (mode row on top, 2 × 3 number-only boxes below). *Alarm*: `Day Month Year` / `Hour Min Sec`
  (24 h), prefilled a minute ahead; past or non-existent dates are refused. *Timer*: the same boxes as a
  duration from now ("2 day 11 s" = Day 2, Sec 11); months and years are calendar months and years.
  Set / Cancel, plus Clear when a wake is armed.
- **Preempt card** (alarm-coloured card, Dismiss + Preempt) when a wake comes due:
  - Compared by scheduler class, stop > deadline > realtime > fair > idle; inside realtime the higher
    `rtPriority` wins; equal fair / idle / deadline never preempt each other.
  - The current task is the one in the timer card, running OR paused. If it is of equal or higher class the
    wake keeps waiting and is looked at again whenever the current task changes or the timer card closes.
  - If nothing is current the same card offers **Select**. A wake whose task is already current is cleared
    silently.
  - **Preempt** remembers the current task, pauses it and *selects* the wake task. **Nothing is started
    automatically** — the person presses Start.
  - The card rings the wake's profile (sound + vibration) until answered. Back leaves it pending; it comes
    back the next time the app opens. It survives an app restart.
- **Return**, like INT-A's "back": when the wake task ends (stops being current with nothing replacing it)
  the remembered task is selected again, paused, through the same placement (symlink / hardlink), with a
  "Returned to …" toast. If the person picks another task meanwhile, the pending return is dropped. A wake
  preempting a wake stacks. If the old task was deleted, finished, asleep or queued, nothing returns.
- **Unavailable wake task:** asleep → woken first, then the normal rule; queued behind a semaphore or hidden
  by its group → skipped with a notification; completed or deleted → cleared.
- **One-shot.** A wake is cleared once answered. Repeating wakes are for later.
- **Edit screen → Wake card** (leaf tasks): the wake's sound / vibration **profile** (Default / Notice /
  Alert / Custom, default Alert), the same dropdown as Task Config.
- **Settings → platform → alarm** (new page): *Re-arm wakes after reboot* (default on). Off: nothing is
  re-armed at boot, wakes are re-armed when the app is opened. **Missed wakes** (due while the phone was
  off) are always reported, whatever this says: a notification at boot and the card at the next open.
- Doze-immune: each wake is an `AlarmManager.setAlarmClock` entry, like the task timer.

### How it talks to the rest of the app — the event bus
New topics in `kernel/event-bus/topics.kt`, used instead of imports:
`wake.edit-requested`, `wake.state-requested`, `wake.armed-changed` (retained), `wake.alert-requested`,
`wake.alert-stop-requested`, `wake.profile-set`, request topic `wake.profile-query`, and the general
`scheduler.task-select-requested`. `CurrentTaskState` now also carries `symlinkId` / `membershipId`.
- **task-wake** (the whole feature: `WakeCoordinator`, receivers, host activity, scheduler, rules) imports
  no other capability but task-storage, and no capability imports it. Wired by one `@Provides` in
  `composition` and one `@Inject` in `ApplicationEntry`, as the project's guide prescribes.
- **Where other modules had to change, and why it could not be done over the bus:**
  - `task-list-screen`: the icon itself (`item_task.xml`, adapter) and a `TaskSelectDelegate` that answers
    `task-select-requested` (the list owns the current task, so only it can change it); the icon publishes
    topics, nothing more. `CurrentTaskOwner` also publishes the placement.
  - `add-task-screen`: the Wake card (it only asks / tells the profile over the bus).
  - `settings-screens`: the new alarm page + nav card. `settings-storage`: `WakePrefs`.
  - `sound`, `vibration`: two small subscribers each (`wake.alert-*`) + their manifests. The existing
    `alarm.ringing` could not be reused: it means "a timer expired" and multi-device sync acts on it.
  - `multi-device-sync`: `SyncSchema` excludes `task_wake` / `wake_return` — wakes are device-local.
  - `task-storage`: `TaskWake`, `WakeReturn`, `TaskWakeDao`, database v33.

### Not included
Wakes are not backed up and not synced (device-local, like the OS alarm they mirror). No snooze.

### Tests
`wake-rules-test.kt` (21): class ranking, preempt / wait / clear decisions, alarm and timer arithmetic
(leap years, month ends, invalid dates), text. The pure rules compile with a standalone Kotlin compiler and
pass.

### Verified / not verified
- **Run:** the real `WakeCoordinator` against the real kernel `EventBus` with in-memory fakes — 37 scenarios
  (nothing current, equal class waits then fires when the timer card closes, lower-class switch, preempt,
  return through the same placement, user takes control, stacked preempts, sleeping / queued / deleted /
  already-current wake tasks, background notification then card on open, profile over the bus, armed set).
  That harness is throwaway and is not part of the project.
- **Not built, not run** (no Android SDK here): Room (DAO, migration), Hilt wiring, the host activity and
  its theme, the layouts, receivers, AlarmManager, the notification, the adapter blink, the Edit and
  Settings screens. Nothing was tried on a device. `schemas/…/33.json` is written by the first build —
  commit it (`check_architecture.sh` rule 7 asks for it).
- `scripts/check_architecture.sh` already failed before this change (kernel file count 11 vs ceiling 9; 33
  cross-capability `*Prefs` imports). This change adds the same kind of finding twice (`WakePrefs`, shared
  with settings-screens like every other prefs object) and no new kernel file.

## 6.48.1 — Auto Scroll jumps in one step again (no visible slide)

Includes everything in 6.48.0. No database change, no sync change, `versionCode` untouched.

### Fixed
- **Selecting a task showed a fast slide:** the card first appeared right under the timer card, then
  moved to the bottom of the screen (above the add buttons). Cause: the follow-up checks of the new
  Auto Scroll ran in `View.post`, which can run *before* the layout that the jump requested. The
  check then found no running row, wrongly decided the chain was taller than the screen, and pinned
  the card to the bottom edge — after the first position had already been painted.
- The same ordering problem could shift the list a second time when the timer card appeared or
  disappeared (it resizes the list) while the walls were active.

### Changed
- Every follow-up step (the chain-fits check, the tall-chain pin, wall corrections after a layout
  or a far jump) now runs in a **pre-draw hook**: after the layout, before the screen is painted. If
  a step has to jump again it cancels the pending paint, so any number of steps shows only the final
  position. The normal case — chain fits — is the single `scrollToPositionWithOffset` jump of the old
  Auto Scroll, nothing after it.
- Range locking, wall stops and the symlink exception are unchanged.

### Verified / not verified
Not built and not run (no Android SDK here): the pre-draw hooks and the absence of the slide have
not been tried on a device. The pure range maths is unchanged (49 rule tests passed in 6.48.0).

## 6.48.0 — Auto Scroll frames the parent chain and boxes the list in while a task runs

Includes everything in 6.47.1. No database change, no sync change, `versionCode` untouched.

### Changed
- **Frame the chain.** When the running task changes and its row is not on screen, Auto Scroll
  now jumps so the ROOT ancestor's row is at the top and the rows down to the running task are
  visible (`task1 > task2 > task3` running shows `task1` first). Before, the running row itself
  went to the top and its parents were left above the screen. If the chain is taller than the
  screen the running task wins and is pinned to the bottom edge. Instant jump, no animation, never
  switches tab; if the running row is already visible nothing moves.
- **Walls while a timer runs.** The list can no longer be scrolled above the root row or below the
  running row. Between them it scrolls freely; a fling that reaches a wall stops there. With the
  root at row 172 and the running task at row 221, rows 172–221 are the whole scrollable range.
  Pause / stop, deselecting, collapsing the root group (the running row leaves the list) and turning
  the Auto Scroll switch off free the list again.
- **No more pull-back.** Auto Scroll used to react to every re-publish of the current task (it
  re-publishes during the countdown), so scrolling the running row out of view was undone. It now
  acts only when the running row or the timer-running state really changes.

### Behaviour to know about
- A running task with no parent (every task, when groups are off) is boxed to its own row: while
  its timer runs the list cannot be scrolled. Switch Auto Scroll off in the menu to scroll freely.
- When the box is shorter than the screen, the root row stays at the top and the rows that follow
  the running task are still drawn below it (hiding them would mean filtering the list).
- A symlink's "go to the real location" frees the walls until the running task or timer state next
  changes, so the explicit jump is not pushed back.
- Drill-down list style and the Completed tab are unchanged.

### Code
- `ScrollRangeRules` (task-storage, pure): box rows of a running row, far-jump target, pixel
  correction for the walls, bottom-pin offset. `ScrollRangeDelegate` (task-list-screen) reads row
  positions off the RecyclerView and applies them; it replaces `MainActivity.scrollToTask`.

### Tests
New `scroll-range-rules-test.kt` (18 tests): box of a grandchild / child / root task, siblings inside
the box, nearest root, unknown row, far jumps (172–221 example), any-row-visible, wall corrections,
box shorter than the screen, top wall wins, padding, convergence, bottom pin.

### Verified / not verified
The pure rules compile with a standalone Kotlin 2.0.21 compiler and all 49 tests of the three rule test
files (scroll 18, semaphore 22, sleep 9) pass. **Not built and not run** (no Android SDK here):
`ScrollRangeDelegate` and its wiring, and the on-screen feel — wall stops, fling handling, the
chain-taller-than-screen case — have not been tried on a device.

## 6.47.1 — App renamed "Scheduler" in every title

Includes everything in 6.47.0. No database change, no sync-protocol change, `versionCode` untouched.

### Changed
- **App name** (launcher, system app list): `app_name` "EEVDF Scheduler" → "Scheduler".
- **Toolbar title** on the main screen: was hardcoded "EEVDF Task Scheduler"; now the app's own
  label, so the toolbar and the app name can no longer drift apart.
- **Notification titles**: "Scheduler – call task switch", "Scheduler – call bubble active".
- **Settings** `about_eevdf` string: "About Scheduler" (the string is currently not referenced by
  any layout or code).
- **Bluetooth service name**: "Scheduler sync". It is only a label; phones find each other by
  `SERVICE_UUID`, which is unchanged, so older phones still connect.
- **Messages**: "not a Scheduler phone" (the protocol check itself is the `MAGIC` number, unchanged)
  and "This file does not contain Scheduler data". Nothing matches either string.
- **Log tag** `EEVDFAlarm` → `SchedulerAlarm` (alarm activity and foreground service). Anyone
  filtering logcat on the old tag needs the new one.

### Not changed
Package id `com.eevdf.scheduler`, Kotlin packages, database name, APK file name
(`eevdf-scheduler-v…apk`), the sync `MAGIC` and `SERVICE_UUID`, and text that names the
algorithm (the scheduler-class labels on the Edit screen).

### Verified / not verified
Not built and not run. The edits are string literals, plus the toolbar line, which now reads the
label with `applicationInfo.loadLabel(packageManager)` instead of a resource id because the
list-screen library cannot see the app module's resources.

## 6.47.0 — Group semaphore: a container admits only N children at a time

Includes everything in 6.46.1. **Database change: version 31 → 32** (four columns on `tasks`,
migration `MIGRATION_31_32`). `versionCode` untouched.

### Added
- **Semaphore card** on the Edit screen, in the same style as Quota / Sleep: a toggle and a
  slot count N (1–64, default 4). The card is visible only while "Assign as group
  (container)" is on. Turning the container off only hides it — the switch, N and every
  child's slot are kept, so turning it back on needs no reconfiguring. The queue is released
  only by switching the semaphore itself off.
- **Semantics follow a kernel counting semaphore.** Only N *direct* children (leaf or group;
  a child group costs one slot however much it contains) are visible and scheduled. The rest
  WAIT and are hidden exactly like sleeping tasks: no list row, no scheduling, no share of the
  sibling average, no effect on load / quota / stats. A waiting group hides its subtree.
  - A holder keeps its slot until its state changes: slept, marked done, deleted, or moved to
    another group. Pause, a finished timer, class or interrupt changes release nothing.
  - A freed slot goes to the oldest waiter (FIFO by arrival).
  - A child *arrives* — back of the queue — when created in the group, moved into it, woken
    from sleep, or un-done. A woken child does not get its old slot back.
  - Lowering N never evicts; raising N admits waiters at once.
  - Realtime / deadline children get no special treatment, as in a kernel semaphore.
  - A waiting task cannot be put to sleep. There is no override or "move to front".
  - Switching the semaphore on admits the oldest N existing children (by creation time);
    switching it off shows everyone and forgets the slots (N is kept).
- **`W: n` on the group card**, after `G` and `T` (`G: 1 | T: 2 | W: 4`). Shown only when the
  semaphore is on and n > 0.
- **Wait mode on the third tab** (tap the tab again, next to Completed / Sleep): waiting tasks
  in queue order with `Waiting · #n`. Mark done, plus long-press Edit / Delete (moving a task
  to another group sends it to the back of that group's queue). Clear Completed is hidden in
  this mode.
- **"Queued: waiting for a slot"** toast after saving a task into a full semaphore group.
- If saving an Edit would hide the current task (semaphore switched on over it, or moving it
  into a full group) its timer is paused and it is deselected first, as sleep does.

### Storage
- `tasks` gains `semaphoreEnabled`, `semaphoreLimit` (group) and `semaphoreHeld`,
  `semaphoreQueuedAt` (child). Added to `FROZEN_FIELDS` as the same narrow exception sleep
  used (read on every list refresh; sync carries the row as-is) — the justification is written
  next to the entry. Backup JSON carries all four (older backups load as "no semaphore").
- The holder is *stored*, not derived as "the first N by priority", so a newly arrived child
  with a better deadline can never bump a running one.
- Slot writes are column-targeted (`setSemaphoreSlot`, `admitFromQueue`,
  `resetSemaphoreChildren`); `TaskRepository.update` keeps the child fields from the database
  so a stale copy of a task cannot overwrite them. An admitted waiter is placed like a new
  arrival (vruntime = sibling average).
- `SleepRules.awake` / new `hiddenIds` now hide waiting tasks as well as sleeping ones, which
  is what makes every list, scheduler pass and share computation treat them as absent.
- Symlinks and hardlink placements hosted in a semaphore group are not governed; only real
  children take slots.

### Tests
New `semaphore-rules-test.kt` (22 tests): hiding, waiting-group subtrees, class-blind
queueing, first-enable admission by creation time, oldest-waiter-first, no eviction on a
lowered limit, raising N, child group = one slot, arrival at the back / no queue-jumping /
woken child gets no old slot, stale-state cleanup, wait-list order and positions, limit
clamp. `task-schema-freeze-test.kt` updated.

### Verified / not verified
The pure rules (`semaphore-rules.kt`, `sleep-rules.kt`, `Task`) were compiled with a
standalone Kotlin 2.0.21 compiler and all tests in `semaphore-rules-test.kt` and
`sleep-rules-test.kt` (31) pass. **Not built and not run** (no Android SDK / Gradle here):
Room schema generation (`schemas/…/32.json` will be written by the first build — commit it),
the migration, `TaskRepository`, the layout and all UI code, and no on-device check.

## 6.46.1 — Relative Lag becomes a ranking: small centred integers, one per group

Includes everything in 6.46.0. Display only; no database or sync change.

### Why
6.46.0 scaled each group's lag by its own slice, so any gap beyond about one slice hit the
clamp and groups showed `+2.5 +2.5 +2.5 −2.5 −2.5` — no way to tell them apart. RL is for a
person picking, by eye, which group needs attention, so it is now a ranking.

### Changed
- **RL is the group's rank among the groups of its sibling level**, as an integer centred
  on 0. The most-behind group gets the highest positive number; every group gets its own.
  The range adapts to the number of groups: 5 groups → `+2 +1 0 −1 −2`; 4 → `+2 +1 −1 −2`
  (even counts skip 0 so the halves stay symmetric); 2 → `+1 −1`; 17 → `+8 … −8`.
- **Order** = the scheduler's own lag, `(avgVruntime − vruntime) × weight`, measured against
  the whole fair-class sibling pool (leaf tasks and groups together). Only groups get a
  number; leaves shape the average but are not counted in N. Gap sizes don't matter, only
  the order.
- **Ties** (equal lag) are still given different numbers: the earlier virtual deadline (what
  the scheduler would pick first) gets the higher number, then the id, so the result is
  deterministic and independent of input order.
- Because it is relative, the sign means "more / less behind than its siblings", not
  "owed / in debt".
- Shown as a signed integer (`+2`, `0`, `-1`); `RL: —` for the only group at its level, a
  non-fair group, or a symlinked group. Colours are unchanged (positive / negative / zero).
- API: `EevdfScheduler.relativeLagRanks(siblingPool): Map<id, Int>` replaces `relativeLag`;
  `TaskDisplayItem.relativeLag` is now `Int?`. Builders compute the map once per level (the
  class-filtered builder caches it per level) from the visible siblings, so items hidden
  through a hardlink ACL are not ranked.

### Tests
`relative-lag-test.kt` rewritten: centred numbers for odd / even counts, 17 groups, gap size
irrelevant, no saturation, ties distinct and order-independent, deadline tie-break, weighted
lag decides, leaves not counted, lone group, completed / non-fair ignored, relative sign.
`relative-lag-facade-test.kt`: hardlink placement ranked under its host group, sleeping
groups excluded via `SleepRules.awake`.

### Verified / not verified
Not built and not run (no Android SDK here): no Gradle tests, no on-device rendering check.
Test expectations were worked out by hand.

## 6.46.0 — Relative Lag (RL) on group cards

Includes everything in 6.45.2. No database change (still version 31), no sync change.

### Added
- **Group cards show `RL: +1.5`** in the time-info row, in place of `VRT: …`
  (`TRT: …` on the left is unchanged; the metrics row below still shows the raw VRT).
  RL says how far ahead or behind the group is among its siblings:
  `RL = clamp(lag / group.timeSliceSeconds × (N / 2), −N/2, +N/2)`, with
  `lag = (avgVruntime − vruntime) × weight`, `avgVruntime` the weight-weighted mean of
  the sibling pool, and `N` the pool size including the group itself (6 siblings give
  −3…+3, 5 give ±2.5). Positive = behind the siblings (owed time, eligible); negative =
  ahead (ineligible); zero = at the average.
- **Pool** = one level: same parent, awake, not completed, fair class; leaf tasks and
  groups together. It is computed fresh per level at list-build time (never from the
  stored `Task.lag`, which is measured against a flat pool of every active task). A
  hardlink placement competes with its own vruntime among the siblings under its host
  group; items hidden through a hardlink ACL are not in the pool. The running entity is
  included, so N doesn't jump while something runs.
- **Placeholder `RL: —`** for a group alone at its level, a group outside the fair class,
  a symlinked group row, and any group row where RL isn't computed.
- **Colour:** behind (+) `relativeLagBehind`, ahead (−) `relativeLagAhead`; zero and `—`
  use the normal label colour. New tokens in `values/` and `values-night/` (the night
  values are the lightened green/amber already used for `rankRt` / `quotaTextWarning`).
  The colour is reset on every bind (views are recycled).
- Plain one-decimal formatting with an explicit sign; an exact (displayed) zero is `0.0`.
  RL ignores the unit-format setting.
- API: `EevdfScheduler.relativeLag(entity, siblingPool)` (pure, `null` when there is no
  pool of 2+), `EEVDFScheduler.relativeLag(entry, pool)` (Task wrapper),
  `TaskDisplayItem.relativeLag` (display-only, like `displayVruntime`).

### Refresh behaviour
RL refreshes exactly when a group's VRT does: group vruntime is written when a run
stops, pauses or expires (not on every tick), the list rebuilds, and every sibling card
rebinds because the field is part of the item. No new timers.

### Tests
`relative-lag-test.kt` (task-scheduling): balanced, hand-computed values, clamp, N = 1,
completed/non-fair exclusion, zero weight/slice, mixed pool and own-slice, weighted
average, sign vs. eligibility. `relative-lag-facade-test.kt` (task-storage): hardlink
placement as a pool entry, sleeping siblings via `SleepRules.awake`.

### Verified / not verified
Not built and not run where this was written: no Android SDK, so no Gradle tests and no
on-device rendering check. `check_architecture.sh` shows the same 33 existing import hits
and nothing new (plus the missing `31.json`, generated by your build);
`check_ui_geometry.sh` passes. Test expectations were worked out by hand.

## 6.45.2 — ACL page: = / - / + header symbols, tighter circle columns

Includes everything in 6.45.0. Layout only: same rules, data, builders and code.

### Changed
- The Inherit / Hide / Show column header is now `=`, `-`, `+` (the circles keep
  their word descriptions for screen readers; the intro text uses the same symbols).
- The three circle columns are 40dp wide instead of 56dp (`acl_radio_column_width`),
  so the circles sit closer together. Header and rows read the same value, so they
  stay aligned.

### Verified / not verified
Not built and not run. XML well-formedness checked.

## 6.45.0 — Hardlink ACL goes multi-level: rules at any depth, Inherit / Hide / Show

Includes everything in 6.44.0. No database change (still version 31).

### Changed
- **A rule can now sit on any item inside a hardlinked group, at any depth, and
  is inherited downward** (Nextcloud-style). Per item: no rule = Inherit, a Hide
  rule, or a Show rule; the deepest rule wins. 6.44.0 only covered the group's
  direct children. Existing 6.44.0 rows keep working as Hide / Show rules on
  direct children.
- **"Hide new children by default"** now applies to the group's DIRECT children
  that have no rule; deeper items follow their parent. It no longer needs rows
  written for every child: opening the ACL page writes nothing, and flipping the
  default affects every direct child that is still on Inherit.
- **Nothing inside a hidden group can be shown.** The page disables the circles
  under a hidden group ("Hidden by <group>"); a stored rule there stays but has
  no effect until the group is visible.
- **Builders** (Queue, Schedule, class-filtered Schedule, both drill-down
  levels) apply the door at every level below the placement, not just the first.
  Child counts and `childTotalRuntime` leave out hidden items at every depth, for
  the placement row and for plain group rows listed under it. Shares are
  recomputed for each level that has a hidden item, as that one pool.
- Deleting or promoting a task now drops every rule keyed by it, at any depth.

### Added (ACL page)
- One level at a time: tap a group's name to open it; the breadcrumb or the back
  arrow goes up. Each row has three circles (Inherit / Hide / Show) and a caption
  ("Shown (inherited)", "Hidden · set here", "Hidden by <group>"); collapsed
  groups say "N rules inside". Every tap saves immediately.
- A hosted hardlink placement is not opened: its inside is governed by its own
  ACL.

### Removed
- `TaskRepository.setMembershipChildHidden` / `ensureMembershipAclRows` (replaced
  by `setMembershipChildChoice(membershipId, childKey, AclChoice)`); the DAO
  queries `insertMissing` and `deleteChildUnderGroupDoors`.

### Verified / not verified
Not built and not run where this was written: only brace/paren balance and XML
well-formedness were checked. `membership-acl-test.kt` was rewritten for the new
semantics (rules at depth, default for direct children only, per-level shares,
`resolve`); the list builders themselves still have no tests (they need a
ViewModel).

### Known, not handled
The list builder stops at depth 64 (`MAX_TREE_DEPTH`), so rules deeper than that
cannot show; nested doors (a ref carries one door); stale rules after moving a
task to another parent; an open drill frame inside an item that then becomes
hidden; memberships and rules are not in backup.

## 6.44.0 — Hardlink ACL: hide chosen children of a hardlinked group, per placement

Includes everything in 6.43.1. Database 30 → 31.

### Added
- **Hide direct children through one hardlink placement.** A hardlink of a group
  used to show all of its real children. Each placement can now hide chosen
  DIRECT children (real tasks/groups, plus hardlink placements and symlinks
  hosted in the group). A hidden child is not deleted or changed; it still shows
  in its real location and in other placements. Only that placement's view changes.
- **Through the door, a hidden child behaves as if it never existed** for its
  siblings: not listed, not reachable by Next/rotate/jump/auto, not counted in
  child counts or `childTotalRuntime`, and sibling CPU shares are recomputed
  without it and its subtree (`DoorAcl.sharesFor`). Its own pinned/realtime
  share, quota and schedule class are untouched. Applies to Queue, Schedule,
  class-filtered Schedule and both drill-down builders.
- **Default for new children.** Each placement has `newChildrenHidden`
  (default visible). A child with no explicit row follows it; the ACL page writes
  explicit rows for every listed child, so changing the default later only
  affects children added afterwards.
- **Edit screen:** opened by long-pressing a hardlink row (`membership_id` extra),
  it shows Config / ACL tabs (ACL only when the item is a group). Config is the
  unchanged form. The ACL tab has the "Hide new children by default" switch and
  one "Visible" switch per child; switches save immediately, no Save button.
- **Links screen:** "Hide new children by default" switch when Hardlink is selected.

### Changed
- `TaskRepository.createHardlink(taskId, hostGroupId, newChildrenHidden = false)`.
- If the selected/running task becomes hidden through its door, the selection
  falls back to its real placement (`door-ref-guard.kt`), and run accounting
  credits the real chain instead of the hiding door.

### Database
- `MIGRATION_30_31`: new table `membership_acl(membershipId, childKey, hidden)`,
  composite primary key; `task_memberships.newChildrenHidden INTEGER NOT NULL DEFAULT 0`.
  `schemas/.../31.json` is generated by the first build — not included here.
- ACL rows are deleted with the placement, the group or the child
  (`deleteSymlink`, `deleteHardlink`, `forceDelete`, `deleteOrPromote`).

### Build
- `:capabilities:task-storage` gets `testImplementation(libs.junit)` and
  `kotlin("reflect")`. Its existing unit tests could not compile without them.

### Verified / not verified
NOT built and NOT run: no Android SDK where this was written. Only brace/paren
balance and XML well-formedness were checked. New tests (`membership-acl-test.kt`)
cover `isHidden` and the `DoorAcl` logic the builders call, not the builders.
`scripts/check_architecture.sh` reports the missing `31.json` until the first build.

### Known, not handled
Nested doors (a ref carries one door); stale ACL rows after moving a task to
another parent; an open drill frame inside a child that then becomes hidden;
flat mode (groups disabled) has no hardlinks so ACL does not apply; memberships
and ACL rows are not in backup.

## 6.43.1 — Sleep/wake and sync: two fixes found while testing them together

Includes everything in 6.43.0.

### Fixed
- **A sleeping task could wake up when the phones were updated one after the
  other.** The first time an updated phone saved a row, sync sent the new
  columns' default values stamped "now", which beat a real value (here
  `sleepUntilEpoch`) another phone had written just before. Sync now starts a
  new column as "no claim, current value" and sends it only when it truly
  changes (`SyncEngine.seedNewColumnClocks`). This applies to every column a
  future update adds, not just sleep. Regression test reproduces the rollout
  and failed before the fix.
- **A task put to sleep on another phone stayed on this phone's timer card.**
  A local sleep deselects the task; a sleep arriving by sync now does the same
  (`SyncReconcileDelegate.reseat` checks the awake list).

### Checked and unchanged
The three sleep columns sync with no sync-code change; a user not yet updated
parks them and applies them after updating; every phone running its own wake
pass settles on one value and goes quiet.

### Verified / not verified
61 sync tests, 9 wake-placement and 9 sleep-rule tests pass off-device. The
Android code (screens, Room migration) is not built.

## 6.43.0 — Task sleep / wake (moon button), merged onto the sync line

This is the sleep/wake feature (delivered separately as "6.38.0 task-sleep-wake"
and "6.38.1 sleep-card-toggle-switch", both built on 6.37.1) merged onto 6.42.0
by a three-way merge against 6.37.1. Those two version numbers collided with the
sync releases, so the feature is renumbered here as one release.

### Added
A moon button at the far-left edge of every task and group card. Tapping it
hides the item for the length set in the new **Sleep** field on the Edit screen
(same `NdNhNmNs` text format, 1s–365d and live preview as Quota Limit). The
Sleep card has an on/off switch like Quota Limit: OFF (default) = no sleep time
and the field is hidden; ON reveals it, and an empty or invalid time is rejected
on save. Sleeping a running task stops its timer first.

A sleeping task behaves as if it did not exist: no list row, no scheduling, no
share of the sibling average, CPU shares, or DL/RT/quota maths; symlinks and
hardlink placements vanish with it. Sleeping a group hides its whole subtree
without writing to the children.

**Wake placement** follows Linux `place_entity()` for a woken task: the lag it
slept with (clamped to ±one time slice) is restored with the `(W+w)/W`
compensation, so sleeping can neither erase debt nor discard credit. A child
whose own timer ran out while its group slept is placed right after the group
wakes. There is no alarm: a task is hidden while its stored wake time is ahead,
and the foreground 1 s tick (and resume) runs the wake pass.

The third tab gains a pop-up (tap it while selected): **Completed** or **Sleep**;
Sleep lists sleeping items soonest-first with a "Wakes in …" countdown, and the
moon there wakes the item now.

### Storage
Schema 29 → 30: `sleepDurationSeconds`, `sleepUntilEpoch`, `sleepLag` on
`tasks` (a justified exception to the freeze, recorded in TaskSchemaFreezeTest).
Backup JSON carries them. **Room writes `schemas/…/30.json` on the first build —
commit it.**

### Merge notes (what changed relative to the standalone feature)
- Dropped the feature's edit to `task-field-classification.kt`: that file was
  removed in 6.38.0 (sync now discovers columns itself; the three new columns
  sync like any other, nothing to register).
- `sleep-delegate.kt` called `triggerSyncExport()`, which no longer exists. The
  call was removed: `sleepTask` / `wakeExpired` already publish `task.saved`.
- `TaskRepository.recalculateScheduleCache` (6.39.0) now uses the awake-only
  task list, exactly like `refreshAllAndReturn`, so a sleeping task cannot skew
  the order other users compute after a sync.
- Freeze-test help text no longer names the removed `SyncFieldGuard`.
- 3 new sync tests: sleep columns reaching a user that has not updated yet; a
  task from an old build arriving with the sleep columns defaulted; every user
  waking the same task settling on one value and then going quiet.

### Known, not caused by this merge
`TaskSchemaFreezeTest` fails on the original 6.37.1 as well: its list has 53
frozen columns, the entity has 59 (six load-average columns were never added to
the list). With sleep it is 56 against 62. Left for you to decide.

### Verified / not verified
Ran off-device: the feature's own tests (62 scheduler incl. wake placement, 9
sleep rules), 60 sync tests, and a parse check of all 25 changed Kotlin files.
Not built: the Android code (Room migration, screens, layouts).

## 6.42.0 — One alarm across phones: stop everywhere, Swarm / Handover, background sync (build 3 of 3)

### Why
Timer state synced, but an alarm is local: stopping it on one phone wrote
nothing shared, so the other phone kept ringing. (Sync also deliberately left
a ringing alarm alone.)

### Added
- **Stop on one, stop on all.** A shared alarm record (task + run start)
  carries "stopped" to every phone (within a second or two over the live
  Bluetooth link), where it stops exactly like the Stop button. Works for every
  stop path: in-app, notification, full-screen alarm, the 1-hour limit, and a
  stop in another Android user of the same phone.
- **Ring modes** ("When a timer ends" on the sync screen; one setting for all
  phones): *Swarm* (default), every phone rings; *Handover*, only the phone
  that last started, paused or changed a timer rings, the others show the
  alarm silently and stop with it. A phone that cannot reach the ringing phone
  rings anyway. An alarm already stopped elsewhere does not ring.
- **Keep syncing when the app is closed** (Bluetooth section, off by default):
  a background service with a permanent silent notification keeps the link up,
  merges what arrives, and schedules or cancels this phone's alarm to match a
  timer started or paused on the other phone.
- **Duplicate history guard:** a run credited on both phones leaves one entry,
  the same one on every phone.
- Topic `alarm.should-ring-requested`; `AlarmRingingEvent.silent`.
  Permission `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
- 9 tests with the real event bus and sync engine (57 total).

### Changed outside sync (small)
- alarm-ringer asks the ring question at expiry (1 s timeout means ring).
- sound and vibration skip an alarm marked silent.

### Fixed
- SYNC-ARCHITECTURE.md had lost its "6. Bus topics" heading in 6.40.0.

### Not verified by a build
The background service, alarm-ringer change, coordinator wiring and screen
were type-checked (alarm-ringer: reviewed by reading) only. Background sync
between Android users of one phone depends on Android and is untested.

## 6.41.0 — Bluetooth: live link, changes cross in about a second

### Why
A timer start took up to a minute or more to reach the other phone: exchanges
ran on a once-a-minute timer, only one phone was allowed to dial, and every
exchange opened a new Bluetooth connection.

### Changed
- **One live connection** while the app is open on both phones. A save (timer
  start, pause, any task change) is written to the sync folder 0.4 s later and
  sent across at once; either phone can start it. Requests during a transfer
  are folded into one more. Target: 1–2 s from tap to the other phone. On the
  test link a round took 2 ms; the radio adds its own time.
- **Battery:** the link is silent between changes except a 1-byte keep-alive
  every 25 s, and closes when the app leaves the screen. A phone dials as soon
  as its app opens, so retries are rare: 30 s, doubling to 5 min (was 1 min
  doubling to 10). Either phone may dial; if both do at once, both keep the
  same link.
- **Card writes while connected:** each save is written to the card within
  0.4 s while a link is live (the 5-minute batching still applies without one).
- **Protocol version 2.** Update BOTH phones: a phone on 6.40.0 is told
  "different sync version".

### Added
- `DeviceSession` (live link) and 5 tests: a change on either phone crossing
  without reconnecting, both phones asking at the same moment, a burst of 50
  requests costing at most 2 rounds, an idle link surviving on keep-alives, and
  a link ending cleanly when the other phone leaves.

### Not verified by a build
The link and coordinator changes were type-checked against stubs; the
protocol is tested over in-memory pipes, not over a real Bluetooth socket.

## 6.40.0 — Sync between two phones over Bluetooth (build 2 of 3)

### Added
- **"Another phone (Bluetooth)"** on the Multiuser Sync screen: choose a phone
  already paired in Android's Bluetooth settings, on both phones. While the app
  is open on both, they exchange changes about once a minute and on Sync Now.
  Every Android user on each phone takes part through the shared sync folder.
- **How it works:** Bluetooth copies the sync folder's journal, snapshot and
  ack files between the phones (`DeviceExchange`); the normal sync reads them.
  No change to how data is merged. Each phone is the authority for its own
  users' files; copies on the other phone are only deleted after the originals
  were. An interrupted exchange continues where it stopped.
- **Clock check:** the phones measure their clock difference on every exchange;
  above 2 s the sync screen and event log say so (timers would look off).
- Topic `sync.device-exchanged` for the event log. Permission
  `BLUETOOTH_CONNECT` ("Nearby devices"), asked when you switch it on — once in
  every Android user that should take part. Bluetooth is optional
  (`required="false"`).
- 10 tests: two simulated phones over a pipe — changes both ways, a timer
  started on one phone stopped on the other, nothing sent when up to date, a
  link cut mid-transfer, deletions following the home phone only, a phone that
  lost files gets them back without the home phone deleting anything, a late
  phone catching up from a copied snapshot, clock measurement, a slow clock
  losing nothing, and unsafe file names rejected.

### Limits
- Both phones need the app on screen; no background listening yet (with build 3).
- Exactly two phones.
- The radio code (`bluetooth-link.kt`), the coordinator wiring and the screen
  were type-checked against stubs only — never run. The exchange protocol is
  tested; the Bluetooth socket under it is not.

## 6.39.0 — Sync writes only what changed: local scheduler values, confirm-then-delete, batched pushes

Includes everything in 6.38.2 (journal cleanup fix). Named 6.39.0 rather than
6.38.3 because it adds behaviour, not only fixes.

### Why
Measured against the real schema: every pause rewrote `lag`, `eligibleTime`
and `virtualDeadline` of ALL active tasks, and those travelled through sync
(~40 KB per start/stop with 200 tasks); snapshots were rewritten every 2 MB of
journal regardless of database size; every save was pushed to the card.

### Changed
- **`tasks.lag / eligibleTime / virtualDeadline` are no longer synced.** Each
  user recomputes them after a merge (`TaskRepository.recalculateScheduleCache`,
  one transaction, only changed rows). The update trigger now fires only when a
  shared column really changed, so Room's all-column `@Update` no longer marks
  rows dirty. Card writes per start/stop: 40 KB → ~1 KB (simulation).
- **Confirm-then-delete.** Every member publishes a tiny ack (how far it has
  read in each journal). A journal file is deleted once a snapshot covers it
  and every member has confirmed it; a member silent for 3 days is no longer
  waited for and catches up from the snapshot.
- **Snapshots only when they pay for themselves:** after the journal written
  since the last one reaches 4× its size (min 2 MB). Total writes ≤ 1.25× the
  real changes for any database size.
- **Pushes are batched:** idle 5 min / at most every 15 min / immediately on
  leaving the app (was: 0.8 s after every save).
- **Journal files are 128 KB** (was 512 KB): finer deletion.
- **Compact bookkeeping:** partial index for baseline rows, compact per-column
  clocks for `tasks`.
- **Chunked, compressed first sync:** history is handed to the card batch by
  batch (the outbox no longer holds it all, which left ~10 MB of unused space in
  the database file) and large batches are written as compressed frames.
  Update every user before the first big sync: builds before this one skip
  compressed frames.

### Added
- **Self-check:** members at the same point in the journals compare a
  fingerprint; a difference triggers a fresh snapshot and a 24 h merge of the
  others' snapshots (never removes data). Reported in the event log.
- `ScheduleCache` partial entity + `TaskDao.updateScheduleCache`.
- Tests: local-only columns, Room-style full-row updates, compressed first
  sync, snapshot amortisation, ack-based deletion, absence cut-off, drift
  detection and repair, no false alarms (33 total).

### Measured (simulation, not a phone)
Per start/stop: 118 KB (old) → 1 KB. One week of 1,500 cycles with a second
user absent: 1.3 MB in 10 files; the absent user catches up in one read.
Database growth from sync bookkeeping: +295% → +102%; local page writes: ~10× → 1.7×.

### Not verified by a build
New Room partial-entity `@Update` and the coordinator/UI were type-checked
against stubs only. Expect small compile errors on the first Gradle build.

## 6.38.2 — Journal files were never deleted while the app was in daily use

### Fixed
Old journal files piled up on the SD card without limit for any user who used
the app regularly (measured: 65 files / 32 MB after a simulated week of heavy
use). Cleanup waited until the newest snapshot was 48 h old, but a busy user
writes a new snapshot every ~2 MB, so that never happened. Each journal file
now has its own clock, started when the file is closed, and is deleted once it
is covered by a snapshot AND 12 h old. Measured after the fix: a flat ~3 MB on
the card (5 journal files + 2 snapshots) across the same week. Files from an
earlier build start their clock on first run, so the existing backlog clears
about 12 h after the update.

A user who does not open the app for longer than that catches up from the
snapshot instead of the journal (verified: week-long absence, all data equal,
2 s instead of 18 s on the test machine). The grace period was shortened from
48 h to 12 h.

### Known, not fixed here
Every task pause rewrites the three derived scheduling values of ALL active
tasks, and those travel through sync (about 40 KB per start/stop with 200
tasks). Keeping them local to each user would cut that to ~1 KB; pending
approval. Also pending: compact the per-row bookkeeping that grows each user's
own database.

## 6.38.1 — Fix crash on every task save when sync is installed

### Fixed
`android.database.sqlite.SQLiteConstraintException: UNIQUE constraint failed:
_sync_dirty…` killed the app on the first task write. The change-capture
triggers used `INSERT OR REPLACE`, but SQLite lets the statement that fires a
trigger override the conflict clause of statements inside it, and Room's
generated `UPDATE OR ABORT` / `DELETE` / `INSERT OR ABORT` all specify one. An
UPDATE marks the row twice (old and new key), so the second mark became a
constraint violation. The triggers now use an update-then-insert-if-absent
pair that cannot conflict whatever the outer statement says. The trigger text
is rewritten automatically the next time the app starts (`SyncEngine.init`).
The unit tests missed it because they wrote with plain SQL; a regression test
now writes the way Room does and was confirmed to fail on the old triggers.

## 6.38.0 — Multi-user sync and restore rebuilt (build 1 of 3)

### Why
The whole-database-file sync could erase everyone's data from an empty or
stale user, crashed/restarted the app on every received change, could be torn
by a write cut short, broke between app versions, and could collide with a
restore. Full description: `docs/manual/SYNC-ARCHITECTURE.md`.

### Changed
- **Sync is now a change journal.** Each user keeps their own database; only
  small stamped lines describing changes are appended to the shared folder
  (one file per user, append-only, checksummed). Merged into the live
  database — no file swap, no restart. Newest change wins, per column for
  `tasks`. An empty user can only add.
- **Restore no longer replaces the database file or restarts the app.** It
  merges the backup's rows through the same engine, with two modes: *Add
  missing* (changes nothing you have) and *Replace*. Works with a backup from
  any app version. Sync and restore share one lock.
- **Automatic safety copies** before every restore and before first joining;
  the last five can be restored from the Data & Backup screen.
- **task-list-screen no longer imports multi-device-sync** (flagged debt since
  v6.10.8). Toolbar dot, sync tap and "data changed elsewhere" are bus topics.
  The "Sync received — reloading…" restart is replaced by
  `SyncReconcileDelegate`, which re-reads the timer in place.
- **Settings are per user**; they are no longer copied between users by sync.

### Added
- Topics: `sync.status-changed`, `sync.now-requested`, `sync.local-published`,
  `sync.remote-applied`, `sync.failed`, `sync.maintenance`,
  `backup.restore-requested`, `backup.restore-finished`, and the request topic
  `backup.safety-copies-requested`. Every sync step shows in the event log.
- `SyncCoordinator` (injected singleton) replaces the `MultiUserSyncManager`
  global object and `TaskSavedSyncHandler`.
- 24 JVM unit tests running the real merge SQL against SQLite
  (`sqlite-jdbc`, test-only).

### Removed
- Topics `backup.import-requested` and `task.conflict-detected`; the conflict
  dialog; `SyncFieldGuard`, `TaskFieldClassification` (+ test), `SyncConflict`,
  `SyncState`, `SyncWriteStats`. Run `scripts/apply-6.38.0-deletions.sh`.

### First run (important)
Update the app in **every** Android user first. Then switch sync on first in
the user whose data is most up to date; then in the others. A user whose copy
is old should choose *Shared only* when asked.

### Not verified by a build
This release was written without access to an Android build. The merge engine
is unit-tested; the Android-facing files were type-checked against stubs only.
Expect to fix small compile errors on the first `./gradlew assembleDebug`.

## 6.37.1 — Quota chain now collapse-independent (real fix, not display-based)

### Fixed
6.37.0's fix read the ancestor chain off the currently-rendered display
list — correct at any hardlink depth, but a collapsed ancestor anywhere
above the selection removes it (and everything below it) from that list
entirely, so the chain came back empty and the bar fell back to neutral —
for real tasks and hardlinks alike, at whatever depth the first collapsed
group happened to sit. Quota state doesn't stop existing just because a
folder is collapsed; reading from something collapse-PRUNED was the wrong
source, not a small bug in how it was read.

Replaced with `findAncestorChain`: a direct depth-first search over the
FULL real + membership tree from root (the same `EEVDFScheduler.withMemberships`
data and door-threading the list builders use), with NO collapse-based
pruning at all. A hardlink or symlink nested inside another hardlink's
position is resolved by finding the actual path through the tree that
reaches it — not by re-deriving door logic independently a third time.

## 6.37.0 — Quota ancestor chain now read from the display list (Option B)

### Fixed
`TaskInstanceRef.ancestorChain` only resolved ONE hop of placement-aware
traversal correctly (a hardlink/symlink's own host), then fell back to
walking real `parentId`s above that. Correct for a single hardlink; wrong
the moment two or more were stacked (a host group only reachable via
another hardlink) — the walk silently left the path actually on screen and
reported an unrelated branch's quota state, which is why severity appeared
to behave arbitrarily at multi-hop depth (landing on segment 1 or slamming
to segment 7 fast with nothing in between).

Replaced with `ancestorChainFromDisplayLists`: reads the chain directly off
whichever on-screen list (Schedule or Queue tab) currently renders the
selected instance, instead of re-deriving it from the task graph a second
time. The list builders already thread the correct door through arbitrary
depth — any mix of real/hardlink/symlink hops — because that's what they
already have to do to draw a row in the right place at all; depth 3 and
depth 100 now cost the walk nothing extra, since there's only one
implementation of "find the ancestors" left, not two that can disagree.

Removed the now-unused graph-walking `TaskInstanceRef.ancestorChain` —
deliberately not kept around as a fallback, since leaving the disproven
approach in place only invites it to be reached for again later.

## 6.36.5 — Corrected fast-blink threshold to 128x (doc fix, code was already right)

### Fixed
The fast-blink threshold constant was already correctly set to 128x, but
its surrounding doc comments still described 64x as the fast-blink point —
a real inconsistency between what the code does and what it claims to do.
Corrected: 64x–127x blinks segment 7 at the normal rate (same as segments
1–6); 128x and above switches it to the fast rate.

## 6.36.4 — Fixed compile error: unsafe call on nullable BlinkHandle

### Fixed
`currentHandle.intervalMs` in one `when` branch didn't compile — Kotlin's
smart-cast from the earlier `currentHandle == null` branch doesn't carry
across to a separate branch condition. Changed to a safe call
(`currentHandle?.intervalMs`); no behavior change, since that branch is
only reached once the prior one has already ruled out `currentHandle` being
null.

## 6.36.3 — Fast blink past 64x overage

### Added
Once the worst overage anywhere in the ancestor chain reaches 64x, the
blinking segment switches from the normal 700ms toggle to a faster 250ms
one — "off the end of the scale" now reads as faster, not as stuck at the
same rate no matter how bad it gets. This can only ever affect the last
(7th) segment: reaching 64x overage always computes segment index 6 on its
own, so there's no code path where the fast blink shows on an earlier
segment.

## 6.36.2 — Blink changed from fade to hard on/off (red / neutral)

### Changed
Replaced the alpha-fade animation with a discrete two-state toggle: "on" is
the quota-red color, "off" is the same neutral track color the bar already
uses for "nothing active" — not a fade to transparent/black. Implemented as
a small self-rescheduling toggle (700ms per half-cycle) rather than
Android's `Animation` system, since that only interpolates continuously and
can't express a hard cut between two fixed colors. Added `ids.xml` for the
tag key used to track which segment is currently toggling.

## 6.36.1 — Fixed blink never appearing: segments rebuilt every second

### Fixed
`buildPhaseStatusSegments` tore down and recreated all 7 segment views on
every call — and this bar refreshes every second, on every quota tick. A
blinking segment's animation restarted from full opacity every single time
its View was recreated, so it could never actually complete a visible fade.
Segments are now created once and updated in place on every later call;
the blink animation is only (re)started when the blink target actually
changes, not on every refresh. This also removes the "tear down all 7,
then rebuild" window entirely, which was a plausible source of the
inconsistent/partially-stale colors also reported.

## 6.36.0 — Quota-overage blink on the phase-status bar

### Added
When the phase-status bar has nothing else to show (exactly `[QUOTA]`
active — no delay/wait mixed in), one segment now slowly pulses to indicate
overage severity: the root-to-current ancestor chain (placement-aware, same
as the existing quota-exhaustion check) is walked, the WORST overage ratio
found anywhere in it is taken (not just the selected task's own — a distant
ancestor at 8x correctly outweighs the task's own 2x), and each doubling of
that ratio advances the blinking segment one further: 1x → segment 1, 2x →
segment 2, 4x → segment 3, capped at segment 7. Any other active state
(delay/wait) disables blinking entirely and reverts to the existing static
bar — the gate is checked before the severity calculation, not after.

## 6.35.2 — Centralized the door: TaskInstanceRef.of() ignored inherited membership

### Fixed
`TaskInstanceRef.of(item)` — the factory every call site uses to build a
ref from a row — only ever read a row's OWN direct `membershipId`, never
falling back to `entryMembershipId` (the door a leaf inherits from an
ancestor hardlink placement it's merely nested inside). `matchesInstance`
had the identical gap on the comparison side. Only one call site
(`onRunClick`) had ever manually combined the two fields correctly — every
other consumer of `.of()`, and the comparison function itself, disagreed
with it. A ref could be built correctly at the moment of selection and then
fail every subsequent "is this the one" check, because the type's own
factory and its own comparison function used different rules than the one
place that built it right.

Fixed centrally, once, in the type itself — `.of()` and `matchesInstance`
now both use the same combined-door logic — instead of requiring every
caller to remember to combine `membershipId ?: entryMembershipId`
correctly on its own, which is exactly how this was missed for as long as
it was. Simplified `onRunClick` to just call `TaskInstanceRef.of(item)`
directly now that the type itself gets this right.

## 6.35.1 — The actual dominant bug: field-refresh calls silently reset placement

### Fixed
Every place that updates a field on the ALREADY-selected task (tick, pause,
reset, expiry, notice reset, post-run vruntime credit) calls
`currentTaskOwner.set/setAsync` again — and the default parameter recomputes
"real" every time, since it has no way to know these are refreshes rather
than a real switch. Two of these fire constantly:

- **The per-second tick observer** — every single tick while any timer
  runs was silently resetting the placement back to real. This is almost
  certainly why a hardlink selection appeared to "become real" the moment
  Start was pressed — the tick fires within the same second.
- **The expiry observer** — reset to real at the exact moment accounting
  matters most, explaining "when it expires it credits the real task."

Also fixed the identical pattern in `pauseTimer`, `resetTimer`,
`NoticeStateMachine`'s pause-phase reset, and the post-run vruntime-credit
refresh — all now explicitly preserve `currentInstanceRef.value` instead of
letting the default silently overwrite it.

**A third, entirely separate mechanism** with the same bug: phone-call
interrupt handling (`CallSwitchDelegate`) has its own `savedTaskBeforeCall`,
never touched by the earlier interrupt-delegate fix — same fix applied,
`savedRefBeforeCall` added alongside it.

**`jumpToFirst`** was discarding the found row's placement by grabbing
`.task` directly instead of building a ref from the whole row.

**Cold-start / cross-device recovery** (`StartupRecoveryDelegate`,
`TaskViewModel`'s dead-Activity recovery): a bare DB query has no placement
info of its own — now falls back to whatever was persisted for that same
task, instead of defaulting to real. One of these had a compounding bug:
it defaulted to real AND then immediately re-saved that wrong "real" back
into the persisted preference on the very next line — permanently
destroying a correctly-saved placement on every cold start.

## 6.35.0 — No bare task id may mean "the selected/running one," anywhere

### Fixed
Found via a screenshot showing a real task and its hardlink both displaying
a live "00:02" countdown simultaneously: `TaskAdapter.runningTaskId` was a
plain `String?`, matched by bare task id (`task.id == runningTaskId`) —
completely separate from all the `TaskInstanceRef` work in 6.34.0, and never
touched by it. Every row sharing that task id — real, hardlink, or symlink —
lit up as "running" together, because the one signal deciding that was never
placement-aware to begin with. This was the actual visible bug the whole
`TaskInstanceRef` effort had been chasing.

### Changed
Applied the same rule everywhere this pattern was found in the adapter
layer, not just the one spot: `runningTaskId` → `runningInstance`,
`selectedTaskId` → `selectedInstance` (tap-highlight, same bug shape), both
now `TaskInstanceRef?`, matched via `TaskDisplayItem.matchesInstance` (exact
placement) instead of bare id. `positionOf` gained a placement-aware
overload alongside its existing bare-id one (kept separate — the bare-id
version is still legitimately used by the unrelated notice-phase mechanism).

**Persisted selection** (survives app restart) had the identical gap in
storage form: only the task id was ever saved, so a hardlink/symlink
selection reverted to the real placement after every reboot — including the
*read-back* path on cold start, which is worth calling out on its own,
since it would have silently undone the fix even after fixing the save
side. Added two more optional preference keys (membership id, symlink id)
alongside the existing one; old saved prefs with only a task id simply mean
"no membership/symlink" — safe, no migration needed.

### Explicitly not touched
Vruntime/quota per-hardlink accounting — confirmed working correctly and
intentionally left exactly as it is; this pass was scoped only to
selection/running-state representation.

## 6.34.3 — Fixed missing door propagation in the class-tab builder

### Fixed
`buildFilteredScheduleList` (the Deadline/Realtime/Fair tab builder) never
threaded the "door" (which hardlink placement, if any, a row was reached
through) down its recursive walk at all — a leaf merely nested inside a
hardlinked group's subtree had no way to record that, and silently fell
back to the real placement the moment it was selected. This was a separate,
concrete gap from the current-task/ref race fixed in 6.34.2 — likely the
actual remaining cause of "hardlink with a clean quota chain still shows
red." Fixed by threading the door through `render`/`renderOwnedSubtree` the
same way the older, pre-existing list builders already do it correctly.

### Known related gap (pre-existing, not introduced here)
There is no equivalent mechanism anywhere in the app for a leaf nested
inside a *symlinked* group — only hardlink placements have a "door" concept
today. A symlink pointing at a group and expanded to show its real children
has no way to record that inheritance either.

## 6.34.2 — Fixed a race between current-task and its placement ref

### Fixed
`CurrentTaskOwner.set`/`setAsync` updated `_current` before `_instanceRef`.
Since a `MutableLiveData` notifies its observers the instant its value is
set — synchronously for `.value =`, and in call-order for `postValue` on the
same thread — anything observing `currentTask` (like the quota-exhaustion
refresh) could fire and read `currentInstanceRef.value` one step too early,
seeing the PREVIOUS placement instead of the one just selected. This is what
caused both regressions reported after 6.34.0: a hardlink with a clean
quota chain still showing red (stale ref from before), and a real task's
exhausted-parent indicator only appearing after the task actually ran
(waiting for a later, coincidentally-correct refresh). Fixed by setting the
ref first, the task second, in both functions.

## 6.34.1 — Fixed TaskInstanceRef visibility compile error

### Fixed
`TaskInstanceRef` and its extension functions were `internal`, but
`TaskViewModel` (a public class) exposes them through public members
(`currentInstanceRef`, `setCurrentTask`) — Kotlin doesn't allow a public
declaration to expose an internal type. Made `TaskInstanceRef` and its
extensions public to match the visibility of what already exposes them.

## 6.34.0 — TaskInstanceRef: placement-aware selection (permanent link fix)

### Added
`TaskInstanceRef` (task id + symlinkId + membershipId) — reuses the same
identity triple `TaskDisplayItem`/the RecyclerView diff callback already use
for row identity, promoted to a first-class concept. `CurrentTaskOwner` now
tracks this alongside the bare `Task` (`vm.currentInstanceRef`), so "what's
selected" can finally answer not just *which task* but *which placement of
it* — a real task, or a specific hardlink/symlink.

This closes one root cause behind four independent-looking bugs that were
all the same underlying gap:

### Fixed
- **Quota-exhaustion indicator** walked the wrong ancestor chain for a
  linked selection (used the real task's own parent instead of the actual
  placement's host).
- **Tap-to-run** discarded placement context immediately for symlinks (never
  handled at all before this) and only partially for hardlinks.
- **Interrupt jump/return** (`InterruptDelegate`) saved a bare task id as
  "what to return to," so returning from an interrupt always landed on the
  real placement, never the hardlink/symlink actually running before the
  interrupt (in-memory only — a return-to saved right before a reboot still
  falls back to the real placement, since there's no DB column for the
  placement yet).
- **Alarm/expiry re-seat** (`stopAlarmSound`) had the same loss — now
  captures and restores the placement active at the moment of expiry.
- **"Next"/"Global Rotate"/"Auto"** (`rotateSiblings`, `rotateGlobal`,
  `selectAutoNextTask`) matched "current" by bare task id, which could
  anchor on the wrong occurrence when a real task and a link to it were both
  on screen, and could land on/return the wrong placement too. All three now
  match and land by exact placement.

### Known remaining gap
The DB has no column yet for persisting *which placement* an interrupt
return-to was saved through — only the in-memory case is fully fixed. A
schema change would be needed to close this the rest of the way.

## 6.33.4 — Fixed timer-card flicker on alarm stop

### Fixed
`stopAlarmSound()` cleared the "alarm ringing" flag before re-seating the
task that triggers the card's normal (Start/Pause) content. That left a
brief window where neither "alarm ringing" nor "task selected" was true —
read as Hidden, closing the card — until the very next line re-seated the
task and reopened it. That close-then-reopen was the flicker. Re-seating
the task first, then clearing the alarm flag, means a task is already
selected the moment the flag clears, so the card goes directly from
expired to its normal content in one step. No button or functional
behavior changed — this is a statement-order fix only.

## 6.33.3 — Phase-status bar always drawn, neutral when idle

### Changed
The strip no longer goes `INVISIBLE` when nothing is active — it now always
draws all 7 segments, same size either way, using the neutral `divider`
track color at rest (same tone the card's other progress bars already use
for "nothing here yet") instead of disappearing. Same principle as a plain
`ProgressBar` always showing its empty track at 0%.

## 6.33.2 — Matching reserved space on the expired/alarm card

### Fixed
Added an inert spacer of the same height/margin as `viewPhaseStatus` to the
expired/alarm block, so the timer card doesn't change overall height when
it swaps between the countdown and expired/alarm states. Purely a layout
matcher — this block doesn't run notice/quota state, so nothing is wired to
the spacer.

## 6.33.1 — Phase-status bar reserves its space when empty

### Fixed
Switched from `GONE` to `INVISIBLE` when no state is active, so the strip's
space stays reserved on the card instead of collapsing and shifting the
button row up/down as states come and go.

## 6.33.0 — Generalized phase-status bar; quota-exhaustion indicator

### Added
`viewPhaseStatus` (the timer card's status strip, previously hardcoded to
NOTIFICATION delay/wait only) is now a general-purpose indicator any feature
can report through. It's built as 7 fixed segments; when more than one
state is active at once, colors ping-pong across the 7 segments in a fixed
priority order (quota outermost, wait innermost) rather than picking just
one to show.

New: quota-exhaustion detection, checked from the root of the task tree down
to the currently-selected task — the first exhausted ancestor found (own
task included) lights the strip red; nothing below that ancestor needs
checking once one is found.

### Changed
Moved the strip from the bottom edge of the Next/Start/Int button row to
above it. Colors now come from real design-system tokens
(`quotaBarExceeded`, `timerYellow`, `timerGreen`) instead of hardcoded hex.

## 6.32.2 — Fair tab no longer "owns" a subtree

### Fixed
The "owned subtree — show everything inside unconditionally" rule (built for
Deadline/Realtime-owned groups, e.g. a group whose own class is Deadline
showing its entire contents regardless of each child's own class) was
accidentally also firing for plain Fair-class groups, since Fair is every
ordinary group's default class. On the Fair tab this dragged in Deadline/RT
descendants unfiltered. Only Deadline/Realtime can trigger unconditional
full-subtree inclusion now — a Fair-class group always recurses through
normal relevance filtering, same as any other plain container.

## 6.32.1 — Realtime same-level sort uses window proximity, not priority

### Changed
Sibling Realtime groups/tasks on a class-filtered tab now sort by which one
is closest to its next window transition — time left before it closes if
currently active, time left until it opens if not — instead of raw
`rtPriority`. Matches the Deadline tab's "nearest in time" logic.

## 6.32.0 — Same-level urgency sort on class-filtered tabs

### Added
At every depth, independently, a group's children are ordered by the most
urgent Deadline/Realtime/Fair match reachable inside each child —
recomputed live as task state changes. This is same-level ordering only: it
never changes which parent shows, or how a parent ranks among *its own*
siblings (that would be hoisting, deliberately excluded — see 6.30.0).

### Fixed (self-caught, pre-export)
Mid-edit, an accidental deletion of a function's own signature line left its
body orphaned under the wrong function name. Caught via a brace-balance
check before shipping.

## 6.31.3 — Auto-dive no longer blocked by an empty/collapsed sibling

### Fixed
A collapsed or empty group was still being counted as a real "candidate at
this level" when deciding whether to auto-dive, so closing an empty Group B
stopped "Next" from diving into Group A even though A had real children to
rotate through. A group now only counts toward that decision if it can
actually produce something to land on.

## 6.31.2 — Next/rotate navigate by screen position, not `task.parentId`

### Fixed
Rewrote the structural lookups behind "Next" to use on-screen depth and list
order instead of `task.parentId`. This is what makes hardlinks and symlinks
fully navigable: a linked row's underlying task still carries its original
real parent, so parentId-based lookups silently failed to treat it as a
child of wherever it's actually displayed. Depth/order-based lookups don't
need to know or care whether a row is a real task, a hardlink placement, or
a symlink — only where it's drawn on screen right now.

## 6.31.1 — Restored real depth-resolution mechanism, drill-down aware

### Fixed
Reverted an earlier from-scratch reinvention of "Global Rotate" (which
anchored depth resolution from the root and had a real bug) back to the
original correct mechanism — re-pointed at the screen-bound display lists,
with one necessary addition: depth resolution now starts from whatever
parent id is actually common to the visible list's own top level, instead
of a hardcoded `null` root. That's what makes it correctly stay within a
drill-down frame instead of trying to escalate past what that frame can
show.

## 6.31.0 — "Global Rotate" restored (screen-aware rebuild)

### Added
Brought back the "Global Rotate" menu toggle (removed in 6.30.2) and its
auto-depth-diving behavior — rebuilt to read only from the screen-bound
task lists, so it can no longer drift out of sync with whatever tab, class
filter, or collapse state is currently showing.

## 6.30.2 — "Global Rotate" removed; "Next" fully screen-aware

### Changed
Every button in `SchedulerDelegate` (Next, rotate, jump-to-first) now reads
directly from the same `LiveData` the screen's adapter is bound to, instead
of separately re-querying/re-deriving "roughly the same list" — the root
cause of Next silently doing nothing once class-filtered tabs existed.

### Removed
"Global Rotate" and its raw-tree-walking implementation, as part of the same
pass (later restored correctly in 6.31.0 / 6.31.1).

## 6.30.1 — Hardlink/symlink class-tab fix

### Fixed
Hardlink placements (`TaskMembership`) weren't visible on class-filtered
tabs at all — the tree walk never called `EEVDFScheduler.withMemberships(...)`,
so a hardlink placement (which only exists as a synthetic entry that
function creates) was invisible. Each hardlink placement is now evaluated
independently along its own path, matching how the app already tracks
per-placement vruntime.

## 6.30.0 — Descendant-hoisting removed from the Schedule tab; link propagation added

### Fixed
The default Schedule tab's own row-ordering still had the "promote a
fair-class group because a descendant is Deadline/RT" behavior
(`hasActiveDlDescendant` / `hasActiveRtDescendant`) baked into its bucket
sort — a leftover predating this line's scheduler-fundamentals work. A
group's bucket is decided entirely by its own class now, never a
descendant's.

### Added
Symlinks/hardlinks gained correct "upward propagation" (a linked row shows
its real target's live class/state) on the class-filtered tabs. Every
button in `SchedulerDelegate` was moved onto the real screen-bound lists as
part of the same pass.

## 6.29.3 — Schedule/Fair menu rows get the same blank dot as Deadline/Realtime

### Fixed
All four popup-menu rows now carry the same blank/white status dot by
default, instead of only Deadline/Realtime having one — keeps every row's
label aligned regardless of which tab is selected.

## 6.29.2 — Popup-menu dot colors moved to design-system tokens

### Changed
Replaced hardcoded hex colors for the class-filter popup's status dots with
real `colors.xml` tokens (`classFilterDotBlank` / `OneActive` / `TwoActive` /
`ThreeOrMoreActive`), matching the existing `syncDotOK` / `syncDotError`
naming convention already used elsewhere in the app.

## 6.29.1 — Popup menu status dots

### Added
Deadline/Realtime rows in the class-filter popup carry a plain colored dot
reporting how many of that class are active right now: blank at 0, blue at
1, green at 2, red at 3+.

## 6.29.0 — Schedule tab class filter (Deadline / Realtime / Fair / Schedule)

### Added
Re-tapping the Schedule tab opens a popup letting the person narrow it to
one scheduler class. The tab's own label mirrors whichever class is
selected. Badge shows the count of classes more urgent than the current
selection that aren't visible in it.

### Fixed
Popup now centers on the actual tapped tab — was anchoring flush-left on
the whole tab bar regardless of which tab was tapped.

### Changed
"RT" relabeled "Realtime" in the popup menu (the on-card pill stays "RT").
"All" renamed to "Schedule" as the default/unfiltered state.

## 6.28.0 – 6.28.3 — Class-filtered tab tree correctness

### Fixed
Early iterations of the class-tab feature and its bug fixes: parent
structure preserved as a full real ancestor chain to root rather than
truncated to one level; collapse/expand made to work correctly inside a
filtered tab (a collapsed group used to disappear entirely instead of
staying as a re-openable row); "Next" made aware of the active filter so it
stopped jumping to tasks not actually visible on the current tab.

## 6.27.1 – 6.27.3 — Single clock source; current-task dispatch via bus

### Changed
Every capability now reads "now" through the kernel's one injected `Clock`
instead of calling `System.currentTimeMillis()` independently (`object`
singletons that Hilt can't field-inject use a swappable `var clock` test
seam instead). "Which task is currently running" is now owned by one
`CurrentTaskOwner`, announced over the event bus (`Topics.CURRENT_TASK_CHANGED`)
instead of ~30 scattered direct writes to a shared LiveData field across the
app.
