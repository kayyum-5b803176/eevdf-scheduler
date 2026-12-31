#!/usr/bin/env bash
# 7.98.2: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/deadline/dl-budget.kt
rm -f capabilities/task-scheduling/src/test/kotlin/com/eevdf/capabilities/taskscheduling/deadline/dl-budget-characterization-test.kt
echo "Done: the old copies are gone."
