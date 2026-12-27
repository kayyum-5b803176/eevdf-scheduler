#!/usr/bin/env bash
# 7.79.6: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic-switch.kt
echo "Done: the old copies are gone."
