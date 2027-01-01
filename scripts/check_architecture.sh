#!/usr/bin/env bash
#
# Architecture guard — microkernel edition.
#
# WHAT CHANGED FROM THE OLD VERSION
# ---------------------------------
# The old script's main job was checking "does feature A import feature B's
# internals" against scripts/feature_import_allowlist.txt, because the feature
# packages lived inside one Gradle module and the compiler could not see the
# boundary. They are real modules now: an illegal import is a build failure, so
# that check — and the allowlist that quietly grandfathered one violation in
# since v4.5.0 — are both gone.
#
# What is left is the set of rules the compiler still cannot see.

set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

FAIL=0
fail() { echo "ARCH FAIL: $*" >&2; FAIL=1; }
pass() { echo "  ok: $*"; }

echo "== 1. kernel stays small and dependency-free (rule 1) =="
# The kernel may not import a capability, or anything Android. It is a pure
# Kotlin/JVM module and must stay that way, forever.
if grep -rn "^import com\.eevdf\.capabilities\." kernel/src/main 2>/dev/null; then
  fail "kernel/ imports a capability. The kernel must never depend on a capability."
else
  pass "kernel imports no capability"
fi
if grep -rn "^import android\.\|^import androidx\.\|^import dagger\." kernel/src/main 2>/dev/null; then
  fail "kernel/ imports Android/Dagger. It must stay a pure Kotlin/JVM module."
else
  pass "kernel is Android-free"
fi
# Rule 1 says the kernel must stay small. This is a ratchet, not a limit that
# should ever be raised casually — raising it is the reviewed decision rule 1
# asks for.
KERNEL_FILES=$(find kernel/src/main -name '*.kt' | wc -l | tr -d ' ')
# Ceiling 16 (was 15, raised in 7.98.0 for network/socket.kt, the second kind of connection of bus v2; was 14, raised in 7.59.0 for network/payload-fields.kt, the typed payloads as flat fields; was 10, raised in v7.26.1): the 10 shipped files are the bus (bus, topics, bus-log), the
# supervisor (supervisor, health-monitor), the clock, crash isolation (2 files), the alarm-ringing contract and
# LatestValue, the sanctioned replacement for state shared between capabilities. FakeBus is a test fixture and no
# longer counts: it moved to kernel/src/testFixtures.
KERNEL_CEILING=16
if [ "$KERNEL_FILES" -gt "$KERNEL_CEILING" ]; then
  fail "kernel has $KERNEL_FILES files, ceiling is $KERNEL_CEILING. Adding to the kernel needs a deliberate, reviewed decision (rule 1)."
else
  pass "kernel file count $KERNEL_FILES <= $KERNEL_CEILING"
fi

echo "== 2. capabilities never import each other's internals (rule 2/3) =="
# A capability may import another capability's ROOT package (its manifest and
# public surface) only where a documented exception exists. What is never
# allowed is reaching into another capability's inner packages.
VIOLATIONS=0
for dir in capabilities/*/; do
  cap=$(basename "$dir")
  # derive this capability's own package segment, e.g. task-list-screen -> tasklistscreen
  own=$(echo "$cap" | tr -d '-')
  while IFS= read -r hit; do
    # allow importing a capability's own package, and the kernel
    echo "$hit" | grep -q "com\.eevdf\.capabilities\.$own\." && continue
    echo "  $cap: $hit"
    VIOLATIONS=$((VIOLATIONS + 1))
  done < <(grep -rhn "^import com\.eevdf\.capabilities\.[a-z]*\.\(logic\|state\|input\)\." "$dir/src" 2>/dev/null)
done
if [ "$VIOLATIONS" -gt 0 ]; then
  fail "$VIOLATIONS import(s) reach into another capability's logic/state/input package. Use a bus topic (rule 3)."
else
  pass "no capability reaches into another's internals"
fi

echo "== 3. topics are referenced by constant, never hardcoded (spec §3) =="
# A capability must say Topics.TIMER_EXPIRED, never the raw "timer.expired"
# string, so the catalogue in kernel/event-bus/topics.kt stays the single
# source of truth for what topics exist.
if grep -rn 'subscribe(\s*"\|publish(\s*"' capabilities/*/src 2>/dev/null; then
  fail "a capability passes a raw string to publish/subscribe. Use a Topics.* constant."
