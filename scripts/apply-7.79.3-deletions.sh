#!/usr/bin/env bash
# 7.79.3: device-exchange.kt and its test moved from link/ to folder/, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/link/device-exchange.kt
rm -f capabilities/multi-device-sync/src/test/kotlin/com/eevdf/capabilities/multidevicesync/link/device-exchange-test.kt
echo "Done: the old copies are gone."
