# Device tests

Need a phone (USB debugging on) or an emulator connected.

## Interrupt tests (automatic)

- Android Studio: green arrow next to `InterruptReturnMemoryTest`.
- Gradle: `./gradlew :capabilities:task-list-screen:connectedDebugAndroidTest`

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