else
  pass "all publish/subscribe calls use Topics constants"
fi

echo "== 4. every capability declares a manifest.kt (rule 4) =="
MISSING=""
for dir in capabilities/*/; do
  cap=$(basename "$dir")
  [ -z "$(find "$dir" -name 'manifest.kt' -print -quit 2>/dev/null)" ] && MISSING="$MISSING $cap"
done
if [ -n "$MISSING" ]; then
  fail "capabilities missing manifest.kt:$MISSING"
else
  pass "every capability has a manifest.kt"
fi

echo "== 5. root arity stays fixed (rule 7) =="
# Only these may exist at the repo root. capabilities/ is the only one allowed
# to grow without bound.
ALLOWED="app build-logic capabilities composition config docs gradle kernel scripts"
for d in */; do
  name="${d%/}"
  case " $ALLOWED " in
    *" $name "*) ;;
    *) fail "unexpected root folder '$name'. Root arity is fixed (rule 7): kernel/, capabilities/, composition/ (plus build/tooling dirs)." ;;
  esac
done
[ "$FAIL" -eq 0 ] && pass "root folder set unchanged"

echo "== 6. composition wires, it never computes (rule 6) =="
# The binding file should contain provider functions and nothing resembling
# business logic. A control-flow keyword in there is the smell.
if grep -nE '^\s+(if|when|for|while)\s*[({]' composition/src/main/kotlin/com/eevdf/composition/capability-bindings.kt 2>/dev/null; then
  fail "capability-bindings.kt contains control flow. Composition wires, it never computes (rule 6)."
else
  pass "capability-bindings.kt has no control flow"
fi

echo "== 7. DB version, migration count and exported schemas agree =="
# Unchanged in intent from the old script; only the paths moved.
SCHEMA_DIR=capabilities/task-storage/schemas/com.eevdf.capabilities.taskstorage.TaskDatabase
DB_FILE=capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/task-database.kt
if [ -f "$DB_FILE" ]; then
  DB_VERSION=$(grep -oE 'version[[:space:]]*=[[:space:]]*[0-9]+' "$DB_FILE" | head -1 | grep -oE '[0-9]+')
  NEWEST_SCHEMA=$(ls "$SCHEMA_DIR" 2>/dev/null | sed 's/\.json//' | sort -n | tail -1)
  if [ -n "$DB_VERSION" ] && [ -n "$NEWEST_SCHEMA" ]; then
    if [ "$DB_VERSION" != "$NEWEST_SCHEMA" ]; then
      fail "TaskDatabase version=$DB_VERSION but newest exported schema is $NEWEST_SCHEMA.json. Export the schema for the new version."
    else
      pass "DB version $DB_VERSION matches newest exported schema"
    fi
  else
    echo "  skip: could not read DB version or schema dir"
  fi
else
  fail "expected $DB_FILE — did task-storage move?"
fi

echo "== 8. alarms survive a reboot: AlarmManager users subscribe to system.restore-requested (v6.82.0) =="
# AlarmManager forgets every alarm on reboot, app update and force-stop. A capability that sets an exact alarm must
# rebuild it from its own saved state when boot-receiver publishes Topics.SYSTEM_RESTORE_REQUESTED, or its alarm
# silently disappears after a restart. boot-receiver itself only publishes.
RESTORE_MISSING=0
for f in $(grep -rlE 'setAlarmClock\(|setExactAndAllowWhileIdle\(|setExact\(' capabilities/*/src/main 2>/dev/null); do
  cap=$(echo "$f" | cut -d/ -f2)
  if ! grep -rq 'SYSTEM_RESTORE_REQUESTED' "capabilities/$cap/src/main"; then
    echo "  $cap sets an exact alarm ($f) but never references SYSTEM_RESTORE_REQUESTED"
    RESTORE_MISSING=$((RESTORE_MISSING + 1))
  fi
done
if [ "$RESTORE_MISSING" -gt 0 ]; then
  fail "$RESTORE_MISSING capability(ies) set exact alarms without subscribing to Topics.SYSTEM_RESTORE_REQUESTED. See docs/manual/ADDING_A_FEATURE.md."
else
  pass "every capability that sets an exact alarm subscribes to system.restore-requested"
fi

echo "== 9. one accessibility service, owned by the accessibility capability (v6.83.0) =="
# Android shows one Accessibility line per service. A second AccessibilityService subclass would add a second line, and the
# service belongs to `accessibility` (the way notifications belong to `notification`): other capabilities send it bus topics.
EXTRA_A11Y=$(grep -rlE ':[[:space:]]*AccessibilityService\(' capabilities/*/src/main 2>/dev/null | grep -v '^capabilities/accessibility/' || true)
if [ -n "$EXTRA_A11Y" ]; then
  echo "$EXTRA_A11Y" | sed 's/^/  /'
  fail "an AccessibilityService subclass outside capabilities/accessibility. Add a topic there instead (see accessibility/manifest.kt)."
