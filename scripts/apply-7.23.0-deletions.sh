#!/usr/bin/env bash
# 7.23.0: the colour matrix is the Palette tab of the Color screen now. Its old screen and layout are replaced by color-activity.kt,
# color.screen.yaml and section_color_palette.xml. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f capabilities/settings-screens/src/main/kotlin/com/eevdf/capabilities/settingsscreens/color-matrix-activity.kt
rm -f capabilities/settings-screens/src/main/res/layout/activity_color_matrix.xml
