# Names that are gone

A name of a command between capabilities is never used again (`NAMES.md`, rule 10). The build reads this table; add a line only when the owner of the app agreed.

| Name | Since | Now |
|---|---|---|
| `list.timer.read` | 7.93.0 | `timer.read` |
| `list.timer.start` | 7.93.0 | `timer.start` |
| `list.timer.pause` | 7.93.0 | `timer.pause` |
| `list.timer.select` | 7.93.0 | `timer.task.select` |
| `list.backup.wait` | 7.93.0 | `timer.backup.wait` |
| `service.claim.start` | 7.93.0 | `foreground.claim.start` |
| `service.claim.stop` | 7.93.0 | `foreground.claim.stop` |
| `sync.full-sync.start` | 7.93.0 | `sync.start` |
| `sync.full-sync.stop` | 7.93.0 | `sync.stop` |
| `adb.users.check` | 7.93.0 | `adb.speed-test.start` |
| `scheduler.quota-use.read` | 7.98.2 | `scheduler.quota.count` |
| `link.hardlink.check` | 7.98.23 | `link.place.check` |
| `link.hardlink.read` | 7.98.23 | `link.place.read` |
| `scheduler.sleep.read` | 7.98.28 | `gate.hidden.read` |

`link.hardlink.read` is still used inside `task-links` (approved by the owner of the app): `place/` asks it for the places that hardlinks make. No other capability may ask it.
