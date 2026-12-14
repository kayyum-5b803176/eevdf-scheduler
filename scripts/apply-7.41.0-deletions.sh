#!/usr/bin/env bash
# 7.41.0: alarm-ringer's files moved into schedule/, ring/, screen/ and decide/. Removes the old flat copies. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
D=capabilities/alarm-ringer/src/main/kotlin/com/eevdf/capabilities/alarmringer
for f in alarm-scheduler alarm-state timer-restore-plan alarm-ringing-query-impl \
         timer-alarm-receiver alarm-expiry alarm-foreground-service alarm-stop-receiver alarm-ring-handoff alarm-wake-lock alarm-delivery-log timer-expiry-handler \
         alarm-activity alarm-screen-host alarm-overlay-tracker alarm-notification-content \
         alarm-notification-policy foreground-app-detector; do
  rm -f "$D/$f.kt"
done
echo "7.41.0: old flat alarm-ringer files removed."
