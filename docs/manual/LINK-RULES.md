# The rules of hardlinks and symlinks

R6 and R15 were decided by the owner of the app on 2027-01-01. The others say how the code was meant to work; "a task moved into another group" in R5 is a proposal until step 2. The code follows this page, not the other way round. Where it does not yet, the rule says so, and the bug is in the list below.

**Place**: where a task is shown. Its home is one, each hardlink is one more. They follow the same rules.
**Path**: the groups above a place, up to the top list, through the hardlinks that lead there.
**Symlink**: only an arrow to a task.

| | One for the task | Own for each place |
|---|---|---|
| | name, slice, weight, quota, class, total time, load, done, its own sleep | VRT, lag, and for a hardlink what it hides |

## Places

| Rule | | Holds |
|---|---|---|
| **R1** | A task has exactly one home: the top list or a group that exists. | no, bug 9 |
| **R2** | A hardlink names a task and a group that exist. | yes |
| **R3** | A task is in a group only once, as home or as hardlink. | no, bug 2 |
| **R4** | A group is never inside itself, by homes, by hardlinks or by both. | no, bugs 1 and 2 |
| **R5** | A place that comes into a list starts like a new task: at the average. That is a new task, a new hardlink and a task moved into another group. | no, bug 8 |
| **R6** | Each place follows its own group: a place whose group sleeps is hidden, the others stay. When the task itself sleeps, is done or waits for a slot, all its places are hidden. | no, bug 3 |
| **R7** | After sleep each place has the lag it left with (at most what the scheduler allows). | home yes, hardlinks no: bug 7 |
| **R8** | A run counts once for the task, in all its places, and for the groups on the path it was started from, all the way up. | no, bug 6 |
| **R9** | When the home is deleted the oldest hardlink becomes the home and keeps its VRT. A task without a place is deleted. Deleting a group takes exactly the tasks that have no place outside it. "Done" is for all places, and clearing the done ones deletes all places. | no, bugs 9 and 13 |

## What a hardlink hides

| Rule | | Holds |
|---|---|---|
| **R10** | A hide rule belongs to one hardlink and names something that exists. It goes when either of them goes. | yes |
| **R11** | The numbers and the time on a group's card are those of what is shown when it is opened. | no, bugs 4, 5 and 14 |
| **R12** | The shares in an open group make 100 %. | yes, not in the class tabs: bug 14 |

## Symlinks

| Rule | | Holds |
|---|---|---|
| **R13** | A symlink has no VRT, no share and no time of its own, and goes when its group goes. | yes |
| **R14** | It says "Broken link" only when its target was deleted. | no, bug 10 |
| **R15** | It shows the time of its target. | no, bug 11 |

## Bugs

Found on 2027-01-01 by random steps on the real repository with a real database and by 3,000 random trees in the real list builder.

| | What you see | Why | Fixed in |
|---|---|---|---|
| **1** | Choose a group's own subgroup as its parent in the edit page: both disappear, and the save never ends | the picker leaves out only the group itself; `findNearestEnabledLoadFactor` walks round for ever | step 2 |
| **2** | The same task twice in one group; a group inside itself through a hardlink | only the links page checks for a loop, nobody checks for twice; the edit page and the storage check nothing | step 2 |
| **3** | The home group sleeps and the hardlink in an awake group is gone too | `allTaskMemberships` asks for the task, not for the place | step 3 |
| **4** | A group with a hardlink inside says 0 tasks | `countDescendants` counts homes only | step 3 |
| **5** | The time on a group leaves out its hardlinks; the same group shows another time as a hardlink | the sum is made of homes, and a hardlink row adds the group's own time | step 3 |
| **6** | A hardlink inside a hardlink: the time goes to the wrong groups above | a press remembers one hardlink, not the path | step 6, database |
| **7** | After sleep a hardlink is first, or last, for a long time | a hardlink has no saved lag | step 6, database |
| **8** | A task moved into another group is first there for a long time | it keeps the VRT of its old list. Not only with hardlinks | with step 2 |
| **9** | Delete a group with a finished task inside: that task stays behind and has no group | `getChildrenOf` leaves out the done ones. Not only with hardlinks | with step 2 |
| **10** | A symlink to a finished task says "Broken link" | the list looks among the active tasks only | step 5 |
| **11** | A symlink always shows time 0 | nothing ever writes `task_links.totalRunTime` | step 5 |
| **12** | A hardlink with hidden children becomes the home: the hidden ones are shown again | a home cannot hide anything | open, a decision for step 4 |
| **13** | Which hardlink becomes the home is not always the oldest, and can differ between two devices | `getForTask` has no order | step 3 |
| **14** | The Deadline, Realtime and Fair tabs show share 0, and 0 tasks and time 0 on a group | `itemFor` does not fill them in. For all rows | step 3 |

## The test

`HardlinkRulesTest` in `task-storage` takes random steps and looks at R1 to R5, R7, R9, R10 and the last part of R13 after each one:

    ./gradlew :capabilities:task-storage:testDebugUnitTest --tests "*HardlinkRulesTest"

It needs no phone. The first time Gradle loads an Android image for it, so it needs the internet then. `knownBroken` in the test is the part of this list it can see. A fix takes its line away there and here.
The rules of the list (R6, R11, R12, R14, R15) get their test in the project when the list asks the box (step 3): today the list builder needs the whole screen to run.

## The steps

1. This page and the test. 2. `hardlink.check`: may this task go there. 3. `hardlink.read`: everyone asks the box where a task is shown. 4. `hide.read`. 5. `symlink.read`. 6. Lag and path saved for each place.
