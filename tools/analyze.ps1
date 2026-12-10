# Summarises a spike-log.csv pulled from a phone.
# Usage:  .\tools\analyze.ps1 .\logs\redmi-A.csv
param([Parameter(Mandatory = $true)][string]$Path)

$rows = Import-Csv $Path -Header time, elapsed, pid, event, pkg, value
if (-not $rows) { Write-Host "Empty log"; exit 1 }

Write-Host "`n== Run window ==" -ForegroundColor Cyan
"{0}  ->  {1}" -f $rows[0].time, $rows[-1].time

Write-Host "`n== Survival ==" -ForegroundColor Cyan
$starts = @($rows | Where-Object event -eq 'process_start')
"Process starts: {0}  (every start after the first = Android killed us and we came back)" -f $starts.Count
$pids = @($rows | Select-Object -ExpandProperty pid -Unique)
"Distinct PIDs:  {0}" -f $pids.Count
foreach ($e in 'a11y_connected', 'a11y_unbind', 'poll_service_create', 'poll_service_destroy', 'task_removed', 'pause_failed') {
    "{0,-22} {1}" -f $e, @($rows | Where-Object event -eq $e).Count
}

# Heartbeats are every 5 min while the process lives. Deep sleep (Doze) can stretch them,
# so a gap alone is not a kill; a gap followed by a NEW pid is.
Write-Host "`n== Heartbeat gaps > 20 min ==" -ForegroundColor Cyan
$beats = @($rows | Where-Object { $_.event -like 'heartbeat_*' })
for ($i = 1; $i -lt $beats.Count; $i++) {
    $gapMin = ([long]$beats[$i].elapsed - [long]$beats[$i - 1].elapsed) / 60000
    if ($gapMin -gt 20) {
        $killed = if ($beats[$i].pid -ne $beats[$i - 1].pid) { 'KILLED (pid changed)' } else { 'same pid (doze/sleep)' }
        "{0}  gap {1:N0} min  {2}" -f $beats[$i - 1].time, $gapMin, $killed
    }
}
if ($beats.Count -ge 2) {
    $b0 = [int](($beats[0].value -split ';')[0] -replace 'battery=')
    $b1 = [int](($beats[-1].value -split ';')[0] -replace 'battery=')
    "Battery (whole phone) {0}% -> {1}%  (use dumpsys batterystats for the app's own share)" -f $b0, $b1
}

Write-Host "`n== Latency: OS event -> pause screen drawn (ms) ==" -ForegroundColor Cyan
$shown = $rows | Where-Object event -eq 'pause_shown' | ForEach-Object {
    $kv = @{}
    foreach ($p in $_.value -split ';') { $k, $v = $p -split '=', 2; $kv[$k] = $v }
    [pscustomobject]@{ source = $kv.source; total = [int]$kv.total_ms }
}
$shown | Group-Object source | ForEach-Object {
    $s = @($_.Group.total | Sort-Object)
    $pick = { param($q) $s[[math]::Min($s.Count - 1, [math]::Floor($q * $s.Count))] }
    "{0,-24} n={1,-4} p50={2,-6} p90={3,-6} max={4}" -f $_.Name, $s.Count, (& $pick 0.5), (& $pick 0.9), $s[-1]
}

Write-Host "`n== User actions ==" -ForegroundColor Cyan
$rows | Where-Object { $_.event -like 'user_*' } | Group-Object event | ForEach-Object { "{0,-14} {1}" -f $_.Name, $_.Count }