else
  pass "no AccessibilityService outside the accessibility capability"
fi

echo "== 10. screens are defined by screen files, not layouts (v7.0.0) =="
# A screen is a .screen.yaml in assets/screens plus an activity that extends ScreenActivity and only binds data. Looks live
# in the design system alone, so (a) a ScreenActivity subclass never inflates or builds its own views, and (b) the number of
# hand-written layout XML files outside design-system can only go down: convert a screen, lower scripts/layout-ceiling.txt.
SCREEN_BAD=0
for f in $(grep -rlE ':[[:space:]]*ScreenActivity\(' capabilities/*/src/main --include=*.kt 2>/dev/null | grep -v '^capabilities/design-system/'); do
  if grep -nE 'setContentView|R\.layout\.|LayoutInflater|findViewById|TextView\(|LinearLayout\(|MaterialButton\(' "$f" >/dev/null; then
    echo "  $f extends ScreenActivity but builds or inflates views itself"
    SCREEN_BAD=$((SCREEN_BAD + 1))
  fi
done
if [ "$SCREEN_BAD" -gt 0 ]; then
  fail "$SCREEN_BAD ScreenActivity subclass(es) touch views. Put it in the screen file, or add a component to the design system's catalog."
else
  pass "no ScreenActivity subclass builds its own views"
fi
LAYOUTS=$(find capabilities -path '*src/main/res/layout/*.xml' -not -path 'capabilities/design-system/*' | wc -l)
CEILING=$(tr -d '[:space:]' < scripts/layout-ceiling.txt 2>/dev/null || echo 0)
if [ "$LAYOUTS" -gt "${CEILING:-0}" ]; then
  fail "$LAYOUTS layout files outside design-system; the ceiling is $CEILING. Define the screen in a .screen.yaml instead (docs/manual/SCREENS.md)."
else
  pass "$LAYOUTS layout files outside design-system (ceiling $CEILING; lower scripts/layout-ceiling.txt as screens convert)"
fi

echo "== 11. no typed-in sizes in code (v7.6.0) =="
# Every size the code draws comes from dimens.xml: Look.px(R.dimen.x) and Look.size(view, R.dimen.x) (docs/manual/SCREENS.md, "Sizes").
# A number written as dp(12), 12 * dp, 12f * density, textSize = 12f or setTextSize(COMPLEX_UNIT_SP, 12f) is a literal. Files written before this rule are listed with
# their count in scripts/literal-size-baseline.txt; a file may never go above its count, and a file not listed has none.
LITERAL_RE='(^|[^A-Za-z_])dp\([0-9]|[0-9.]+f? *\* *[A-Za-z.]*(dp|density)\b|textSize *= *[0-9]|setTextSize\(TypedValue\.COMPLEX_UNIT_SP, *[0-9]'
LITERAL_BAD=0
while IFS= read -r f; do
  n=$(grep -cE "$LITERAL_RE" "$f")
  [ "$n" -eq 0 ] && continue
  allowed=$(awk -v f="$f" '$2 == f { print $1 }' scripts/literal-size-baseline.txt 2>/dev/null)
  if [ "$n" -gt "${allowed:-0}" ]; then
    echo "  $f: $n typed-in size(s), allowed ${allowed:-0}"
    LITERAL_BAD=$((LITERAL_BAD + 1))
  fi
done < <(find capabilities -path '*/src/main/*' -name '*.kt' | sort)
if [ "$LITERAL_BAD" -gt 0 ]; then
  fail "$LITERAL_BAD file(s) type a size into code. Add a dimen to dimens.xml (or use an app_spacing_* / app_card_gap one) and read it through Look.px / Look.size."
else
  pass "no new typed-in sizes (baseline: scripts/literal-size-baseline.txt, lower it as files are cleaned)"
fi

echo
echo "== 12. settings are read through the contract, never the storage (v7.25.0) =="
# Other capabilities import com.eevdf.capabilities.settingsstorage.contract.*. The package ...settingsstorage.state is where the
# preferences are stored and is private to settings-storage. There is no exception: the Hilt qualifier AppPreferences lives in contract.
STATE_BAD=$(grep -rnE "settingsstorage\.state\." --include=*.kt capabilities app composition 2>/dev/null \
  | grep -v "^capabilities/settings-storage/src/main" | grep -v "/build/")
if [ -n "$STATE_BAD" ]; then
  echo "$STATE_BAD" | head -20
  fail "code outside settings-storage imports settingsstorage.state. Import com.eevdf.capabilities.settingsstorage.contract.<Name> instead."
else
  pass "no capability reaches into settingsstorage.state"
fi

echo
echo "== 13. no source file past 1000 lines (v7.42.0) =="
# A file that grows past 1000 lines is one wrong edit away from breaking everything it holds, so it is split by responsibility
# (a sub-folder with its switch file). Files written before this rule are listed with their line count in scripts/file-size-baseline.txt:
# a listed file may never grow, and an unlisted file may not pass 1000. When one is split below 1000, delete its line.
SIZE_LIMIT=1000
SIZE_BAD=0
while IFS= read -r f; do
  n=$(wc -l < "$f")
  [ "$n" -le "$SIZE_LIMIT" ] && continue
  allowed=$(awk -v f="$f" '$2 == f { print $1 }' scripts/file-size-baseline.txt 2>/dev/null)
  if [ "$n" -gt "${allowed:-$SIZE_LIMIT}" ]; then
    echo "  $f: $n lines, allowed ${allowed:-$SIZE_LIMIT}"
    SIZE_BAD=$((SIZE_BAD + 1))
  fi
done < <(find capabilities app composition kernel -path '*/src/main/*' -name '*.kt' | grep -v /build/ | sort)
while read -r count path; do
  [ -z "$path" ] && continue
  if [ ! -f "$path" ] || [ "$(wc -l < "$path")" -le "$SIZE_LIMIT" ]; then
    echo "  $path is no longer over $SIZE_LIMIT lines: delete its line from scripts/file-size-baseline.txt"
    SIZE_BAD=$((SIZE_BAD + 1))
  fi
done < scripts/file-size-baseline.txt
if [ "$SIZE_BAD" -gt 0 ]; then
  fail "$SIZE_BAD file(s) over $SIZE_LIMIT lines (or a stale baseline line). Split the file by responsibility into a sub-folder with a switch file."
else
  pass "no file over $SIZE_LIMIT lines except the listed ones, which may only shrink (scripts/file-size-baseline.txt)"
fi

echo
echo "== 14. a bus v2 message ends with a listed action (v7.77.2) =="
# owner.thing.action, or owner.action when the thing would repeat the owner (7.93.0): the endpoint is written "thing.action" or "action", and the action is a word of `enum class Action` in the kernel's endpoint.kt.
# That list is the only place an action is defined; a new one needs the approval of the owner of the app.
ACTIONS=$(sed -n '/^enum class Action {/,/;$/p' kernel/src/main/kotlin/com/eevdf/kernel/network/endpoint.kt \
  | grep -oE '^    [A-Z]+[,;]' | tr -d ' ,;' | tr 'A-Z' 'a-z' | paste -sd'|')
ACTION_BAD=$(grep -rnoE 'Address\("[a-z-]+"(, ("[^"]+"|[A-Za-z.]+))*, "[^"]+"\)' --include=*.kt capabilities app composition 2>/dev/null \
  | grep "/src/main/" | grep -vE "\"([a-z]+(-[a-z]+)*\\.)?($ACTIONS)\"\\)$")
if [ -z "$ACTIONS" ] || [ -n "$ACTION_BAD" ]; then
  echo "$ACTION_BAD" | head -20
  fail "a bus v2 name does not end with a listed action. Use thing.action with one of: $ACTIONS"
else
  pass "every bus v2 name ends with one of: $ACTIONS"
fi

echo
echo "== 15. every bus v2 title is short and used once (v7.77.4) =="
# The bus log titles a message shortName.thing.action, without its folder. So a capability that serves an address needs a shortName in its
# manifest, no two may share one, and two messages of one capability may not have the same thing.action, even in different folders.
TITLES=""; SHORTS=""; TITLE_BAD=0
for m in $(grep -rl --include=manifest.kt "override val serves" capabilities/*/src/main | sort); do
  id=$(grep -oE 'override val capabilityId = "[^"]+"' "$m" | cut -d'"' -f2)
  short=$(grep -oE 'override val shortName = "[a-z]+"' "$m" | cut -d'"' -f2)
  if [ -z "$short" ]; then echo "  $m: no shortName (one lower-case word)"; TITLE_BAD=1; continue; fi
  SHORTS="$SHORTS$short
