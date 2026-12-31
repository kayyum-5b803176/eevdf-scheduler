# An endless loop in a box freezes who asks it

A socket contains a box that throws, but it cannot end one that never answers: the question runs on the asker's thread. The boxes so far are short
math without loops over unknown data, so it cannot happen today.

**Tried** in a model outside the project (2026-12-31): the work of the lower boxes runs in a lane of its own, a watchdog gives a lane up after 100 ms,
closes the box that held it and starts a new lane; the timer never asks a box. Result: the timer kept running (longest gap 12 to 13 ms) and the other
boxes answered 119 to 120 of 120 questions. A first version that did not skip the closed box in the queue failed (15 of 120).

**Limit:** a lane that was given up keeps one processor core busy until the app starts again.

**Next step:** when a box needs more than short math, or together with the core stage (timer, alarm, presses).
