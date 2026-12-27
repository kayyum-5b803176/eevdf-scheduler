#!/usr/bin/env bash
# 7.79.4: files that moved to another folder, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/engine/shared-state.kt
echo "Done: the old copies are gone."
