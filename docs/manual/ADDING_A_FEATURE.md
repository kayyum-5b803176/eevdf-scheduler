# Adding a capability

The rule: **new hardware goes into a slot; nobody changes the hardware that is already there.** A new capability is one new folder. The only reason to open a file of another capability is that it does not offer what you need yet (see "When a slot is missing").

## The four steps

1. **Look it up.** [`CAPABILITIES.md`](CAPABILITIES.md) lists every command you may send and every slot you may plug into. The build writes this file, so it is never out of date.
2. **Make the folder.** `bash scripts/new_capability.sh wifi` makes `capabilities/wifi/` with four small source files and a test. It builds as it is.
3. **Fill in `manifest.kt`.** It is the only place where you say how you are connected:

   | In the manifest | Means | Example |
   |---|---|---|
   | `serves` | what I offer | `Address("wifi", "state.read")` |
   | `calls` | what I use of others | `Address("adb", "users.read")` |
   | `plugs` | where I appear | `Plug("settings.menu", "Wifi", opens = "com.eevdf.capabilities.wifi.WifiActivity")` |
   | `slots` | where others can appear in me | `"wifi.menu" to "entries of the wifi page's menu"` |
   | `joins` | signals I listen to | `Address("group", "app", "app.stop")` (the app is stopping) |

4. **Write the code** in `wifi-endpoints.kt`, sync Gradle, build. The build finds the folder by itself. If something does not fit, it stops and says what: a slot or command that does not exist (with the nearest name), a command that nobody answers, a capability that nothing hands to the app.

## Good to know

- `<name>-bindings.kt` hands the capability to the app. You normally never open it again.
- The `...Endpoints` class is made at every process start, before any page. It only registers: no work, no database, no message to others there.
- A `Plug` does exactly one thing: `call` sends a command without content, `opens` starts a page.
- Permissions, receivers and activities go into the capability's own `src/main/AndroidManifest.xml`; Android's build merges it.
- A name is `owner.thing.action`, with an explanation behind it. The rules are in [`NAMES.md`](NAMES.md); the build names every mistake.

## A new way to reach other devices

It plugs into the sync with `Plug("sync.connection", "Cable", answers = "cable")`; the sync is not changed. `answers` means: I answer every command the slot asks for, under my own id. `capabilities/bluetooth/` is the example to copy. It has

- the six commands: `radio.read`, `devices.read`, `listening.start`, `listening.stop`, `connection.start`, `connection.stop`; the build names one that is missing;
- the two reports `Multicasts.RADIO_CHANGED` and `Multicasts.CONNECTION_CHANGED`;
- a `ConnectionSource` in its bindings for the bytes, because a stream does not fit in a message.

The sync does not encrypt and does not ask who is calling: it trusts that only devices the person paired can connect. Whoever plugs in has to make sure of that, as Bluetooth pairing does.

## A feature that hides tasks

Do not touch a list, the repository or the scheduler. Plug into the gate (`capabilities/logic-gate/`, 7.98.28): one yes is enough, and no feature knows the others.

1. Manifest: `serves` your address, for example `Address("my-feature", "time.give")`, and `plugs = listOf(Plug("gate.hidden", "My feature", call = that address))`.
2. Answer it: `net.answer(GatePlug.input(that address), "my-file.kt") { q -> GateInput(true, idsToHide) }`. `TaskPlug.tasks(q.rows)` are the tasks, `q.items` their places, `q.said` who is hidden so far.
3. Only on one tab: `yesOn = mapOf("schedule" to ids)`. Changes by the clock: `until` = when to look again.
4. Your setting was changed: send `Multicasts.HIDDEN_CHANGED`, and the lists look again.

While your feature crashes it hides nothing, the others go on, and no order is stored.

## When a slot is missing

Then the page or service that should offer it needs one change, once: it names the slot in its `slots` and reads it with `SlotBoard.plugs("its.slot")`. Everything after that plugs in without touching it. Do not add your capability's name there.

## Old way and new way

`accessibility`, `adb`, `bluetooth`, `notification`, `run-history`, `shutdown`, `sound`, `timer-card` and `vibration` hand themselves over like this. The other capabilities are still named in `composition/` (`capability-bindings.kt`, `all-manifests.kt`) and work as before; copy `adb`, not them.

---

# Rules for a change that touches data

The part below is older (it speaks of a `:feature` module that no longer exists). What it says about the database is still in force.

## Adding a feature without breaking an existing one

The rule this whole setup exists to enforce:

> **A feature's diff should touch zero files owned by another feature.**

If it can't reach another feature's files, it can't break them. Everything
below is in service of that one line.

---

## Checklist

Copy this into the PR description.

- [ ] Lives in its own package under `feature/src/main/<name>/kotlin/com/eevdf/feature/<name>/` — `:feature` is a real Gradle module (Phase 7); physical resources for the feature go in the sibling `feature/src/main/<name>/res/`, not a shared top-level `res/`
- [ ] A brand-new subfeature adds its `kotlin`/`res` pair to the `subfeatures` list in `feature/build.gradle.kts`, or its files won't be picked up
- [ ] Does **not** import from another `feature/<name>/` package (importing `feature/ui/`, the shared design system, or `feature/shared/`, cross-feature prefs/signals, is fine) — `scripts/check_architecture.sh` enforces this
- [ ] Persisted data is in **its own table**, not new columns on `tasks`
      (`tasks` is frozen — `TaskSchemaFreezeTest` fails the build if it grows)
