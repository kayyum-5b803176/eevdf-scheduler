#!/usr/bin/env bash
# 7.79.2: removes the whole old multi-device-sync/logic/ folder, with setting-text.kt, which moved to settings-storage in 7.77.1 and had no script. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

for part in main test; do
  rm -rf "capabilities/multi-device-sync/src/$part/kotlin/com/eevdf/capabilities/multidevicesync/logic"
done

left=$(find capabilities/multi-device-sync/src -type d -name logic)
if [ -n "$left" ]; then echo "Still there: $left"; exit 1; fi
echo "Done: the old logic folder is gone."
