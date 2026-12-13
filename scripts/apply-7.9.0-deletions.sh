#!/usr/bin/env bash
#
# Deletions for v7.9.0 — the task card on the main list became a card file (assets/cards/task.card.yaml), built by TaskCardBuilder.
# Its layout, item_task.xml, is gone; leaving it behind keeps the layout ceiling (scripts/layout-ceiling.txt = 30) failing and
# declares the card's view ids a second time.
#
# Safe to run twice.

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

echo "Deleting retired files (v7.9.0)..."

rm -f capabilities/task-list-screen/src/main/res/layout/item_task.xml

echo "Done."
