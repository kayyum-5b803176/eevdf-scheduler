# Architecture

## Ownership & boundary philosophy

This document, and every phase below it, is governed by two source documents
kept alongside the repo (not committed here — ask if you need them re-attached):

- **`Linux Subsystem & Ownership Philosophy.md`** — the placement rule for any
  new file is *"which subsystem owns this responsibility?"*, never *"what type
  of file is this?"*. A folder exists because something owns it, not because
  a technical label matches. Shared code is the exception, not the default —
  it exists only when genuinely no subsystem owns the code AND multiple
  independent subsystems need it. Complexity is not eliminated, it is
  *contained*: pushed downward inside a stable boundary instead of spreading
  across the top level.

- **`Scalable Feature-Boundary Architecture.md`** — applies that philosophy to
  this specific shape of app. Every root is either **stable infrastructure**
  (changes slowly, defines how the app fundamentally works) or the **one
  designated growth surface** (`feature/`, which is allowed to grow without
  limit). A `contract/` layer exists specifically so features can participate
  in the system without the system — or a sibling feature — hardcoding their
  internals. The ownership test before creating anything new, in order: does
  a feature own it → does core own it → is it a stable cross-feature contract
  → is it shared persistence → is it platform/OS integration → is it
  genuinely ownerless and generic → only then, `shared/`.

Every phase in this file is a step toward the 8-root target those two
documents describe:

```
app/        composition root — DI wiring, manifest, application shell
contract/   stable extension points — what a feature is allowed to provide
core/       fundamental logic — pure JVM, no Android
data/       shared persistence
platform/   OS/Android integration
shared/     genuinely ownerless generic utilities
testing/    reusable fakes and fixtures
feature/    the one unbounded growth surface
```

Not all eight are real Gradle modules yet. The table below states which are
compiler-enforced today and which are still enforced only by
`scripts/check_architecture.sh` — a weaker guarantee, and the reason the
later phases exist.

## Module graph

**Current:**

```
:app ──▶ :contract, :feature, :core, :data, :platform, :shared
:feature ──▶ :contract, :core, :data, :platform, :shared
```

All eight conceptual roots now have a real home: six as Gradle modules
(`:core`, `:data`, `:platform`, `:shared`, `:testing`, `:contract`), one as
the newest module (`:feature`), and `:app` as the composition root. What's
left is internal reorganization within already-correct boundaries — see
Phases 5, 6, 8, 9, 10 below — plus one still-informal piece: `:feature`'s
own `ui/` subfolder is a genuine design system, physically inside `:feature`
for now rather than its own module. See Phase 7 for why.

| Module      | Kind      | Status | Rule |
|-------------|-----------|--------|------|
| `:core`     | Pure JVM  | ✅ real module | No Android, Room, Hilt or system clock. The Android plugin is deliberately withheld so purity is a **compile error**, not a convention. |
| `:data`     | AndroidLib| ✅ real module | Room entities, DAOs, repositories, backup/sync, scheduler facades. |
| `:platform` | AndroidLib| ✅ real module | Android adapters for `:core` ports (clock, alarms, RR store), plus `SoundManager`, `VibrationManager` (`platform.media`) and `NotificationHelper` (`platform.notification`) — moved from `app.core.*` during Phase 7's aftermath (see below), completing what Phase 5 had planned. |
| `:shared`   | Pure JVM  | ✅ real module | Cross-cutting utilities, feature flags, crash isolation. |
| `:testing`  | Pure JVM  | ✅ real module | Fakes, plus `:core`'s own unit tests (arguably belongs in `:core` — the doc defines `testing/` as reusable *infrastructure*, not the tests themselves; unresolved, low priority). |
| `:contract` | AndroidLib| ✅ real module (Phase 4, v5.11.0) | `AppRoutes` (`contract.nav`), `AlarmController`, `OverlayController`, `AlarmActions` (`contract.control`). Deliberately dependency-free — no `:core`, no `:data` — because a contract that needs another module's types has stopped being a contract. `AppRoutesTest` stays in `:app` (needs the Activity classes on its classpath, which `:contract` should never have). |
| `:feature`  | AndroidLib| ✅ real module (Phase 7, v5.12.0) | The unbounded growth surface, one Gradle module. Physically co-located per subfeature — `feature/src/main/task/{kotlin,res}/`, `feature/src/main/settings/{kotlin,res}/`, etc. — rather than scattered into type-based top-level folders, matching the ownership philosophy's "organize by who owns it" rule applied to resources too. One namespace (`com.eevdf.feature`), one manifest, one `R` class; per-feature isolation (task cannot import settings) is still `scripts/check_architecture.sh`'s job, not the compiler's, until a future per-feature-module split. Two buckets every feature is allowed to import without tripping the isolation check: `feature/ui/` (design system — 5 card views, `colors.xml`/`dimens.xml`/`themes.xml`) and `feature/shared/` (`AutoSwitchPrefs`, `DisplayPrefs`, `HardwareKeyPrefs`, `QuickActionPrefs`, `BubbleEventBus`, `CallEvents`, the `@AppPreferences` Hilt qualifier — genuinely cross-feature, Android-dependent, but not "an OS adapter for a `:core` port" so `:platform` was the wrong fit either). Both are physically inside `:feature` for now rather than dedicated modules. See Phase 7. |
| `:app`      | App       | ✅ real module | Composition root only, now that Phase 7 emptied it out: `SchedulerApplication`, DI wiring, a manifest with permissions + the bare `<application>` shell (components merge in from `:feature`'s manifest), and `res/` holding only the launcher icon + `app_name` (everything else moved to `feature/*/res/`). |

---

## The five guard rails

Everything here exists to answer one question: *can a new feature break a
working one?*

### 1. Feature isolation
`scripts/check_architecture.sh` fails the build if a feature package imports
another feature. Grandfathered edges live in
`scripts/feature_import_allowlist.txt`. **That list may shrink, never grow.**

    v4.3.0  15 edges
    v4.4.0   5 edges   (Phase 2a: relocations + AppRoutes)
    v4.5.0   1 edge    (Phase 2b: service-control contracts)

**Cross-feature behaviour goes through `:contract`** (`AlarmController`,
`OverlayController`, both in `contract.control`), with the implementation
living inside the feature that owns the behaviour and bound by that feature's
own Hilt module (`AlarmController` -> `feature/alarm/AlarmControlModule`,
`OverlayController` -> `feature/autoswitch/OverlayControlModule`). The arrow
points inward to an interface, never sideways to a sibling. As of Phase 4
(v5.11.0) this is a real Gradle module: a feature that reaches for
`app.core.control` no longer compiles, it has to depend on `:contract`.

**Shared code that is genuinely ownerless no longer lives in `app.core.*` at
all — that package doesn't exist anymore.** What was there moved to one of
three places, each per the ownership test: single-owner code went to its
feature (`RecentGroupPrefs`, `GroupTaskPrefs` → `feature/task`;
`SettingsPage`/`SettingsChangeLogger` → `feature/settings`, Phase 3, v5.10.0);
genuine cross-feature contracts went to `:contract` (`AppRoutes`,
`AlarmController`, `OverlayController`, `AlarmActions`, Phase 4, v5.11.0);
and genuinely-shared-but-Android-dependent code that isn't a `:core`-port
adapter went to `feature/shared` (`AutoSwitchPrefs`, `DisplayPrefs`,
`HardwareKeyPrefs`, `QuickActionPrefs`, `BubbleEventBus`, `CallEvents`, the
`@AppPreferences` qualifier — forced out of `:app` once `:feature` became a
separate module and could no longer reach back into it). `SoundManager`,
`VibrationManager`, `NotificationHelper` went to `:platform` for the same
reason, completing Phase 5 ahead of schedule. Nothing is shared by folder
name alone anymore — see Phase 7 for the compiler error that forced this.

**Navigation goes through `AppRoutes`** (`contract.nav`, moved from
`app.core.nav` in Phase 4), which resolves screens by class name so no screen
holds a compile-time reference to another. `AppRoutesTest` stays in `:app`
rather than moving with it — it needs the actual Activity classes on its test
classpath for `Class.forName` to resolve them, which `:app` has and
`:contract` deliberately never will.

### 2. Core purity
`:core` has no Android plugin. Adding `import android.*` there fails to compile.
The script double-checks in case someone adds the plugin.

### 3. Backup and sync field coverage
Two reflection-driven tests enumerate `Task`'s constructor:

- `BackupRoundTripCoverageTest` — fills every field with a distinct sentinel,
  round-trips it through the real export/import path, and names any field that
  didn't survive.
- `TaskFieldClassificationTest` — fails unless every field is declared
  `CONTENT`, `OPERATIONAL` or `IDENTITY` in `TaskFieldClassification`.

Neither has a hardcoded field list, so **adding field #52 and forgetting about
backup or sync turns the build red automatically.**

### 4. Database integrity
The guard checks that `@Database(version)`, the `MIGRATION_x_y` objects and the
committed schema JSON all agree; that every migration is registered in
`addMigrations()`; that no two branches claimed the same version; and that
`fallbackToDestructiveMigration` (silent data loss) never appears.

`TaskDatabaseMigrationTest` walks 1 → 21 on a device and asserts a v1 row still
exists at the end — schema validation alone won't catch a migration that
recreates a table without copying rows.

### 5. Complexity ratchets
No new file over 800 lines. `MainActivity`/`TaskViewModel` are over that limit
already, but are no longer exempt from the check. The metric isn't line
count, though — an early draft of this ratchet tried that and was wrong,
inconsistent with the long-function ratchet's own point below. It's function
count: each file's function count at the time this ratchet was introduced
(`MainActivity` 54, later re-set to 35 after Phase 10's extraction;
`TaskViewModel` 76) is its ceiling, and the build fails if either grows past
it. Growing an existing function doesn't move this number; adding a new one
does — that's the actual signal a new responsibility landed here instead of
in its own delegate. This was introduced in Phase 10 after the previous full
filename exemption let both files grow silently (1281→1362, 1151→1176 lines)
with no guard ever checking. No growth in global mutable state.

**Long-function ratchet** — the metric that actually matters for a team. No
function may exceed today's worst (199), and the count of functions over the
60-line target (29) may shrink but never grow. File length is deliberately NOT
the metric: splitting `setupObservers()` into nine functions made the file 65
lines longer and far easier to work in.

### 6. The `tasks` table is frozen
51 columns, enforced by `TaskSchemaFreezeTest` and by a guard check on widening
`ALTER TABLE`s. New feature data goes in a side table
(`docs/SIDE_TABLE_TEMPLATE.md`). This is the only guard that prevents a cause
rather than detecting a symptom.

---

## Runtime safety

This app runs a foreground alarm service, an overlay window and a call-state
receiver. Isolation between features matters more here than in a typical app,
because a crash in stats shouldn't stop an alarm from firing.

- **`FeatureFlag`** — local kill switches. A broken feature gets turned off, not
  hotfixed.
- **`safeFeature("name") { }`** — contains a crash at a feature's outer edge and
  reports it as a non-fatal. Outer edges only.

---

## Commands

```bash
./gradlew verifyAll              # everything CI runs
./gradlew checkArchitecture      # boundary + DB guards (~2 seconds)
./gradlew :testing:test          # pure core tests, no emulator
./gradlew :data:testDebugUnitTest  # backup/sync coverage guards
./gradlew detekt                 # static analysis
./gradlew :data:connectedDebugAndroidTest   # migration tests, needs a device
```

---

## Phase 2a — done (v4.4.0)

Relocated misfiled shared code out of feature packages, renamed the colliding
`TimerState` to `TaskTimerState`, and added the `AppRoutes` navigation seam.
Cross-feature edges 15 → 5.

## Phase 2b — done (v4.5.0)

`AlarmController` / `OverlayController` contracts, `AlarmActions`,
`AutoSwitchActivity` onto the repository. Edges 5 -> 1.

## Phase 3 — done (v5.10.0)

Ownership audit against `Linux Subsystem & Ownership Philosophy.md` and
`Scalable Feature-Boundary Architecture.md`. First pass: relocate code that
was filed as shared but has exactly one owner, and extract the one thing that
actually is a shared design system.

- `RecentGroupPrefs`, `GroupTaskPrefs` — `app.core.prefs` → `feature/task`
  (single caller / zero callers respectively; `GroupTaskPrefs` has no wiring
  today but is kept rather than deleted, on the basis that unwired code still
  has a future owner, not no owner).
- `SettingsPage`, `SettingsChangeLogger` — `app.core.settings` → `feature/settings`
  (an unwired contract pair meaningful only within that feature).
- `app.core.template` (`NavCardView`, `DropdownCardView`, `ToggleCardView`,
  `ValueCardView`, `ModelDiagramView`) → `app.ui` — kept shared, not moved into
  `feature/settings`, because a design system is infrastructure multiple
  features are expected to draw on, not settings-specific behaviour.

## Phase 4 — done (v5.11.0): the `:contract` module

Promoted `app.core.control` (`AlarmController`, `OverlayController`,
`AlarmActions`) and `app.core.nav` (`AppRoutes`) into a real `:contract`
Gradle module (`com.eevdf.contract.control`, `com.eevdf.contract.nav`).
Confirmed as contracts, not platform code: both controller interfaces have
zero Android imports; their implementations live inside the owning feature
bound via that feature's own Hilt module — exactly the shape
`Scalable_Feature-Boundary_Architecture.md` §8 describes. `:contract` takes no
dependency on `:core`, `:data`, `:platform` or `:shared` — a contract needing
another module's types has stopped being a contract.

**Resolved:**

- `AppRoutesTest` stays in `:app` as `com.eevdf.app.contract.AppRoutesTest`,
  importing `AppRoutes` from `:contract`. It needs the real Activity classes
  on its classpath for `Class.forName` — `:app` has them (transitively, until
  Phase 7), `:contract` should never carry that weight.
- `core.signals` (`BubbleEventBus`, `CallEvents`) stayed in `app.core.signals`
  at the time — cross-feature but a concrete `StateFlow` singleton, not an
  interface implemented per-feature like `AlarmController`, so folding it
  into `:contract` was deferred rather than assumed. It didn't stay there
  long: see Phase 7's aftermath below for why it had to move again.

## Phase 7 — done (v5.12.0): promote `feature/` to a real Gradle module

**Done out of order, ahead of Phase 5 and 6.** The original plan sequenced
this after platform relocation and the `feature/task` internal restructuring.
It moved first instead because the ownership trace found `feature/` had zero
external callers into it — nothing outside the tree depended on its internals
— making it the cleanest, lowest-risk extraction available, independent of
Phase 5/6's unrelated work. Phase 5 and 6 are still pending, just no longer
prerequisites.

**What moved:** all 69 feature files (`task`, `alarm`, `autoswitch`, `backup`,
`settings`, `stats`, `sync`) plus the `app/ui` design system (5 card views),
from `app.feature.*`/`app.ui` into one new `:feature` Gradle module,
`com.eevdf.feature.*`. `AppRoutes`'s constants (in `:contract`) and
`AppRoutesTest`'s package-prefix filter were updated to match — anything
still saying `com.eevdf.app.feature.*` after this phase is stale.

**Physical layout, not just package rename:** rather than one flat
`feature/src/main/{kotlin,res}/`, each subfeature is physically co-located —
`feature/src/main/task/kotlin/` sits next to `feature/src/main/task/res/`,
same for every other subfeature, plus `feature/src/main/ui/` for the shared
design system. `feature/build.gradle.kts` wires all of them into one
`sourceSets` block (`subfeatures.map { "src/main/$it/kotlin" }`), so it
remains a single module — one namespace, one `R` class — with resources
organized by owner instead of scattered into type-based folders (`layout/`,
`drawable/`, `values/` as one shared bucket for the whole app). This is the
ownership philosophy applied to resources, not just Kotlin packages.

**The resource-ownership trace** (every layout, drawable, string traced to
its consuming Activity/Fragment) found:

- Every layout/menu/drawable except the launcher icon has exactly one owning
  feature — moved cleanly, e.g. `item_task.xml` → `feature/task/res/layout/`.
- Two drawables (`ic_sync_dot`, `outline_skip_next_24`) are genuinely used by
  two different features (task's menu, autoswitch's bubble/services) →
  `feature/ui/res/drawable/`, the shared bucket, same test as any other
  shared code.
- `colors.xml`/`dimens.xml`/`themes.xml`/`values-night/colors.xml` (166 + 64
  + 244 + 61 entries) went to `feature/ui/res/values/` as units rather than
  split entry-by-entry — they're design tokens, used pervasively across every
  feature by nature, and tracing 500+ individual entries to a single owner
  each would manufacture ownership that doesn't exist. `:app` itself touches
  zero of them directly (confirmed — `SchedulerApplication`/`di/*` reference
  no `R.*` at all), so nothing was lost by not keeping a copy there.
- `strings.xml`'s 16 entries were **entirely unwired** — none referenced
  anywhere in code except `app_name` (via the manifest, not code). 15 moved
  to their name-matched feature (14 → `feature/task`, 1 → `feature/settings`,
  the lowest-confidence placement in this phase since no About screen
  actually exists yet) per the same "unwired code still gets a plausible
  future owner" rule applied earlier to `GroupTaskPrefs`. `app_name` stayed
  with `:app` — genuine app-identity, not feature content.
- `:app`'s own `res/` is now just the launcher icon assets (`mipmap-*/`,
  `drawable/ic_launcher_{background,foreground}.xml`,
  `values/ic_launcher_background.xml`) and a one-string `strings.xml`.

