/**
 * Battery Monitor
 *
 * Watches the batteries of the devices you choose. It alerts once when a battery gets low, once
 * when a device stops reporting (a dead battery never sends a "low" reading), reminds you every
 * few days until it is fixed, and says when it is fixed. Alerts that happen overnight wait until
 * morning. Sent to any notification device; Pushover devices get urgent alerts as high priority.
 *
 * https://github.com/admingfe/hubitat-battery-monitor
 * Copyright (c) 2026 Going Fast Enough LLC. MIT licence, see LICENSE.
 *
 * Rules (see docs/architecture.md):
 *  - Decisions live in plain functions with no hub calls (problemsFor, applyAlerts, addSample,
 *    weeksToLow, inQuiet), so the tests cover them.
 *  - One message per check, however many devices changed.
 *  - A battery jump of 30 points or more, to 80% or higher, is recorded as a replacement.
 */

import groovy.transform.Field
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Field static final String APP_VERSION = "0.1.3"
@Field static final long HOUR_MS = 3600000L
@Field static final long DAY_MS = 86400000L
@Field static final int MAX_LOG = 100
@Field static final int MAX_HIST = 200
@Field static final int MAX_REPL = 20
@Field static final int REPLACED_RISE = 30
@Field static final int REPLACED_MIN = 80
@Field static final Map HOURS = ["0": "12 AM", "1": "1 AM", "2": "2 AM", "3": "3 AM", "4": "4 AM", "5": "5 AM", "6": "6 AM",
                                 "7": "7 AM", "8": "8 AM", "9": "9 AM", "10": "10 AM", "11": "11 AM", "12": "12 PM",
                                 "13": "1 PM", "14": "2 PM", "15": "3 PM", "16": "4 PM", "17": "5 PM", "18": "6 PM",
                                 "19": "7 PM", "20": "8 PM", "21": "9 PM", "22": "10 PM", "23": "11 PM"]

definition(
    name: "Battery Monitor",
    namespace: "gfe",
    author: "GFE",
    description: "Alerts when a battery gets low or a battery device stops reporting",
    category: "Convenience",
    singleThreaded: true,
    iconUrl: "",
    iconX2Url: "",
    importUrl: "https://raw.githubusercontent.com/admingfe/hubitat-battery-monitor/main/apps/BatteryMonitor.groovy"
)

preferences {
    page(name: "mainPage")
    page(name: "devicePage")
    page(name: "logPage")
    page(name: "settingsPage")
}

// =====================================================================================
// Pure decisions: no hub calls, covered by tests/run-tests.groovy
// =====================================================================================

/** [low: bool, silent: bool] for one reading [pct:, last:] against its limits. No report at all counts as silent. */
Map problemsFor(Map r, int lowPct, long silentMs, long t) {
    Integer pct = r.pct as Integer
    Long last = r.last as Long
    return [low: pct != null && pct <= lowPct, silent: last == null || t - last >= silentMs]
}

/**
 * Moves one device's alert record on. prev is [low: [since:, sent:], silent: [...]] for the
 * problems that were open. Returns [next: the new record, events: [[kind:, what: start|remind|fixed]]].
 */
Map applyAlerts(Map prev, Map problems, long t, long remindMs) {
    Map next = [:]
    List events = []
    ["silent", "low"].each { String kind ->
        Map open = (prev ?: [:])[kind] as Map
        boolean active = problems[kind] as boolean
        if (active && !open) {
            next[kind] = [since: t, sent: t]
            events << [kind: kind, what: "start"]
        } else if (active) {
            long sent = (open.sent ?: 0L) as long
            if (t - sent >= remindMs) {
                next[kind] = [since: open.since, sent: t]
                events << [kind: kind, what: "remind"]
            } else next[kind] = open
        } else if (open) {
            events << [kind: kind, what: "fixed"]
        }
    }
    return [next: next, events: events]
}

/**
 * Adds a reading to a device's history [hist: [[t:, p:]], repl: [times]]. A sample is kept when the
 * level changes or a day has passed. Returns [rec: the new record, replaced: bool].
 */
