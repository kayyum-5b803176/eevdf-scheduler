#!/usr/bin/env bash
# 7.94.5: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/notification/src/main/kotlin/com/eevdf/capabilities/notification/banner-notification-builder.kt
rm -f capabilities/notification/src/main/kotlin/com/eevdf/capabilities/notification/fullscreen-notification-builder.kt
rm -f capabilities/notification/src/main/kotlin/com/eevdf/capabilities/notification/notification-specs.kt
echo "Done: the old copies are gone."
