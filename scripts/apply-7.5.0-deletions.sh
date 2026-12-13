#!/usr/bin/env bash
#
# Deletions for v7.5.0 — the statistics screen became a screen file (stats.screen.yaml). Its activity layout, its three fragment
# layouts, the three fragments and the pager are replaced by StatsOverviewTab, StatsChartsTab and StatsCalendarTab. PageTheme
# (7.4.0, the stop-gap that themed those layouts) is gone too.
#
# Leaving any of them behind breaks the build (two classes named the same way, or a layout that points at a deleted class) and the
# layout ceiling (scripts/layout-ceiling.txt = 31).
#
# Safe to run twice.

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

echo "Deleting retired files (v7.5.0)..."

S=capabilities/stats-screens/src/main
rm -f "$S/res/layout/activity_stats.xml" \
      "$S/res/layout/fragment_stats_overview.xml" \
      "$S/res/layout/fragment_stats_charts.xml" \
      "$S/res/layout/fragment_stats_calendar.xml"
K=$S/kotlin/com/eevdf/capabilities/statsscreens
rm -f "$K/stats-overview-fragment.kt" \
      "$K/stats-charts-fragment.kt" \
      "$K/stats-calendar-fragment.kt" \
      "$K/stats-pager-adapter.kt"
rm -f capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/page-theme.kt
rmdir "$S/res/layout" 2>/dev/null || true

echo "Done."