Map addSample(Map rec, Integer pct, long t) {
    List hist = ((rec ?: [:]).hist ?: []) as List
    List repl = ((rec ?: [:]).repl ?: []) as List
    if (pct == null) return [rec: [hist: hist, repl: repl], replaced: false]
    Map lastS = hist ? hist[-1] as Map : null
    boolean replaced = false
    if (lastS != null) {
        int lp = lastS.p as int
        if (pct >= lp + REPLACED_RISE && pct >= REPLACED_MIN) {
            replaced = true
            repl = repl + [t]
            while (repl.size() > MAX_REPL) repl = repl.drop(1)
        }
        if (pct == lp && t - (lastS.t as long) < DAY_MS) return [rec: [hist: hist, repl: repl], replaced: false]
    }
    hist = hist + [[t: t, p: pct]]
    while (hist.size() > MAX_HIST) hist = hist.drop(1)
    return [rec: [hist: hist, repl: repl], replaced: replaced]
}

/**
 * Weeks until this battery reaches lowPct at its rate since the last replacement (or the start of
 * the history). null until there are 14 days and a 5 point drop to go on. 0 when already low.
 */
Integer weeksToLow(Map rec, int lowPct, long t) {
    List hist = ((rec ?: [:]).hist ?: []) as List
    List repl = ((rec ?: [:]).repl ?: []) as List
    long from = repl ? (repl[-1] as long) : 0L
    List life = hist.findAll { (it.t as long) >= from }
    if (life.size() < 2) return null
    Map a = life[0] as Map
    Map b = life[-1] as Map
    int nowP = b.p as int
    if (nowP <= lowPct) return 0
    long span = (b.t as long) - (a.t as long)
    int drop = (a.p as int) - nowP
    if (span < 14L * DAY_MS || drop < 5) return null
    double perMs = drop / (double) span
    double msLeft = (nowP - lowPct) / perMs
    return (int) Math.round(msLeft / (7.0d * DAY_MS))
}

/** True when hour (0..23) is inside quiet hours from..to (to is when they end). from == to means none. */
boolean inQuiet(int hour, int from, int to) {
    if (from == to) return false
    if (from < to) return hour >= from && hour < to
    return hour >= from || hour < to
}

/** "45 minutes", "5 hours", "3 days", "17 months", "2 years". */
String durText(long ms) {
    long min = (long) (ms / 60000L)
    if (min < 60) return plural(Math.max(min, 1L), "minute")
    long h = (long) (min / 60)
    if (h < 48) return plural(h, "hour")
    long d = (long) (h / 24)
    if (d < 60) return plural(d, "day")
    long mo = (long) (d / 30.44d)
    if (mo < 24) return plural(mo, "month")
    return plural((long) (d / 365.25d), "year")
}

String plural(long n, String word) { "${n} ${word}${n == 1 ? '' : 's'}" }

/** "low in about 3 weeks", "low in about 5 months", "low in over a year", or "". */
String outlookText(Integer weeks) {
    if (weeks == null) return ""
    if (weeks == 0) return "low now"
    if (weeks <= 8) return "low in about ${plural(weeks as long, 'week')}"
    if (weeks < 52) return "low in about ${plural(Math.round(weeks / 4.35d) as long, 'month')}"
    return "low in over a year"
}

/** One line for one alert event. r is [name:, pct:, last:, type:]. */
String alertText(Map r, Map e, int lowPct, long t) {
    String name = r.name as String
    String typeTxt = r.type ? " Uses ${r.type}." : ""
    String pctTxt = r.pct != null ? "${r.pct}%" : "unknown"
    String silentFor = r.last != null ? "in ${durText(t - (r.last as long))}" : "since it was added"
    if (e.kind == "low") {
        if (e.what == "start") return "${name} battery is at ${pctTxt}.${typeTxt}"
        if (e.what == "remind") return "Reminder: ${name} battery is at ${pctTxt}.${typeTxt}"
        return "${name} battery is fine again (${pctTxt})."
    }
    if (e.what == "start") return "${name} has not reported ${silentFor} (last battery ${pctTxt}).${typeTxt}"
    if (e.what == "remind") return "Reminder: ${name} has not reported ${silentFor}.${typeTxt}"
    return "${name} is reporting again (${pctTxt})."
}

