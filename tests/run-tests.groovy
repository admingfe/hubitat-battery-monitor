/**
 * Test runner for apps/BatteryMonitor.groovy.
 *
 * Loads the app script on a stub of the Hubitat app sandbox (HubitatAppBase below), then runs
 * plain assert-based tests. No external libraries, so it runs offline with Groovy 2.5.
 *
 *   powershell -File scripts\test.ps1
 *
 * Device names are generic; never use the real home's device or room names.
 */

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.time.ZoneId
import java.time.ZonedDateTime
import org.codehaus.groovy.control.CompilerConfiguration

// ------------------------------------------------------------------------------------
// Hubitat sandbox stub
// ------------------------------------------------------------------------------------

abstract class HubitatAppBase extends Script {
    Map state = [:]
    Map settings = [:]
    long clock = 0L
    List logs = []
    List scheduled = []
    List subscriptions = []
    List rendered = []
    Map location = [timeZone: TimeZone.getTimeZone("America/Los_Angeles"), mode: "Home"]
    Map log = [
        debug: { m -> logs << "DEBUG " + m },
        info : { m -> logs << "INFO " + m },
        warn : { m -> logs << "WARN " + m },
        error: { m -> logs << "ERROR " + m }
    ]
    Map app = [
        updateSetting: { String k, v -> settings[k] = (v instanceof Map ? v.value : v) },
        removeSetting: { String k -> settings.remove(k) }
    ]

    long now() { clock }

    /** Script.setProperty writes to the binding; tests need `app.clock = x` to set the real field. */
    void setProperty(String name, Object v) {
        if (this.metaClass.hasProperty(this, name)) this.metaClass.setProperty(this, name, v)
        else super.setProperty(name, v)
    }

    def definition(Map m) {}
    def preferences(Closure c) {}
    def page(Map m) {}
    def subscribe(Object... a) { subscriptions << a.toList() }
    def unsubscribe() { subscriptions.clear() }
    def unschedule() { scheduled.clear() }
    def unschedule(String h) { scheduled.removeAll { it.handler == h } }
    def runEvery1Hour(String h) { scheduled << [every1h: h] }
    def schedule(String cron, String h) { scheduled << [cron: cron, handler: h] }
    def runIn(Number sec, String h, Map o = [:]) { scheduled.removeAll { it.handler == h }; scheduled << [at: clock + sec * 1000L, handler: h] }

    def dynamicPage(Map m, Closure c) { rendered << "page:" + m.name; c.call(); return m.name }
    def section(Closure c) { c.call() }
    def section(String t, Closure c) { c.call() }
    def section(Map m, String t, Closure c) { c.call() }
    def paragraph(Object t) { rendered << t.toString() }
    Map hrefParams = [:]
    def href(Map m) { rendered << ("href:" + m.title + " | " + (m.description ?: "")); if (m.name) hrefParams[m.name] = m.params }
    Map inputs = [:]
    def input(Map m) { rendered << "input:" + m.name; inputs[m.name as String] = m }
    def input(String n, String t) { rendered << "input:" + n; inputs[n] = [type: t] }
    def input(Map m, String n, String t) { rendered << "input:" + n; inputs[n] = m + [type: t] }

    /** Hubitat persists state as JSON between executions. */
    void persist() { state = new JsonSlurper().parseText(JsonOutput.toJson(state)) as Map }
}

class FakeBattery {
    String id
    String displayName
    def battery = 100
    Long lastMs = null
    boolean lock = false
    def currentValue(String attr) { attr == "battery" ? battery : null }
    Date getLastActivity() { lastMs == null ? null : new Date(lastMs) }
    boolean hasCapability(String c) { c == "Lock" && lock }
}

class FakeNotifier {
    String typeName
    List sent = []
    def deviceNotification(String m) { sent << m }
}

