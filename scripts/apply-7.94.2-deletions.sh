#!/usr/bin/env bash
# 7.94.2: files that moved or are no longer used, so the old copies go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/foreground-service/src/main/kotlin/com/eevdf/capabilities/foregroundservice/foreground-notification-factory.kt
echo "Done: the old copies are gone."
