#!/usr/bin/env bash
# 7.16.0: the wake prompt dialog is built in code now (NumberGridBuilder), so its two layouts go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/task-wake/src/main/res/layout/dialog_wake_prompt.xml
rm -f capabilities/task-wake/src/main/res/layout/dialog_wake_title.xml
echo "7.16.0 deletions applied."
