#!/usr/bin/env bash
# 7.56.1: the event-log capability is now bus-log (new folder, package and names) and the kernel BusEventLog / BusEventRecord are BusLog / BusRecord, so the old files go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

rm -f capabilities/event-log/build.gradle.kts
rm -f capabilities/event-log/src/main/AndroidManifest.xml
rm -f capabilities/event-log/src/main/assets/screens/event-log.screen.yaml
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/event-log-activity.kt
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/manifest.kt
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/network-map.kt
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/packet-sheet.kt
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/rules-view.kt
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/traffic-filter.kt
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/traffic-note.kt
rm -f capabilities/event-log/src/main/kotlin/com/eevdf/capabilities/eventlog/traffic-row.kt
rm -f capabilities/event-log/src/main/res/drawable/ic_arrow_drop_down.xml
rm -f capabilities/event-log/src/main/res/drawable/ic_circle_checked.xml
rm -f capabilities/event-log/src/main/res/drawable/ic_circle_unchecked.xml
rm -f capabilities/event-log/src/main/res/drawable/ic_close.xml
rm -f capabilities/event-log/src/main/res/drawable/ic_content_copy.xml
rm -f capabilities/event-log/src/main/res/drawable/ic_search.xml
rm -f capabilities/event-log/src/test/kotlin/com/eevdf/capabilities/eventlog/network-map-test.kt
rm -f capabilities/event-log/src/test/kotlin/com/eevdf/capabilities/eventlog/packet-sheet-test.kt
rm -f capabilities/event-log/src/test/kotlin/com/eevdf/capabilities/eventlog/rules-view-test.kt
rm -f capabilities/event-log/src/test/kotlin/com/eevdf/capabilities/eventlog/traffic-filter-test.kt
rm -f capabilities/event-log/src/test/kotlin/com/eevdf/capabilities/eventlog/traffic-row-test.kt
rm -f kernel/src/main/kotlin/com/eevdf/kernel/event-bus/bus-event-log.kt
rm -f kernel/src/test/kotlin/com/eevdf/kernel/event-bus/bus-event-log-test.kt

# The emptied old folders.
find capabilities/event-log -depth -type d -empty -delete 2>/dev/null || true
