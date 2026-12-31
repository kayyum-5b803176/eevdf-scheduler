#!/usr/bin/env bash
# 7.95.2: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/quota-rule.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/deadline-rule.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/sched-config.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/rt-policy.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/system-clock-and-rr-store.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/task-queue-port.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/rank-tasks.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/eevdf-scheduler.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/cpu-shares.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/usage-rules-test.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/budget-characterization-test.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/eevdf-scheduler-test.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/relative-lag-test.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/sleep-wake-placement-test.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/rt-window-characterization-test.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/cpu-shares-characterization-test.kt
echo "Done: the old copies are gone."