/** Silent first, then low, then lowest battery; unknown levels before known ones. */
List sortWorstFirst(List rows) {
    return rows.sort(false) { Map a, Map b ->
        int ra = a.silent ? 0 : (a.low ? 1 : 2)
        int rb = b.silent ? 0 : (b.low ? 1 : 2)
        if (ra != rb) return ra <=> rb
        int pa = a.pct == null ? -1 : a.pct as int
        int pb = b.pct == null ? -1 : b.pct as int
        if (pa != pb) return pa <=> pb
        return (a.name as String) <=> (b.name as String)
    }
}

// =====================================================================================
// Lifecycle
// =====================================================================================

def installed() { initialize() }

def updated() { initialize() }

def initialize() {
    unsubscribe()
    unschedule()
    if (settings.batteryDevices) subscribe(settings.batteryDevices, "battery", "batteryHandler")
    subscribe(location, "systemStart", "systemStartHandler")
    runEvery1Hour("check")
    schedule("0 1 ${quietTo()} * * ?", "flushHeld")
    state.initVersion = APP_VERSION
    runIn(5, "check")
}

/** New code on the hub does not re-run initialize(); the first run of a new version does. */
def upgradeIfNeeded() {
    if (state.initVersion != APP_VERSION) initialize()
}

def systemStartHandler(evt) { runIn(60, "check") }

def batteryHandler(evt) { runIn(10, "check") }

// =====================================================================================
// The check: read every device, record history, raise and clear alerts
// =====================================================================================

def check() {
    upgradeIfNeeded()
    long t = now()
    Map alerts = (state.alerts ?: [:]) as Map
    Map recs = (state.recs ?: [:]) as Map
    List msgs = []
    List seen = []
    readings().each { Map r ->
        String id = r.id as String
        seen << id
        Map s = addSample(recs[id] as Map, r.pct as Integer, t)
        recs[id] = s.rec
        if (s.replaced) addLog(r.name as String, "battery replaced (now ${r.pct}%)")
        int low = lowFor(r)
        Map out = applyAlerts(alerts[id] as Map, problemsFor(r, low, silentMsFor(r), t), t, remindMs())
        alerts[id] = out.next
        out.events.each { Map e ->
            boolean urgent = e.what == "start" && (e.kind == "silent" || r.lock)
            msgs << [text: alertText(r, e, low, t), urgent: urgent]
            addLog(r.name as String, "${e.kind} ${e.what}")
        }
    }
    state.alerts = alerts.findAll { k, v -> seen.contains(k) }
    state.recs = recs.findAll { k, v -> seen.contains(k) }
    state.lastCheck = t
    deliver(msgs, t)
}

/** Sends now, or holds until quiet hours end. Anything held goes out with the first send after. */
def deliver(List msgs, long t) {
    List held = (state.held ?: []) as List
    if (inQuiet(hourOf(t), quietFrom(), quietTo())) {
        if (msgs) {
            state.held = held + msgs
            logDebug "Holding ${msgs.size()} alert(s) for quiet hours"
        }
        return
    }
    List all = held + msgs
    state.held = []
    if (all) send(all)
}

def flushHeld() { deliver([], now()) }

/** One notification for a list of [text:, urgent:]. Pushover devices get "[H]" when any is urgent. */
def send(List msgs) {
    boolean urgent = msgs.any { it.urgent }
    String text = msgs.size() == 1 ? msgs[0].text as String : "Batteries:\n" + msgs.collect { "- " + it.text }.join("\n")
    (settings.notifyDevices ?: []).each { d ->
        d.deviceNotification((urgent && isPushover(d) ? "[H]" : "") + text)
    }
    log.info text
}

boolean isPushover(d) {
    String n = ""
    try { n = (d.typeName ?: "") as String } catch (e) { }
    return n.toLowerCase().contains("pushover")
}

