#!/usr/bin/env bash
# 7.43.0: task-wake's files moved into scheduled/, class-wake/ and alert/. Removes the old flat copies. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
D=capabilities/task-wake/src/main/kotlin/com/eevdf/capabilities/taskwake
for f in wake-scheduler wake-alarm-receiver wake-clock-receiver \
         class-wake-scheduler class-wake-alarm-receiver \
         wake-alert-activity wake-alert-policy wake-alert-wake-lock wake-host-activity wake-prompt-dialog wake-state-dialog wake-screen-host wake-action-receiver wake-notification-content; do
  rm -f "$D/$f.kt"
done
echo "7.43.0: old flat task-wake files removed."