**Resolved:** whether `feature/ui/` deserves its own module (`:designsystem`,
sibling to `:contract`/`:shared`) was raised explicitly and deferred —
correct destination long-term, but adding a fifth new module in the same
session as `:contract` and `:feature`, none of which had a real compiler
signal yet, was assessed as unnecessary risk for this phase. `:shared` was
considered and rejected as the interim home: it's pure JVM by design (no
Android plugin), and that purity is the entire reason `DurationFormat`/
`FeatureFlag`/`SafeRun` are trustworthy without an emulator — bolting Android
resources onto it would blur the one-sentence purpose every subsystem here
is supposed to have. Revisit `:designsystem` once `:contract` and `:feature`
are both build-verified.

**Not done, despite the original plan:** `scripts/feature_import_allowlist.txt`
was *not* deleted. The original Phase 7 description assumed promoting
`feature/` would let the compiler replace the isolation script entirely, but
that was only true for per-feature *modules* — one `:feature` module gives
compiler enforcement of `app → feature` direction, not of `task ↛ settings`
within it. The allowlist and `scripts/check_architecture.sh`'s isolation scan
still do that job; both were updated for the new physical paths
(`feature/src/main/<name>/kotlin/...`) rather than removed.

### Phase 7 aftermath: what the first real compiler run found

Static analysis (grep-based verification) cleared Phase 7 before it shipped.
The first actual `:feature:kspDebugKotlin` run did not — it failed on
`TaskViewModel`'s `@AppPreferences`-qualified constructor parameter resolving
to `error.NonExistentClass`. Investigating that one error surfaced a category
of mistake the static checks had missed entirely: **every reference from
`:feature` back into whatever was still left in `app.core.*` was silently
broken**, because verification had checked "does anything outside `feature/`
import `feature/`" and "do the 4 files moving to `:contract` have external
callers," but never re-checked the *rest* of `app.core.*` against the full
69-file tree once `:feature` became a module that could no longer reach back
into `:app`. Four distinct breaks, all the same root cause:

1. **32 files** had `import com.eevdf.app.R` — untouched by the Phase 7
   package-rename `sed`, since it matches neither `com.eevdf.app.feature.`
   nor `com.eevdf.app.ui.`. Fixed to `com.eevdf.feature.R`.
2. **`SoundManager`, `VibrationManager`, `NotificationHelper`** — Phase 5's
   planned move, done now instead of later since it was the correct fix
   either way. `app.core.media`/`app.core.notification` → `platform.media`/
   `platform.notification`.
3. **`AutoSwitchPrefs`, `DisplayPrefs`, `HardwareKeyPrefs`, `QuickActionPrefs`,
   `BubbleEventBus`, `CallEvents`** — genuinely shared across 2+ features,
   need `android.content.SharedPreferences`/`Context` so pure-JVM `:shared`
   can't hold them, and aren't `:core`-port adapters so `:platform` doesn't
   fit either. Same shape as the design-token problem Phase 7 already solved
   for `colors.xml` et al. — moved into a new `feature/shared/` bucket,
   alongside `feature/ui/`, with the identical caveat: physically inside
   `:feature` for now, `:designsystem`-style module is the long-term answer.
4. **`@AppPreferences`** (the Hilt qualifier) moved into `feature/shared`
   alongside the prefs classes that need it. Its `@Provides` binding stayed
   in `app/di/PlatformModule.kt` — Hilt aggregates `@InstallIn` modules into
   one graph regardless of which module declares them; only the annotation
   *type* needs to resolve wherever it's referenced as a qualifier.

The lesson for future phases: when a module stops being able to reach
another, re-verify **every remaining reference in the moved code**, not just
the files that were the direct subject of the move.

## Phase 5 — done (as of Phase 7's aftermath, v5.12.0)

`SoundManager`, `VibrationManager` (`app.core.media`) and `NotificationHelper`
(`app.core.notification`) moved to `:platform` — see Phase 7 aftermath above
for why this happened as an emergency fix rather than its own planned phase.

## Phase 6 — done (v5.13.0): `feature/task` internal restructuring

`feature/task` was flat with ~30 top-level files while `adapter/`, `notice/`,
`timer/` already existed as subfolders — the "grow downward" rule applied.
Added `list/`, `addtask/`, `group/`, and renamed every file/class that had
been carrying a now-redundant `Task`/`AddTask`/`Group` prefix now that the
owning folder says the same thing.

**The split, based on actual coupling, not the first guess.** Tracing real
usage moved `TaskGroupExpandDelegate` into `list/` rather than the originally
planned `group/` — it's tightly coupled to `ListBuilderDelegate`/`SortHelper`
(building the rendered list), not to `PickerDialog` (a standalone picker
dialog). `group/` ended up holding only the picker dialog and its two prefs
classes.

- **`list/`**: `MainActivity`, `TaskViewModel` (kept — not verbose, and
  `TaskViewModel` is genuinely the authoritative state holder, unlike the
  delegates below it), `ListBuilderDelegate`, `SortHelper`, `SchedulerDelegate`,
  `CallSwitchDelegate`, `GroupExpandDelegate`, `QueueLastRunDelegate` (kept,
  no prefix to drop), `ListTogglesDelegate` (renamed from
  `TaskSettingsDelegate` — it owns list-view toggles: Groups mode, Global
  Rotate, Allow Edit, Auto Scroll; plain `SettingsDelegate` would've read as
  the unrelated `feature/settings` feature).
- **`addtask/`**: `AddTaskActivity` (kept — entry Activity), `SaveHandler`,
  and 10 `*Section.kt` files, all extension functions on `AddTaskActivity`
  (`internal fun AddTaskActivity.setupQuotaSection()`), so these were pure
  file renames — no class identifier to update, no reference-site changes.
