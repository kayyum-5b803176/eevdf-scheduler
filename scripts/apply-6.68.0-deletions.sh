#!/usr/bin/env bash
#
# Deletions for v6.68.0 — and for the two versions before it (v6.66.4, v6.67.0), whose zips could not delete
# anything either and shipped no script, so nothing from them has been removed yet.
#
# v6.68.0 — the phone-call switch and the hover bubble no longer touch tasks, the database or alarms: they ASK the
# timer owner over the event bus (scheduler.task-select-requested, timer.start-requested, timer.pause-requested,
# timer.state-requested), and TimerOwnerHost answers for the whole process. These four files are superseded:
#   call-autoswitch/.../call-switch-service.kt       CallSwitchService: switched tasks by writing the database itself,
#                                                    behind the timer's back (a task it started expired with no Stop card)
#   call-autoswitch/.../call-service-claims.kt       its foreground-service claims and the "Handling call…" notification
#   task-list-screen/.../call-switch-delegate.kt     CallSwitchDelegate: the screen's Path A / Path B guesswork about
#                                                    what the service had done
#   task-list-screen/.../bubble-tap-delegate.kt      BubbleTapDelegate: the screen's own handling of a bubble tap
#
# v6.67.0 — the hover bubble is drawn by BubbleAccessibilityService:
#   call-autoswitch/.../bubble-overlay-service.kt    BubbleOverlayService
#
# v6.66.4 — the link-badge drawable moved into task-list-screen, its only user:
#   links-screen/.../bg_link_badge.xml
#
# The five Kotlin files above were already replaced by EMPTY STUBS in the zips, and the manifests, the other
# capabilities and the build files were already repointed, so the build never depends on this script — it only
# removes the now-superseded files, which a zip can't do on its own.
#
# Run against your local checkout AFTER extracting v6.68.0's zip on top of it (the new files must be in place first).

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

echo "Deleting files superseded by v6.68.0 (and v6.66.4 / v6.67.0)..."

rm -f capabilities/call-autoswitch/src/main/kotlin/com/eevdf/capabilities/callautoswitch/call-switch-service.kt
rm -f capabilities/call-autoswitch/src/main/kotlin/com/eevdf/capabilities/callautoswitch/call-service-claims.kt
rm -f capabilities/call-autoswitch/src/main/kotlin/com/eevdf/capabilities/callautoswitch/bubble-overlay-service.kt
rm -f capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/call-switch-delegate.kt
rm -f capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/bubble-tap-delegate.kt
rm -f capabilities/links-screen/src/main/res/drawable/bg_link_badge.xml

echo "Done. Phone calls and the hover bubble ask the timer over the bus; the timer owner answers with or without a screen."
