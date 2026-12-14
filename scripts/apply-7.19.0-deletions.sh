#!/usr/bin/env bash
# 7.19.0: the fork screen is built in code by the design system's FormPage, so its two layouts go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/fork-screen/src/main/res/layout/activity_fork.xml
rm -f capabilities/fork-screen/src/main/res/layout/item_fork_entry.xml
echo "7.19.0 deletions applied."