- **`group/`**: `PickerDialog` (renamed from `GroupPickerDialog`),
  `RecentGroupPrefs`, `GroupTaskPrefs` (both kept as-is — "Group" isn't a
  leading prefix matching the folder name the way `Task`/`AddTask` were
  elsewhere, so the mechanical drop-rule didn't apply).
- **`adapter/`**: unchanged location, five files renamed (`BindHelpers`,
  `CardScale`, `Formatters`, `NoticeSegments`, `UnitFormat`); `TaskAdapter`,
  `TaskDiffCallback`, `TaskViewHolder` kept — framework-shaped names
  (`RecyclerView.Adapter`, `DiffUtil.ItemCallback`, `RecyclerView.ViewHolder`
  subclasses) are idiomatic as-is.
- **`notice/`, `timer/`**: unchanged location, `TaskNoticeStateMachine` →
  `NoticeStateMachine`, `TaskInterruptDelegate` → `InterruptDelegate`;
  `NoticePhase`, `TimerCardAction`, `TimerEngine`, `TimerStartEvent` kept.

**Two names deliberately deviate from the mechanical prefix-drop rule**,
because the drop would have created misleading collisions:
`TaskAdapterDisplayPrefs.kt` isn't preferences at all — it's the
`applyCardScale` function — becoming plain `DisplayPrefs` would've collided
in meaning (not compilation — different packages — but in a global symbol
search) with the unrelated `feature/shared/prefs/DisplayPrefs.kt`. Renamed to
`CardScale.kt`, matching what the code does. `TaskSettingsDelegate` → the
`ListTogglesDelegate` naming above, same reasoning against `feature/settings`.

**The `Delegate` suffix stays**, deliberately, even though the ownership
philosophy's "drop redundant labels" instinct might suggest cutting it.
Checked against the actual code first: `TaskViewModel` still literally
instantiates every one of these
(`internal val groupExpand = TaskGroupExpandDelegate(prefs, this)`) and each
takes `vm: TaskViewModel` as a constructor parameter to act back on it — the
delegation relationship is real, today, not just a naming leftover. Phase 6
is a pure rename with no behavior or structure change, so removing "Delegate"
now would make the name less accurate, not more. Revisit when Phase 10
actually eliminates `MainActivity`/`TaskViewModel` as the composing god
objects — if `ListBuilderDelegate` becomes its own fragment/ViewModel that
nothing delegates *to* it from, that's when the name should change too.

**The lesson repeated from Phase 7, this time inside one feature instead of
across a module boundary:** splitting one flat package into subpackages
means every cross-subpackage reference that previously worked for free
(same package, no import needed) needs an explicit `import` now. Static
verification caught this systematically — cross-checking every declared
identifier against every file that used it, outside its own new subpackage —
and found real gaps beyond the obvious ones: `MainActivity.kt` needed a new
`import` for `AddTaskActivity` it never needed before (same package until
this phase); three files (`AddTaskActivity.kt`, `NoticeStateMachine.kt`,
`InterruptDelegate.kt`) had a *stale* import at the old top-level
`com.eevdf.feature.task.TaskViewModel` path (correct before this phase,
since `notice/`/`timer/`/`addtask` were already subpackages — now wrong since
`TaskViewModel` moved into `list/`); several `list/*.kt` files had *redundant*
same-package imports left over from before the split. All three shapes of
mistake — missing, stale, redundant — are easy to introduce and easy to miss
without checking every declared type against every consumer, not just the
files that were the direct subject of a move.

**Also fixed as part of this phase** (doc-comment accuracy, no code impact):
stale mentions of the old names in `:core`, `:data`, `:contract`, and
`feature/autoswitch` (cross-feature doc comments describing the relationship
to these classes), plus an orphaned, never-applied `AppTheme.GroupPickerDialog`
style renamed to `AppTheme.PickerDialog` for consistency — same "unwired
things still get a proper name" rule applied throughout this refactor.

`MainActivity`'s and `AddTaskActivity`'s package changes required updating
`feature/src/main/AndroidManifest.xml` (both `android:name` and
`android:parentActivityName` attributes) and `AppRoutes.MAIN` (in
`:contract`) in the same commit — exactly the Activity-rename cost flagged
back in the original renaming-scope decision.

### Phase 6 aftermath: the same lesson, one scope wider

The first real `:feature:compileDebugKotlin` run found two more gaps, both
one level outside what Phase 6's own verification checked:

1. **`feature/backup/DataBackupActivity.kt`** imported `TaskViewModel` at its
   old top-level path. This is the one deliberately-tolerated cross-feature
   edge in `scripts/feature_import_allowlist.txt` (`backup -> task`,
   documented there with its own removal criteria) — not an architecture
   violation, just a stale import from a feature Phase 6's verification never
   looked at, because that verification only checked references *within*
   `feature/task/`. The lesson from Phase 7's aftermath ("re-check every
   remaining reference, not just the files that were the direct subject of
   the move") applied one scope wider than it was applied here: within-module
   renames need the *whole module* re-checked for consumers, not just the
   package being restructured.
2. **`PickerDialog.kt`** referenced `R.style.AppTheme_GroupPickerDialog` —
   the *generated* Kotlin-side identifier for the `AppTheme.GroupPickerDialog`
   style renamed during this phase. Plain-text search for the dotted XML form
   doesn't catch the underscored generated form actual code uses; anything
   that renames an Android resource needs to grep for both forms.

Both are one-line fixes. Recorded here because the pattern (check the
direct-subject files exhaustively, miss a consumer one hop away) is now the
second time it's caused a compile failure in this refactor — worth treating
as a standing checklist item for any future phase that moves or renames
something with external consumers: grep the *whole repo* for the old
identifier, not just the tree being restructured.

## Phase 8 — done (v5.14.0): `data/scheduler` split

**What this phase was expected to be, per the plan above:** move `RtScheduler`'s
pure window-activation math out of `:data` into `:core`, leaving `:data` with
only the `SharedPreferences` adapter.

**What it actually was, once the code was checked before touching anything:**
that move had already happened — just not by this refactor, and never
finished. `:core` already contained `RtConfig.isWindowActive()`/
`secondsUntilClose()` and a whole `RtPolicy` object (`hasActiveRtDescendant`,
`pickRr`, `advanceRr`, `secondsUntilNextActivation`), all characterization-
tested, all explicitly documented as "ported from the reference `RtScheduler`."
None of it was wired to a live caller. `:data`'s `RtScheduler.kt` still ran
its own independent, duplicate, Calendar-based reimplementation of the exact
same rules, and every real call site — `ListBuilderDelegate`,
`SchedulerDelegate`, `TaskAdapter`, `BindHelpers`, `TaskRepository` (5 files,
~12 call sites) — used that duplicate, not the tested pure version.

**This made the phase materially riskier than every phase before it.**
Every prior phase (3 through 7) was a rename or a file move — provably
behavior-preserving by construction. This one could change what the
scheduler actually decides, so it was treated differently: investigated and
proposed before any code was touched, rather than executed and corrected
after a compiler run, per the norm this refactor otherwise followed.

**The fix:** rewrote `RtScheduler.kt`'s internals only — every public
function keeps its exact original signature, so **zero call sites needed to
change**. Internally, each function now converts `Task` -> `SchedTask` (via
`:data`'s existing `toSched()`, the same adapter `SchedulerFacade` already
uses for EEVDF) and the current instant -> `(dayIndex, secondOfDay,
prevDayIndex)`, then delegates to `RtPolicy`/`RtConfig`. `DAY_SUN`..`DAY_ALL`
now delegate to a new `RtConfig` companion (single source of truth).

**Deliberately not migrated:** `pickRrTask`/`advanceRrIndex` — confirmed dead
code, called by nothing except the equally-unused `RtSchedulerService` DI
wrapper; no live path exercises FIFO/RR cohort selection today. Migrating
dead code for symmetry would add risk for zero behavioral benefit.
`clearRrState` — pure `SharedPreferences` removal with no policy content,
already a thin adapter as-is. `RtScheduler.kt` and `RtSchedulerService.kt`
are left in place (per the standing no-delete rule) even though the latter
is now fully dead weight — nothing outside its own file and the DI module
that provides it ever calls it.

**A real bug found and fixed, not just a refactor risk avoided:**
`RtPolicy.hasActiveRtDescendant` in `:core` was missing a self-check that
`:data`'s original `RtScheduler.hasActiveRtDescendant` has and explicitly
documents: *"A group with its OWN active RT window counts — without this
check a RT-class group with only CFS children returns false, breaking the
upward chain."* `:core`'s port dropped this silently — nothing caught it
because nothing had ever called the `:core` version with this exact shape
(a group with its own active window and only non-RT children). Fixed in
`RtPolicy.kt` directly (not worked around locally in `:data`), with three new
regression tests added to `RtWindowCharacterizationTest.kt` covering: a
group's own window counting despite fair-scheduled children, a group with an
inactive own window and no RT descendants correctly returning false, and a
grandparent correctly seeing a hoisted RT group through an intermediate fair
group. `:core` is now actually correct for this case, not just delegated-to.

## Phase 9 — done (v5.15.0): resolved `TimerEngine` duplication — by deletion

**Not the same resolution as Phase 8.** Phase 8's dormant `:core` code
(`RtPolicy`/`RtConfig`) turned out correct and complete once checked — the
fix was wiring it up. This one is the opposite: checked before assuming
anything, and `core.scheduler.timer.TimerEngine` turned out to be an
**abandoned prototype that never reached feature parity** with what the app
actually needs, not a finished replacement waiting to be connected.

**What was actually different, not just smaller:** `:core`'s reducer tracked
remaining time by *accumulating tick deltas* (`accumulatedMs + elapsedMs`) —
exactly the kind of arithmetic that drifts if a tick is delayed or skipped.
`com.eevdf.feature.task.timer.TimerEngine` (the live one) does something
better: it re-derives remaining time from real wall-clock epochs on every
tick, by design — its own doc comment says CountDownTimer's
`millisUntilFinished` is "NEVER used for display values" for exactly this
reason. The live version also does things `:core`'s has no model for at
all: `restoreFromDb()` recovers correctly if the process was killed mid-timer
(including detecting expiry-while-dead); `RunSession.Paused`/`Expired`/
`Recovered` carry real elapsed wall-clock time for accurate vruntime/stats
crediting across multiple pause/resume cycles; and a documented,
deliberate fix for a race that used to silently drop run-time crediting.

**`:core`'s own test suite admitted the gap.**
`TimerEngineCharacterizationTest.kt` had a `KNOWN BUG` test asserting
`TimerEffect.Expired.ranSeconds` is hardcoded to `0L` — "anything downstream
that credits run time from this effect... will record zero." Migrating the
live implementation to this reducer would have been a regression:
reintroducing exactly the zero-crediting bug the live version exists to
prevent, while also losing app-kill recovery and race-safety.

**Deleted, not migrated-to:** `core/scheduler/timer/TimerEngine.kt`,
`platform/scheduler/CountdownTimerDriver.kt` (the tick-source adapter that
only existed to drive the deleted reducer — dead the moment its one consumer
is gone), and `TimerEngineCharacterizationTest.kt`. This is the first actual
deletion in this refactor, as opposed to every prior phase's renames/moves —
justified because this was confirmed dead *and* confirmed inferior to what
replaced it, unlike earlier "unwired but correct" cases (`GroupTaskPrefs`,
Phase 8's `RtPolicy`) which were parked for a future wiring, not removed.
`com.eevdf.feature.task.timer.TimerEngine` is untouched and remains the one
timer implementation in the app.

## Phase 10 — all 4 items addressed (v5.23.0): complexity-ratchet backlog (carried over from Phase 2c)

Item 1 (`MainActivity`/`TaskViewModel` split) done and fully real-device
verified. Item 2 (`BackupContributor`) closed as already resolved by the
schema freeze. Item 3 (`build-logic` convention plugins) done and
sync-verified. Item 4 (`explicitApi()`) done for `:contract`/`:shared`,
scoped down from the full 6-module, 2652-declaration audit — see below for
why.

**Item 1 was investigated before touching anything, per the pattern
established in Phase 8.** Splitting `MainActivity`/`TaskViewModel` is
categorically different from every phase before it: phases 3–7 were renames
and moves, provably behavior-preserving by construction; phase 8 had existing
tested pure logic to lean on; phase 9 was a clean deletion of confirmed-dead
code. This one has none of that — there's no pre-built decomposition to
discover, and lifecycle-bound Android UI wiring can't be characterization-
tested the way pure functions can. A mistake here doesn't fail loudly at
compile time; it fails as "the timer card doesn't update," discovered later,
in the running app. `MainActivity` was decomposed anyway, on explicit
instruction to do the whole file in one pass rather than incrementally — see
the testing checklist shipped alongside this phase's export for what to
verify on a real device, since that verification could not happen here.

**The guard-rail metric was wrong on the first attempt, and corrected before
anything shipped.** The first fix tried was a raw line-count ratchet (each
file's current line count as a hard ceiling). That was inconsistent with this
project's own stated philosophy one section up in the same guard
(`[7/7] Long-function ratchet`): *"File length is deliberately NOT the
metric... splitting `setupObservers()` into nine functions made the file 65
lines longer and far easier to work in."* A line-count ceiling would have
blocked exactly that kind of healthy change, and treated a genuinely-required
new Android override identically to a new, unrelated capability bolted
directly onto the god file. **The guard now ratchets on function count
instead** — the number of top-level functions in `MainActivity.kt`/
`TaskViewModel.kt` can only go down, never up, without a visible edit to
`scripts/check_architecture.sh` in the same change. Growing an existing
function doesn't move this number; adding a new one does, which is the actual
signal that a new responsibility landed somewhere it shouldn't have.

**What "eliminating the god file" actually means, and what it doesn't:**
neither file can be deleted — `MainActivity` must exist as a real
`AppCompatActivity` subclass implementing certain Android-required overrides
directly (`onCreate`, `onCreateOptionsMenu`, etc.); that's the platform's
contract, not a design choice. What's achievable is functional elimination —
the file stops being a shared edit surface where logic accumulates, even
though it still exists as a thin wiring shell.

**`MainActivity`: 1362 → 588 lines, 54 → 35 functions. Verified working on a
real device** — every item on the Phase 10 testing checklist (display
scaling/compact mode/FABs, timer card + buttons, menu/sync icon/schedule-next
dot, all 9 observers) checked out with no regressions. Four concerns were
extracted into their own delegate classes, all in `feature/task/list/`,
following the exact `internal class XDelegate(private val activity:
MainActivity)` pattern `TaskViewModel` already uses for its own 7 delegates
(fields/functions the delegates need were promoted from `private` to
`internal`, module-visible, same as every existing delegate/owner pair in
this codebase):

- **`DisplayScaleDelegate`** — `applyDisplayPrefs`, `updateCompactMode`,
  `applyCardScaleToView`, `applyFabVisibility` (184 lines)
- **`TimerCardDelegate`** — `renderTimerCard`, `setupTimerCard` (126 lines)
- **`MenuSyncDelegate`** — menu inflation/selection logic, `updateSyncIcon`,
  `updateScheduleNextDot`, the content-description view-tree walk (262 lines).
  `onCreateOptionsMenu`/`onOptionsItemSelected` themselves stay as thin
  one-line overrides on `MainActivity` — Android calls those directly on the
  Activity, they cannot be delegated away — forwarding into
  `inflateMenu`/`handleItemSelected` here.
- **`ObserverDelegate`** — `setupObservers` and its 9 `observeX` functions
  (303 lines), the single largest extraction. Calls into the other three
  delegates (`activity.timerCardDelegate.renderTimerCard(...)`,
  `activity.menuSyncDelegate.updateSyncIcon(...)`, etc.) and into what stayed
  on `MainActivity` (`updateEmptyView`, `updateScheduleRankBadge`,
  `scrollToTask` — all promoted to `internal` for exactly this reason).

**What stayed on `MainActivity`, deliberately:** every lifecycle override
(`onCreate` through `onPictureInPictureModeChanged`), view setup
(`setupToolbar`/`setupViews`/`setupAlarmBanner`/`setupAdapters`/
`setupRecyclerView`/`setupTabs`/`makeAdapter`), and the handful of small
helpers (`haptic`, `tickQuotaOnVisibleItems`, `scrollToTask`,
`updateScheduleRankBadge`, `updateEmptyView`, `showTaskDetail`,
`confirmDelete`) that either are Android-required overrides or are called
from multiple delegates and don't belong to any single one of them.

**Total lines across all 5 files grew (1362 → 1463)** — same reasoning as the
guard-rail fix above: more files, each with their own doc comments and class
boilerplate, is a fair trade for zero files over ~300 lines and each concern
having exactly one place it can be edited.

**`TaskViewModel` (1176 lines, 76 functions) was not touched this pass.**
It's a different-shaped problem — it already composes 7 delegates, so
whatever logic still lives directly on it (not yet in a delegate) is the
target for a future pass, not a wholesale restructure.

1. Split `MainActivity` (done, see above) and `TaskViewModel` (1176 lines,
   **in progress, one cluster at a time**) into delegates / per-feature
   ViewModels. `TaskViewModel` has a different risk shape than `MainActivity`:
   a mistake in vruntime crediting or app-kill recovery doesn't look wrong —
   it looks completely normal and silently credits the wrong run time, a
   much worse class of bug than a visibly-broken UI element. Extracting one
   cluster at a time, lowest-risk first, each with its own check-in, rather
   than one pass like `MainActivity`.

   - **`TaskCrudDelegate` — done, v5.17.0.** `addTask`/`updateTask`/
     `deleteTask`/`revertTask`/`markCompleted`/`clearCompleted`/`clearToast`/
     `toggleGroupExpanded`/`getTaskById`/`getLoadFactor`/`saveLoadFactor` +
     the private `syncPinnedWeights` they all trigger. Chosen first because
     it never touches the timer/alarm state machine directly — it calls
     `pauseTimer()`/`stopTimer()` through the same internal surface any
     other caller would, not by reaching into timer internals.
     `TaskViewModel` keeps every one of these as a one-line facade (`fun
     addTask(task: Task) = crud.addTask(task)`), matching the existing
     Interrupt/CallSwitch/Scheduler facade pattern exactly, so **zero
     external callers changed** — confirmed by grep across every consumer
     (`MainActivity`, `MenuSyncDelegate`, `ObserverDelegate`,
     `AddTaskActivity`, `LoadFactorSection`, `SaveHandler`).
   - **`AlarmOverrunDelegate` — done, v5.18.0.** `startInAppOverrunCounter`/
     `stopAlarmSound`/`isAlarmActive`/`restartAfterExpire` + the private
     `stopOverrunCounter`/`startFreshSlice` they use. Same shape as CRUD: calls
     into not-yet-extracted timer lifecycle only through `setCurrentTask()`/
     `startTimer()`, TaskViewModel's own public surface. All fields needed
     were already `internal` — no visibility promotions this time. Function
     count 76 → 72.
   - **`BubbleTapDelegate` — done, v5.19.0. Build-verified only, not
     functionally verified** — the test device has no telephony support, so
     the actual call-switching behavior (Cases A/B/C) couldn't be exercised.
     The deprecated `toggleCallTaskTimer` stays as a facade forwarding to it, per
     the no-delete rule — it has zero real callers beyond its own
     declaration, but is kept rather than removed. Same shape as the
     previous two: calls into not-yet-extracted timer lifecycle only through
     `pauseTimer()`/`startTimer()`. All fields already `internal`/public —
     no visibility promotions.
   - **`StartupRecoveryDelegate` — done, v5.20.0.** The 3-step app-kill
     recovery (ringing-alarm finalization, mid-run task resume/finish,
     persisted-selection restore) that used to run inline inside `init{}`.
     The riskiest cluster moved so far — a mistake here means a run is
     silently mis-credited or double-credited. `init{}` itself couldn't
     move: Kotlin requires `TaskViewModel`'s own `val` LiveData fields
     (`allTasks`, `activeTasks`, etc.) to be assigned inside an init block or
     at declaration, not from an external delegate — but the actual recovery
     *decision logic* could, and does. `init{}` now just calls
     `startupRecovery.recover()` inside the same `viewModelScope.launch` it
     always used. `onTimerFinished` promoted from `private` to `internal` so
     the delegate can call it for the "task expired while app was dead" path.
   - **`TimerLifecycleDelegate` — done, v5.21.0.** The fifth and last
     cluster, and the biggest and most central: `startTimer`/
     `startActualTimer`/`pauseTimer`/`pauseAndDeselect`/`resetTimer`/
     `resetSlice`/`skipTask`/`setCurrentTask`/`setCardManuallyHidden`/
     `getCardManuallyHidden`/`restorePersistedSelection`/`cancelNotice`/
     `stopTimer`/`onTimerFinished`/`applyVruntimeUpdate`. Before writing a
     line of this one, grepped every function's callers across the whole
     `feature/` tree — found 11 files depend on this cluster, not just
     MainActivity: `SchedulerDelegate`, `CallSwitchDelegate`,
     `InterruptDelegate` (in `feature/task/timer/`), `NoticeStateMachine`
     (in `feature/task/notice/`), plus every delegate extracted earlier this
     phase. `NoticeStateMachine.startExecutePhase` calls
     `vm.startActualTimer(...)` directly — confirming the facade pattern
     needed to hold across package boundaries within the module, not just
     within `list/`. Every one of those 11 files needed zero changes,
     verified by grep after the extraction, because every function kept an
     identical-signature facade on `TaskViewModel`.
   - **`TaskViewModel`: 1176 → 629 lines (47% reduction), 76 → 72
     functions.** All 5 clusters (`TaskCrudDelegate`, `AlarmOverrunDelegate`,
     `BubbleTapDelegate`, `StartupRecoveryDelegate`, `TimerLifecycleDelegate`)
     now done. What remains on `TaskViewModel` itself: field/LiveData
     declarations, the `timerCardAction`/`nextButtonState` cross-delegate
     `MediatorLiveData` derivations (correctly still here — the class doc's
     own stated job is "shared mutable state that crosses domain
     boundaries"), `init{}`'s unavoidable `val` assignments, `onCleared()`,
     and the already-thin Scheduler/Settings/GroupExpand/Interrupt/CallSwitch
     facades that were correctly minimal before this phase even started.
2. ~~Multibound `BackupContributor` / `SyncContributor` so `BackupManager`
   stops being a file every feature edits.~~ **Closed, checked before
   implementing (v5.21.0).** `BackupManager.taskToJson`/`taskFromJson` is a
   217-line file that genuinely did grow this way historically — its field
   list reads like a changelog (EEVDF state, then interrupt slots, then
   quota, then RT, then load factor, each added by a different feature).
   But the actual restore path doesn't use it: `DataBackupActivity` copies
   the raw SQLite `database.db` file into the backup zip and restores from
   that directly (`tasks.json` is documented as a secondary, "portable /
   inspectable" export, not the real restore mechanism) — so any side table
   (`TaskLoadFactor`, etc.) is already captured for free via the raw file
   copy, no contributor needed. More importantly, the root cause that made
   this file a recurring shared-edit surface — new features adding new
   `Task` fields — is already blocked by guard rail #6, the schema freeze
   (51 columns, `TaskSchemaFreezeTest`, new feature data goes in a side
   table instead). Building a multibind `Contributor` architecture now would
   mean one real contributor (`Task`'s now-frozen fields) and no others —
   machinery for an extensibility need the freeze already made unnecessary.
   `BackupRoundTripCoverageTest` (guard rail #3) already protects against a
   silently-missed field regardless. If the schema freeze is ever relaxed,
   or a side table someday needs its own JSON export path, re-check this
   reasoning rather than assume it still holds.
3. **`build-logic/` convention plugins — done, v5.22.0. Sync-verified.** Checked before
   implementing: `compileSdk` (34) and `compileOptions`/`jvmTarget` (17) were
   already identical across all 5 Android modules — no active drift found.
   `minSdk` splits into two consistent, apparently-deliberate groups (26 for
   `:contract`/`:data`/`:platform`, 31 for `:app`/`:feature`, matching the
   app's real floor), not random divergence. The doc's original "four build
   files" is also stale — `:contract` and `:feature` didn't exist when that
   was written; it's 5 now. So the actual problem wasn't active drift, it was
   the same 6 lines duplicated identically across 5 files with no single
   source of truth — nothing stopping a future edit from silently diverging.

   Added `build-logic/` as a Gradle included build (`build-logic/settings.gradle.kts`,
   `build-logic/convention/`) with one precompiled script plugin,
   `com.eevdf.android-library-convention`, applied by `:contract`, `:data`,
   `:feature`, `:platform`. It sets `compileSdk`/`compileOptions`/`jvmTarget`
   once; each module keeps its own `namespace` and `minSdk` (the two things
   that genuinely vary) declared locally. `build-logic`'s own
   `settings.gradle.kts` shares the **root** version catalog
   (`from(files("../gradle/libs.versions.toml"))`) rather than declaring
   AGP/Kotlin versions a second time — a second independently-versioned
   catalog inside build-logic would just relocate the drift problem instead
   of fixing it. Two new `[libraries]` entries were added to
   `gradle/libs.versions.toml` (`android-gradlePlugin`, `kotlin-gradlePlugin`)
   since the convention plugin needs the actual plugin JARs on its classpath
   to configure them programmatically — the existing `[plugins]` aliases are
   for `alias()`-based application, not this.

   **`:app` deliberately excluded from this pass.** It uses
   `com.android.application`, not `com.android.library`, and carries
   `versionCode`/`versionName`/signing config this refactor has been
   incrementing every phase — scoped out to avoid touching a file with that
   much unrelated, actively-changing state in the same commit as introducing
   new build infrastructure. A `com.eevdf.android-application-convention`
   sharing the same compileSdk/jvmTarget values is the natural follow-up if
   `:app`'s duplication ever becomes a real problem.

   **This phase's risk profile is different from every other phase in this
   refactor, and worth stating plainly:** every previous phase, even the
   riskiest ones (`TimerLifecycleDelegate`), could only break the one thing
   it touched. A mistake in `build-logic` — a wrong extension type, an AGP-
   version-incompatible API call in `AndroidLibraryConventionPlugin.kt`, a
   plugin ID that doesn't resolve — breaks Gradle sync for the **entire**
   project at once, before any module-specific code even gets a chance to
   compile. This could not be verified any other way than an actual Gradle
   sync, which this sandbox cannot run. If sync fails, the fastest rollback
   is reverting `settings.gradle.kts`'s `includeBuild("build-logic")` line
   and each of the 4 modules' `plugins {}` block back to the direct
   `alias(libs.plugins.android.library)`/`alias(libs.plugins.kotlin.android)`
   form — every module's `android {}`/`dependencies {}` content is otherwise
   unchanged and would need `compileSdk = 34` plus the `compileOptions`/
   `kotlinOptions` block added back in directly.
4. **`explicitApi()` + `internal` by default — done for `:contract` and
   `:shared` only, v5.23.0.** Investigated scope before touching anything:
   2652 declarations across all 6 non-`:app` modules lack an explicit
   visibility modifier today (`core` 177, `contract` 26, `shared` 25,
   `platform` 62, `data` 595, `feature` 1767). `explicitApi()` doesn't change
   what code does — it makes the compiler refuse to compile a public
   declaration that doesn't explicitly say `public`/`internal` and, for
   public ones, doesn't explicitly state its return type. The problem it
   guards against (something accidentally leaking public and being depended
   on by another module without anyone intending that) has zero track record
   in this codebase — the whole session's delegate work already applied this
   discipline by hand, checking `internal` vs `private` at every extraction.
   Given that, full-scope (2652 declarations, all needing a real "should this
   actually be public?" judgment call, not a mechanical find-replace) was
   assessed as disproportionate to the risk it prevents, and scoped down to
   the two smallest, cheapest-to-verify modules only.

   `:contract` (26 declarations, 4 files): every declaration is genuinely
   meant to be public — this is the contract layer, that's its entire
   purpose — so the fix was mechanical: added explicit `public` and explicit
   return types throughout `AppRoutes`, `AlarmController`, `RingingAlarm`,
   `OverlayController`, `AlarmActions`.

   `:shared` (25 declarations, 3 files): a real finding here, not just
   mechanical — `DurationFormat` (`hms`/`clock`) and `safeFeature`/
   `safeFeatureOr` have **zero callers anywhere in the codebase**, not just
   outside `:shared`. Marked `internal` rather than the default-implied
   `public`, per this refactor's "unwired code still gets a plausible future
   owner, not deleted" rule. `CrashIsolation`, `FeatureFlag`, `FeatureFlags`
   are genuinely consumed from `:app` (`SchedulerApplication`,
   `SharedPrefsFeatureFlags`) and were made explicitly `public`.

   **Unlike every other phase in this refactor, a mistake here is guaranteed
   to be caught by the compiler immediately** — there's no way an incorrect
   modifier silently ships as a runtime bug, which is why this scope-limited
   version was judged safe to implement directly rather than needing the
   investigate-then-ask treatment `TimerLifecycleDelegate` got. `:core`,
   `:data`, `:platform`, `:feature` remain out of scope (2601 of the 2652
   declarations) — a future session's call whether the audit is worth it at
   that scale.

---

## Status: paused (v5.23.0)

Every phase above is either done-and-verified or closed with a documented
reason. Nothing below is forgotten — each was identified during this refactor
and deliberately left for a later pass rather than pulled into this one:

- **`:designsystem` module** — `feature/ui/` (design system) and
  `feature/shared/` (cross-feature prefs/signals) are still physically inside
  `:feature` rather than their own module. Flagged in Phase 7 as "revisit once
  `:contract`/`:feature` are build-verified" — that precondition is now met.
- **`explicitApi()` on `:core`/`:data`/`:platform`/`:feature`** — 2601 of 2652
  total declarations, scoped out of Phase 10 item 4 as disproportionate to a
  risk with no track record here. Worth re-examining if the team grows.
- **`BubbleTapDelegate`** — build-verified only; the actual call-switching
  behavior has never been exercised on a real call (test device has no
  telephony).
- **Confirmed-dead code, kept per the standing no-deletion-mid-refactor
  rule**: `RtScheduler.pickRrTask`/`advanceRrIndex`/`minRtUrgency`,
  `RtSchedulerService.kt`, and `core.scheduler.SchedulerService` — all
  unreachable from any live path, none deleted yet.

---

## UI Unification — a separate initiative, tracked here for consistency

Not part of the ownership-boundary refactor above — a distinct goal: make
every screen look and feel like the same app, with layout controllable from
one Settings page, the way card-height scale already works but extended to
margin, text size, corner radius, and (eventually) theme. Phased the same
way, with the same discipline: each phase gets its own version bump and
verification before the next starts.

**Versioning convention from here on:** a new phase bumps MINOR
(5.27.0 → 5.28.0). A bug fix to a phase already shipped bumps PATCH instead
(5.27.0 → 5.27.1) — the v5.28.0 label on the `ValueCardView` init-order fix
below was corrected to 5.27.1 for exactly this reason once pointed out.

### Phase 1 — done (v5.24.0): the design-token model

Purely additive — two new files in `feature/ui/`, nothing existing touched,
so nothing to visually verify yet; only that it compiles.

**Found while investigating, before writing anything:** the scale-to-dimension
mapping that makes card-height scale work today existed independently in
**three places**, already diverged from each other — `DisplayScaleDelegate`'s
one-dimension padding table (fixed timer/alarm cards only),
`feature/task/adapter/CardScale.kt`'s six-dimension table (task rows only,
different numbers for the same concept), and `feature/ui/res/values/dimens.xml`
(static, no runtime scale-awareness at all). None of the three was reusable
by a screen that didn't already have its own hand-written version — this is
the concrete version of "what's missing for a unified layout" from the
original request.

**What was added:** `DesignTokens.kt` — a pure value model (data class, four
independent 1-5 scales: `paddingScale`, `marginScale`, `textScale`,
`cornerRadiusScale`, each resolving to actual dp/sp values) with zero Android
dependency, mirroring the exact "pure model + adapter" pattern `:core`/`:data`
already use elsewhere in this codebase. `LayoutTokenPrefs.kt` — the Android-
dependent adapter: preference storage for the two genuinely-new dimensions
(margin, corner radius) plus text scale, and a `current(ctx)` factory that
resolves all four. Deliberately reuses the *existing*
`DisplayPrefs.getCardHeightScale` for `paddingScale` rather than introducing
a second, competing padding preference — doing that would recreate the exact
divergence this model exists to fix.

`DesignTokens.DEFAULT` (padding=5, margin=5, text=3, corner=3) is calibrated
to match every screen's current hardcoded appearance exactly — adopting this
model changes nothing visually until a later phase actually wires a screen
onto it and a preference is moved away from these defaults.

**Not done yet, by design:** nothing consumes `DesignTokens` yet.
`DisplayScaleDelegate` and `CardScale.kt` still have their own independent
tables — replacing those with calls into the new model is Phase 2, done
separately so each wiring change gets its own visual check-in rather than
bundling "introduce the model" with "change what the app looks like" into
one unverifiable step.

### Phase 2 — done (v5.25.0): named scale + wiring the two existing call sites

**The model itself was rebuilt before wiring anything.** Phase 1's
`DesignTokens` preserved every existing table's exact pixel values —
consolidated, but still five independent lookup tables sitting in one file.
Rebuilt on one actual named scale instead: `SpacingStep` (`XS=4dp, SM=8dp,
MD=12dp, LG=16dp, XL=20dp` — a 4dp grid, matching Material Design's own
spacing baseline) plus `TextScaleStep` for the one non-dp dimension. Every
spacing role (padding, margin-top/bottom, row gap, button gap, corner radius)
is now a declared *tier offset* from that one scale (`SpacingTier` — padding
is tier 0, margin-top/corner-radius/button-gap share tier 1, margin-bottom is
tier 2, row gap is tier 3), not its own number. Adding a new spacing need
later means picking a tier, not inventing a sixth table.

**This deliberately changes real pixel values, not just where they live.**
At the default scale (5), content padding moves from `CardScale.kt`'s
original 14dp to 20dp (+43%) — a genuinely bigger, more noticeable shift than
Phase 1's own "canonical value" reconciliation. Approved explicitly, in
exchange for a scale that's actually extensible rather than five tables that
happen to be consolidated into one file. Full before/after table:

| Scale | Padding | Margin-top | Margin-bottom | Row gap | Button gap | Corner |
|---|---|---|---|---|---|---|
| 1 | 4 | 4 | 4 | 4 | 4 | 0 |
| 2 | 8 | 4 | 4 | 4 | 4 | 4 |
| 3 | 12 | 8 | 4 | 4 | 8 | 8 |
| 4 | 16 | 12 | 8 | 4 | 12 | 12 |
| 5 (default) | 20 | 16 | 12 | 8 | 16 | 16 |

**Wired:** `DisplayScaleDelegate.applyCardScaleToView` (the fixed timer/alarm
cards) and `CardScale.kt`'s `applyCardScale` (every task row — the higher-
visibility of the two) both now call `DesignTokens.paddingDpFor`/
`marginTopDpFor`/etc. directly instead of their own `when` tables.
`progressTopDp` (task-row progress bar top margin) turned out to already be
numerically identical to `marginTopDp` in the original code — not two
things, two names for one value — so it now literally reuses
`marginTopDpFor`, one fewer thing to keep in sync. **Needs a real-device
visual check** — unlike Phase 1, this phase changes what's actually on
screen.

### Phase 3 — done (v5.26.0): the systemic mechanism, and an unfinished parallel system found along the way

Item 2 from the original request: not just consolidated *data*, but a way
for a screen to get consistent styling *without writing its own wiring code*
— the actual gap Phase 2 hadn't closed (`DisplayScaleDelegate`/`CardScale.kt`
still each had their own hand-written function calling into the model).

**Found before writing anything, and stopped to ask about it:**
`feature/ui/`'s four card views (`NavCardView`, `DropdownCardView`,
`ToggleCardView`, `ValueCardView`) already had their own density mechanism —
a `compact: Boolean` toggle reading a **fourth**, independent, static-XML
spacing scheme (`app_spacing_sm`/`app_card_gap`/`app_card_padding_lg`), tied
to `TEMPLATE_CATALOG.md` — a document explicitly marked, at its own top,
**"a proposal to review before anything is applied to the codebase,"** with
an explicit unresolved "audit every settings screen" item at the bottom.
This is a different kind of scale than `DesignTokens` (structural row-
composition rules vs. user-adjustable global density) and was never finished
being rolled out. Asked how to handle it rather than guessing: confirmed —
make these four views respond to the new user-adjustable scale, layered on
top of their existing structural rules, not instead of them.

**The systemic mechanism itself:** `CardDensity.kt` — one shared
implementation (`applyOuterGap`, `applyBodyPadding`, `applyCornerRadius`),
replacing what was three duplicated (and, for the gap logic, byte-identical)
copies of the same function across the four card views. `cardRoot`'s
declared type widened from `View` to `MaterialCardView` in all four — needed
for `applyCornerRadius`, and simply correct (that's what it actually is).

**Corner radius is a genuinely new capability**, not a migration — none of
the four views varied it before (static 12dp from the `App.Card` style,
never touched in Kotlin). While wiring it, found Phase 1's assumption about
which scale level matches the current 12dp was wrong (assumed scale 3/8dp;
actually scale 4/12dp) — corrected `DesignTokens.DEFAULT.cornerRadiusScale`
from 3 to 4 so adopting the model doesn't silently shift every card's
corners on first use.

**A real bug found while wiring, not present before:** `applyDensity()` was
previously only invoked from the `compact` property's setter — since
`compact` defaults to `false` via a property *initializer*, not a setter
call, `applyDensity` never ran at all unless something explicitly touched
`.compact` after construction. The static XML values were an acceptable
fallback for that gap before (nothing dynamic to miss). Now that these views
read live preferences, silently skipping this call would mean the whole
mechanism never activates for any real screen. Fixed by calling
`applyDensity(compact)` unconditionally at the end of `init{}` in all four
views.

**A stale-documentation side effect, fixed in the same phase:**
`ModelDiagramView` (the Layout-demo diagnostic diagram) reads box-model
values to *display* them, and its own doc comment states its entire purpose
is "cannot silently go stale" relative to what the cards actually render.
Wiring the four cards onto live tokens would have broken exactly that
invariant if left alone — its displayed numbers would describe a system the
cards no longer used. Updated to read `LayoutTokenPrefs.current(context)`
instead of the static dimens, and its doc comment's claim that NavCard's
padding "differs... and is deliberately NOT represented" is now false (this
phase unified NavCard's padding with the other three) — corrected rather
than left as a wrong claim about the current codebase.

**Not done yet:** dozens of *other* screens (every settings page, every
add-task section, sync, backup, stats) have their own independent,
hand-authored layouts that never used `NavCardView`/etc. at all — confirmed
by grep, they reference the old static dimens directly, completely bypassing
the shared component system. This is expected, not a gap this phase should
have closed: migrating those screens onto the shared components is item 4,
"universal adoption," a separate and much larger phase.

### Phase 4 — done (v5.27.0): item 5, completed on the demo page as a sandboxed testing ground

Before touching any real settings screen, closed the last gap in the token
system itself: `paddingScale` had a real UI control (Display settings' card-
height slider) since before this work started; `marginScale`/`textScale`/
`cornerRadiusScale` had preference storage (`LayoutTokenPrefs`, Phase 1) but
**no way for a user, or a developer verifying this work, to actually change
them.** Rather than add that control to a real settings page immediately —
risking shipping four new sliders to real users before confirming the whole
system round-trips correctly — added them to the Render -> Template demo
page instead, explicitly as a verification tool, on explicit instruction to
scope this to the demo page only.

**Two things had to be fixed for this page to actually prove anything,**
found by checking the existing code rather than assuming it would just work:

1. Every demo card on this page used `compact = true` unconditionally — the
   fixed "smallest" override, never the live-token path. Sliders controlling
   a value nothing on screen actually read would have proven nothing.
   Changed all five demo cards to `compact = false`, the same default every
   real screen uses.
2. `ModelDiagramView` reads tokens once, in its constructor — a static XML
   instance has no way to learn a slider changed after it was created.
   Added a `refresh()` method (re-reads `LayoutTokenPrefs`, calls
   `requestLayout()` + `invalidate()`), called after every slider change and
   whenever the "model" tab is selected.

**Sandboxed, not permanent, on explicit instruction.** The four new
`ValueCardView` sliders (Padding/Margin/Text/Corner-radius scale, 1-5 each —
built with the template system's own component, testing itself) write to
the **real** `LayoutTokenPrefs`/`DisplayPrefs` — the same preferences
`CardDensity` reads everywhere else — so this page genuinely exercises the
production code path, not a fake preview. `onCreate` captures whatever was
actually set before the page touched anything; `onDestroy` restores it
unconditionally. Leaving this page undoes every change made while visiting.
A real settings page exposing these controls permanently (a later phase)
will not have this restore step.

**Rebuild-on-change, not live-observing.** None of the four card views have
a mechanism to notice a preference changed after construction (each only
reads tokens once, in `init{}` — the same shape of gap `ModelDiagramView`
had). The simplest correct fix for a demo page showing five small views:
clear and fully reconstruct the preview section on every slider move, rather
than teach five component classes to observe preference changes for a
capability only this one debug page needs today.

**A duplicate-view bug caught before shipping:** the original plan
constructed a fresh `ModelDiagramView` and inserted it into `modelContainer`
programmatically, without noticing the XML layout already declares one
statically. That would have stacked two diagrams. Fixed by giving the
existing XML instance an id and `findViewById`-ing it instead of
constructing a second one.

**A property-initialization-order bug found by the real compiler, v5.27.1**
(patch bump — a bug fix to Phase 4's own work, not a new phase):
`ValueCardView` declares `compact` *after* its `init{}` block — the other
three views declare it before. Kotlin initializes a class top-to-bottom, so
`applyDensity(compact)` inside `init{}` tried to read `compact` before its
own declaration point was reached, failing with "Variable 'compact' must be
initialized." Not caught by any static check in this sandbox — genuinely
needed the real compiler. Fixed by calling `applyDensity(false)` instead,
`false` being `compact`'s actual default value, so behavior is identical;
checked the other three views' declaration order explicitly rather than
assuming this pattern was safe everywhere just because it worked in three
of the four files.

### Phase 5 — done (v5.29.0): a dedicated margin scale, and separating scale controls from template previews

Two improvements, both to the demo page's design rather than adding new
screens.

**Margin gets its own scale, not a tier on `SpacingStep`.** The original
design (Phase 2) put margin at tier 1 of the shared 4/8/12/16/20 grid, which
meant the two smallest scale levels resolved to 4dp — too tight to read as
"a margin" rather than "touching the neighbor." Rather than clamp the
existing scale at a 10dp floor (which would have collapsed 3 of 5 levels to
the same value, losing most of the slider's range), added `MarginStep`: its
own 5-value scale starting at the required 10dp (`10/14/18/22/26`, still a
clean 4dp grid, just 6dp higher). Every level stays distinct.

**Margin is now one symmetric value, not top/bottom-specific.** `outerMarginTopDp`/
`outerMarginBottomDp` (two different values, a deliberate asymmetry from the
original hand-tuned tables) became one `outerMarginDp`, applied to all four
sides everywhere it's used — `CardDensity` (the four shared card views) and
`CardScale.kt` (task rows, which previously had different top vs. bottom
margins). Task rows' top/bottom margins are now identical; this is a real,
visible change once `CardScale.kt`'s consumer is checked, on explicit
instruction that "margin" means outer margin in all directions.

**The four scale sliders moved to their own "scale" tab.** Previously mixed
into the top of "template," now separated: "template" shows only the demo
cards, "scale" holds the four `ValueCardView` sliders, "model" is unchanged.
Simplified the implementation along the way — the nested `previewContainer`
indirection from Phase 4 (needed only because controls and previews shared
one container) is gone; `demoContainer` is now cleared and rebuilt directly.

### Phase 6 — done (v5.30.0): Auto mode redesigned as a manual, group-locked jump

Not a UI/design-token change — a scheduling-behavior change to the timer
card's Next/Auto button, done as its own phase with the same investigate-
then-confirm discipline as the riskier UI phases, since this touches real
scheduling decisions.

**What changed, in one sentence:** "Auto" used to be a persistent background
mode that automatically advanced to a new task the instant a timer expired
(with a side effect — it force-disabled Global Rotate while active). It is
now a one-shot manual action, exactly like "Next," triggered only by tapping
the button while it's armed to "Auto" — never automatically, and with no
side effect on any other preference.

**The new selection rule**, in `SchedulerDelegate.selectAutoNextTask`: pick
the highest-priority leaf task among the *current parent group's direct
children* — read from `flatScheduleOrder`, the Schedule tab's own already-
correctly-hoisted list (DL > RT > EEVDF), not re-derived from raw
`virtualDeadline` here. Re-deriving it would have silently ignored DL/RT
class priority, which the schedule builder already gets right — this
function's only job is picking the first entry belonging to the target group
from that already-correct list. If the current group has no runnable leaf
children, escalate to its parent group and repeat, all the way to the root
if needed (root-level tasks are treated as belonging to an implicit top
group — same rule, no special case). Falls back to the existing global
`selectNextTask()` only if nothing is found anywhere in the ancestor chain.

**Removed as a direct consequence, not left as orphaned dead code:**
- `ListTogglesDelegate`'s persistent `autoMode` flag, its `KEY_AUTO_MODE`/
  `KEY_GLOBAL_ROTATE_BEFORE_AUTO` preference keys, and `toggleAutoMode()`'s
  entire Global-Rotate save/restore side effect — replaced with
  `nextButtonShowsAuto`, a plain UI toggle with no side effects at all.
- `mutableGlobalRotate` — existed solely to give `toggleAutoMode()` mutable
  access to force Global Rotate off; had zero other callers once that
  function was gone, confirmed by grep before removing.
- `TaskViewModel.pendingAutoStart`/`consumePendingAutoStart()` — existed
  solely to signal "the timer that was just auto-selected should also
  auto-start"; the auto-select-on-expiry behavior it served no longer
  exists. Its one read site in `ObserverDelegate` removed too.
- The Global-Rotate-menu-item-disabled-while-Auto-active observer, and the
  toast blocking manual Global Rotate toggling while Auto was on — both in
  service of the old mode/side-effect coupling; Global Rotate is now a
  fully independent preference, confirmed by removing every check against
  the old `autoMode` value anywhere it was read.

**The button's existing tap/hold mechanic is otherwise unchanged** — hold
still flips which label is showing (Next ↔ Auto), tap still performs
whichever action is currently armed. Only the meaning of "Auto" changed:
from "enable a background mode" to "perform this one jump right now."

### Phase 7 — done (v5.31.0): critical fix — virtualDeadline reverting to a stale value

Not part of the UI-unification work — a correctness bug in the core
scheduler, reported by a real user, predating this session's refactor
entirely (confirmed: the two-coroutine race in `pauseTimer` that was the
original, wrong hypothesis existed unchanged in v5.29.0 too — this bug is
older and unrelated to anything touched in Phases 1-6).

**Exact reported symptom:** vruntime=10, virtualDeadline=10 → run 5s →
pause → briefly correct in the DB (vrt=15, vdl=15) → start again → vrt
stays correct (15) but **virtualDeadline silently reverts to the stale
pre-run value (10)**.

**Root cause, traced to one function:** `TaskRepository.updateVruntimeAfterRun`
mutates `vruntime` in place directly on the `task` parameter the caller
passed in (so that field happens to stay correct on the caller's own
reference — pure luck of `Task` being a mutable-`var`-field class). But
`virtualDeadline`/`eligibleTime`/`lag` are recalculated several lines later,
on a **separately-queried list** (`dao.getActiveTasksSync()` — a fresh
DB read, different object instances entirely) via `EEVDFScheduler.recalculate`.
That recalculation writes the correct value to the DB, but the caller's own
`task` reference is never told about it. The next time that caller persists
anything derived from `task` (exactly what "start the task again" does —
`.withTimerState(...)` copies from the stale reference), it silently
overwrites the DB's correct value back to stale.

**Four confirmed call sites had this bug, not the two initially found** —
found by auditing every caller of `updateVruntimeAfterRun` in the codebase,
not just the one the user's report pointed at:
- `TimerLifecycleDelegate.onTimerFinished` — natural timer expiry
- `TimerLifecycleDelegate.pauseTimer` (via `applyVruntimeUpdate`) — manual pause
- `StartupRecoveryDelegate` — app-kill recovery for an orphaned running task
- `NoticeStateMachine` — NOTIFICATION-type task expiry

Four other call sites (`CallSwitchService` x2, `BubbleOverlayService` x2)
were checked and confirmed safe — none of them reuse the passed-in
reference for anything persisted afterward, so they were left untouched.

**The fix, deliberately more than a one-line patch.** A minimal fix
(manually copying the 3 named fields back onto `task` inside
`updateVruntimeAfterRun`) was considered and rejected: it would have fixed
today's symptom while leaving the same structural fragility in place —
reliant on remembering a manual field list, silently wrong again the moment
a future field is added to what `recalculate` touches. Instead:

1. `updateVruntimeAfterRun` now **returns** the authoritative,
   post-recalculation `Task` — found directly in the already-fresh
   `allActive` list, not reconstructed field-by-field. Whatever
   `EEVDFScheduler.recalculate` mutates, present or future, is included
   automatically, because the return value *is* one of the already-correct
   objects, not a manually-assembled copy.
2. All four buggy call sites were changed to capture and use this
   returned value for everything persisted afterward — including, in
   `onTimerFinished`, the `taskToRestoreAfterExpire` object, which is
   exactly what gets persisted the next time the user restarts after a
   natural expiry (the precise mechanism of the original bug report).
   `pauseTimer`'s fix additionally reassigns `_currentTask.value` to the
   fresh object, guarded on the task id still matching in case the user
   switched to a different task while the write was in flight.
3. **A permanent, automated guard rail**: `VruntimeStalenessRegressionTest`
   (`data/src/androidTest/`) reproduces the exact reported scenario end to
   end against a real in-memory Room database — pause, assert both fields
   correct, simulate starting again, re-read from the database with a
   completely fresh query, assert `virtualDeadline` is still correct. If
   this exact bug class is ever reintroduced, by any future change, to any
   caller, this test fails immediately — the same guard-rail philosophy as
   `BackupRoundTripCoverageTest`. Needs
   `./gradlew :data:connectedDebugAndroidTest` (a device/emulator) to run —
   this sandbox has neither, so it has not been executed; only written and
   verified for correctness against the actual API surface (constructor
   signatures, DAO methods) it calls.

### Phase 8 — done (v5.32.0): uniform gap — fixing double-counted margins

A real requirement, not a style preference: screen-edge-to-content and
card-to-card gaps must be the exact same distance, in either orientation,
with a 10dp minimum. Checked first (not assumed) whether a horizontal card
arrangement actually exists anywhere in the app — confirmed yes,
`fragment_stats_overview.xml`'s "Overview Tiles" row, which turned out to
have the identical bug, compounded (a horizontal row with its own
`marginStart`/`marginEnd`, containing cards that ALSO have their own
`marginStart`/`marginEnd` — double-counted at the row's edges on top of the
already-doubled card-to-card gap). That page is out of scope for this
phase (still on static dimens, unmigrated); noted for whenever "universal
adoption" reaches it.

**The actual bug, present before this phase in the vertical case too:**
Android does not collapse adjacent margins. Two cards each carrying the
*full* `DesignTokens.outerMarginDp` on their touching sides render a real
gap of *double* the target — already caught and documented (but not yet
fixed) in `ModelDiagramView`'s own debug label: "10dp + 10dp = 20dp real."
Screen-edge-to-first-card had the same problem from a different source:
`App.PageContent`'s static XML padding plus the first card's own margin,
stacking instead of summing to the target.

**The fix: split the target gap in half, symmetrically.** `CardDensity.applyOuterGap`
now applies `outerMarginDp / 2` per card (not the full value) — verified
numerically at every scale level (10/14/18/22/26dp target → 5/7/9/11/13dp
per side → exactly the target when two halves meet, at every position, not
just the middle ones). `LayoutDemoActivity` applies the matching other half
as its own containers' padding, set **programmatically in `onCreate`**, not
via the shared `App.PageContent` XML style — deliberately, so this stays
scoped to the Layout demo page only and doesn't ripple to any other screen
still using that style. Re-applied on every scale-slider change alongside
the existing template rebuild, since margin is one of the four live
sliders.

**Why halving is correct for first/last edges too, not just the middle:**
every touching pair — screen-edge-to-first-card, card-to-card, last-card-
to-screen-edge — is structurally the same "half meets half" pattern; the
container's own edge padding acts as if it were the other half of an
invisible card at the boundary. This makes uniform spacing a consequence of
the arithmetic, not something that has to be separately verified for edge
positions versus middle ones.

**Scope, explicitly limited to what was asked:** only `CardDensity.kt` (the
4 shared card views' shared mechanism) and `LayoutDemoActivity.kt` (this
one page's own container padding) were touched. `fragment_stats_overview.xml`
and every other screen still using `App.PageContent`'s original static
padding are unaffected — confirmed by not touching that shared style at
all.

### Phase 9 — done (v5.33.0): one padding scale, the main task list genuinely wired to the real system

The biggest scope expansion of the UI-unification work so far, done in stages
with confirmation at each turn rather than assumed: the token system now
controls the actual, primary, most-viewed screen in the app — the main task
list — not just the Layout demo page's own preview.

**Widened from 5 to 7 scale points, default moved to the midpoint.** With
only 5 points and a max default, every slider could only ever move down from
what shipped, never up. `SpacingStep`/`MarginStep`/`TextScaleStep` each grew
two more entries on the same 4dp grid (the first 5 positions in each are
numerically identical to before — nothing that already read a low position
changed value), and `DesignTokens.DEFAULT` moved from position 5 (the top)
to position 4 (the exact midpoint) for all four dimensions.

**One padding scale, not two that happened to agree.** `paddingScale` used
to delegate to `DisplayPrefs.getCardHeightScale` — the pre-existing "Card
Height" slider on Display Settings, kept in sync deliberately since Phase 1.
That slider is now deleted entirely (XML section, Kotlin wiring, the
underlying `DisplayPrefs` functions and keys — all removed, not just hidden)
and `paddingScale` became its own preference in `LayoutTokenPrefs`, the same
way margin/text/corner-radius already were. One control, one owner, instead
of two independently-adjustable UI surfaces for what was supposed to be the
same value.

**The main task list wired to the real token system — the actual point of
this phase.** `CardScale.applyCardScale` used to take a single shared
`scale: Int` for padding, margin, row-gap, and button-gap all at once — a
shape that couldn't represent padding and margin moving independently, which
they now do (four separately-adjustable sliders, not one shared value). It
now reads `LayoutTokenPrefs.current(context)` directly, the same live source
`CardDensity` (the four shared card-view components) and `DisplayScaleDelegate`
(the timer/alarm cards) already read — using `contentPaddingDp` and
`outerMarginDp` independently. `TaskAdapter.cardHeightScale` (the old
adapter-tracked scale property) is gone; `setDisplayPrefs(scale, compact)`
is now `setCompactMode(compact)`.

**A fourth independent scale table, found only because it stopped
compiling.** `BindHelpers.kt`'s `setQuotaBarTopMargin` read
`TaskAdapter.cardHeightScale` for its own, entirely separate quota-bar-gap
lookup table — a fourth instance of the exact duplication `DesignTokens`
was built to consolidate (see Phase 1's class doc for the first three),
undiscovered until removing `cardHeightScale` broke it. Fixed by reusing
`rowGapDp`/`buttonRowGapDp` instead of adding a fifth table.

**Sliders derive their range from the model, not a hardcoded literal —
after finding they'd already drifted.** The four sliders shipped with
`valueTo = 5f` hardcoded, unchanged through the entire 7-point redesign
earlier in this same phase — caught only by explicitly checking, not
automatically. Added `DesignTokens.SCALE_POINTS` (`SpacingStep.entries.size`,
with a runtime check that `MarginStep`/`TextScaleStep` stay at the same
count) as the one place this number lives now; `LayoutDemoActivity`'s
sliders read it instead of repeating "7" a second time.

**The Room-backed persistence path was drafted, then explicitly paused.**
A `LayoutTokenEntity`/`LayoutTokenDao` side table (matching the
`TaskLoadFactor` side-table convention, with an in-memory-cache bridge for
synchronous access from View `init{}` blocks, and an explicit race guard for
a setter firing mid-load — the same class of bug fixed in
`TaskRepository.updateVruntimeAfterRun` earlier this session) was fully
designed and written, then put on hold in favor of persistent
SharedPreferences for now. The design is preserved here rather than
discarded: if Room-backed persistence is revisited, this is the shape to
pick back up, not a fresh one.

**Text-scale slider reordered**, not removed — now appears after Corner
Radius rather than before it, per explicit instruction; the slider and the
underlying `textScale` dimension are otherwise untouched.

**Known gap, explicitly not addressed in this phase:** Phase 8's "halve the
margin so adjacent gaps sum to the target instead of doubling" fix was
scoped to the four shared card-view components only. The main task list's
`CardScale.kt` now reads live margin tokens but still applies the *full*
value symmetrically per card — the same double-counted-gap problem Phase 8
fixed elsewhere still exists here, now wired to a live value instead of a
static one. Flagged, not silently left unfixed or silently fixed without
being asked.

**Patch, v5.33.1 — sandboxing removed, changes now persist.** Phase 4's
"revert everything on exit" behavior on `LayoutDemoActivity` — appropriate
while this was purely a verification tool with no real consumer — is gone
now that Phase 9 wired the main task list to the same live tokens. Reverting
on exit no longer made sense once leaving the page was supposed to leave the
real app in the state you set. `onDestroy()`'s restore logic removed
entirely; `savedTokens`/`SavedTokens` renamed to `initialTokens`/
`InitialTokens` to reflect their real, narrower purpose now — seeding the
four sliders' starting position when the page opens, nothing more.

A one-time forced reset to the new defaults was drafted and then explicitly
rejected on reflection: it would have overwritten whatever the user had
already set the moment they next opened the app, which is the exact
opposite of "remember their value." No such mechanism was added —
`SharedPreferences.getInt(key, default)`'s own built-in behavior already
does the right thing without it: `DesignTokens.DEFAULT` (4 for every scale,
since Phase 9) is the fallback used only when a key has genuinely never been
written — a fresh install, or data explicitly cleared — and a value the user
has actually set, however it got there, is never touched again.

**Patch, v5.33.2 — main task list not picking up slider changes until app restart.**
`CardScale.applyCardScale` reads live tokens correctly (Phase 9), but
`TaskAdapter.setCompactMode` only called `notifyDataSetChanged()` when the
compact flag itself changed — a leftover from when this function also
tracked `cardHeightScale` and could tell whether *that* had changed too.
Once padding/margin scale stopped being adapter-tracked state, the adapter
lost any local way to know a rebind was needed unless compact specifically
flipped, so already-bound rows kept their stale padding/margin until
something else forced a fresh bind (a full app restart, which rebuilds
everything). Fixed by making `setCompactMode` unconditionally rebind — it
already runs on every `onResume`, so this is a low-frequency, low-cost call,
not a hot path. Navigating back to the main task list after adjusting a
scale slider anywhere now reflects the change immediately, no restart
needed.

**Patch, v5.33.3 — the scale sliders' own cards not refreshing live.**
Different bug from v5.33.2's, found while checking "does everything refresh
live" more thoroughly, not the same fix applied twice. `buildTemplateDemo()`
fully reconstructs its 5 demo cards on every slider change, so they
naturally pick up fresh tokens at construction time — but the four slider
cards themselves (`Padding scale`, `Margin scale`, etc.) are `ValueCardView`
instances built once in `buildScaleControls()` and kept alive for the whole
time the page is open. Nothing was ever telling them to re-read the tokens
they'd just been used to change, so their own padding/margin/corner radius
stayed frozen at whatever they were on page-open, even as every other card
on the page updated correctly.

Added `refreshDensity()` to all four shared card views (`NavCardView`,
`ToggleCardView`, `DropdownCardView`, `ValueCardView`) — a public method
that re-invokes each card's own existing `applyDensity` logic without
recreating the view, added consistently across all four even though only
`ValueCardView` was strictly needed for this bug, since they all share
`CardDensity` and the same capability gap could recur anywhere one of them
is kept alive rather than rebuilt. Confirmed safe to call even on the
specific card whose own `Slider` is mid-drag: `refreshDensity()` only
touches the card's own padding/margin/corner radius, never the `Slider`
widget or its active touch state. `LayoutDemoActivity` now keeps references
to its four slider instances and refreshes all of them on every change,
alongside the existing demo-card rebuild.

### Phase 10 — done (v5.34.0): dedicated row-gap and column-gap scales, purely internal

Investigated before building anything: why couldn't the new token system
reach the same "everything touching" look the old card-height slider could
at its smallest setting, even though padding matched at 4dp on both? Traced
to two different floors, one intentional and one accidental — row gap was
still deriving from `MarginStep` (shared with the outer-margin slider),
which has a deliberate 10dp floor from an earlier explicit requirement.
Internal row spacing was never supposed to share that floor; it just did,
as a side effect of not having had its own scale yet.

**Two new dedicated scales, both explicitly internal-only — confirmed with
the user before implementing, since this must never touch a card's own
outer margin or edge padding.** `RowGapStep` (vertical gap between stacked
rows within one card — title row to stats row, stats row to the action-
button row) and `ColumnGapStep` (horizontal gap between items placed side
by side within one row) — both 0-based, 0/1/2/3/4/6/8dp, scale 1 truly 0dp,
matching what the old pre-token-system card could reach. `DesignTokens`
grew from 4 fields to 6; `SpacingTier.ROW_GAP`/`BUTTON_ROW_GAP` (the old
`SpacingStep` tiers row gap used to derive from) removed, since row gap now
has its own scale rather than borrowing margin's.

**Column gap is a genuinely new capability, not a fix** — found while
tracing the button row's XML: the action buttons (Revert/ResetSlice/
GroupToggle/Run/Complete/Delete) had *no spacing mechanism between them at
all* before this phase, at any scale. `CardScale.applyColumnGap` is new,
applying gap only between currently-VISIBLE buttons (which vary by task
state) — the first visible button gets no leading margin, since this is a
gap *between* buttons, not a gap before every button including the first.

**A real sequencing bug caught before shipping, not after:** `applyCardScale`
runs before button visibility is set for the current bind (a leftover
ViewHolder recycling detail — visibility reflects whatever task this holder
previously showed until the bind logic updates it). Computing "which
buttons are visible" inside `applyCardScale` would have read stale
visibility. Fixed by keeping `applyColumnGap` as its own function, called
separately, explicitly after the visibility-setting block finishes for that
bind — confirmed by checking `TaskAdapter.kt`'s actual bind order before
writing the function, not assumed.

Two sliders added to the "scale" tab: "Row gap scale" and "Column gap
scale", after "Text scale". `DesignTokens.DEFAULT`/`SCALE_POINTS`'s
consistency check, and every existing `DesignTokens(...)` constructor call
site (`CardDensity.COMPACT_OVERRIDE`, `LayoutTokenPrefs.current`) updated
for the two new required fields.

**A mistake caught and fixed within the same phase**: the `PaddingStep`
dedicated scale added earlier (see the padding-improvement discussion) was
accidentally dropped from the `SCALE_POINTS` entry-count consistency check
partway through this phase's edits — restored before shipping, not left as
a silent gap in validation.

### Phase 11 — done (v5.35.0): jump-to-screen buttons, and a real feature-isolation conflict found and resolved by changing approach

**What was originally asked:** a full replica of the real task card (with the
quota progress bar) added to the Layout demo page's template tab, matching
this page's own stated philosophy of using genuinely real production
components rather than approximations.

**What was found instead:** doing that faithfully would mean embedding the
real `TaskAdapter`/`TaskViewHolder` (owned by the `task` subfeature) inside
`LayoutDemoActivity` (owned by `settings`) — a new `settings -> task` cross-
feature edge. `feature_import_allowlist.txt` currently has exactly one
allowlisted edge (`backup -> task`), and its own header is explicit: "never
add one to make a build go green." Presented this conflict rather than
picking a side unilaterally — three real options (allowlist a new edge,
move the page into `task`, or build an approximation instead of the real
component), each trading off something already cared about elsewhere in
this work (isolation discipline vs. production fidelity).

**Resolution: dropped the replica-card request, replaced with something
that achieves the same underlying goal without the conflict.** Rather than
show what a real task card *looks like* inside the demo page, jump directly
to the *actual* real screen. Three `NavCardView` instances added to the top
of the "template" tab — "Main task list," "Add / edit task," "Statistics" —
each navigating via `AppRoutes`, the same string-based, allowlist-free
mechanism every other cross-screen navigation in this app already uses.
Zero new cross-feature coupling: `AppRoutes` lives in `:contract`, not in
any feature, and `com.eevdf.contract.*` imports were never subject to the
feature-isolation check in the first place — confirmed by precedent
(`DisplayScaleDelegate`/`MenuSyncDelegate` in the `task` subfeature already
import it today with no allowlist entry).

**One real gap found and closed along the way:** `AppRoutes` had no route
for `AddTaskActivity` at all — every real "Add Task" launch in the app used
a direct `Intent(this, AddTaskActivity::class.java)` constructor instead,
bypassing the whole point of `AppRoutes` (this exact class's own doc
comment explains why: a direct class reference is the compile-time
dependency that blocks a feature from ever becoming its own Gradle module).
Added `ADD_TASK` as a proper constant + `Intent` factory, following the
class's own documented "add a constant, add a factory, add it to
ALL_ROUTES" pattern exactly. `AppRoutesTest` — which resolves every entry in
`ALL_ROUTES` via `Class.forName` and separately checks for a declared
constant that was never added to that list — validates the new route
automatically, with zero changes to the test itself needed.

### Phase 12 — done (v5.36.0): NavCard's accessibility floor made scale-driven, on explicit trade-off

Traced a real report — "at padding scale 1, text still doesn't touch the
card border" — to its actual cause rather than assuming padding itself was
wrong. `App.Row.Base` (which `NavCardView`'s title row inherits) had a
static `android:minHeight` of 48dp, Android's own recommended accessibility
touch-target minimum. Even with padding correctly at 0dp, the row was still
forced to be at least 48dp tall, with its content centered inside that
space — the whitespace was never padding, it was a row that couldn't shrink
below a floor no padding setting could reach.

Confirmed this floor is specific to `NavCardView`: the other three shared
card views (`ToggleCardView`/`DropdownCardView`/`ValueCardView`) use a
different style (`App.SettingsCard.Body`/`App.SwitchRow`) that never
inherited it.

**Asked before touching an accessibility decision, rather than assuming.**
Shrinking a touch target below the recommended minimum is a real,
user-facing trade-off, not a pure implementation detail — confirmed
explicitly: yes, let padding scale reach below 48dp at the low end,
accepting a harder-to-tap row at the extreme setting.

**Implementation, fully systemic — not a one-off patch to NavCard.**
`CardDensity.applyMinHeight()` added alongside the existing `applyOuterGap`/
`applyBodyPadding`/`applyCornerRadius` in the same shared object, called
from `NavCardView.applyDensity()` the same way the other three already are.
Scales linearly with the live padding scale: 0dp at the smallest setting up
to the full 48dp (read from the named `app_row_min_height` dimen, not a
hardcoded literal, so the two can't drift apart) at the largest. Any other
card view that ever needs the same shrinkable-floor behavior gets it by
calling the same function, not by copying logic — matching this whole
file's "systemic mechanism, not per-view calls" design from Phase 3.
`android:minHeight` removed from `App.Row.Base`'s static XML declaration
entirely, since it's now applied programmatically.

**A pre-existing, already-flagged limitation, not newly introduced:**
`TEMPLATE_CATALOG.md`'s "rung-alignment" spacer-size calculation (a
separate, already-noted-as-unfinished proposal from earlier in this UI-
unification work) assumed NavCard's title-row was always a fixed 48dp when
computing its spacer's size. That assumption was already documented as
fragile — NavCardView's own code comment already states the alignment
"goes stale the moment padding shrinks," which is exactly why the spacer is
already suppressed entirely in compact mode. This phase doesn't fix that
separate system; the relevant dimens.xml comment was corrected to state
plainly that its numbers are now only accurate at the padding scale's
maximum, not universally — an honest correction, not a new limitation.

**A stale comment fixed while in the file for an unrelated reason:**
`CardDensity.kt`'s `COMPACT_OVERRIDE` doc comment still described padding
numbers from before `PaddingStep` (padding's own dedicated 0-based scale,
added a few turns before this phase) existed. Corrected — `COMPACT_OVERRIDE`
remains confirmed dead code (zero live callers), so the fix is about
documentation accuracy, not behavior.

Also folded into this version: the padding-scale request that led to this
investigation was walked back from an earlier "allow negative values"
direction to what was actually needed — true 0dp, not negative. The
rounding-formula fix for negative dp values (`(value * density + 0.5f).toInt()`
truncates incorrectly for negatives) was still applied to `CardDensity.dp()`,
since it's a real, if currently dormant, correctness fix, and was already in
progress when the request changed direction.

### Phase 13 — done (v5.37.0): checked all 3 remaining cards, found 2 already worked

Investigated each of the other 3 shared card views individually before
applying anything — the earlier fix's mechanism doesn't transfer uniformly,
since each card uses a different underlying style/widget.

**`DropdownCardView` and `ValueCardView`: already correct, no change made.**
Their title/label rows are plain `TextView`s (`App.SwitchRow`,
`App.ValueRow.Label`/`.Value`) — checked every style in their chain, none
declares a `minHeight` anywhere. These already reach "text touches the card
border" at padding=0 with the existing padding mechanism alone; adding an
`applyMinHeight()` call here would be a pure no-op with nothing to override,
so nothing was added — matching this whole session's standing rule against
copying a fix somewhere it doesn't apply just for surface-level symmetry.

**`ToggleCardView`: a genuinely different, unresolved question.** Its title
isn't a separate TextView — it's baked into `SwitchMaterial` itself (`App.SwitchRow`
style, no custom `minHeight`). `SwitchMaterial` is a compound-button widget
that may enforce its own Material Components touch-target minimum
internally, independent of the plain `View.minimumHeight` property the
`CardDensity.applyMinHeight()` mechanism sets. Applied the same call to the
switch anyway — it's the correct, systemic thing to attempt — but explicitly
did **not** claim this achieves the same result NavCard's fix confirmed.
Whether `SwitchMaterial` actually honors `minimumHeight` down to true 0dp
the way a plain `View` does is a real, open, device-verification question,
stated as such in the code comment rather than assumed.

### Phase 14 — done (v5.38.0): universal adoption begins — Settings hub migrated

The first real screen migrated from hand-authored, static XML onto the
actual shared `NavCardView` class — the gap flagged as "item 4, universal
adoption" since before Phase 1 even started, and restated as not-yet-done
at the end of nearly every phase since. Explained plainly why the Layout
demo page's sliders never affected Settings before this: the two screens
used the *same visual styles* but were never the *same class* — one
instantiated `NavCardView`, the other hand-built a lookalike in XML.
Fixing the demo page's own mechanism, however correctly, could never
retroactively connect a screen that was never wired to it.

**12 cards, 4 tabs, migrated in one pass.** `activity_settings.xml` shrank
from 478 lines to 153 — every ~20-line hand-authored `MaterialCardView` +
title row + subtitle + spacer block became a single
`<com.eevdf.feature.ui.NavCardView>` tag. `NavCardView` supports the
standard `@JvmOverloads constructor(context, attrs)` shape, so it can be
declared directly in XML — confirmed before assuming it, since if it
couldn't, the whole migration would have needed a different shape
(constructing every card programmatically instead, the way
`LayoutDemoActivity` does). `title`/`subtitle`/`navigable`/`onNavigate` have
no XML attributes defined — set in `SettingsActivity.kt`'s new `bindCards()`
via `findViewById`, the same properties `LayoutDemoActivity`'s
`NavCardView.create()` already sets, just via a different construction
path.

**Inter-card dividers dropped, not preserved.** The old XML inserted a
static `App.Divider.Section` view between some cards — a fixed extra margin
untouched by any scale. Kept, it would have added an untracked, non-uniform
gap on top of each `NavCardView`'s own live-token-driven margin (Phase 8).
Removed entirely: every gap on this screen is now controlled by the exact
same mechanism, and the exact same slider, as everywhere else.

**Reserved/placeholder rows use the existing `navigable` property directly**
(`system config`, `core algorithm`, `logs`, `about`; `event handle service`
was one until 6.85.0, when it became the page for cross-user cards) — no new mechanism needed; `navigable = false` already
correctly hides the chevron, strips the ripple, and disables the click
listener, exactly matching what these rows need.

**Scope confirmed narrow, deliberately.** `DisplaySettingsActivity`,
`SoundVibrationActivity`, and `ButtonActionActivity` (the 3 screens this
hub navigates to) are untouched — still hand-authored XML, still using
`App.Row.Nav`/`App.Row.Reserved` directly. Confirmed those styles remain in
active use there before considering anything cleanup-adjacent. Each is its
own future migration, one screen at a time, each needing its own visual
verification — not something to batch silently into "the Settings hub is
done."
