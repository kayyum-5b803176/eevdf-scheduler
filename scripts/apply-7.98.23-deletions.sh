#!/usr/bin/env bash
# 7.98.23: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/task-links/src/main/kotlin/com/eevdf/capabilities/tasklinks/hardlink/hardlink-plug.kt
rm -f capabilities/task-links/src/main/kotlin/com/eevdf/capabilities/tasklinks/hardlink/places.kt
rm -f capabilities/task-links/src/main/kotlin/com/eevdf/capabilities/tasklinks/hardlink/path.kt
rm -f capabilities/task-links/src/main/kotlin/com/eevdf/capabilities/tasklinks/hardlink/shown.kt
rm -f capabilities/task-links/src/main/kotlin/com/eevdf/capabilities/tasklinks/hardlink/allowed.kt
rm -f capabilities/task-links/src/main/kotlin/com/eevdf/capabilities/tasklinks/hardlink/loops.kt
rm -f capabilities/task-storage/src/main/kotlin/com/eevdf/capabilities/taskstorage/hardlink-asker.kt
rm -f capabilities/task-links/src/test/kotlin/com/eevdf/capabilities/tasklinks/hardlink/loops-test.kt
rm -f capabilities/task-links/src/test/kotlin/com/eevdf/capabilities/tasklinks/hardlink/places-test.kt
rm -f capabilities/task-links/src/test/kotlin/com/eevdf/capabilities/tasklinks/hardlink/path-test.kt
rm -f capabilities/task-links/src/test/kotlin/com/eevdf/capabilities/tasklinks/hardlink/shown-test.kt
rm -f capabilities/task-links/src/test/kotlin/com/eevdf/capabilities/tasklinks/hardlink/allowed-test.kt
echo "Done: the old copies are gone."
