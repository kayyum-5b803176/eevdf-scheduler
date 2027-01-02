# Three features for the logic gate (user, 2027-01-02: examples, build in future)

They were the test of the gate. Their rules were built on a copy of the app at 7.98.27: each one new folder, no old code file opened, 16 of 16 checks right. Nothing of them is in the app. How to plug in: `docs/manual/ADDING_A_FEATURE.md`, "A feature that hides tasks".

| Feature | Rule | Still missing |
|---|---|---|
| Time range (`time-affinity`) | a task is shown only between two times of the day, also over midnight; `until` = the next edge | where the person sets the time: the edit page has no slot for it; its own table, so that sync and backup take it |
| Empty group (`empty-group`, `empty.group.give`) | a group in which no task is shown is hidden on the Schedule tab only, Queue keeps it | approval of the table below |
| Load guard (`load-guard`) | while the load of all tasks is over a limit, only tasks with a small load factor are shown | a page for the limit and for what "light" is; its own table |

Empty means: nothing inside, only empty groups, only finished, sleeping or waiting tasks, or only an arrow to one of those. A hardlink or an arrow to a task that can still be done fills a group.

To decide: a task that runs stays shown until it is stopped (so in the trial), or it is paused.
