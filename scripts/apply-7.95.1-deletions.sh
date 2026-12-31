#!/usr/bin/env bash
# 7.95.1: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/account/run-usage.kt
rm -f capabilities/task-storage/src/test/kotlin/com/eevdf/capabilities/taskstorage/run-usage-test.kt
echo "Done: the old copies are gone."
