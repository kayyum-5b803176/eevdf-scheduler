# Scheduler

**Scheduler** is an Android app that plans your day the way an operating system plans a processor. You describe your work as tasks with a priority, a time slice and optional limits; the app decides what runs next, runs the timer, wakes you when something is due, and keeps going when the app is closed.

The scheduling policy is modeled on Linux: the normal **EEVDF** scheduler (earliest eligible virtual deadline first) for everyday tasks, and the **deadline**, **realtime** and **idle** classes for tasks that must run at a fixed time or within a time budget.

- Package: `com.eevdf.scheduler`, app name "Scheduler", version 7.98.28
- Android 12 or newer (`minSdk` 31), built against Android 14 (`targetSdk` and `compileSdk` 34)
- Kotlin, Gradle (multi-module), Hilt, Room, coroutines

## What it does

**Tasks and groups**
- Tasks with a name, description, colour and a time slice; groups that hold other tasks (a task tree, like control groups).
- **Priority** 1 to 7 sets how much of the processor a task gets next to its siblings.
- **Limits:** a run-time quota per period (for example 2 hours per day), a pinned percentage share, and slots (how many tasks inside a group may run at once).
- **Load factor:** cognitive, physical and emotional effort, combined into one number.
- **Links and forks:** symlinks and hardlinks to place a task in more than one group, and forking a task or group into a copy.

**Scheduler classes**
- Normal (EEVDF) for nearly every task. Per task you can choose Deadline (runtime and deadline), Realtime (priority, policy, days and time window), Normal or Idle.
- Wake rules decide whether a task that wakes by itself may preempt the one that is running, with an optional "Linux preemption rule" for ties.

**Timers, wakes and alarms**
- A timer that keeps running when the app is closed, with sleep and repeat cycles and wake profiles (Default, Notice, Alert, Custom).
- Alarms that sound on time even in Doze (AlarmManager is the guaranteed path), a full-screen alarm page, and sound and vibration profiles.
- End alerts when a deadline budget or a realtime window runs out while a task is running, with a card to dismiss or pause.
- Alarms and wakes are set again after a reboot or an app update.

**Interrupts and phone calls**
- Interrupt tasks (slots INT-A and INT-B) that take over when called.
- **Auto Switch:** a phone call switches to the call task and back when it ends; Quick Switch shows a hover bubble to flip between modes.

**Data**
- Statistics: overview, charts and a month calendar.
- Backup and restore of the database, with safety copies kept by the app.
- **Multiuser sync** through a shared folder, or with another phone over Bluetooth. Every user keeps their own database and only a journal of changes is shared.
- A file manager for the sync folder and backups (copy, move, delete, zip, extract), with long jobs kept alive in a foreground service.

**Looking inside**
- A **bus log** page (Settings) that shows every message between the app's parts, with filters, a route for each packet, a map of the parts and their access rules. It is how this app is debugged on the device.

## Build and install

Requirements: JDK 17, the Android SDK with platform 34, and the Gradle wrapper that ships in the repo (Gradle 8.9, Android Gradle Plugin 8.5.2, Kotlin 2.0.21).

```bash
./gradlew :app:assembleDebug     # debug APK
./gradlew verifyAll              # architecture guard + unit tests + detekt
bash scripts/check_architecture.sh
```

Or open the project in Android Studio and run the `app` configuration on a device or emulator running Android 12 or newer.

The APK is named `eevdf-scheduler-v<version>(<code>)-<buildType>.apk`.

**Release signing.** Create `keystore.properties` in the project root (it is not committed) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it a release build falls back to the debug key and is not publishable.

**Permissions** the app asks for, and why: exact alarms, notifications and full-screen alerts (timers and alarms); display over other apps and usage access (the hover bubble and Quick Switch); phone state (Auto Switch); battery optimisation exemption and boot (wakes after a reboot); foreground service (long timers, file jobs and sync); Bluetooth (phone-to-phone sync); messages between the users of one phone (`INTERACT_ACROSS_USERS`, optional, given only with adb); storage access (backup, sync folder and file manager).

**Device tests** need a phone or emulator: see [`docs/manual/DEVICE_TESTS.md`](docs/manual/DEVICE_TESTS.md).

## How the code is organised

The app is a **microkernel plus capabilities**. A change limited to one behaviour should not touch other files.

```
app/            Application shell: manifest, Hilt entry, signing
composition/    Wiring only: binds capabilities together, never computes
kernel/         Small dependency-free core: clock, crash isolation, supervisor, the two buses
capabilities/   35 capabilities, one folder per job (the only folder that grows)
build-logic/    Gradle convention plugin
scripts/        The architecture guard and its baselines, new_capability.sh
docs/           manual/, handoff/, reference/, module/
```

- A **capability** (`capabilities/<name>/`) does one job and owns its code, state and screens: for example `task-storage`, `task-scheduling`, `task-list-screen`, `alarm-ringer`, `task-wake`, `call-autoswitch`, `multi-device-sync`, `backup-restore`, `bus-log`.
- Capabilities never import each other's internals. They talk only through the kernel, and each declares what it uses and offers in a `manifest.kt` (a test fails if the code and the manifest disagree).
- A new capability is one new folder: `bash scripts/new_capability.sh <name>`. The build finds it, and it plugs into the slots of others without changing them.
- Screens are files (`*.screen.yaml`) drawn by one shared screen activity; sizes come from named dimens.
- Two buses live in the kernel. **Bus v1** is publish/subscribe and request/respond on topics. **Bus v2** is a packet network: files are nodes, folders have switches, capabilities are routers, with typed replies, priority and admission control, a packet header and codec, safe repeats, and unicast and multicast. The alarm path never depends on the network.
- `scripts/check_architecture.sh` enforces the structure (kernel size, no cross-capability imports, manifests, fixed root folders, no typed-in sizes, files under 1000 lines, and more).

## Documentation

| Read | For |
|---|---|
| [`docs/handoff/README.md`](docs/handoff/README.md) | Continuing the packet-network work: working rules, current state, next steps |
| [`docs/manual/CHANGELOG.md`](docs/manual/CHANGELOG.md) | Every version, newest first |
| [`docs/manual/ADDING_A_FEATURE.md`](docs/manual/ADDING_A_FEATURE.md) | Adding a capability in four steps |
| [`docs/manual/CAPABILITIES.md`](docs/manual/CAPABILITIES.md) | Every command and slot (written by the build) |
| [`docs/manual/NAMES.md`](docs/manual/NAMES.md) | How a bus name is made |
| [`docs/manual/LINK-RULES.md`](docs/manual/LINK-RULES.md) | The rules of hardlinks and symlinks, and where the code breaks them |
| [`docs/manual/SCREENS.md`](docs/manual/SCREENS.md) | How screens are defined |
| [`docs/manual/SYNC-ARCHITECTURE.md`](docs/manual/SYNC-ARCHITECTURE.md) | How sync and restore work |
| [`docs/manual/DEVICE_TESTS.md`](docs/manual/DEVICE_TESTS.md) | Tests that need a device |
| [`docs/manual/ARCHITECTURE.md`](docs/manual/ARCHITECTURE.md), [`docs/manual/EVENT-BUS-ARCHITECTURE.md`](docs/manual/EVENT-BUS-ARCHITECTURE.md) | History of the microkernel migration (older than the packet network) |
| [`docs/module/`](docs/module/) | Notes on the Doze-immune alarm and the full-screen alarm overlay |

## License

No license file is included in this repository.
