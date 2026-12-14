# Architecture

One Groovy file, `apps/BatteryMonitor.groovy`. The decisions are plain functions with no hub calls, so the tests cover them; the hub-facing code only reads devices and sends messages.

## The check

`check()` runs every hour, 10 seconds after any watched device reports a new battery level, and from the **Check now** button. For each watched device it:

1. Reads the level (`currentValue("battery")`, rounded) and the last activity time (`getLastActivity()`).
2. Adds a history sample (`addSample`): kept when the level changes, or once a day. A rise of 30 points or more, to 80% or higher, is recorded as a battery change.
3. Works out the open problems (`problemsFor`): **low** when the level is at or below the device's limit, **silent** when the last activity is older than its silent limit (or there is none).
4. Moves the device's alert record on (`applyAlerts`): a new problem is a **start**, a problem still open after the remind time is a **remind**, a problem that has gone is **fixed**.

All the events from one check become one message (`send`). If the hub's local time is in quiet hours, the messages are held in `state.held` and sent at the first check after quiet hours end, or by the `flushHeld` schedule one minute after they end.

## Limits

| Limit | Default | Per device |
| --- | --- | --- |
| Low battery | 20% | `d<id>_low` |
| Low battery, locks (devices with the Lock capability) | 35% | `d<id>_low` |
| Silent | 3 days | `d<id>_silentDays` |
| Remind every | 7 days | no |
| Quiet hours | 10 PM to 8 AM | no |

## Priority

A message is urgent when it holds a new silent device or a new low battery on a lock. Urgent messages to a Pushover device (driver name contains "Pushover") start with `[H]`, which the built-in Pushover driver turns into high priority. Other devices get the text without the prefix.

## State

| Key | Holds |
| --- | --- |
| `alerts` | device id -> `{low: {since, sent}, silent: {since, sent}}` for open problems |
| `recs` | device id -> `{hist: [{t, p}], repl: [times]}`: up to 200 samples and 20 battery changes |
| `held` | messages waiting for quiet hours to end |
| `log` | the last 100 events, for the Log page |
| `initVersion` | the code version that last ran `initialize()`; new code re-initializes on its first run |

Records for a device taken off the list are dropped at the next check.

## Weeks left

`weeksToLow` uses the samples since the last battery change: the drop from the first to the latest sample over the time between them, projected forward to the device's low limit. It needs 14 days and a 5 point drop, so a new battery or a noisy reading does not give a silly estimate.
