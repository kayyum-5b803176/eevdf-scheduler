# Device tests

Need a phone (USB debugging on) or an emulator connected.

## Interrupt tests (automatic)

- Android Studio: green arrow next to `InterruptReturnMemoryTest`.
- Gradle: `./gradlew :capabilities:task-list-screen:connectedDebugAndroidTest`

## Timer owner (automatic)

`TimerOwnerRequestsTest` drives the real timer owner only through the event bus, the way a phone call does (select the INT slot,
start, pause, select the earlier task, start): `./gradlew :capabilities:task-list-screen:connectedDebugAndroidTest`

Unit tests, no device (the call flow on the real bus with a stand-in owner, plus the bubble's maths):
`./gradlew :capabilities:call-autoswitch:testDebugUnitTest`

## Real-call test (you phone the device)

Off by default. Turn it on with the value **`realCall` = `true`**:

- Android Studio: Run ▸ Edit Configurations ▸ `RealCallSwitchTest` ▸ **General** ▸ **Instrumentation extra params** ▸ `realCall` = `true`.
- Gradle:

```
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.eevdf.app.call.RealCallSwitchTest \
  -Pandroid.testInstrumentationRunnerArguments.realCall=true
```

When the test prompts (phone toast, or Logcat tag `CALL_TEST`):

1. **CALL THIS PHONE NOW** → call the device from another phone.
2. **HANG UP** → end the call.

Notes:

- Runs in the debug app (`com.eevdf.scheduler.debug`), never the release app.
- The Phone permission is granted at install, only on connected-test runs (`installOptions("-g")` in `app/build.gradle.kts`).
- A call arriving while the app is dead is not covered; check that by hand.

## Hover bubble

Unit tests (no device): `./gradlew :capabilities:accessibility:testDebugUnitTest` (placement maths and the show/hide rule; they moved from call-autoswitch in 6.83.0).

Manual check, with the debug app on a phone:

1. Auto Switch ▸ Quick Switch on ▸ **Hover Bubble** on. The first time, a dialog explains the Accessibility service and opens Android's
   Accessibility settings: turn on **Scheduler service** (the debug build: **Scheduler service (debug)**). The badge in Auto Switch turns green. The same switch is shown on Settings ▸ Platform ▸ Alarm.
2. **Fixed** position: press *Set portrait* / *Set landscape*, tap where the bubble should sit, *Save*. **Draggable**: drag it during a call.
3. Call the phone. The bubble appears over another app (not over this one); tap = switch green ⇄ blue (see below); rotate = it moves to that
   orientation's spot; open the keyboard = it hides. The dot is green while the call task runs, blue otherwise, and changes when you start / stop it.
4. With the bubble switched **off** in Auto Switch but the Scheduler service **on**: no bubble on a call; calls switch as they always did.

### Bubble tap: green / blue call switching (6.84.0)

Needs a task on the call's INT slot (Auto Switch). The dot is **green** by default.

1. Green, run a normal task, call the phone: it switches to the call task and starts it. End the call: back on the earlier task, running again.
2. Green, run a normal task, call, tap the bubble (**blue**): the earlier task comes back (running again if it was running). End the call: nothing more happens.
3. Blue (from step 2), call again: nothing switches, the bubble still shows **blue**. End the call: nothing switches. Repeat once more; it stays blue.
4. Blue, call, tap the bubble (**green**): it switches to the call task and starts it. End the call: back on the task that was current when you tapped.
5. Reboot, force-stop the app, or wait a day with blue saved: the next call's bubble is still blue (the mode is in the database).
6. Blue, call, tap with no task on the call slot: nothing switches and the bubble stays blue.
7. Bubble switched off in Auto Switch while blue is saved: calls switch as green would (the mode is ignored).

### Call task already current (6.84.2)

Green. The call task is the card's task:
1. **Running** when the call starts: the call ends with it still current and running; the card is not closed and it is not paused.
2. **Paused** when the call starts: it runs during the call; the call ends with it still selected and paused.
3. Tap blue in the middle of step 1's call: still running and selected.
4. A normal task running, no call task on the slot (nothing assigned): a call pauses nothing.
5. Nothing selected: the call selects the call task; the call end closes the card (unchanged).

## Class wake (by hand, real device)

A deadline or realtime task that becomes runnable by itself asks to preempt, even with the app closed. No device test drives
this yet: the rules, the alarm plan and the stored state are JVM unit tests (`./gradlew :capabilities:task-wake:testDebugUnitTest`),
but the alarm, the foreground service, the wake lock and the lock-screen screen can only be seen on a phone.

For each case below: start a **fair** task on the timer card (running, then repeat paused), leave the app, **lock the phone and
switch the screen off**, wait for the trigger. Expect the screen to come on, the wake profile to ring and vibrate, the alert
notification (with Dismiss), and — with Settings ▸ notifications ▸ lock screen overlay on — the alert screen over the lock screen.

1. **Sleep:** a deadline task asleep for 2 min.
2. **Realtime window:** an RT task whose window opens in 2 min.
3. **Deadline period:** a deadline task whose period boundary is 2 min away (run it once first, so its period has started).
4. **Semaphore slot:** a deadline task queued behind a group's full semaphore; finish a running sibling.

Then check each of these:

- Preempt / Select selects the woken task and does **not** start it; ending it returns to the earlier task. Dismiss stops
  the sound and closes the screen and notification; the same wake does not come back.
- **Equal priority:** with an RT task p50 current, an RT task p50 waking does **not** ask; p60 does.
- **Higher class current:** with a deadline task current (running or paused), a realtime wake does **not** ask.
- **Not visible:** an asleep, finished or semaphore-queued deadline/realtime task never asks.
- **Handover** (two phones, multi-device sync in Handover mode): only the phone in use rings.
- **Clock:** move the clock or change the time zone; the realtime wake still comes at the new wall-clock time.
- **Reboot:** after a reboot the next transition is planned again (wakes that passed while the phone was off are not announced).
- The status bar shows an alarm icon while a class-wake alarm is set; that is `setAlarmClock`, as for the task timer.

## Info sheet (by hand)

Settings ▸ display ▸ render ▸ layout ▸ template, the card "sample setting" (toggle-shaped with info).

1. The title row shows a circled (i) at the right end; the other skeleton cards show none.
2. Tap (i): a page slides up from the bottom over a dimmed screen, with a drag handle, the title "sample setting" and two paragraphs.
   The switch did **not** flip.
3. Close it three ways, one at a time: swipe down, tap the dimmed area, back button.
4. Flip the switch: the line under the title follows ("enabled" / "disabled"); the (i) still works afterwards.
5. Dark mode, and the live token scale slider on the same page: the sheet's colours and text size follow.
6. Rotate the phone while the sheet is open and with a long text: it stays readable and scrolls.

## Rules page (by hand)

Settings ▸ core ▸ rules.

1. The "rules" card is tappable and its subtitle reads "wake preemption: DL, RT, linux rule"; the other two core cards still say
   "no settings available yet".
2. The page shows three cards: DL wake (enabled), RT wake (enabled), linux preemption rule (disabled), each with an (i) in the title row.
3. Tap each (i): a bottom sheet with that card's title and text only; closing it (swipe, dimmed area, back) leaves the switch as it was.
4. Flip each switch: the state line follows, and after leaving and reopening the page it is still as set. Kill the app and reopen: still as set.
5. **Linux rule off (default):** arm an alarm wake on an RT task p50 while another RT task p50 is current (paused is enough), let it
   come due: the preempt card appears. **On:** the same wake does not ask; with p60 it does.
6. **DL wake off:** a deadline task that wakes from sleep no longer asks, and a card already waiting for it goes away; back on, it asks again.
7. **Both wake switches off, then one on:** with a task whose RT window opens in 2 min, the alarm is set again and it asks at the opening.

## Cards only on Queue and Schedule (by hand)

1. Select a task and start it: the timer card shows on Queue and on Schedule, and is **gone** on Completed. Switch back: it is there again, still counting.
2. Let a timer expire while on Completed: the alarm rings and vibrates as before, the expired card is **not** drawn there; on Queue or Schedule it is.
3. Let a wake come due (app open) while on Completed: the preempt card is not drawn there; switch to Queue or Schedule and it is waiting, with Dismiss and Preempt.
4. Close the app on Completed and reopen it: no card; on another tab it appears.
5. Let a wake come due with the phone locked: the lock-screen page shows the wake and has **only Dismiss**; the notification has Dismiss only. Dismiss stops the sound and closes both.

## Group wake and the leaf locator (by hand)

Use a group with a realtime class of its own (window opening in 2 min) holding two leaves, inside a closed parent group; a fair task is current. Start on **Schedule**.

1. **App closed:** at the window opening only the alert happens (sound, vibration, notification); no group opens, nothing is selected. Open the app: the preempt card shows
   "Realtime: <group>", with Dismiss and Preempt.
2. **Preempt:** the parent group and the group open and the group's **first leaf on Schedule** is selected (not started); the toast names it; the old task is remembered.
3. Repeat on **Queue** (run one of the leaves first so it is remembered): the group's **last remembered leaf** is selected.
4. **Close the preempt task's card:** the old task comes back (paused) and the groups are as they were before step 2 — a group you opened or closed by hand meanwhile is reset too.
5. **Pick another task yourself** while the preempt is running: the groups go back at once.
6. **Empty group** (or every leaf finished): Preempt shows "can't find leaf", the groups are as before, the old task keeps running.
7. **A leaf in a closed group wakes:** Preempt opens the groups above it and selects the leaf itself.
8. **A group and a leaf inside it wake together:** one card; answering it does not bring a second one.
9. **Scheduled wake** (alarm / timer) set on a group: Preempt selects a leaf of it, not the group.
10. **Kill the app** with the preempt task still current, reopen: the groups are still open and the task still selected; kill it after closing nothing but picking another task: reopen shows the groups restored.
11. Tab switch during a preempt: see the next section.

## Tab switch during a located preempt (by hand)

Preempt a woken group on **Schedule** (as in the section above), then:

1. Switch to **Queue:** the groups Schedule opened are closed again (look at Schedule later), and on Queue the group and its parents are open and its **last remembered leaf** is selected
   (the first leaf if there is none). If that is another leaf than Schedule picked, the timer card now shows that one and a task you had started is paused, not running.
2. Switch back to **Schedule:** Queue's groups go back, Schedule opens them again and selects the first leaf.
3. Switch to **Completed:** the groups go back, no card is shown; back to Queue or Schedule: located again, the card is there.
4. In all of these, close the card at the end: the old task comes back (paused) and the groups are as before the preempt, on the tab you are on.
5. A **leaf** that woke stays the same task on both tabs; only the groups above it open and close.
6. A group with no leaf on the tab you switch to: the current task stays, no message, the groups of that tab are as they were.

## Closed realtime window (by hand)

An RT task (or group) with a window that opens in 2 min and lasts 3 min; a fair task is current.

1. At the opening, with the app **open**: the preempt card shows and the profile rings. Do not answer. At the **closing** the card goes by itself and the sound stops (up to about a second after the window ends).
2. Same with the app **closed**, phone locked: the alert rings at the opening; at the closing the sound stops and the notification (and lock-screen page) go away.
3. Press **Preempt** a second or two before the closing, as late as you can: it selects the task. Press it just after: nothing is selected and the card closes.
4. The next opening of the same window (next day, or set another): a new card and a new alert.
5. A **deadline** wake that nobody answers stays until you answer it (no closing alarm).

## Exclude app on the wake alert (by hand)

Settings ▸ notifications: add a video player (or the camera) to the Exclude App list, with usage access granted. A wake due in 2 min (alarm / timer wake, or a class wake), the app **closed**.

1. Keep the **excluded app in front** when the wake comes due: the sound and vibration play as always, but the notification does **not** pop up over the app; it is in the notification shade, with Dismiss.
2. Same with **another app** in front: the heads-up banner pops up.
3. With the Lock Screen Overlay setting **on** and the phone locked, an excluded app having been in front: the lock-screen page still appears (the exclude list only affects the banner).
4. Revoke usage access and repeat step 1: the banner shows (nothing matches).
5. Expired timer for comparison: it behaves the same way in steps 1 and 2.

## Class wakes missed while the phone was off (by hand)

An RT task whose window opens in 3 min (and lasts long enough to still be open later), a deadline task with a period boundary in 3 min, and a deadline task asleep for 3 min; a fair task is current.

1. **Switch the phone off** before the three times, switch it on **after** them (more than 2 minutes late). After boot: three "Missed wake: …" notices, **no sound, vibration or lock-screen page**.
2. Open the app: the preempt card for the first one is there (the others queue behind it); opening the app rings the profile once, as for a missed scheduled wake. Preempt / Dismiss work as usual.
3. Answer one: its "missed wake" notice goes away and it is not announced again, even after the app is restarted.
4. Repeat with an RT window that **closed** before boot: no notice, nothing (the window is over).
5. **Force-stop the app** (Settings ▸ Apps) before the time, start it after: the same notices.
6. A wake that comes due **on time** with the phone on is unchanged: alarm, card, no notice.
7. The sleeper: the notice says "was due" at the moment its sleep ended, not at boot time.

## Foreground user (by hand, a phone with two Android users, ideally also an Android 12 phone)

Settings → Platform → Alarm → "Foreground user only" is on by default. Watch logcat tag `AppForeground` (`user in front: …`) and `SchedulerAlarm` (`quietUser=`).

1. A in front, timer expires → rings as always (sound, vibration, banner). `user in front: true`.
2. Start a 1-minute timer in A, switch to B (app not installed in B, or not opened). Timer expires → A is silent: no sound, vibration, banner or full-screen page; `quietUser=true`. Switch back to A: the alarm is still there; stop it.
3. Same with a scheduled wake and with a class wake in A: silent while B is in front, normal when A is in front.
4. Switch off the setting in A, repeat step 2 → A rings over B as before.
5. App closed: start a timer in A, swipe the app away, switch to B, wait until the timer expires → silent, `user in front: false`. This is the case that rang on Android 12 until 7.82.1.
6. In a work profile or a cloned app the timer rings as always.


## Shutdown (by hand; 7.88.0)

First on a phone whose data does not matter. Settings, the power icon in the toolbar. If the app cannot be started again from its page (debug build):
`adb shell run-as com.eevdf.scheduler.debug rm no_backup/shutdown` (add `--user <n>` after `run-as <package>` for another user), then close and open the app.

1. Tap the icon, then hold it for two seconds: only "Hold 3 seconds to shut down". Hold it until the ring is full: one vibration, the app closes and its notifications go.
2. Open the app: only "App is shut down", since when, a red power icon. The overflow menu opens Commands here and in Settings; the copied text is the command with this app's name, and `--user <n>` in another user than 0. Run "Start the app again", close and open the app: it is back.
3. Before step 1 start a 2-minute timer and set a wake: nothing rings, no banner. Before Android 14 the alarm clock icon in the status bar may stay until that time has passed.
4. Reboot, wait 2 minutes, install the app over itself: still quiet, still down.
5. Sync: change a task on another device. Nothing arrives here, and the other device goes on normally.
6. Hold the red icon for three seconds: the app opens on the main page with all data; a timer that was running goes on by the clock; the sync catches up; the bubble works without allowing accessibility again.
7. Import a backup with "Shut down after restore" ticked: the app closes when the data is in. Start it: the restored data is there.

## Slots (by hand; 7.90.0)

1. Settings: the power icon is in the toolbar and Commands in the overflow menu, as before. Hold the icon: the app closes and stays down.
2. Import a backup: the box "Shut down after restore" is there; ticked, the app closes when the data is in.
3. With sync on, change a task and shut down at once: the change is on the other device.
4. Settings → app → event handle service, card "Other users": still answers.

## Sleep, wake and slots among hardlinks (by hand; 7.98.11)

1. A group with two own tasks and a hardlink. Note the place of one own task, put it to sleep for 1 minute: it comes back at the same place.
2. A group with 1 slot, one task that waits and a hardlink with a high VRT. Raise the slots to 2: the waiting one starts between the others, not far in front.
3. A group without hardlinks, and the top list: sleep, wake and slots as before.

## Start of a new task among hardlinks (by hand; 7.98.10)

1. A group with one own task at a low VRT and a hardlink at a high one. Add a new task there: it starts between the two.
2. A group without hardlinks, and the top list: a new task starts as before.

## Start of a hardlink (by hand; 7.98.9)

1. A group with a light task that has run long (high VRT) and a heavy one with a low VRT. Make a hardlink of a task from elsewhere into it: its VRT is near the one of the heavy task, not in the middle.
2. A hardlink into an empty group starts at 0.
3. A group where one task sleeps with a very high VRT: a new hardlink does not start near that one.
4. Hardlinks that were there before the update keep their VRT.

## Closed fair box (by hand; 7.98.8)

1. The order of the Schedule tab is the same as before the update, with the same VRT and VDL on the rows.
2. Run a task for some minutes and stop: its VRT grows, it moves down, the others keep theirs.
3. Add a new task: it starts at the average of its list, not at 0, and does not stay first for hours.
4. Put a task to sleep for 1 minute: it comes back near the place it had.
5. Finish a task that has a slot: the one that waited comes in at the average of its list.
6. The `RL` numbers on the groups are as before.
7. Bus log > Map: `scheduler.lag.count`, `scheduler.rank.read`, and after steps 3 and 4 `scheduler.place.read` and `scheduler.lag.read`; `scheduler.vrt.read` is there as before.

## Closed shares box (by hand; 7.98.7)

1. The `RS:` number on each row is the same as before the update, in the Active and the Schedule tab and inside a group.
2. A hardlinked group with a hidden child: in that place the others share the whole, as before.
3. Edit page > Pinned share: type 40; the priority shows a weight with "(auto)". More than 100 % together with the others is refused.
4. Save it: the row shows `RS: 40.0`. Finish or sleep another task of that list: it stays 40.
5. The status bar shows the fairness as before.
6. Bus log > Map: `scheduler.share.read`, `scheduler.weight.count`, `scheduler.fairness.read`, and `scheduler.weight.read` after you used the pinned share.

## Closed realtime box (by hand; 7.98.6)

1. A realtime task whose window is open: the badge `RT · 12m` with the time that is left, above the fair tasks.
2. One whose window opens later: it is not in the Schedule tab, in its class tab the badge says `RT in …`.
3. Leave the list open while a window opens, and while it closes: the task comes and goes by itself.
4. A window that opens in 3 minutes, app closed: the wake comes.
5. A task runs in its window, "end" alert on: the card comes when the window closes.
6. Edit page: the days and the time are saved as before.
7. Bus log > Map: `scheduler.realtime.read`, asked by the list and by the wakes.

## Closed slots box (by hand; 7.98.5)

1. A group with 2 slots and 4 tasks: 2 are in the list, 2 in the Wait tab with their places 1 and 2, the group row says `W: 2`.
2. Finish one that has a slot: the first one that waits comes. Un-do the finished one: it goes to the back.
3. Save a new task into the full group: the message says that it waits, and it is in the Wait tab.
4. Raise the slots to 4: all come. Lower them to 1: nobody is pushed out.
5. Put one with a slot to sleep: the next one comes. When it wakes up it waits at the back.
6. Bus log > Map: `scheduler.slot.read`, `scheduler.slot.check`, `scheduler.slot.select`; `slot.read` is asked by the sleep box too.

## Closed sleep box (by hand; 7.98.4)

1. Moon button on a task: it leaves the list and is in the Sleep tab, soonest first.
2. Set a sleep of 1 minute: the task comes back by itself while the app is open, and also after the app was closed.
3. Put a group to sleep: everything in it is hidden too, also hardlinks. "Wake now" brings all back.
4. A deadline or realtime task that wakes asks to preempt, as before, also with the app closed.
5. A group with waiting slots: the waiting tasks stay hidden; finish one, the next one comes.
6. Bus log > Map: `gate.hidden.read` (asked by the task storage; since 7.98.28, before it was `scheduler.sleep.read`) and `scheduler.wake.read` (asked by the task storage and the list).

## Closed load box (by hand; 7.98.3)

1. Status bar: "load" has the same number as before the update, and falls slowly while nothing runs.
2. Start a task: the load does not jump, it climbs slowly. Pause: it stays where it was and falls slowly.
3. Close the app while a task runs, open it later: no jump.
4. Statistics > Charts: the load average and the load profile look as before.
5. Bus log > Map: `scheduler.load.read` (asked by the list, the account, and the statistics after you opened the charts) and `scheduler.load.count` (asked by the history).

## Closed deadline box (by hand; 7.98.2)

1. A deadline task in the list: the DL badge with the budget that is left, first in the Schedule tab, as before.
2. Run it until the budget is spent: it leaves the Schedule tab, the badge shows the time to the next period, and it comes back by itself.
3. A deadline task whose next period starts in 3 minutes, app closed: the wake comes.
4. A running deadline task with 2 minutes of budget left, "end" alert on: the card comes when the budget is spent.
5. Run a deadline task for a minute and stop: the budget goes down by a minute, once.
6. Bus log > Map: `scheduler.deadline.read` (asked by the list and by the wakes), `scheduler.deadline.count` and `scheduler.quota.count` (asked by the account). `scheduler.quota-use.read` is gone.

## Closed quota box (by hand; 7.98.1)

1. Task list: quota text, bar and card color as before, also for a task inside a group that is over its quota.
2. Settings > core > system config > over quota: b. A task over its quota is at the end of its list and comes back by itself. Back to a.
3. Statistics, overview, the card with quotas that are over or nearly: the same tasks and numbers as in the list.
4. Choose a task that is over its quota: the strip on the timer card shows the quota color.
5. Run a task with a quota for a minute and stop: the used time goes up by a minute, once.
6. Bus log > Sockets: two sockets, `scheduler.quota.read` (asked by the list, and by the statistics after you opened them) and `scheduler.quota.count` (asked by the account; its name until 7.98.1 was `scheduler.quota-use.read`).

## Socket and the quota of a row (by hand; 7.98.0)

1. The task list looks as before: quota text, bar and color of a normal task, one above 80 %, one over its quota, one without a quota.
2. Settings > bus log > Sockets: `scheduler.quota.read` from `task-list-screen`, open, green, with a number that grows after the list was open.
3. Tap it: who asks, the last question and answer. "Watch every question", go to the list for some seconds, come back and tap it again: the questions are there. Stop watching.
4. Traffic: no row of a socket.
5. Scroll the list with a timer running: as smooth as before.

## Fairness number, VRT (by hand; 7.97.0)

1. Before the update write down the VRT of three tasks. After the update they are the same.
2. Run a task for one minute and stop it: its VRT goes up by 60 divided by its weight, once, and so does its group's.
3. The same with the app closed: let it ring, open the app: the VRT has gone up, once.
4. A notice task, app closed, until its end: its VRT has gone up.
5. Two devices, connected: run a task on one; both show the same VRT.
6. Run a task, put it to sleep, wake it: its lag is about the one it slept with.
7. A task with a hardlink: run it from either place; both VRTs go up.
8. Restore a backup from before 7.97.0 (Replace): the VRTs of the backup are back.

## Load in the status bar (by hand; 7.96.1)

1. Look at the load, then start a task that you did not run for days: the load does not jump. It climbs slowly while the timer runs.
2. Stop it: the load stays where it was, it does not dip and come back.
3. Start a new task that never ran: the load starts from where it was, not from its load factor.
4. Two devices, connected: a task that ran on one shows the same load on the other after the sync.

## Order of the Schedule tab (by hand; 7.96.0)

1. In one list, tasks with the same priority: those with the smaller VRT are on top, by VDL; those above the average VRT are below them, also when their VDL is small.
2. The Fair tab has the same order as the Schedule tab. A deadline or realtime task that is active is above all fair ones.
3. Next on the Schedule tab goes down the list, Auto takes the first one of the group.
4. Settings > core > system config > over quota: b. A task over its quota goes to the end of its list at once, and comes back by itself when its quota is back. A group over its quota moves with everything in it. Back to a: as before.

## Quota and deadline budget (by hand; 7.95.0)

1. A task with a quota of 10 minutes per hour and a slice of 1 minute. Run it to the end with the app open: about a second later a minute of the quota is used, and the same on its group if that has a quota.
2. The same with the app closed: let it ring, stop it, open the app: the minute is used, once.
3. The same with a notice task (work, wait, repeat), app closed: the whole time from Start to the end is used.
4. Start and pause five times quickly: the quota used and the total time rise by the same.
5. Two devices, connected: run it on one, look at the other: the same quota. Start another task on the second one while the first is still running: the first run counts up to that moment, on both.
6. A deadline task with some budget used: open its edit page, change the name, save: the budget stays used. Press Sync and save: it is full.
7. Give a quota to a task that ran today: the time it ran already counts.

## Quota of a row (by hand; 7.94.6)

1. A group whose quota is used up, with a task in it that has its own quota and time left. Start any timer and watch that task for ten seconds: it shows its own time left the whole time, never `-0s`.
2. A task over its own quota: it shows `-` and the time over, and stays that way.

## Notifications (by hand; 7.94.0)

1. Start a timer: the countdown notification is there; pause: it goes.
2. Let a timer end with the app closed: it rings with its notification. Stop it there: sound and notification are gone.
3. Set a wake two minutes ahead and close the app: it alerts with its notice; opening the app takes the notice away.
4. Two at once: "Keep syncing when the app is closed" on and a timer running: both notifications show, and each goes by itself.
5. Set a timer of 3 minutes, switch the phone off, start it 15 minutes later: "Missed timer", silent. Start a new timer: the notice goes.
6. Fresh start of the app, start a timer: its notification is there within a second, not after ten (7.94.1). Repeat after ten minutes.
7. Bus log. A timer alone: `notification.create` and `foreground.claim.start` when its notification appears, `notification.cancel` and `foreground.claim.stop` when it goes (7.94.3). With "Keep syncing when the app is closed" on, the timer's is the second one, so there is a `notification.post` too. Each `create` of a claim has one `cancel` in the end; a timer that starts has no `cancel` before it.
8. A wake with the app closed: about 1.5 seconds after it alerts, the bus log shows `notification.read` with `showing=true` (7.94.4).
9. Start a timer, then hold the power icon in Settings: the app closes and none of its notifications stay (7.94.4).

## Names of the bus (by hand; 7.93.0)

1. Start and pause a timer from a wake's card, from the hover bubble and from the call switch: it works as before.
2. The sync icon in the toolbar starts a sync. Settings → app → event handle service, "Other users": the test runs.
3. Hold the power icon in Settings: the app shuts down. Start it again.
4. Bus log: no name has a `/`; `timer.start` when a timer is started from a wake, `alarm.changed → vibration` never as `vibration.alarm.changed`. A row's sheet still shows the route with the files. The filter finds each name.

## Capabilities that hand themselves over (by hand; 7.92.0)

1. Let a timer end, app open and app closed: sound and vibration; stopping ends both.
2. Settings, the sound and vibration choices: each preview plays.
3. A wake that asks before it interrupts: its card is above the task list, also when the app is opened after it came.
4. Settings shows whether the accessibility service is on, and the hover bubble comes when it should.
5. Run a task for a minute and stop it: the run is in the statistics.

## Sync with another phone (by hand, two phones; 7.91.0)

1. Install over 7.90.0 on one phone only: the chosen devices are still ticked, and it links with the phone that has the older version.
2. On both: change a task here, it is there within two seconds, and back.
3. Bluetooth off: "Bluetooth is switched off" on the bluetooth tab. On again: it links by itself.
4. Take away "Nearby devices" in Android's settings, open the app, tap Other devices: Android asks for it, then the list opens.
5. "Keep syncing when the app is closed" on, close the app: a change still arrives.

## Messages between users (by hand, a phone with two Android users; 7.84.0)

Settings → app → event handle service, card "Other users". Install the app and open it once in both users. `adb shell pm list users` lists them. Logcat tag `AdbUsers`.

1. Before the permission: the card says "not allowed yet"; a tap shows the command for this user. Run it for both users; the card says "allowed" when the page is opened again.
2. App open in B, switch to A, tap the icon: after 10 to 20 seconds "user <B> in … s, 1 MB in … s". "1 MB did not arrive" means small messages come through and a connection does not (7.85.0).
3. The same after B's app was swiped away, and again after one hour. "sent, but no other user answered" here means the phone does not start the app: allow auto start for it in B and repeat.
4. Restart the phone and open only A: "sent, but no other user answered" is right, B is not running.
5. Permission in A only: B gets the hello (log in B) but may not answer, so the card says nobody did.

## Sync between users without the SD card (by hand, two Android users; 7.86.0)

Settings → multiuser sync, sync on in both users, ADB permission in both. Make a backup in both first.

1. In A and in B: card icon on "Sync Folder" → "ADB, no SD card". The card says "Inside the app (ADB)", the tasks are unchanged, Details lists the other user.
2. Add a task in A, wait 5 seconds, switch to B: it is there. The other way round too.
3. The same after B's app was swiped away, and after 10 minutes with B in the background.
4. Start a timer in A, switch to B: it runs there. Pause it in B, switch to A: it is paused. Let one end in B: it rings once.
5. With a second device over Bluetooth: a change there arrives in A and in B, whichever is in front.
6. Card icon → "SD card" in both: everything is still there, and the sync over the card works as before.

## Restore after reboot (by hand, realme / ColorOS and an Android 12 phone)

Settings → Platform → Alarm → "Restore alarms after reboot" on (default). Watch logcat tags `BootRestorer` and the bus log (`system.restore-reported`). After every reboot **unlock the phone** first: nothing is restored before the first unlock.

1. Start a 10-minute timer, reboot, unlock. The alarm icon is back in the status bar, the countdown notification is back, and the timer rings at the original time.
2. A scheduled wake and a class wake 10 minutes ahead, reboot, unlock: both fire on time. Same with the realme autostart switched **off** (the bubble accessibility service starts the process; `reason=PROCESS_START` in the log).
3. Timer due in 3 minutes: power off, power on **after** it (more than 2 minutes late), unlock. One silent "Missed timer: …" notice (no sound, vibration, screen-on). Open the app: the run is finished, the alarm rings once, the notice is gone. Same for a scheduled wake ("Missed wake: …").
4. Power on within 2 minutes of the due time: it rings as a normal alarm.
5. Switch the setting **off**, repeat steps 1 and 3: no alarm after boot, no missed notice; opening the app sets everything again (and rings a missed one once).
6. Update the app over itself (adb install -r), without opening it: the timer and wakes are set again (`reason=APP_UPDATED`).
7. Force-stop the app with a timer running, then open it: the timer is still there and rings on time.
8. Not covered: before the first unlock (direct boot), and a clock or timezone change.

## Scheduler service and reboot (by hand, realme with automatic start OFF for the app)

1. Update from 6.82.0: Accessibility lists **Scheduler service**, no "Hover Bubble". Switch it on. Settings ▸ Platform ▸ Alarm shows "Scheduler service: On".
2. Bubble switched **off**, service on: start a 10-minute timer and a wake, reboot, unlock. The alarm icon, the countdown notification and the wake are back (log `reason=PROCESS_START`). The restore does not depend on the bubble.
3. Switch the service **off**, reboot with automatic start off: nothing is restored until the app is opened (Alarm settings says "Off").
4. Install release and debug builds together: Accessibility lists "Scheduler service" and "Scheduler service (debug)".

## Where a task may go (by hand, 7.98.13)

1. Group A with group B inside. Edit A, open the group picker: A and B are not in the list. Choose another group: A moves there with B inside.
2. A hardlink of task T in group G, T's home somewhere else. Edit T, open the picker: G is not in the list. Links page, hardlink of T into G again: "Already in this group".
3. Links page, hardlink of A into B: "That would nest the group inside itself". A symlink of T into T's own group still works.
4. New task: the picker shows every group.
5. Bus log, Sockets: `link.place.check`, `task-storage → task-links`, open.

## Moving, deleting, lost groups (by hand, 7.98.14)

1. Move a task into a group whose tasks have run much more: it is not first there for a long time, its VRT is about the average.
2. Delete a group with a finished task inside: the task is gone from the Completed tab too.
3. Groups that disappeared before 7.98.13 because one was put into the other: after the start one of them is in the top list, with everything in it.
4. Two phones, not connected: on one move group A into B, on the other B into A. Connect and sync: both phones show both groups, the same one in the top list.

## Bus log, Sockets tab (by hand, 7.98.16)

1. Four tabs: Traffic, Map, Sockets, Rules. Traffic and Map look as before 7.98.0 and hold no socket; the layers button has v1 Events and v2 Packets.
2. Map: `task-scheduling` has 8 switches. Tap it: each switch lists its nodes, `load.read` and `load.count` under load, and "in" is the sum of what they got. Scroll the list, tap it again: the numbers have grown (7.98.19).
3. Sockets: one row for each connection, "open" on the right. Tap one, Watch every question, open the page that uses it, come back: the questions are on the sheet.
4. About this tab, in the menu, explains the tab that is showing.
5. Leave the Sockets tab open while a timer runs: the numbers grow by themselves (7.98.17). Traffic has no row of a socket, and its last rows go back as far as before.

## Where a task is shown (by hand, 7.98.20)

1. Queue and Schedule look as before with hardlinks, also in drill-down: same rows, numbers, shares and order.
2. Start a task through its hardlink, pause it, press Next: as before. The quota warning of a group above it still shows.
3. Bus log, Map: `task-links`, switch place, `place.read` has a number that grows when the list changes.

## The groups above a task (by hand, 7.98.21)

1. Run a task in a group for a minute and pause it: the time is added to the task and to every group above it, as before.
2. The same, started from its hardlink: the time goes to the groups of the hardlink, not to those of its home.
3. Next with nothing left in the group: it goes on in the group above, as before.
4. A group above the running task is over its quota: the warning shows, also when that group is collapsed.
5. Close the app fully, open it: history and totals are right at once. Bus log, Map, `task-links`, hardlink: `path.read` has a number, 0 failed.

## Each place follows its own group (by hand, 7.98.22)

"Read" has its home in Work and a hardlink in Evening.

1. Work sleeps: Read stays in Evening and can be started there. Evening sleeps instead: Read stays in Work.
2. Read itself sleeps: gone in both. Work and Evening both sleep: gone in both.
3. Start Read in Evening, then let Work sleep: the timer goes on. Let Evening sleep: it pauses and is not selected any more.
4. Start Read in Work, then let Work sleep: it pauses. Start it again in Evening: it runs, and the time goes to Evening.
5. Tasks without a hardlink: sleep and wake as before, also the Sleep and Wait tabs.
6. Bus log, Map, `task-links`, hardlink: `shown.read` has a number once something sleeps, 0 failed.

## The place box (by hand, 7.98.23)

1. Hardlinks, symlinks, drill-down, sleep, Next and Locate look and work as in 7.98.22.
2. Make a hardlink, move a task into a group, try to put a group into itself: allowed and refused as before.
3. Bus log, Map, `task-links`: four switches (place, home, hardlink, symlink). Scroll a list: all four have numbers, 0 failed.
4. Book is a hardlink in Evening. Start a task inside Book in Evening, then let Book itself sleep: the timer pauses.

## The count on a group (by hand, 7.98.24)

1. Put a hardlink of a task into a group: its `T:` goes up by one. Delete the hardlink: down again.
2. Put a hardlink of a group into a group: `G:` and `T:` go up by what is inside it.
3. Hide a child through a hardlink (Visible tab on the edit page of the hardlink): the count goes down on that hardlink only, not at the home.
4. A symlink changes no count. Groups without links show the same numbers as before, and `TRT` is the same everywhere.

## Class tabs and arrows (by hand, 7.98.25)

1. Schedule, tabs Deadline, Realtime and Fair: `RS`, `G:` and `T:` of a row are the same as on the Schedule tab.
2. Make a symlink to a task and finish the task: the arrow keeps the name and is dimmed. Delete the task: now it says "Broken link".
3. A task with two hardlinks, its home is deleted: it lives where the older hardlink was.

## Quota on every list (by hand, 7.98.26)

Give a group a small quota and use it up. Have a task in it that has no quota of its own.

1. Queue and Schedule: the group and the task have the quota colour, as before.
2. Fair tab, and Deadline or Realtime with such a task while it is not active: the same colour.
3. Drill-down: open the group, its rows have the colour.
4. Let the task sleep, and look at the Sleep tab: the same colour.
5. Groups switched off: only tasks with a quota of their own have it, as before.

## While the home group is hidden (by hand, 7.98.27)

"Read" has its home in Work, a hardlink in Evening and a symlink in another group. Let Work sleep.

1. Queue, filter by the kind of Read: it is listed once, under Evening. Wake Work: once, under Work.
2. Tap the symlink: Evening opens and the list goes to Read. In drill-down: the level Evening, Read is marked.
3. A realtime or deadline task with its home in a group that sleeps long, and a hardlink in one that sleeps a minute: with the app closed, its wake comes after the minute.

## The logic gate (by hand, 7.98.28)

Nothing may look different from 7.98.27.

1. Start the app: Queue and Schedule show the same tasks as before.
2. Let a task sleep for a minute: it leaves the lists and comes back by itself.
3. Let a group sleep: everything in it is hidden; a task with a hardlink in another group stays there. Wake it: all is back.
4. A group with slots: the waiting tasks are hidden; finish one, the next one comes.
5. Bus log > Map: `logic-gate` is there, and `gate.hidden.read`, `scheduler.sleep.give`, `scheduler.slot.give` and `link.group.give` have answers and no failures.

## A hardlink inside a hardlink (by hand, 7.98.30)

Project has its home in Work and a hardlink in Evening. Read has its home somewhere else and a hardlink in Project. Give Work and Evening a quota.

1. Open Evening > Project, start Read for a minute, stop: Evening's used quota goes up by a minute, Work's does not.
2. The same from Work > Project: Work goes up, Evening does not.
3. Let Evening be over its quota. In drill-down, Evening > Project: Read has the colour; Work > Project: it has not.
4. Tap Next in Evening > Project: it stays in that row's group. Close the app and open it: the same row is selected.

## Not done any more (by hand, 7.98.31)

Mark a task done, let the others in its group run for some minutes, then set it back in the Done tab: it is not first for a long time, it starts like a new task. The same in a group where it has a hardlink.

## A place too many after a sync (by hand, two phones, 7.98.32)

1. Both phones offline. Phone A: put a hardlink of Read into Evening. Phone B: move Read itself to Evening. Sync: Read is in Evening once, on both phones.
2. Offline again. A: a hardlink of group X into group Y. B: a hardlink of Y into X. Sync: only the older one is left, both groups are shown on both phones.
