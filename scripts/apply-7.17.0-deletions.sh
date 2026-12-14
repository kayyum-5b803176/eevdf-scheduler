#!/usr/bin/env bash
# 7.17.0: the event log's topic filter is a bottom sheet built in code (OptionSheet.showManySearchable), so the dialog and its row layouts go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/event-log/src/main/res/layout/dialog_event_log_filter.xml
rm -f capabilities/event-log/src/main/res/layout/item_event_log_filter_topic.xml
echo "7.17.0 deletions applied."
