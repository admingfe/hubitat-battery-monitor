---
name: project_live_install_findings
description: Live hub at install (2026-12-14) - only 7 battery devices; two had been silent for over a year; alerts go to Pushover only
metadata:
  type: project
---

At install on 2026-12-14 the hub had 101 devices but only 7 report `battery`: the front door lock, a camera (cloud integration), and 5 Zigbee contact and motion sensors. The shades are not among them.

Two sensors had been silent since 2024 and mid-2025 (one frozen at 28%) with no alert from anything, which is why the silent check, not the low check, is the important half. The first check sent both as one alert.

Alerts go to the owner's Mobile App device only, not the other family phone: battery chores are the owner's. Pushover was approved as the alert channel and added on 2026-12-14 (device id 252, built-in driver named "Pushover driver", found under Add device > Virtual > All, not in the Virtual filter). `notifyDevices` is Pushover only (owner's choice, 2026-12-14, after the test arrived): the Hubitat app push was dropped so each alert arrives once.

Note: `/logs/past/json` lags by many minutes, so it cannot confirm a send right after it; ask the owner or read it later.