"
  TITLES="$TITLES$(grep -oE "Address\(\"$id\"(, \"[^\"]+\")+\)" "$m" | sort -u | sed -E "s/.*\"([^\"]+)\"\\)/$short.\1/")
"
done
TWICE=$(printf '%s\n%s' "$SHORTS" "$TITLES" | grep -v '^$' | sort | uniq -d)
if [ -n "$TWICE" ]; then echo "  used twice: $TWICE"; TITLE_BAD=1; fi
if [ "$TITLE_BAD" -ne 0 ]; then
  fail "a bus v2 title is missing or not unique. Give the capability a shortName of its own, or the message another thing."
else
  pass "$(printf '%s' "$TITLES" | grep -c .) titles, each used once"
fi

echo
echo "== 16. a bus v2 name has dots, a / is only for files (v7.93.0) =="
# Also in comments and in the manual, so nobody learns a wrong spelling. The changelog keeps what was written then.
SLASHED=$(grep -rnE "(^|[^A-Za-z0-9_./\$-])([a-z-]+/){1,2}[a-z-]+\.($ACTIONS)([^A-Za-z0-9_-]|$)" --include=*.kt --include=*.md \
  capabilities kernel composition app docs/manual/CAPABILITIES.md docs/manual/NAMES.md docs/manual/ADDING_A_FEATURE.md docs/manual/SYNC-ARCHITECTURE.md 2>/dev/null \
  | grep -vE "docs/manual/NAMES.md:.*looks like a file|a/b\.read")