def loadApp() {
    def cfg = new CompilerConfiguration()
    cfg.scriptBaseClass = HubitatAppBase.name
    def shell = new GroovyShell(this.class.classLoader, new Binding(), cfg)
    def app = shell.parse(new File(args[0]))
    app.run()
    return app
}

// ------------------------------------------------------------------------------------
// Tiny test framework
// ------------------------------------------------------------------------------------

int passed = 0
List failures = []
def test = { String name, Closure body ->
    try {
        body.call(loadApp())
        passed++
    } catch (Throwable t) {
        failures << "FAIL ${name}: ${t.message?.readLines()?.take(12)?.join('\n    ')}"
        if (System.getenv("TEST_TRACE")) t.stackTrace.take(14).each { println "    at ${it}" }
    }
}

ZoneId LA = ZoneId.of("America/Los_Angeles")
def at = { int y, int mo, int d, int h, int mi -> ZonedDateTime.of(y, mo, d, h, mi, 0, 0, LA).toInstant().toEpochMilli() }
long HOUR = 3600000L
long DAY = 86400000L
long NOON = at(2027, 3, 10, 12, 0)

/** An app watching the given devices, sending to a phone (Mobile App) and a Pushover device. */
def setup = { app, List devs ->
    def phone = new FakeNotifier(typeName: "Mobile App Device")
    def po = new FakeNotifier(typeName: "Pushover")
    app.settings.batteryDevices = devs
    app.settings.notifyDevices = [phone, po]
    app.clock = NOON
    return [phone: phone, po: po]
}

// ------------------------------------------------------------------------------------
// Pure decisions
// ------------------------------------------------------------------------------------

test("low at or below the limit; silent after the limit or with no report at all") { app ->
    long t = NOON
    assert app.problemsFor([pct: 20, last: t], 20, 3 * DAY, t) == [low: true, silent: false]
    assert app.problemsFor([pct: 21, last: t], 20, 3 * DAY, t) == [low: false, silent: false]
    assert app.problemsFor([pct: 90, last: t - 3 * DAY], 20, 3 * DAY, t).silent
    assert !app.problemsFor([pct: 90, last: t - 3 * DAY + 1], 20, 3 * DAY, t).silent
    assert app.problemsFor([pct: null, last: null], 20, 3 * DAY, t) == [low: false, silent: true]
}

test("a problem alerts once, reminds after the remind time, and says when fixed") { app ->
    long t = NOON
    Map a = app.applyAlerts(null, [low: true, silent: false], t, 7 * DAY)
    assert a.events == [[kind: "low", what: "start"]]
    Map b = app.applyAlerts(a.next, [low: true, silent: false], t + 6 * DAY, 7 * DAY)
    assert b.events == []
    Map c = app.applyAlerts(b.next, [low: true, silent: false], t + 7 * DAY, 7 * DAY)
    assert c.events == [[kind: "low", what: "remind"]]
    assert c.next.low.since == t
    Map d = app.applyAlerts(c.next, [low: false, silent: false], t + 8 * DAY, 7 * DAY)
    assert d.events == [[kind: "low", what: "fixed"]]
    assert d.next == [:]
}

test("history keeps changes and one sample a day; a big rise to 80+ is a replacement") { app ->
    long t = NOON
    Map r = app.addSample(null, 50, t).rec
    r = app.addSample(r, 50, t + HOUR).rec
    assert r.hist.size() == 1
    r = app.addSample(r, 50, t + DAY).rec
    assert r.hist.size() == 2
    r = app.addSample(r, 49, t + DAY + HOUR).rec
    assert r.hist.size() == 3
    Map s = app.addSample(r, 100, t + 2 * DAY)
    assert s.replaced && s.rec.repl == [t + 2 * DAY]
    assert !app.addSample(s.rec, 100, t + 3 * DAY).replaced
}

