---
name: project_live_install_findings
description: Live hub at install (2026-12-14) - only 7 battery devices; two had been silent for over a year; alerts go to the owner's phone only, Pushover not set up yet
metadata:
  type: project
---

At install on 2026-12-14 the hub had 101 devices but only 7 report `battery`: the front door lock, a camera (cloud integration), and 5 Zigbee contact and motion sensors. The shades are not among them.

Two sensors had been silent since 2024 and mid-2025 (one frozen at 28%) with no alert from anything, which is why the silent check, not the low check, is the important half. The first check sent both as one alert.

Alerts go to the owner's Mobile App device only, not the other family phone: battery chores are the owner's. Pushover was approved as the alert channel (high priority for new silent devices and low lock batteries) but needs the owner's account and keys before it can be added under Send alerts to.

**How to apply:** when Pushover exists, add it to `notifyDevices` by script (update/json, see [[reference_hubitat_install_app_by_script]]) keeping the phone too, then press `btnTest`.