if [ -n "$SLASHED" ]; then
  echo "$SLASHED" | head -10
  fail "a bus name with a /. Write owner.thing.action"
else
  pass "every bus name is written with dots"
fi

echo
echo "== 17. only the account writes the counted numbers (v7.95.0) =="
# Total time, run count, used quota, used deadline budget and load are worked out from the presses by task-storage's account/ folder. A second
# writer would make them wrong, as it did before. task-dao.kt only puts the stored ones back; a restore brings old totals in once.
COUNTED="(totalRunTime|quotaUsedSeconds|quotaPeriodStartEpoch|dlRuntimeUsedSeconds|loadAverage|loadLastUpdate[A-Z][a-z]+|loadAvg[A-Z][a-z]+)"
SECOND=$(grep -rnE "\.$COUNTED *([+-]?=[^=]|\+\+|--)|\.(setTotals|setQuota|setDeadline|setLoad)\(|accountDao\(\)|UPDATE tasks SET[^\"]*$COUNTED *=" --include=*.kt capabilities/*/src/main app/src/main composition/src/main 2>/dev/null \
  | grep -vE "taskstorage/account/|taskstorage/task-dao.kt:|engine/restore-device-tables.kt:|taskstorage/task-database.kt:")
if [ -n "$SECOND" ]; then
  echo "$SECOND" | head -10
  fail "a counted number is written outside capabilities/task-storage/.../account/. It follows from the presses by itself; remove the write"
else
  pass "the counted numbers have one writer"
fi
# The same for the VRT of tasks and hardlinks (v7.97.0): it follows from the runs and the moves. Whoever places a task asks `moveVrt`.
SECOND=$(grep -rnE "UPDATE (tasks|task_memberships) SET[^\"]*vruntime *=|vrtDao\(\)|\.(setTask|setHardlink)\(|INTO vrt_move" --include=*.kt capabilities/*/src/main app/src/main composition/src/main 2>/dev/null \
  | grep -vE "taskstorage/account/|taskstorage/task-database.kt:|engine/restore-device-tables.kt:")