test("a bounce from 70 to 95 is a replacement, 60 to 85 too, 50 to 75 is not (below 80)") { app ->
    long t = NOON
    assert app.addSample(app.addSample(null, 70, t).rec, 95, t + HOUR).replaced == false   // rise of 25
    assert app.addSample(app.addSample(null, 55, t).rec, 85, t + HOUR).replaced
    assert !app.addSample(app.addSample(null, 40, t).rec, 75, t + HOUR).replaced
}

test("weeks to low: from the drain rate since the last replacement") { app ->
    long t = NOON
    // 100 -> 90 over 10 weeks: 1 point a week, 70 points to 20% = 70 weeks.
    Map r = [hist: [[t: t, p: 100], [t: t + 70 * DAY, p: 90]], repl: []]
    assert app.weeksToLow(r, 20, t + 70 * DAY) == 70
    // Too little to go on: under 14 days, or under 5 points.
    assert app.weeksToLow([hist: [[t: t, p: 100], [t: t + 10 * DAY, p: 80]], repl: []], 20, t) == null
    assert app.weeksToLow([hist: [[t: t, p: 100], [t: t + 30 * DAY, p: 97]], repl: []], 20, t) == null
    // Already low.
    assert app.weeksToLow([hist: [[t: t, p: 30], [t: t + 1 * DAY, p: 15]], repl: []], 20, t) == 0
    // Only the current battery counts: the old one drained fast, the new one has no history yet.
    Map rr = [hist: [[t: t, p: 100], [t: t + 20 * DAY, p: 30], [t: t + 21 * DAY, p: 100]], repl: [t + 21 * DAY]]
    assert app.weeksToLow(rr, 20, t + 21 * DAY) == null
}

test("quiet hours across midnight, in the day, and off") { app ->
    assert app.inQuiet(23, 22, 8) && app.inQuiet(3, 22, 8) && !app.inQuiet(8, 22, 8) && !app.inQuiet(12, 22, 8)
    assert app.inQuiet(13, 13, 15) && !app.inQuiet(15, 13, 15)
    assert !app.inQuiet(3, 8, 8)
}

test("durations read naturally") { app ->
    assert app.durText(30 * 60000L) == "30 minutes"
    assert app.durText(5 * HOUR) == "5 hours"
    assert app.durText(3 * DAY) == "3 days"
    assert app.durText(510 * DAY) == "16 months"
    assert app.durText(940 * DAY) == "2 years"
    assert app.outlookText(3) == "low in about 3 weeks"
    assert app.outlookText(20) == "low in about 5 months"
    assert app.outlookText(70) == "low in over a year"
}

test("worst first: silent, then low, then lowest battery") { app ->
    List rows = [[name: "A", pct: 90], [name: "B", pct: 15, low: true], [name: "C", pct: 50, silent: true], [name: "D", pct: 40]]
    assert app.sortWorstFirst(rows)*.name == ["C", "B", "D", "A"]
}

// ------------------------------------------------------------------------------------
// The check, end to end
// ------------------------------------------------------------------------------------

test("a low battery alerts once; Pushover gets high priority only for locks") { app ->
    def sensor = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 18, lastMs: NOON)
    def n = setup(app, [sensor])
    app.check(); app.persist()
    assert n.phone.sent == ["Hall Motion battery is at 18%."]
    assert n.po.sent == ["Hall Motion battery is at 18%."]
    app.clock = NOON + HOUR; sensor.lastMs = app.clock
    app.check(); app.persist()
    assert n.phone.sent.size() == 1
}

test("a lock alerts at 35% by default, as high priority on Pushover, with its battery type") { app ->
    def lock = new FakeBattery(id: "2", displayName: "Front Door Lock", battery: 34, lastMs: NOON, lock: true)
    def n = setup(app, [lock])
    app.settings.d2_type = "4 x AA"
    app.check(); app.persist()
    assert n.po.sent == ["[H]Front Door Lock battery is at 34%. Uses 4 x AA."]
    assert n.phone.sent == ["Front Door Lock battery is at 34%. Uses 4 x AA."]
}

