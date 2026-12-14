#!/usr/bin/env bash
# 7.14.0: the full-screen alarm is built from assets/cards/alarm-screen.card.yaml now; its layout is no longer used.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/alarm-ringer/src/main/res/layout/activity_alarm.xml
echo "7.14.0 deletions applied"