// =====================================================================================
// Hub reads (thin) and settings
// =====================================================================================

List readings() {
    return (settings.batteryDevices ?: []).collect { d -> readDevice(d) }
}

Map readDevice(d) {
    Integer pct = null
    try {
        def b = d.currentValue("battery")
        if (b != null) pct = (int) Math.round((b as String).toDouble())
    } catch (e) { logDebug "No battery level for ${d.displayName}: ${e.message}" }
    Long last = null
    try { Date la = d.getLastActivity(); if (la) last = la.time } catch (e) { }
    boolean lock = false
    try { lock = d.hasCapability("Lock") as boolean } catch (e) { }
    String id = d.id as String
    String type = (settings["d${id}_type"] ?: "") as String
    return [id: id, name: d.displayName as String, pct: pct, last: last, lock: lock, type: type.trim()]
}

int numSetting(String name, int dflt) {
    def v = settings[name]
    if (v == null || v == "") return dflt
    try { return (v as String).toDouble().intValue() } catch (e) { return dflt }
}

double decSetting(String name, double dflt) {
    def v = settings[name]
    if (v == null || v == "") return dflt
    try { return (v as String).toDouble() } catch (e) { return dflt }
}

int lowFor(Map r) {
    def own = settings["d${r.id}_low"]
    if (own != null && own != "") return numSetting("d${r.id}_low", 20)
    return r.lock ? numSetting("lockLowPct", 35) : numSetting("lowPct", 20)
}

long silentMsFor(Map r) {
    double days = decSetting("d${r.id}_silentDays", decSetting("silentDays", 3.0d))
    return (long) (days * DAY_MS)
}

long remindMs() { (long) (decSetting("remindDays", 7.0d) * DAY_MS) }
int quietFrom() { numSetting("quietFrom", 22) }
int quietTo() { numSetting("quietTo", 8) }

