#!/usr/bin/env bash
# 7.81.0: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/settings/settings-merge-test.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/settings/settings-sync.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/settings/settings-merge.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/settings/settings-switch.kt
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/settings-line.kt
rm -f capabilities/settings-storage/src/main/kotlin/com/eevdf/capabilities/settingsstorage/shared-settings.kt
find capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/settings -depth -type d -empty -delete 2>/dev/null || true
find capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/settings -depth -type d -empty -delete 2>/dev/null || true
echo "Done: the old copies are gone."
