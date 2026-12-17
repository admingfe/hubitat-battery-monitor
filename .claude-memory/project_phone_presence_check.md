---
name: project_phone_presence_check
description: STATUS + handoff for the planned "phone stopped reporting presence" alert in Battery Monitor; next step is running scripts\presence-watch.ps1 -Install on the desktop
metadata:
  type: project
---

## Status (2026-12-16, moving to the desktop)

**Next step on the desktop:** `git pull`, then `powershell -ExecutionPolicy Bypass -File scripts\presence-watch.ps1 -Install`. The desktop needs the hub login (local.env here, or in the lock manager repo, as for deploy). Leave it running for 2 to 3 days with the desktop awake, then run `-Report` and decide the signal (below). Then `-Uninstall`, delete `%LOCALAPPDATA%\PresenceWatch`, and build the alert.

**Done so far:**
- Both phones were fixed on 2026-12-14 and 12-15. They moved to the new Hubitat Elevation app (the old "Hubitat Mobile" app is being retired) and were granted Android's "Nearby devices" permission ([[reference_android_local_network_permission]] in the lock repo's memory). Each phone re-linked to its existing Mobile App Device (248 and 249); no new devices.
- The second phone signs in with its own guest Hubitat account, added to the hub with Hub User Management, not with the hub's admin login.
- The geofence was first centred on the wrong place and was re-centred in the app on 12-14. If a phone at home reads "not present", check where the app's geofence circle is before anything else.
- Verified 2026-12-16: both phones reported leave and arrive, Goodbye fired when both were out, Arrive Home fired on return, and a test notification reached the second phone.
- The first spike ran on the laptop from 12-14 to 12-16 and is now removed. Its readings had gaps of 1.5 to 7 hours while the laptop slept, because wake timers are off there. It saw ONE check-in with no notification or presence change, on the second phone, 18 minutes after its app was set up. That is too little to call a heartbeat, which is why the spike is being re-run on the desktop. The laptop's log stays local on the laptop.

## The decision the spike makes

**Goal:** alert when a phone stops reporting presence. Before this fix, both phones sat at "present" for months and nobody noticed that the arrive and leave rules never fired.

**Where:** in Battery Monitor (decided 2026-12-14). It already has silent-device alerts, Pushover, quiet hours and reminders.

**Signal:**
- `lastActivityTime` alone is NOT usable. The hub also bumps it when it SENDS a notification to the phone, so a phone with broken location reporting still looks active.
- If `-Report` shows regular "phone checking in on its own" entries, a few a day or more, alert when there has been no such check-in for about 1 day. This is the accurate option.
- Otherwise, use the fallback: alert when a phone has not arrived or left in 7 days. Normal trips are shorter than that, so 7 days does not false-alarm (the owner chose this on 2026-12-14).
