# Temporary spike for the planned "phone stopped reporting" alert (.claude-memory\project_phone_presence_check.md).
# Question: does the Hubitat Elevation app check in on its own, or only when the phone arrives or leaves?
#
#   powershell -ExecutionPolicy Bypass -File scripts\presence-watch.ps1 -Install     start logging every 15 min on this PC
#   powershell -ExecutionPolicy Bypass -File scripts\presence-watch.ps1 -Report      summarise what the log shows
#   powershell -ExecutionPolicy Bypass -File scripts\presence-watch.ps1 -Uninstall   remove the scheduled task (keeps the log)
#   powershell -ExecutionPolicy Bypass -File scripts\presence-watch.ps1              take one reading now
#
# The log is local only (%LOCALAPPDATA%\PresenceWatch\presence-log.csv). It holds when people came and went,
# so it never goes in this public repo.

[CmdletBinding()]
param(
    [switch]$Install,
    [switch]$Uninstall,
    [switch]$Report,
    [string]$HubHost = "192.168.7.147",
    [int[]]$DeviceIds = @(248, 249),
    [int]$Days = 3
)

$ErrorActionPreference = "Stop"
$taskName = "PresenceWatch (temporary)"
$logDir = Join-Path $env:LOCALAPPDATA "PresenceWatch"
$log = Join-Path $logDir "presence-log.csv"
$repoRoot = Split-Path -Parent $PSScriptRoot

if ($Install) {
    New-Item -ItemType Directory -Force $logDir | Out-Null
    $arg = "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$PSCommandPath`""
    $action = New-ScheduledTaskAction -Execute "powershell.exe" -Argument $arg
    $trigger = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 15) -RepetitionDuration (New-TimeSpan -Days $Days)
    $settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
    Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Settings $settings -Force `
        -Description "Spike: logs Hubitat phone presence devices every 15 min for $Days days. Remove with presence-watch.ps1 -Uninstall." | Out-Null
    & $PSCommandPath -HubHost $HubHost -DeviceIds $DeviceIds
    Write-Host "Installed '$taskName' on $env:COMPUTERNAME for $Days days. First reading:" -ForegroundColor Green
    Get-Content $log -Tail $DeviceIds.Count
    exit 0
}

if ($Uninstall) {
    Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue
    Write-Host "Removed '$taskName'. The log is still at $log; delete the folder when done." -ForegroundColor Green
    exit 0
}

if ($Report) {
    if (-not (Test-Path $log)) { Write-Host "No log at $log on this PC." -ForegroundColor Yellow; exit 1 }
    $rows = @(Import-Csv $log | Where-Object { $_.lastActivity })
    foreach ($id in ($rows | Select-Object -ExpandProperty deviceId -Unique)) {
        $r = @($rows | Where-Object deviceId -eq $id)
        Write-Host "`n$($r[0].label) (device $id): $($r.Count) readings, $($r[0].polledAt) to $($r[-1].polledAt)" -ForegroundColor Cyan
        # Gaps: the PC was asleep or off, so anything in between is unknown.
        for ($i = 1; $i -lt $r.Count; $i++) {
            $gap = ([datetime]$r[$i].polledAt - [datetime]$r[$i - 1].polledAt).TotalMinutes
            if ($gap -gt 20) { "  gap: no readings $($r[$i-1].polledAt) to $($r[$i].polledAt) ($([int]$gap) min)" }
        }
        # Each new lastActivity is explained by a notification sent to the phone, a presence change, or neither.
        # "Neither" is the phone checking in on its own: the heartbeat the alert could use.
        # Presence changes are listed from presenceDate, since a later notification can hide one in lastActivity.
        $seenP = @{}
        foreach ($x in $r) {
            if ($seenP[$x.presenceDate]) { continue }
            $seenP[$x.presenceDate] = $true
            if ($x -ne $r[0]) { "  presence -> $($x.presence) at $($x.presenceDate)" }
        }
        $seen = @{}; $own = 0; $notif = 0; $pres = 0
        foreach ($x in $r) {
            if ($seen[$x.lastActivity]) { continue }
            $seen[$x.lastActivity] = $true
            if ($x.lastActivity -eq $x.notificationDate) { $notif++ }
            elseif ($x.lastActivity -eq $x.presenceDate) { $pres++ }
            else { $own++; "  check-in with no notification or presence change at $($x.lastActivity)" }
        }
        "  presence changes seen: $($seenP.Count - 1). Activity caused by: notifications $notif, presence $pres, phone checking in on its own $own"
    }
    exit 0
}

# One reading.
New-Item -ItemType Directory -Force $logDir | Out-Null
$base = "http://$HubHost"
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
# Hub login: the first local.env with HUBITAT_USERNAME, looking in this repo, then the shared
# C:\github_repos\gfe\hubitat\local.env, then the old lock manager repo copy (machines not yet moved).
$localEnv = @((Join-Path $repoRoot "local.env"), (Join-Path (Split-Path -Parent $repoRoot) "local.env"), (Join-Path (Split-Path -Parent $repoRoot) "hubitat-advanced-lockcodemanager\local.env")) |
    Where-Object { (Test-Path $_) -and (Select-String -Path $_ -Pattern '^HUBITAT_USERNAME=.+' -Quiet) } | Select-Object -First 1
if (-not $localEnv) { $localEnv = Join-Path $repoRoot "local.env" }
if (Test-Path $localEnv) {
    $vars = @{}
    Get-Content $localEnv | Where-Object { $_ -match '^\s*([A-Z0-9_]+)\s*=\s*(.*)$' } | ForEach-Object { $vars[$Matches[1]] = $Matches[2].Trim() }
    if ($vars["HUBITAT_USERNAME"]) {
        try {
            Invoke-WebRequest -UseBasicParsing -WebSession $session -Method Post -Uri "$base/login" -MaximumRedirection 0 `
                -Body @{ username = $vars["HUBITAT_USERNAME"]; password = $vars["HUBITAT_PASSWORD"]; submit = "Login" } -ErrorAction SilentlyContinue | Out-Null
        } catch { }
    }
}
if (-not (Test-Path $log)) { "polledAt,deviceId,label,lastActivity,presence,presenceDate,notificationDate,error" | Out-File $log -Encoding utf8 }
$now = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
foreach ($id in $DeviceIds) {
    try {
        $d = (Invoke-RestMethod -WebSession $session -Uri "$base/device/fullJson/$id" -TimeoutSec 30).device
        $s = $d.currentStates
        "$now,$id,$($d.label -replace ',',' '),$($d.lastActivityTime),$($s.presence.value),$($s.presence.date),$($s.notificationText.date)," | Out-File $log -Append -Encoding utf8
    } catch {
        "$now,$id,,,,,,$($_.Exception.Message -replace ',',' ')" | Out-File $log -Append -Encoding utf8
    }
}
