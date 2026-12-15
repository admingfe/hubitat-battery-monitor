# Battery Monitor for Hubitat

A Hubitat app that tells you when a battery needs changing, before the device stops working.

A dashboard tile shows a battery level, but nobody looks at it until something has already failed. Worse, a device whose battery has died stops reporting, so its last reading (say 28%) sits on the dashboard for months and never drops below a "low" line. This app watches for both.

## What it does

- **Low battery:** alerts once when a battery reaches 20% (35% for locks, because a dead lock locks you out). You can set any device's own limit.
- **Silent device:** alerts when a device has not reported anything for 3 days. This is how a dead battery shows up.
- **Reminds, then says when it is fixed:** while a problem lasts, it reminds you every 7 days. When the battery comes back it says so, and records the date as a battery change.
- **One message at a time:** several problems found together go out as one notification.
- **Quiet hours:** alerts found overnight (10 PM to 8 AM by default) wait until morning.
- **Pushover high priority:** if one of your alert devices is a Pushover device, a new silent device or a low lock battery is sent as high priority, so it stands out from everyday notifications. Other notification devices (such as the Hubitat mobile app) get the same text.
- **Battery page:** every watched device on one page, worst first: level, when it last reported, and an estimate of when it will be low, worked out from how fast the current battery has drained.
- **Per device:** a battery type (for example CR2032) that is included in the alert, so you know what to buy, plus its own limits and its battery history.

## Install

1. In Hubitat, open **Apps code**, click **New App**, then **Import**, and paste:
   `https://raw.githubusercontent.com/admingfe/hubitat-battery-monitor/main/apps/BatteryMonitor.groovy`
   Click **Import**, then **Save**.
2. Open **Apps**, click **Add User App**, and choose **Battery Monitor**.
3. Choose the devices to watch (choose them all) and where to send alerts, then click **Done**.
4. Optional: in **Settings**, change the limits or quiet hours, and click **Send a test alert**.

### Alerts you notice: Pushover

The Hubitat mobile app's notifications are easy to miss. [Pushover](https://pushover.net) costs a one-time $5 per platform after a 30-day trial, and Hubitat has a built-in driver for it:

1. Install Pushover on your phone and create an account. Note your **user key**.
2. At pushover.net, create an application (for example "Hubitat") and note its **API token**.
3. In Hubitat: **Devices**, **Add device**, **Virtual**, then click **All** and type "push" in the search box. The built-in driver is called **Pushover driver**. Name the device, create it, then on its page enter the user key and API token and click **Save Preferences**.
4. In Battery Monitor's **Settings**, add the Pushover device under **Send alerts to**, and click **Send a test alert**.

## Known limits

- It can only watch devices whose driver reports a `battery` level to the hub. Devices that live on another system (for example shades on a separate bridge) may not.
- "Last report" is the hub's last activity time for the device. A device that only talks when something happens (such as a door sensor on a door nobody opens) may need a longer silent limit; set it on that device's page.
- The weeks-left estimate needs 14 days and a 5 point drop on the current battery before it shows.
- This is a hobby project used in one home: MIT licence, no warranty.

## For developers

| Doc | For |
| --- | --- |
| [docs/architecture.md](docs/architecture.md) | The alert rules and the state |
| [docs/development.md](docs/development.md) | Tests and deploy |
