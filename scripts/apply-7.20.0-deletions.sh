#!/usr/bin/env bash
# 7.20.0: links and fork are screen files (links.screen.yaml, fork.screen.yaml), so the links layouts, the code page builder
# from 7.19.0 and the links close icon go. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/links-screen/src/main/res/layout/activity_links.xml
rm -f capabilities/links-screen/src/main/res/layout/item_link_entry.xml
rm -f capabilities/links-screen/src/main/res/drawable/ic_close_modern.xml
rm -f capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/form-page.kt
echo "7.20.0 deletions applied."
