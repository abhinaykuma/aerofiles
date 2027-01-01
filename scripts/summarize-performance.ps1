param([Parameter(Mandatory)][string]$JsonPath)
$ErrorActionPreference = 'Stop'
$data = Get-Content -LiteralPath $JsonPath -Raw -Encoding utf8 | ConvertFrom-Json
$rows = foreach ($benchmark in $data.benchmarks) {
    $over = $benchmark.sampledMetrics.frameOverrunMs
    $frames = 0
    $late = 0
    foreach ($run in $over.runs) {
        foreach ($ms in $run) {
            $frames++
            if ($ms -gt 0) { $late++ }
        }
    }
    if (!$frames) { throw "No frame deadlines for $($benchmark.name)" }
    [pscustomobject]@{
        Journey = $benchmark.name
        InitialMs = $benchmark.metrics.timeToInitialDisplayMs.median
        FullMs = $benchmark.metrics.timeToFullDisplayMs.median
        Frames = $frames
        LatePercent = [Math]::Round(100.0 * $late / $frames, 2)
        CpuP95ms = $benchmark.sampledMetrics.frameDurationCpuMs.P95
        OverrunP95ms = $over.P95
        OverrunP99ms = $over.P99
    }
}
if (!$rows) { throw 'No benchmark results.' }
$csvOptions = if ($PSVersionTable.PSVersion.Major -lt 6) { @{ NoTypeInformation = $true } } else { @{} }
$rows | Export-Csv (Join-Path (Split-Path -Parent (Resolve-Path $JsonPath).Path) 'summary.csv') @csvOptions
$rows | Format-Table -AutoSize
