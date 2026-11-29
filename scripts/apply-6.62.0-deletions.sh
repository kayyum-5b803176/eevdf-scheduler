#!/usr/bin/env bash
#
# Deletions for v6.62.0 — the background sync link no longer has its own
# Android service. It is now a claim (owner "sync-link") on the new shared
# capabilities/foreground-service/, made over the bus. The coordinator, both
# manifests, and settings.gradle.kts were already repointed in this version's
# zip — this script only removes the now-superseded file.
#
# Run against your local checkout AFTER extracting v6.62.0's zip on top of it.

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

echo "Deleting SyncLinkService (v6.62.0)..."
rm -f capabilities/multi-device-sync/src/main/kotlin/com/eevdf/capabilities/multidevicesync/logic/sync-link-service.kt
echo "Done. foreground-service is the one place that owns a keep-alive service."
