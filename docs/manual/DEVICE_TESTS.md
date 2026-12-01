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

Unit tests (no device): `./gradlew :capabilities:call-autoswitch:testDebugUnitTest` (placement maths and the show/hide rule).

Manual check, with the debug app on a phone:

1. Auto Switch ▸ Quick Switch on ▸ **Hover Bubble** on. The first time, a dialog explains the Accessibility service and opens Android's
   Accessibility settings: turn on **Hover Bubble (call task)**. The badge in Auto Switch turns green.
2. **Fixed** position: press *Set portrait* / *Set landscape*, tap where the bubble should sit, *Save*. **Draggable**: drag it during a call.
3. Call the phone. The bubble appears over another app (not over this one); tap = pause / resume the call task; rotate = it moves to that
   orientation's spot; open the keyboard = it hides.