if [ -n "$SECOND" ]; then
  echo "$SECOND" | head -10
  fail "a VRT is written outside capabilities/task-storage/.../account/. Ask the account for a move (moveVrt) instead"
else
  pass "the VRT has one writer"
fi

echo "== 18. imports between capabilities can only go down (v7.98.0) =="
# Each one ties two boxes together. What a box declares in its `*-plug.kt` file is its door and does not count. The number is in
# scripts/weld-baseline.txt: lower it when it falls, never raise it.
DOORS=$(find capabilities/*/src/main -name '*-plug.kt' -exec sed -nE 's/^(data |enum |sealed )?(class|object|interface) ([A-Za-z]+).*/\3/p' {} + | sort -u | paste -sd'|' -)
WELDS=0
for cap in capabilities/*/; do
  own=$(basename "$cap" | tr -d '-')
  n=$(grep -rhE "^import com\.eevdf\.capabilities\." --include=*.kt "$cap/src/main" 2>/dev/null | grep -vE "^import com\.eevdf\.capabilities\.$own\." | grep -vcE "\.(${DOORS:-none})$")
  WELDS=$((WELDS + n))
done
WELD_CEILING=$(tr -d '[:space:]' < scripts/weld-baseline.txt 2>/dev/null || echo 0)
if [ "$WELDS" -gt "$WELD_CEILING" ]; then
  fail "$WELDS imports from one capability into another; the ceiling is $WELD_CEILING. Ask through a plug instead (see task-scheduling/quota/quota-plug.kt)"
else
  pass "$WELDS imports between capabilities (ceiling $WELD_CEILING, lower scripts/weld-baseline.txt as it falls)"
fi

echo "== 19. who looks at the home or at one type of link can only get less (v7.98.23) =="
# A feature that asks "where is this task" must see every type of place, or it works for the home and is wrong for a hardlink. So it asks the place
# box (task-links/place/place-plug.kt, for tasks: PlacedTasks) and never reads `parentId` or the name of a type itself. Two numbers are in
# scripts/home-baseline.txt: lines that name parentId, and lines that name a type. Lower them when they fall, never raise them. Not counted:
# comments, the types themselves (task-links) and the tables (task-database.kt, *-dao.kt, place-store.kt).
LOOKED=$(find capabilities/*/src/main app/src/main -name '*.kt' ! -path 'capabilities/task-links/*' ! -name 'task-database.kt' ! -name '*-dao.kt' ! -name 'place-store.kt' -exec cat {} + | grep -vE '^[[:space:]]*(\*|//|/\*|import )')
HOME_LINES=$(grep -cE '\bparentId\b' <<< "$LOOKED")
TYPE_LINES=$(grep -ciE 'symlink|hardlink|membership|TaskLink\b' <<< "$LOOKED")
HOME_CEILING=$(sed -nE 's/^parentId ([0-9]+)$/\1/p' scripts/home-baseline.txt 2>/dev/null); TYPE_CEILING=$(sed -nE 's/^types ([0-9]+)$/\1/p' scripts/home-baseline.txt 2>/dev/null)
if [ "$HOME_LINES" -gt "${HOME_CEILING:-0}" ] || [ "$TYPE_LINES" -gt "${TYPE_CEILING:-0}" ]; then
  fail "parentId is in $HOME_LINES lines (ceiling ${HOME_CEILING:-0}), a type of link in $TYPE_LINES (ceiling ${TYPE_CEILING:-0}). Ask the place box instead, then every type works: see PlacedTasks"
else
  pass "parentId in $HOME_LINES lines, a type of link in $TYPE_LINES (lower scripts/home-baseline.txt as they fall)"
fi

echo
if [ "$FAIL" -eq 0 ]; then
  echo "Architecture guard: PASS"
else
  echo "Architecture guard: FAIL"
fi
exit "$FAIL"
