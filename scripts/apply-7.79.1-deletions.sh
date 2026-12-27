#!/usr/bin/env bash
# 7.79.1: the files of multi-device-sync/logic/ moved into engine/, folder/, link/, settings/, alarm/ and the top folder, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/alarm-sync.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/android-sync-db.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/bluetooth-link.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/clock-report.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/confirmation.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/device-exchange.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/device-session.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/folder-path.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/link-table.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/logic-switch.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/mini-json.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/phone-links.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/restore-device-tables.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/settings-merge.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/settings-sync.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/shared-state.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-coordinator.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-db.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-engine.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-folder.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-ops.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-schema.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-session.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/task-run-invariants.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/alarm-sync-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/device-exchange-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/jdbc-sync-db.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/mini-json-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/restore-device-tables-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/settings-merge-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/several-devices-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-engine-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/timeline-sync-test.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic/wake-sync-test.kt

# The emptied old folders.
find capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic -depth -type d -empty -delete 2>/dev/null || true
find capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/logic -depth -type d -empty -delete 2>/dev/null || true
