# The rules of hardlinks and symlinks

R6 and R15 were decided by the owner of the app on 2027-01-01. The others say how the code was meant to work; "A task moved into another group" in R5 too, on the same day. The code follows this page, not the other way round. Where it does not yet, the rule says so, and the bug is in the list below.

**Place**: where a task is shown. Its home is one, each hardlink is one more. They follow the same rules.
**Path**: the groups above a place, up to the top list, through the hardlinks that lead there.
**Symlink**: only an arrow to a task.

| | One for the task | Own for each place |
|---|---|---|
| | name, slice, weight, quota, class, total time, load, done, its own sleep | VRT, lag, and for a hardlink what it hides |

## Every type answers the same questions

Decided by the owner of the app on 2027-01-01: a feature (sleep, timer, counting) never knows the types. It asks the place box (`task-links/place/`), and that asks every type, each in its own folder with its own rules. So a new type works with every feature that is on this layer.

| | home | hardlink | symlink |
|---|---|---|---|
| Where are its places | its group or the top list | one for each saved link | one for each saved link |
| `holds`: the task is really there, and this place alone keeps it on screen | yes | yes | no |
| `ownVrt`: its own VRT, so a turn and a share in that list | yes | yes | no |
| `counts`: the number on the group counts it | yes | yes | no |

- **No default.** A new question must be answered by every type, or the app does not build (`kind-plug.kt`).
- **A new type** is a folder with its answers and its switch, one line in `kinds.kt` and in `links-start.kt`, and its name in `serves` and `switchCalls` of the manifest. `KindsTest` says which is missing and takes the type through the rules on 20 000 random trees. One with a table of its own is read in `place-store.kt`.
- **A rule of one type** (what a hardlink hides) stays in its folder. When features must know the result, it becomes a question.
- **On the layer:** sleep and wake, the path of a run, the pause, Next, Locate, the counts on a group. **Not yet:** the class tabs, what a symlink shows, the kind filter, the wake alarm of a sleeping group. `scripts/home-baseline.txt` counts what still looks at the home or at one type by itself; it may only get less.

## Places

| Rule | | Holds |
|---|---|---|
| **R1** | A task has exactly one home: the top list or a group that exists. | yes, since 7.98.14 |
| **R2** | A hardlink names a task and a group that exist. | yes |
| **R3** | A task is in a group only once, as home or as hardlink. | yes, since 7.98.13 |
| **R4** | A group is never inside itself, by homes, by hardlinks or by both. | yes, since 7.98.13. A loop of homes that a sync made is opened (7.98.14); one with a hardlink in it is not yet: bug 17 |
| **R5** | A place that comes into a list starts like a new task: at the average. That is a new task, a new hardlink and a task moved into another group. | yes, since 7.98.14; not when a finished task is set back to not done: bug 16 |
| **R6** | Each place follows its own group: a place whose group sleeps is hidden, the others stay. When the task itself sleeps, is done or waits for a slot, all its places are hidden. | yes, since 7.98.22 |
| **R7** | After sleep each place has the lag it left with (at most what the scheduler allows). | home yes, hardlinks no: bug 7 |
| **R8** | A run counts once for the task, in all its places, and for the groups on the path it was started from, all the way up. | no, bug 6 |
| **R9** | When the home is deleted the oldest hardlink becomes the home and keeps its VRT. A task without a place is deleted. Deleting a group takes exactly the tasks that have no place outside it. "Done" is for all places, and clearing the done ones deletes all places. | yes, since 7.98.14, but not always the oldest: bug 13 |

## What a hardlink hides

| Rule | | Holds |
|---|---|---|
| **R10** | A hide rule belongs to one hardlink and names something that exists. It goes when either of them goes. | yes |
| **R11** | The numbers and the time on a group's card are those of what is shown when it is opened. | counts since 7.98.24, the time always; not in the class tabs: bug 14 |
| **R12** | The shares in an open group make 100 %. | yes, not in the class tabs: bug 14 |

## Symlinks

| Rule | | Holds |
|---|---|---|
| **R13** | A symlink has no VRT, no share and no time of its own, and goes when its group goes. | yes |
| **R14** | It says "Broken link" only when its target was deleted. | no, bug 10 |
| **R15** | It shows the time of its target. | no, bug 11 |

## Bugs

A number is never used again; repaired are 1 and 2 (7.98.13), 8, 9 and 15 (7.98.14), 3 (7.98.22), 4 (7.98.24). 5 was no bug: the sum it was about was worked out and never shown; the time on a card comes from the history, which follows the path of each run. Found on 2027-01-01 by random steps on the real repository with a real database and by 3,000 random trees in the real list builder.

| | What you see | Why | Fixed in |
|---|---|---|---|
| **6** | A hardlink inside a hardlink: the time goes to the wrong groups above | a press remembers one hardlink, not the path | step 6, database |
| **7** | After sleep a hardlink is first, or last, for a long time | a hardlink has no saved lag | step 6, database |
| **10** | A symlink to a finished task says "Broken link" | the list looks among the active tasks only | step 5 |
| **11** | A symlink always shows time 0 | nothing ever writes `task_links.totalRunTime` | step 5 |
| **12** | A hardlink with hidden children becomes the home: the hidden ones are shown again | a home cannot hide anything | open, a decision for step 4 |
| **13** | Which hardlink becomes the home is not always the oldest, and can differ between two devices | `getForTask` has no order | step 3 |
| **14** | The Deadline, Realtime and Fair tabs show share 0, and 0 tasks and time 0 on a group | `itemFor` does not fill them in. For all rows | step 3 |
| **16** | A finished task that is set back to not done is first in its list for a long time | it keeps the VRT from when it was finished | open, to be decided |
| **17** | After a sync a task can be twice in one group, or a group inside itself through a hardlink, when two phones did one half each | only loops of homes are opened | open, to be decided |
| **18** | While the home group of a task is hidden: the kind filter of the Queue does not list it, a tap on its symlink opens the edit page, and a sleeping group that holds only a hardlink of a deadline or realtime task sets no alarm for its wake | these three look at the home only | with the symlink step |

## The test

`HardlinkRulesTest` in `task-storage` takes random steps and looks at R1 to R7, R9, R10 and the last part of R13 after each one:

    ./gradlew :capabilities:task-storage:testDebugUnitTest --tests "*HardlinkRulesTest"

It needs no phone. The first time Gradle loads an Android image for it, so it needs the internet then. `knownBroken` in the test is the part of this list it can see. A fix takes its line away there and here.
The rules of the list (R11, R12, R14, R15) get their test in the project when the list asks the box (step 3): today the list builder needs the whole screen to run.

## The steps

1. This page and the test. 2. `hardlink.check`: may this task go there (7.98.13). 2b. Bugs 8, 9 and 15 (7.98.14). 3. `hardlink.read`: the box answers where a task is shown (7.98.20, nothing looks different); `path.read`: which groups are above a place (7.98.21); `shown.read`: each place follows its own group (7.98.22); the place box for every type (7.98.23); counts on a group (7.98.24); then the class tabs (14), which hardlink becomes the home (13), alarm, kind filter and Locate (18), each by asking the place box. Who only carries the id of a place (wake, call, card, timer) asks nothing. 4. `hide.read`. 5. `symlink.read`. 6. Lag and path saved for each place.
