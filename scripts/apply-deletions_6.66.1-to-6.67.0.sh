#!/usr/bin/env bash
# Deletes files made obsolete since 6.66.1. Apply all the zips first, then run from the project root:
#   bash apply-deletions_6.66.1-to-6.67.0.sh

[ -f settings.gradle.kts ] || { echo "Run this from the project root."; exit 1; }

for f in \
  capabilities/links-screen/src/main/res/drawable/bg_link_badge.xml \
  capabilities/call-autoswitch/src/main/kotlin/com/eevdf/capabilities/callautoswitch/bubble-overlay-service.kt
do
  if [ -e "$f" ]; then rm "$f" && echo "deleted      $f"; else echo "already gone $f"; fi
done