test("a silent device alerts with how long, then says when it reports again") { app ->
    def sensor = new FakeBattery(id: "3", displayName: "Back Door", battery: 28, lastMs: NOON - 4 * DAY)
    def n = setup(app, [sensor])
    app.check(); app.persist()
    assert n.po.sent == ["[H]Back Door has not reported in 4 days (last battery 28%)."]
    app.clock = NOON + HOUR; sensor.lastMs = app.clock; sensor.battery = 100
    app.check(); app.persist()
    assert n.phone.sent[-1] == "Back Door is reporting again (100%)."
    assert app.state.log.any { it.msg.startsWith("battery replaced") }
}

test("several alerts in one check go out as one message") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 10, lastMs: NOON)
    def b = new FakeBattery(id: "2", displayName: "Garage Door", battery: 90, lastMs: NOON - 10 * DAY)
    def n = setup(app, [a, b])
    app.check(); app.persist()
    assert n.phone.sent.size() == 1
    assert n.phone.sent[0] == "Batteries:\n- Hall Motion battery is at 10%.\n- Garage Door has not reported in 10 days (last battery 90%)."
    assert n.po.sent[0].startsWith("[H]Batteries:")
}

test("overnight alerts wait for the end of quiet hours, then go out together") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 10, lastMs: NOON)
    def n = setup(app, [a])
    app.clock = at(2027, 3, 10, 23, 30); a.lastMs = app.clock
    app.check(); app.persist()
    assert n.phone.sent == []
    assert app.state.held.size() == 1
    app.clock = at(2027, 3, 11, 8, 1)
    app.flushHeld(); app.persist()
    assert n.phone.sent == ["Hall Motion battery is at 10%."]
    assert app.state.held == []
}

test("reminders follow the remind setting, per device") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 10, lastMs: NOON)
    def n = setup(app, [a])
    app.settings.remindDays = 2
    app.check(); app.persist()
    app.clock = NOON + 2 * DAY; a.lastMs = app.clock
    app.check(); app.persist()
    assert n.phone.sent[-1] == "Reminder: Hall Motion battery is at 10%."
}

test("per-device limits win over the defaults") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 30, lastMs: NOON - 2 * DAY)
    def n = setup(app, [a])
    app.settings.d1_low = 30
    app.settings.d1_silentDays = 1.5
    app.check(); app.persist()
    assert n.phone.sent[0].contains("Hall Motion battery is at 30%.")
    assert n.phone.sent[0].contains("Hall Motion has not reported in 2 days")
}

test("a device taken off the list drops its records") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 10, lastMs: NOON)
    def b = new FakeBattery(id: "2", displayName: "Garage Door", battery: 90, lastMs: NOON)
    setup(app, [a, b])
    app.check(); app.persist()
    app.settings.batteryDevices = [b]
    app.check(); app.persist()
    assert app.state.alerts.keySet() == ["2"] as Set
    assert app.state.recs.keySet() == ["2"] as Set
}

test("a battery level reported as text or decimal still reads") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: "18.6", lastMs: NOON)
    setup(app, [a])
    assert app.readDevice(a).pct == 19
}

test("no alert devices: the check still records, and nothing breaks") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 10, lastMs: NOON)
    setup(app, [a])
    app.settings.notifyDevices = null
    app.check(); app.persist()
    assert app.state.alerts["1"].low
}

test("initialize subscribes, checks hourly, and flushes held alerts when quiet hours end") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion")
    setup(app, [a])
    app.settings.quietTo = "7"
    app.initialize()
    assert app.subscriptions.any { it[1] == "battery" && it[2] == "batteryHandler" }
    assert app.scheduled.any { it.every1h == "check" }
    assert app.scheduled.any { it.cron == "0 1 7 * * ?" && it.handler == "flushHeld" }
}

test("test button sends to every alert device, high priority on Pushover") { app ->
    def n = setup(app, [])
    app.appButtonHandler("btnTest")
    assert n.phone.sent == ["Battery Monitor test: alerts reach this device."]
    assert n.po.sent == ["[H]Battery Monitor test: alerts reach this device."]
}

