# Scrolling the task list feels a little slow

**Seen** by the owner on the phone, testing 7.98.0 (2026-12-31): "scroll felt slow a little bit". Everything else passed. Not known: debug or
release build, a hitch each second or all the time, and whether 7.97.0 was faster.

**Measured** on a computer, Java without its compiler (`-Xint`), which is nearer to a debug build; a phone is slower. A frame has 16 ms at 60 Hz, 8 ms at 120 Hz.

| Work on the screen thread | Time |
|---|---|
| quota of one row, old functions | 0.0012 ms |
| quota of one row, socket | 0.0014 ms |
| the same while "Watch every question" is on | 0.017 ms |
| the socket writes its row to the bus log, once a second for each asker | 0.25 to 0.6 ms |
| Android makes one new row (recording of 7.78.3, debug build) | about 49 ms |

**Known flaw:** the log row of a socket (`Line.row` in `kernel/network/socket.kt`) is written on the thread that asks, here the screen's. `BusLog.recordSocket`
copies up to 500 rows for it. Fix: hand it to a background thread, in `socket.kt` only, and test that the rows still arrive in order.

**Main suspect, a guess:** the 49 ms for a new row, three to six frames. It is older than 7.98.0. Ideas: build hidden parts of a row only when they are
needed; make a few rows before they are needed; judge speed in a release build first.

**Next step:** a 10 second Perfetto recording of scrolling with a timer running and "Watch every question" off, and the kind of build. Only then code.
