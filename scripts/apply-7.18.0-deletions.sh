#!/usr/bin/env bash
# 7.18.0: the group picker is a bottom sheet drawn in code (ListSheet), so its four layouts go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/group-picker/src/main/res/layout/dialog_group_picker.xml
rm -f capabilities/group-picker/src/main/res/layout/item_group_picker_entry.xml
rm -f capabilities/group-picker/src/main/res/layout/item_group_picker_header.xml
rm -f capabilities/group-picker/src/main/res/layout/item_group_picker_divider.xml
echo "7.18.0 deletions applied."
