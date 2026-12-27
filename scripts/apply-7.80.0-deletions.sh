#!/usr/bin/env bash
# 7.80.0: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/link/bluetooth-link.kt
echo "Done: the old copies are gone."
