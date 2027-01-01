# The bus log can hide a failure, and forgets everything

**Asked** by the owner (2027-01-01): "is even the bus log and network protocol right. The reason the bus exists is so I can see that this was sent to another
function properly or lost somewhere, and what was sent by whom" — so that a problem is found in the log in seconds, and not guessed for days.

**Measured** the same day on the real bus. Right today, with the reason on the row: receiver gone, function renamed, other fields, crashed, hangs, not
allowed, busy, quarantined. Each row has who, to whom, what was sent and the answer.

| # | Hole | Fix | Size |
|---|---|---|---|
| A | The log is in memory only, 500 rows: after the app was killed it is empty, so the night is gone in the morning | keep it in a file in the app's own storage, not synced, oldest rows deleted; a line where the app was closed and started. Measure first: writing must not slow the app | one version |
| B | An event of bus v1 whose listener crashes shows as a normal row, without a problem | the row names the listener that failed and why | one version |
| C | "Ok" means received, not done: work that fails later in the background leaves the row green | the receiver answers after the work, with what it did ("alarm set for 10:00"); alarm, timer and wake first | one version each |
| D | A message that was never sent leaves nothing | a check for the important ones: a wake was due and nothing rang. Needs A and C | later |
| E | Work that does not use the bus is not in the log: about 140 direct calls to the database in 7 capabilities, about 120 places that send a message in the whole app | comes with closing the boxes | with the boxes |

**Next step:** A, the file list and the time a write takes, then B.

**Also open, found on the way:** `latest-value-test.kt` in the kernel calls `bus.publish` without `publisherId` at four places, so `./gradlew :kernel:test` does not
compile and none of the kernel tests runs on the owner's computer. `CardSpecTest` in design-system looks for `wake-prompt-dialog.kt`, which is gone.
