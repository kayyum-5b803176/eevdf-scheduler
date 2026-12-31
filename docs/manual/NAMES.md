# How a bus v2 name is made

```
owner . thing . action          wake.card.show
```

1. **Shape.** General on the left, the action last. Only dots; a `/` is always a file, never a name.
2. **Letters.** `a-z` and `-`. At most three parts, each at most 24 letters.
3. **Owner.** One short, exact word (`shortName` in the manifest), used by one capability only. Not "service", "manager", "list": they say nothing.
4. **No repeat.** If the thing would be the owner again, leave it out: `sync.start`, not `sync.sync.start`.
5. **Action.** One of `enum class Action` in the kernel's `endpoint.kt`. `check` is only for a question with yes or no, `count` for one number out of many things (runs).
6. **New action.** Only a well-known word of the subject, and only when the owner of the app has approved it.
7. **Report.** `thing.changed`, named by the one it happened to. Who hears it is shown behind an arrow: `alarm.changed → vibration`.
8. **One name.** The same text in the log, the manual, the errors and the comments.
9. **No place.** No folder, file, version or technology in a name.
10. **Permanent.** A name between capabilities is not changed and never used again for something else. Taking one away needs approval and a line in `RETIRED-NAMES.md`.
11. **Explained.** Every name has a few words behind it in the manifest: `// what it does`.

If there are ever too many owners, a level is added on the left, as in web addresses: `radio.bluetooth.devices.read`. The names that exist stay.

## Who watches

| Rule | |
|---|---|
| 1, 2, 4, 5, 10 (a name disappears or comes back), 11, an owner used twice | the build stops (`checkCapabilities`) |
| 1, 5 also in code that is not in a manifest, `/` also in comments | `scripts/check_architecture.sh` |
| Is it the right word? (3, 5, 7, 9) | a person |

Names inside one capability (between its folders) follow the same rules, except that they may be changed.

## Good and bad

| Bad | Why | Good |
|---|---|---|
| `adb/users.read` | looks like a file | `adb.users.read` |
| `sync.full-sync.start` | says sync twice | `sync.start` |
| `list.timer.select` | it chooses a task | `timer.task.select` |
| `scheduler.quota-use.read` | the action is hidden in the thing, and it looks like something else than `quota` | `scheduler.quota.count` |
| `adb.users.check` | it runs a test, it answers no yes or no | `adb.speed-test.start` |