- [ ] Nothing to do for sync or backup: both pick a new table up automatically (v6.38.0 — see `SYNC-ARCHITECTURE.md`). If the table must NOT be shared between users, say so in the PR; that needs an explicit exclusion in `SyncSchema`
- [ ] If it added a Room migration: version bumped, migration registered in `addMigrations()`, schema JSON committed
- [ ] Any new `Task` field round-trips through backup (the test forces this)
- [ ] No new `object` holding mutable state — use an injected `@Singleton` with `StateFlow`
- [ ] Gated behind a `FeatureFlag` for its first release
- [ ] Entry point wrapped in `safeFeature("name") { ... }` so a crash can't take down the alarm service
- [ ] Anything that sets an AlarmManager alarm, or needs re-configuring after a reboot / app update, subscribes to `system.restore-requested` (published by `boot-receiver`) and rebuilds from its own saved state, **idempotently** and inside the bus's 5 s handler limit — `scripts/check_architecture.sh` (step 8) enforces the subscription
- [ ] Unit tests for its logic; `./gradlew verifyAll` is green
- [ ] Diff touches no file owned by another feature

---

## The migration protocol (read this before touching TaskDatabase)

This is where two people working in parallel break each other, and neither
branch looks wrong on its own.

**The failure:** you and a teammate both branch from version 21. You both write
`MIGRATION_21_22`. Both branches pass CI. Both merge. Git flags a conflict in
the migration list, someone renumbers one to 22→23 — but their **device already
ran the old 22**, so Room sees "already at 22" and never runs the renumbered
migration. Their local DB now silently differs from what every user will get.

**The protocol:**

1. **Claim the version number before you write it.** On a small team, say it in
   chat. It takes ten seconds and removes the whole class of problem.
2. **Never renumber a migration that has been merged.** Renumber only your own
   unmerged one.
3. **After renumbering, wipe your device DB** — uninstall the app or clear its
   data. Otherwise you are testing a schema no user will ever have.
4. **Rebase onto main before merging.** This turns the silent case into a
   visible git conflict.
5. **Run `./gradlew :data:assembleDebug` and commit `data/schemas/`.** CI fails
   if you don't.

`scripts/check_architecture.sh` step 3 catches duplicates, gaps, unregistered
migrations, and `fallbackToDestructiveMigration` (which silently wipes users).

---

## Where does my data go?

**Default: a new table.** Not a new column on `tasks`.

`tasks` has 51 persisted columns and 21 migrations because every feature ever
added became columns on one shared row. Adding one now forces edits to `Task`,
`TaskDatabase`, `TaskDao`, `TaskRepository`, `BackupManager`, `SyncFieldGuard`
and every UI file that maps the entity — six shared files, six chances to break
something unrelated.

`tasks` is **frozen**, and enforced twice: `TaskSchemaFreezeTest` reflects over
the entity, and the architecture guard flags a widening `ALTER TABLE` in a
migration. Use the pattern in [`SIDE_TABLE_TEMPLATE.md`](SIDE_TABLE_TEMPLATE.md).

Two things worth knowing about a side table:

- **Backup covers it for free.** Export copies the raw `.db` file into a zip.
- **Sync covers it for free too** (since v6.38.0). The sync engine reads the
  table list from the database itself, so a new table is captured, merged and
  restored with no change to the sync code. Rows are merged whole ("newest
  write wins"); only `tasks` is merged column by column. If your table has an
  auto-increment id, its rows are matched across users by content, not by id —
  never store that id in another table. See `SYNC-ARCHITECTURE.md`.

The narrow exception: a field the **scheduler itself** reasons about on every
tick (a `vruntime`-class value). Joining for those on a hot path costs real
frame time. If you think you have one, say so in the PR and justify it.

---

## Cross-feature communication

You need something another feature has. Ranked best to worst:

1. **Move the shared type down.** Pure logic → `:core`. Utility → `:shared`.
   Persisted data → `:data`. This is right more often than people expect.
2. **Define an interface in `:data` and inject it.** Your feature depends on the
   contract, not on their implementation.
3. **Emit an event both sides observe.** A shared `StateFlow` in `:data`.
4. **Import their class directly.** Blocked by the guard. If you truly must, add
   the edge to `scripts/feature_import_allowlist.txt` and explain why in the PR
   — you are adding debt someone will pay down later.

---

## Feature flags

```kotlin
// shared/FeatureFlag.kt
MY_FEATURE(key = "ff_my_feature", defaultEnabled = false, description = "...")
```

```kotlin
@Inject lateinit var flags: FeatureFlags

if (flags.isEnabled(FeatureFlag.MY_FEATURE)) {
    startMyFeature()
}
```

`defaultEnabled = false` for the first release, `true` once it's proven, then
**delete the flag**. Flags that outlive their feature create 2ⁿ configurations
nobody tests.

---

## Crash isolation

Wrap the **outer edge only** — a service entry point, `onReceive`, a render
pass. Never inside business logic; swallowing exceptions mid-transaction hides
bugs instead of containing them.

```kotlin
override fun onReceive(context: Context, intent: Intent) = safeFeature("my-feature") {
    handleIntent(context, intent)
}
```

Contained failures go to `CrashIsolation.report`. Wire that to Crashlytics or
Sentry as a **non-fatal** — a contained crash you never see is a bug you never
fix.
