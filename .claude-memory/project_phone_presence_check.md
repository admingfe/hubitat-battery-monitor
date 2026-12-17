---
name: project_phone_presence_check
description: Planned "phone stopped reporting presence" alert for Battery Monitor; a 2026-12-14 to 12-18 spike decides the signal; fallback is no arrive or leave in 7 days
metadata:
  type: project
---

**Goal:** alert when a phone's Mobile App Device stops reporting presence. In 2026 both phones were stuck at "present" for months (one since May 30, one since July 21) before anyone noticed, and the arrive and leave rules quietly never fired.

**Decided 2026-12-14:** the check goes in Battery Monitor, which already handles silent-device alerts, Pushover, quiet hours and reminders. A separate app was not chosen.

**The signal is the open question.** `lastActivityTime` is NOT usable: the hub also bumps it when it sends a notification TO the phone, so a phone whose location reporting is broken still looks active. `presence.date` changes only on a real arrive or leave.
- **Spike:** a Windows scheduled task, "PresenceWatch (temporary)", on the laptop (LAPTOP-GGJI8FUF) logs devices 248 and 249 every 15 minutes (with gaps while the laptop sleeps or is away; wake timers are off in its power plan) to `%LOCALAPPDATA%\PresenceWatch\presence-log.csv`, until 2026-12-18. It shows whether the new Hubitat Elevation app checks in by itself: does `lastActivity` move without a matching `notificationDate`? If yes, use that heartbeat. Delete the task and the folder after.
- **Fallback (option 1):** alert when there has been no arrive or leave in 7 days. The owner lives at 41West and is often away for 3 to 5 days, so 7 days does not false-alarm on normal trips.

Phone setup lesson: [[reference_android_local_network_permission]] (in the lock repo's memory).
