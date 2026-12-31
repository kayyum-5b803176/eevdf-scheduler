#!/usr/bin/env bash
# 7.96.0: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/next/rank-tasks.kt
rm -f capabilities/task-scheduling/src/main/kotlin/com/eevdf/capabilities/taskscheduling/next/task-queue-port.kt
echo "Done: the old copies are gone."
