#!/usr/bin/env bash
# 7.26.0 moved two files; delete the old copies. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/logic/sort-tasks.kt
rm -f capabilities/settings-storage/src/main/kotlin/com/eevdf/capabilities/settingsstorage/state/app-preferences.kt
echo "7.26.0 deletions applied"
