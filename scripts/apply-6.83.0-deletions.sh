#!/usr/bin/env bash
#
# Deletions for v6.83.0 — the new `accessibility` capability owns the app's ONE accessibility service ("Scheduler service"),
# and everything that was the hover bubble's window code moved into it. These files are superseded; a zip can't delete
# anything, so this script does:
#
#   call-autoswitch/.../bubble-accessibility-service.kt   BubbleAccessibilityService  → accessibility/.../app-accessibility-service.kt
#   call-autoswitch/.../bubble-window-controller.kt       the bubble's window          → accessibility/.../bubble-window-controller.kt
#   call-autoswitch/.../bubble-position.kt                position maths               → accessibility/.../bubble-position.kt
#   call-autoswitch/.../bubble-screen.kt                  screen measuring             → accessibility/.../bubble-screen.kt
#   call-autoswitch/.../bubble-visibility.kt              show / hide rule             → accessibility/.../bubble-visibility.kt
#   call-autoswitch/.../bubble-calibration-activity.kt    the position screen          → accessibility/.../bubble-calibration-activity.kt
#   call-autoswitch/.../bubble-call-state.kt              "is a call on" holder        → OverlayCommandHandler (the bubble's brain)
#   call-autoswitch/.../bubble-accessibility.kt           "is the service on"          → accessibility/.../accessibility-status.kt
#   call-autoswitch tests bubble-position-test / bubble-visibility-test → accessibility/src/test
#   call-autoswitch res: overlay_bubble, activity_bubble_calibration, bubble_background, styles.xml,
#                        xml/bubble_accessibility_config.xml → accessibility/src/main/res
#
# Also (from v6.82.0, where it was replaced by the `boot-receiver` capability):
#   task-wake/.../wake-boot-receiver.kt                   WakeBootReceiver
#
# Run against your local checkout AFTER extracting v6.83.0's zip on top of it (the new files must be in place first).
# Until it has run, the old and new copies are both present and the build reports duplicate classes — that is expected.

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

echo "Deleting files superseded by v6.83.0 (and v6.82.0's wake-boot-receiver)..."

CA=capabilities/call-autoswitch
CA_KT=$CA/src/main/kotlin/com/eevdf/capabilities/callautoswitch

rm -f $CA_KT/bubble-accessibility-service.kt
rm -f $CA_KT/bubble-window-controller.kt
rm -f $CA_KT/bubble-position.kt
rm -f $CA_KT/bubble-screen.kt
rm -f $CA_KT/bubble-visibility.kt
rm -f $CA_KT/bubble-calibration-activity.kt
rm -f $CA_KT/bubble-call-state.kt
rm -f $CA_KT/bubble-accessibility.kt

rm -f $CA/src/test/kotlin/com/eevdf/capabilities/callautoswitch/bubble-position-test.kt
rm -f $CA/src/test/kotlin/com/eevdf/capabilities/callautoswitch/bubble-visibility-test.kt

rm -f $CA/src/main/res/layout/overlay_bubble.xml
rm -f $CA/src/main/res/layout/activity_bubble_calibration.xml
rm -f $CA/src/main/res/drawable/bubble_background.xml
rm -f $CA/src/main/res/values/styles.xml
rm -f $CA/src/main/res/xml/bubble_accessibility_config.xml
rmdir $CA/src/main/res/xml 2>/dev/null || true

rm -f capabilities/task-wake/src/main/kotlin/com/eevdf/capabilities/taskwake/wake-boot-receiver.kt

echo "Done. The app has one accessibility service, owned by the accessibility capability."
