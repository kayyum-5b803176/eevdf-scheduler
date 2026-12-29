#!/usr/bin/env bash
# 7.94.0: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/notification/src/main/kotlin/com/eevdf/capabilities/notification/notification-post-handler.kt
rm -f capabilities/notification/src/main/kotlin/com/eevdf/capabilities/notification/notification-cancel-handler.kt
echo "Done: the old copies are gone."
