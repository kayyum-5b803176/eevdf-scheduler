#!/usr/bin/env bash
# 7.27.0 turned the Event log into a screen file; delete its old layouts and menu. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/event-log/src/main/res/layout/activity_event_log.xml
rm -f capabilities/event-log/src/main/res/layout/item_event_log_entry.xml
rm -f capabilities/event-log/src/main/res/menu/menu_event_log.xml
echo "7.27.0 deletions applied"
