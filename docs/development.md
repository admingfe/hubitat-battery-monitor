# Development

## Set up a machine

```powershell
gh auth login   # once per machine, as admingfe; then: gh auth switch -u jonathan-c213
gh repo clone admingfe/hubitat-battery-monitor C:\github_repos\gfe\hubitat\hubitat-battery-monitor
cd C:\github_repos\gfe\hubitat\hubitat-battery-monitor
powershell -ExecutionPolicy Bypass -File scripts\bootstrap.ps1
```

The repo belongs to the `admingfe` GitHub account. Keep `jonathan-c213` as the active gh account; bootstrap gives this repo its own git credential helper that uses admingfe's gh token, so nothing else on the machine changes. If the clone itself fails, run `gh auth switch -u admingfe`, clone, then switch back.

`bootstrap.ps1` is safe to run again at any time. It:

1. Installs Java 11 (Eclipse Temurin) and Groovy 2.5 with winget if they are missing. Groovy 2.5 is the closest current release to the Groovy 2.4 the hub runs, so code that passes here does not use newer syntax the hub would reject.
2. Points git at `scripts/git-hooks`, whose pre-commit hook runs the tests, and sets this repo to push as admingfe.
3. Links Claude Code's project memory to `.claude-memory/` and installs the shared dev-practices.
4. Checks for `local.env` (only needed if hub login is turned on).

The PC must be on the same network as the hub (192.168.7.147) to deploy. Tests do not need the hub.

## Everyday loop

| Step | Command |
| --- | --- |
| Run tests | `powershell -File scripts\test.ps1` |
| Deploy to the hub | `powershell -File scripts\deploy.ps1` (runs the tests first) |
| Commit | `git commit` (the hook runs the tests; a red test blocks the commit) |

Deploying replaces the app's code on the hub. It does not touch the installed app's settings or state; the new code re-initializes itself on its next hourly check.

## Tests

`tests/run-tests.groovy` loads the app file on a stub of the Hubitat app sandbox (`HubitatAppBase`) and runs plain `assert` tests. A `FakeBattery` stands in for a battery device (level, last activity, lock or not), and a `FakeNotifier` records every notification it is sent; its `typeName` decides whether it counts as Pushover.

- `persist()` round-trips `state` through JSON after each step, because the hub does that between executions (integer map keys come back as strings). Call it in new tests after every handler call.
- Time is fixed with `app.clock`; tests use Los Angeles time. Device names in tests are generic; never use the real home's device names.
- Set `TEST_TRACE=1` to print stack traces for failures.

Add a test for every bug before fixing it.

## Deploying: how it works

`scripts/deploy.ps1` uses the hub's own web endpoints, the same ones Hubitat Package Manager uses. Hubitat does not document them:

| Call | Purpose |
| --- | --- |
| `GET /hub2/userAppTypes` | Find our app code by name and namespace (`gfe`). |
| `GET /app/ajax/code?id=N` | Read the current version number. |
| `POST /app/ajax/update` (id, version, source) | Replace the code. The hub compiles it and returns `status` and the new `version`, or an error message if it does not compile. |
| `POST /app/save` | Create the app code the first time. |
| `GET /installedapp/configure/json/<appId>/<page>` | After each deploy, render the read-only pages of every installed copy; the deploy fails if one errors. |

It talks plain HTTP: the hub has no trusted certificate, and the traffic stays on the local network.

**Hub login:** the hub has security turned on. Every script reads the login from the first `local.env` that has `HUBITAT_USERNAME`: this repo's, then the shared `C:\github_repos\gfe\hubitat\local.env` (the parent folder, one hub login for all four Hubitat repos), then the old `..\hubitat-advanced-lockcodemanager\local.env` on machines not yet moved. All are outside git. Format:

```
HUBITAT_USERNAME=...
HUBITAT_PASSWORD=...
```

This repo's `local.env` is separate from `C:\github_repos\gfe\local.env`, which belongs to the dashboard. The two share no credentials.

## First install on the hub (one time)

1. `deploy.ps1` creates the app code the first time.
2. Hubitat: Apps, Add User App, Battery Monitor. Choose the devices and the alert devices, then Done.

Both steps can be scripted (this is how the live install was done): `GET /installedapp/create/<appCodeId>` without following the redirect gives the new instance id; then `POST /installedapp/update/json` with the settings and `_action_update=Done`. The Done post must include `version` (the installed app's version, 1 for a new one), `appTypeId` and `label`, or the hub answers 500 and leaves the app uninstalled.

## Rules for changes

- Keep decisions in plain functions with no hub calls (`problemsFor`, `applyAlerts`, `addSample`, `weeksToLow`, `inQuiet`), so they stay testable.
- Stay inside Groovy 2.4: no lambdas (`->` in Java style), no `var`, no `!in`, no `?.[]`.
- Dates come from `now()`, never `LocalDate.now()`: the tests fix the clock through `now()`.
- The repo is public: no address, owner's name, room names or device names of the real home anywhere.
