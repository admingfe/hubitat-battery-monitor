---
name: reference_hubitat_install_app_by_script
description: Install a Hubitat user app from a script - GET /installedapp/create/<codeId> (no redirect follow), then update/json with settings and _action_update=Done; Done without `version` answers a bare 500
metadata:
  type: reference
---

Done on firmware 2.5.3.149, 2026-12-14, to install Battery Monitor without the browser (log in the way deploy.ps1 does):

1. `GET /installedapp/create/<app code id>` with redirects OFF. The 302 Location is `/installedapp/configure/<new installed app id>`. Following the redirect from PowerShell and failing on it still creates an instance, so a retry leaves an orphan (uninstalled) copy; remove it with the same Done post but `_action_remove=Remove`.
2. `POST /installedapp/update/json` with `id`, `formAction=update`, `currentPage=<page>`, `pageBreadcrumbs=%5B%5D`, and per device input `settings[<name>]=<id,id,...>`, `<name>.type=capability.x`, `<name>.multiple=true`. Without an `_action_*` field this only saves the settings and renders the page (a good smoke test of the app on real devices).
3. The same post plus `_action_update=Done` installs it (runs `installed()`), but ONLY with `version` (installed app version, 1 when new), `appTypeId` and `label` included. Without them the hub answers "Error 500 - Server error" with no detail and nothing in the logs; settings stay saved but `installed` stays false.

Check with `GET /installedapp/statusJson/<id>`: `installedApp.installed`, `appSettings[].deviceIdsForDeviceList` (the `value` field is null for device inputs), `eventSubscriptions`, `scheduledJobs`.

Related: [[reference_hubitat_button_endpoint]] (in the shade manager repo) for pressing buttons and setting one value.