ZoneId hubZone() { (location?.timeZone ?: TimeZone.getTimeZone("UTC")).toZoneId() }
int hourOf(long t) { Instant.ofEpochMilli(t).atZone(hubZone()).getHour() }
String fmt(Long ms) { ms ? Instant.ofEpochMilli(ms).atZone(hubZone()).format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")) : "" }
String fmtDate(Long ms) { ms ? Instant.ofEpochMilli(ms).atZone(hubZone()).format(DateTimeFormatter.ofPattern("MMM d, yyyy")) : "" }

/** Each row a reading plus its status, for the pages. */
List statusRows(long t) {
    return readings().collect { Map r ->
        int low = lowFor(r)
        Map p = problemsFor(r, low, silentMsFor(r), t)
        r + p + [lowAt: low, weeks: weeksToLow((state.recs ?: [:])[r.id] as Map, low, t)]
    }
}

String noteFor(Map r, long t) {
    if (r.silent) return r.last != null ? "Not reporting for ${durText(t - (r.last as long))}" : "Has never reported"
    if (r.low) return "Low (alert at ${r.lowAt}%)"
    String o = outlookText(r.weeks as Integer)
    return o ? "OK, ${o}" : "OK"
}

// =====================================================================================
// Logging
// =====================================================================================

def addLog(String who, String msg) {
    List l = (state.log ?: []) as List
    l.add(0, [t: now(), who: who, msg: msg])
    while (l.size() > MAX_LOG) l.remove(l.size() - 1)
    state.log = l
    log.info "${who}: ${msg}"
}

def logDebug(String msg) { if (settings.logEnable) log.debug msg }

String htmlEscape(String s) {
    if (s == null) return ""
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
}

// =====================================================================================
// Pages
// =====================================================================================

def navRow(String current) {
    section {
        [["mainPage", "Batteries"], ["logPage", "Log"], ["settingsPage", "Settings"]].each { p ->
            href(name: "nav_${p[0]}", page: p[0], title: (p[0] == current ? "<b>${p[1]}</b>" : p[1]), width: 4, params: [:])
        }
    }
}

def noticeSection() {
    Map n = state.notice as Map
    if (!n || now() - ((n.at ?: 0) as long) >= 15000L) return
    section { paragraph "<div style='background:rgba(46,125,50,0.2);border-left:4px solid #2e7d32;padding:6px 10px'><b>${htmlEscape(n.text as String)}</b></div>" }
}

def setNotice(String text) { state.notice = [text: text, at: now()] }

def mainPage(params = null) {
    upgradeIfNeeded()
    dynamicPage(name: "mainPage", title: "Battery Monitor", install: true, uninstall: true) {
        if (!settings.batteryDevices) {
            section("Start here") {
                input "batteryDevices", "capability.battery", title: "Devices to watch (choose them all)", multiple: true, required: false, submitOnChange: true
                input "notifyDevices", "capability.notification", title: "Send alerts to", multiple: true, required: false
                paragraph "Then click Done. Thresholds and quiet hours are in Settings."
            }
            return
        }
        navRow("mainPage")
        noticeSection()
        long t = now()
        List rows = sortWorstFirst(statusRows(t))
        int bad = rows.count { it.silent || it.low } as int
        section {
            String head = bad ? "<b style='color:#e53935'>${plural(bad as long, 'device')} need${bad == 1 ? 's' : ''} attention.</b>" : "<b>All ${rows.size()} batteries are fine.</b>"
            if (!settings.notifyDevices) head += "<br><span style='color:#e53935'>No alert devices chosen: alerts show here only. Choose them in Settings.</span>"
            List held = (state.held ?: []) as List
            if (held) head += "<br>${plural(held.size() as long, 'alert')} waiting for quiet hours to end."
            paragraph head
            paragraph batteryTable(rows, t)
            input "btnCheck", "button", title: "Check now"
        }
        section("Device details", hideable: true, hidden: true) {
            rows.each { Map r ->
                href(name: "dev_${r.id}", page: "devicePage", params: [id: r.id, n: now()], width: 4,
                     title: htmlEscape(r.name as String), description: (r.pct != null ? "${r.pct}%" : "no level") + (r.type ? " - ${htmlEscape(r.type as String)}" : " - set battery type"))
            }
        }
    }
}

String batteryTable(List rows, long t) {
    StringBuilder sb = new StringBuilder("<table style='width:100%;border-collapse:collapse'>")
    sb.append("<tr style='text-align:left;border-bottom:1px solid rgba(128,128,128,0.6)'><th style='padding-left:10px'>Device</th><th>Battery</th><th>Last report</th><th>Status</th><th>Battery type</th></tr>")
    rows.each { Map r ->
        // Translucent tints and the theme's own text colour, so rows read in the hub's light and dark themes.
        String bg = r.silent ? "rgba(229,57,53,0.25)" : (r.low ? "rgba(245,158,11,0.25)" : "transparent")
        String edge = r.silent ? "#e53935" : (r.low ? "#f59e0b" : "transparent")
        sb.append("<tr style='background:${bg};border-bottom:1px solid rgba(128,128,128,0.3);box-shadow:inset 4px 0 0 ${edge}'>")
        sb.append("<td style='padding:4px 8px 4px 10px'>${htmlEscape(r.name as String)}</td>")
        sb.append("<td>${r.pct != null ? r.pct + '%' + (r.silent ? ' (old)' : '') : '-'}</td>")
        sb.append("<td>${r.last != null ? durText(t - (r.last as long)) + ' ago' : 'never'}</td>")
        String note = htmlEscape(noteFor(r, t))
        sb.append("<td>${r.silent || r.low ? '<b>' + note + '</b>' : note}</td>")
        sb.append("<td>${htmlEscape(r.type as String)}</td></tr>")
    }
    sb.append("</table>")
    return sb.toString()
}

def devicePage(params = null) {
    if (params?.id) state.curDev = params.id as String
    String id = state.curDev as String
    def d = (settings.batteryDevices ?: []).find { (it.id as String) == id }
    dynamicPage(name: "devicePage", title: d ? htmlEscape(d.displayName as String) : "Device") {
        navRow("")
        if (!d) { section { paragraph "This device is no longer watched." }; return }
        long t = now()
        Map r = statusRows(t).find { it.id == id }
        Map rec = ((state.recs ?: [:])[id] ?: [:]) as Map
        section {
            List lines = []
            lines << "Battery: <b>${r.pct != null ? r.pct + '%' : 'unknown'}</b>. ${htmlEscape(noteFor(r, t))}."
            lines << "Last report: ${r.last != null ? fmt(r.last as Long) + ' (' + durText(t - (r.last as long)) + ' ago)' : 'never'}."
            List repl = (rec.repl ?: []) as List
            if (repl) {
                lines << "On this battery since ${fmtDate(repl[-1] as Long)}."
                if (repl.size() >= 2) lines << "The battery before lasted ${durText((repl[-1] as long) - (repl[-2] as long))}."
            } else lines << "No battery change seen yet."
            paragraph lines.join("<br>")
        }
        section("This device's settings (blank = the defaults in Settings)") {
            input "d${id}_type", "text", title: "Battery type, for the alert (for example CR2032 or 4 x AA)", required: false
            input "d${id}_low", "number", title: "Alert at this battery level (default ${r.lock ? numSetting('lockLowPct', 35) : numSetting('lowPct', 20)}%)", range: "1..99", required: false
            input "d${id}_silentDays", "decimal", title: "Alert when silent this many days (default ${fmtNum(decSetting('silentDays', 3.0d))})", range: "0.1..60", required: false
        }
        List hist = (rec.hist ?: []) as List
        if (hist) {
            section("Recent readings", hideable: true, hidden: true) {
                paragraph hist.reverse().take(20).collect { "${fmt(it.t as Long)}: ${it.p}%" }.join("<br>")
            }
        }
    }
}

String fmtNum(double v) { v == Math.floor(v) ? ((long) v).toString() : v.toString() }

def logPage(params = null) {
    dynamicPage(name: "logPage", title: "Log") {
        navRow("logPage")
        section {
            List l = (state.log ?: []) as List
            if (!l) paragraph "Nothing yet."
            else paragraph l.collect { "${fmt(it.t as Long)} - ${htmlEscape(it.who as String)} - ${htmlEscape(it.msg as String)}" }.join("<br>")
        }
    }
}

def settingsPage(params = null) {
    upgradeIfNeeded()
    dynamicPage(name: "settingsPage", title: "Settings", install: true, uninstall: true) {
        navRow("settingsPage")
        noticeSection()
        section("Devices") {
            input "batteryDevices", "capability.battery", title: "Devices to watch (choose them all)", multiple: true, required: false
        }
        section("Alerts") {
            input "notifyDevices", "capability.notification", title: "Send alerts to (Pushover devices get new silent-device and lock alerts as high priority)", multiple: true, required: false
            input "lowPct", "number", title: "Alert when a battery is at or below (percent)", defaultValue: 20, range: "1..99", required: false
            input "lockLowPct", "number", title: "For locks, alert at or below (percent; a dead lock locks you out)", defaultValue: 35, range: "1..99", required: false
            input "silentDays", "decimal", title: "Alert when a device has not reported for (days)", defaultValue: 3, range: "0.1..60", required: false
            input "remindDays", "decimal", title: "Remind every (days) until fixed", defaultValue: 7, range: "1..60", required: false
            input "btnTest", "button", title: "Send a test alert"
        }
        section("Quiet hours (alerts wait until they end)") {
            input "quietFrom", "enum", title: "From", options: HOURS, defaultValue: "22", required: false, width: 6
            input "quietTo", "enum", title: "Until", options: HOURS, defaultValue: "8", required: false, width: 6
            paragraph "Make them the same to turn quiet hours off."
        }
        section("Other") {
            input "logEnable", "bool", title: "Debug logging", defaultValue: false
            paragraph "Version ${APP_VERSION}"
        }
    }
}

def appButtonHandler(String btn) {
    if (btn == "btnCheck") { check(); setNotice("Checked.") }
    else if (btn == "btnTest") {
        send([[text: "Battery Monitor test: alerts reach this device.", urgent: true]])
        setNotice("Test alert sent.")
    }
}
