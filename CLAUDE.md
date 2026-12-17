# hubitat-battery-monitor

A Hubitat app (one Groovy file) that alerts when a battery gets low or a battery device stops reporting. It belongs to Going Fast Enough (GFE): keep it separate from Breathing Records. Its siblings are `..\hubitat-advanced-lockcodemanager` and `..\hubitat-shade-protection-manager`, with the same layout and policies.

- **Read first:** [docs/architecture.md](docs/architecture.md) for how it works, [docs/development.md](docs/development.md) for test and deploy.
- **App:** `apps/BatteryMonitor.groovy`. **Tests:** `tests/run-tests.groovy`, run with `scripts/test.ps1`.
- **Hub:** C-7 at http://192.168.7.147 on the home network, the same hub as the other two apps. App code id 407, installed app id 338. Hub login: see docs/development.md.
- **This repo is public.** Every file, including `.claude-memory/`, is published on push. Never write the home's address, the owner's or family's names, room names that identify the house, real device names, or anything about when people are home or away (trip lengths, which homes they use, presence times). Tests use generic names. Check new memory notes against this before committing.
- GitHub account for this repo: `admingfe`. `scripts/bootstrap.ps1` sets a repo-local git credential helper that hands git `gh auth token -u admingfe`, and commits are made as admingfe (noreply address), so `jonathan-c213` stays the active gh account everywhere else. Never `gh auth switch`.

## Shipping

`/ship` reads this section:

- **Gates:** `powershell -File scripts\test.ps1` (also the pre-commit hook).
- **Bringing in origin:** rebase is fine; one worker.
- **Deploy:** `powershell -File scripts\deploy.ps1` after the push. It reports the hub's new code version; that number is the deploy check.
