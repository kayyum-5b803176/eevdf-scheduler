#!/usr/bin/env bash
#
# Deletions for v7.0.19 — the task edit screen became a screen file (task-edit.screen.yaml).
#
# Also carries every layout retired by the screen-file conversions since 7.0.0 (phases 1-13), so one run
# after extracting the zip on top of your checkout brings the tree in line. Leaving any of them behind
# does not break the build, but the layout ceiling (scripts/layout-ceiling.txt = 35) then counts them
# and check_architecture.sh fails.
#
# Safe to run twice.

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

echo "Deleting retired layouts and files (v7.0.19)..."

S=capabilities/settings-screens/src/main
for f in activity_settings activity_rules_settings activity_system_config activity_alarm_settings activity_notification \
         activity_button_action activity_sound_vibration activity_hardware_key_action activity_hardware_key_option \
         activity_permissions item_permission_row activity_profile_settings activity_display_settings; do
  rm -f "$S/res/layout/$f.xml"
done
rm -f "$S/kotlin/com/eevdf/capabilities/settingsscreens/hardware-key-option-activity.kt"

rm -f capabilities/backup-restore/src/main/res/layout/activity_data_backup.xml
rm -f capabilities/multi-device-sync/src/main/res/layout/activity_multiuser_sync.xml
rm -f capabilities/call-autoswitch/src/main/res/layout/activity_auto_switch.xml

# Task edit screen (7.0.19). The ACL layouts (section_add_task_acl, item_acl_child, item_acl_crumb) stay.
A=capabilities/add-task-screen/src/main/res
rm -f "$A/layout/activity_add_task.xml"
for f in buttons detail identity loadfactor priority quota realtimeshare scheduler scheduler_dl scheduler_rt \
         semaphore sleep taskconfig tasktype timeslice wake; do
  rm -f "$A/layout/section_add_task_$f.xml"
done
rm -f "$A/drawable/bg_edit_text.xml"

echo "Done."
