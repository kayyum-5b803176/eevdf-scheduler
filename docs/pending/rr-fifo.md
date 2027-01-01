# FIFO and RR for realtime tasks

**Put off** by the owner on 2027-01-01: leave the choice as it is, build it properly in a later version.

**Seen.** The edit page saves FIFO or RR (`rtPolicy`), and nothing reads it: two open realtime tasks go by `rtPriority` whatever is chosen.

**What is there.** In the realtime box: `RtPolicy.pickRr` and `advanceRr` (rule, no test), `rr-state.kt` (remembers whose turn it is). Neither is connected.

**Not decided.**
- When does the turn go to the next one: after a time slice, at a pause, or when the window closes?
- Who takes turns: tasks with the same start time (what `pickRr` does) or with the same priority (what Linux does)?
- Whose turn it is: on each device by itself, or synced?

**Next step.** Decide these three, then a new question in `realtime-plug.kt`, its answer in the switch, and the order (`hoist-ranker.kt`) asks it.
