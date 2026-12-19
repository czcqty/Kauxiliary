param(
    [ValidateRange(1, 100)] [int] $Runs = 5,
    [string] $Serial,
    [string] $Adb = 'adb',
    [ValidateRange(1, 60000)] [int] $TargetMs = 3000
)

$ErrorActionPreference = 'Stop'
$device = @()
if ($Serial) { $device = @('-s', $Serial) }
$package = 'com.kuaiduizuoye.scan'
$launcher = "$package/.AliasActivityDefault"
$homeActivity = "$package/.activity.main.activity.MainActivity"
$path = Join-Path (Split-Path -Parent $PSScriptRoot) '.analysis'
New-Item -ItemType Directory -Force -Path $path | Out-Null
$log = Join-Path $path ("cold-start-{0}.log" -f (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
$csv = [IO.Path]::ChangeExtension($log, 'csv')
$csvOptions = @{}
if ($PSVersionTable.PSVersion.Major -lt 6) { $csvOptions.NoTypeInformation = $true }

function Invoke-DeviceAdb {
    $output = & $Adb @device @args
    if ($LASTEXITCODE -ne 0) { throw "adb failed ($LASTEXITCODE) $output" }
    $output
}

function Read-LogMillis([string] $Line) {
    if ($Line -notmatch '^\s*(\d+)\.(\d{3})\s') { throw "Invalid log timestamp $Line" }
    return [long]$Matches[1] * 1000 + [int]$Matches[2]
}

# am start -W stops at InitActivity. Time the entire path, including process creation,
# until ActivityTaskManager records the actual MainActivity frame.
$times = @()
for ($run = 1; $run -le $Runs; $run++) {
    $since = (Invoke-DeviceAdb shell date '+%s.%3N').Trim()
    $launch = Invoke-DeviceAdb shell am start -S -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $launcher
    $launch | Add-Content $log
    if (!($launch -match '^LaunchState: COLD\s*$')) { throw "Run $run was not cold. See $log" }
    Start-Sleep -Seconds 4
    $events = Invoke-DeviceAdb logcat -d -v epoch -T $since -s ActivityTaskManager:I ActivityManager:I LSPosedFramework:I AndroidRuntime:E |
        Where-Object { $_.Contains('Kauxiliary') -or ($_.Contains($package) -and
            $_ -match 'ActivityTaskManager: (START |Displayed )|ActivityManager: (Start proc |ANR in )|AndroidRuntime: ') }
    $events | Add-Content $log
    $start = @($events | Where-Object { $_.Contains('ActivityTaskManager: START ') -and $_.Contains("cmp=$launcher") })
    $main = @($events | Where-Object { $_.Contains('ActivityTaskManager: START ') -and $_.Contains("cmp=$homeActivity") })
    $end = @($events | Where-Object { $_.Contains("ActivityTaskManager: Displayed $homeActivity ") })
    $accepted = @($events -match 'Kauxiliary.*Accepted Kuaidui')
    if ($start.Count -ne 1 -or $main.Count -ne 1 -or $end.Count -ne 1 -or $accepted.Count -ne 1 -or
            ($events -match 'Kauxiliary.*(Skipped|Unable to|unavailable)|AndroidRuntime: Process: com\.kuaiduizuoye\.scan|ActivityManager: ANR in com\.kuaiduizuoye\.scan')) {
        throw "Run $run failed launch or module checks. See $log"
    }
    $begin = Read-LogMillis $start[0]
    $verified = Read-LogMillis $accepted[0]
    $navigation = Read-LogMillis $main[0]
    $frame = Read-LogMillis $end[0]
    if ($begin -gt $verified -or $verified -gt $navigation -or $navigation -ge $frame) {
        throw "Invalid launch event order. See $log"
    }
    $elapsed = $frame - $begin
    [pscustomobject]@{
        Run = $run
        LaunchToVerifiedMs = $verified - $begin
        VerifiedToMainMs = $navigation - $verified
        MainToFrameMs = $frame - $navigation
        TotalMs = $elapsed
    } | Export-Csv -Path $csv -Append -Encoding UTF8 @csvOptions
    $times += $elapsed
    "Run $run home first frame $elapsed ms"
}
$sorted = @($times | Sort-Object)
$median = ($sorted[[math]::Floor(($Runs - 1) / 2)] + $sorted[[math]::Floor($Runs / 2)]) / 2
"Median $median ms, max $($sorted[-1]) ms. Logs in $log, breakdown in $csv"
if ($sorted[-1] -ge $TargetMs) { throw "Not all launches were below $TargetMs ms" }
