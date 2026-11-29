#!/usr/bin/env bash
#
# Deletions for v6.64.0 — the scheduled-wake notices no longer go through WakeNotifier, which
# built and posted them with the platform API itself. The task-wake coordinator now sends
# plain-data content (WakeNotificationContent) to the notification capability over the bus.
# The coordinator and manifest were already repointed in this version's zip — this script only
# removes the now-superseded file.
#
# Run against your local checkout AFTER extracting v6.64.0's zip on top of it.

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

echo "Deleting WakeNotifier (v6.64.0)..."
rm -f capabilities/task-wake/src/main/kotlin/com/eevdf/capabilities/taskwake/wake-notifier.kt
echo "Done. Wake notices are requested over the bus."
