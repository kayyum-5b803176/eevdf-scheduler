# Device tests (instrumented)

Tests that run **on a connected phone or emulator**. They need a device; `./gradlew test` does not run them.

| Test | Module | What it checks | Runs how |
|---|---|---|---|
| `InterruptReturnMemoryTest` (8 tests) | `:capabilities:task-list-screen` | INT-A / INT-B return-to memory: each slot keeps its own, switching A ↔ B never copies or clears it, an INT tap never closes the card, a sleeping / completed task is not returned to but stays remembered, deleting it clears it, memory survives a "reboot" | Automatic |
| `RealCallSwitchTest` | `:app` | The call auto-switch with a **real incoming call**: task switches to INT-A when the call arrives, back when it ends | **Semi-automatic: you phone the device** |

## Run the automatic tests

Phone connected (USB debugging on), then either:

- Android Studio: click the green arrow next to `InterruptReturnMemoryTest`, or
- `./gradlew :capabilities:task-list-screen:connectedDebugAndroidTest`

They run in the module's own test APK with an in-memory database: they never touch the installed app's data.

## Run the real-call test

It is **off by default**, because it waits for a person to phone the device (it would hang a routine run).

1. Make a run configuration for it: open `RealCallSwitchTest` and click the green arrow once.
2. Run ▸ **Edit Configurations…** ▸ *Android Instrumented Tests* ▸ `RealCallSwitchTest` ▸ **General** tab ▸
   **Instrumentation extra params** ▸ `…` ▸ **+** ▸ name `realCall`, value `true`. (Without it the test shows as *skipped*, with an explanation.)
   - Optional: `callTestWaitSeconds` (default `120`) — how long to wait for the call, and again for the hang-up.
3. Run it with the phone connected. Watch the phone's screen (a toast) or Logcat (filter `CALL_TEST`).
4. When it says **CALL THIS PHONE NOW**, phone the device from another phone and let it ring. The test checks that INT-A is running and the
   previous task paused.
5. When it says **HANG UP**, end the call. The test checks that the previous task is running again and INT-A paused.

Gradle instead of Android Studio:

```
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.eevdf.app.call.RealCallSwitchTest \
  -Pandroid.testInstrumentationRunnerArguments.realCall=true
```

### Things to know

- It runs in the **debug** app (`com.eevdf.scheduler.debug`), a different package from the release app. It uses the debug app's data only,
  and tidies up after itself (deletes its tasks, restores the call settings and the previous INT-A).
- **Every test run reinstalls the app and wipes its permissions.** The call test needs the *Phone* permission (`READ_PHONE_STATE`). It is
  granted at install time by `installation { installOptions("-g") }` in `app/build.gradle.kts`, and the test also tries `pm grant` itself.
  If it stops with *"READ_PHONE_STATE is not granted"*, the message includes why; grant the permission by hand in
  Settings ▸ Apps ▸ (debug app) ▸ Permissions and run again.
- The app **process is alive** during the test (it hosts it), so a call arriving while the process is dead is **not** covered — check that
  by hand (force-stop the app, call the phone).
- Not covered either: Quick Switch OFF (the test forces it on), the call bubble (forced off), a task waiting for a group-semaphore slot,
  and tapping INT while the expiry alarm is ringing.
- If the test fails because the call never switched, the failure message says whether the receiver ever saw the call (last call state):
  not seen → the system broadcast did not arrive (permission, or the phone maker's battery / auto-start restrictions on the debug app);
  seen → the switch itself failed (look at `CallSwitchService` in Logcat).

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `AAPT: error: resource … not found` when running a module's tests | The module's layouts use a resource owned by a module it does not depend on. The app build hides it (it packs everything); a module's test APK does not. Move the resource into the module that uses it. |
| Test shows *skipped* | `realCall=true` is not set (real-call test only). |
| Process crashes during the call test | Read the "Logcat of last crash" in the run output; the first such crash found was a Hilt injection-order bug in `BubbleOverlayService` (fixed in 6.66.7). |
