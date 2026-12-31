#!/usr/bin/env bash
# 7.96.3: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/sleep-rules.kt
rm -f capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/semaphore-rules.kt
rm -f capabilities/task-storage/src/test/kotlin/com/eevdf/capabilities/taskstorage/sleep-rules-test.kt
rm -f capabilities/task-storage/src/test/kotlin/com/eevdf/capabilities/taskstorage/semaphore-rules-test.kt
echo "Done: the old copies are gone."
