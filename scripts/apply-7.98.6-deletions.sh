#!/usr/bin/env bash
# 7.98.6: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/scheduling/task-schedule-bridge.kt
rm -f capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/scheduling/run-rt-scheduler.kt
echo "Done: the old copies are gone."
