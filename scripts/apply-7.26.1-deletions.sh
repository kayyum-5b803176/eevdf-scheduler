#!/usr/bin/env bash
# 7.26.1 moved FakeBus to kernel/src/testFixtures; delete the old copy. Safe to run twice.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
rm -f kernel/src/main/kotlin/com/eevdf/kernel/testing/fake-bus.kt
echo "7.26.1 deletions applied"
