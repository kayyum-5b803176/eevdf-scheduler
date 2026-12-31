#!/usr/bin/env bash
# 7.97.0: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-storage/src/androidTest/kotlin/com/eevdf/capabilities/taskstorage/vruntime-staleness-regression-test.kt
echo "Done: the old copies are gone."