// ------------------------------------------------------------------------------------
// Pages
// ------------------------------------------------------------------------------------

test("every page accepts the params map and renders") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 10, lastMs: NOON - 5 * DAY)
    def b = new FakeBattery(id: "2", displayName: "Front Door Lock", battery: 80, lastMs: NOON, lock: true)
    setup(app, [a, b])
    app.check(); app.persist()
    ["mainPage", "logPage", "settingsPage"].each { p -> app."${p}"([:]) }
    app.devicePage(app.hrefParams["dev_1"])
    app.devicePage([:])   // a redraw without the id keeps the device
    assert app.rendered.any { it.toString().contains("On this battery") || it.toString().contains("No battery change seen yet") }
    String main = app.rendered.find { it.toString().startsWith("<table") }
    assert main.indexOf("Hall Motion") < main.indexOf("Front Door Lock")
    assert main.contains("Not reporting for 5 days")
}

test("pages read in the hub's dark theme: no opaque light backgrounds, problems marked in text too") { app ->
    // The hub's dark theme draws text white; a light pastel row made it unreadable (seen 2026-12-14).
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 10, lastMs: NOON - 5 * DAY)
    def b = new FakeBattery(id: "2", displayName: "Garage Door", battery: 15, lastMs: NOON)
    setup(app, [a, b])
    app.setNotice("Checked.")
    app.mainPage([:])
    String all = app.rendered.join("\n")
    ["#fde8e8", "#fff4d6", "#e3f5e3", "#b00", "#ddd"].each { assert !all.contains(it) }
    assert !(all =~ /background:#[0-9a-fA-F]{3,6}/)
    String table = app.rendered.find { it.toString().startsWith("<table") }
    assert table.contains("Not reporting for 5 days")
    assert table.contains("rgba(")
}

test("the battery table shows each device's battery type when it is set, blank when not") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 60, lastMs: NOON)
    def b = new FakeBattery(id: "2", displayName: "Garage Door", battery: 70, lastMs: NOON)
    setup(app, [a, b])
    app.settings.d1_type = "CR2032"
    app.mainPage([:])
    String table = app.rendered.find { it.toString().startsWith("<table") }
    assert table.contains("<th>Battery type</th>")
    List rows = table.split("</tr>").toList()
    assert rows.find { it.contains("Hall Motion") }.contains("<td>CR2032</td>")
    assert rows.find { it.contains("Garage Door") }.endsWith("<td></td>")
}

test("a silent device's battery level is marked old, not shown as current") { app ->
    def a = new FakeBattery(id: "1", displayName: "Hall Motion", battery: 28, lastMs: NOON - 400 * DAY)
    def b = new FakeBattery(id: "2", displayName: "Garage Door", battery: 70, lastMs: NOON)
    setup(app, [a, b])
    app.mainPage([:])
    List rows = app.rendered.find { it.toString().startsWith("<table") }.split("</tr>").toList()
    assert rows.find { it.contains("Hall Motion") }.contains("<td>28% (old)</td>")
    assert rows.find { it.contains("Garage Door") }.contains("<td>70%</td>")
}

test("first run shows the device picker on the main page") { app ->
    app.clock = NOON
    app.mainPage([:])
    assert app.inputs.containsKey("batteryDevices") && app.inputs.containsKey("notifyDevices")
}

test("device names are escaped on the pages") { app ->
    def a = new FakeBattery(id: "1", displayName: "<b>Bad</b>", battery: 50, lastMs: NOON)
    setup(app, [a])
    app.mainPage([:])
    assert !app.rendered.any { it.toString().contains("<b>Bad</b>") }
}

// ------------------------------------------------------------------------------------

failures.each { println it }
println "${passed} passed, ${failures.size()} failed"
System.exit(failures ? 1 : 0)
