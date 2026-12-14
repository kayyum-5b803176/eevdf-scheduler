#!/usr/bin/env bash
# 7.21.0: the speed dial, the two toolbar status buttons and the tab menu rows are built by the design system
# (SpeedDial, StatusActionView, TabMenu), so their five layouts go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/task-list-screen/src/main/res/layout/section_main_speed_dial.xml
rm -f capabilities/task-list-screen/src/main/res/layout/menu_action_sync.xml
rm -f capabilities/task-list-screen/src/main/res/layout/menu_action_schedule_next.xml
rm -f capabilities/task-list-screen/src/main/res/layout/item_tab_menu.xml
rm -f capabilities/task-list-screen/src/main/res/layout/item_tab_menu_status.xml
echo "7.21.0 deletions applied."
