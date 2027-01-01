[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [ValidateRange(1,50)][int]$Iterations = 5,
    [switch]$SkipBuild,
    [switch]$UseInstalled,
    [switch]$InstallOnly,
    [switch]$Smoke,
    [switch]$ComposeTracing,
    [switch]$CaptureProfiles,
    [string]$Results
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$target = 'com.expressive.files.benchmark'
$test = 'com.expressive.files.macrobenchmark'
$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") |
    Where-Object { $_ -and (Test-Path "$_\platform-tools\adb.exe") } | Select-Object -First 1
if (!$sdk) { throw 'Set ANDROID_HOME to your Android SDK.' }
$adb = "$sdk\platform-tools\adb.exe"
function Invoke-Device {
    & $adb -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB failed on $Serial ($($args[0]))" }
}
if ((Invoke-Device get-state) -ne 'device') { throw 'Unlock and authorize the selected Android device.' }
$api = [int](Invoke-Device shell getprop ro.build.version.sdk)
if ($api -lt 31) { throw 'Use Android 12+ for frame overrun metrics.' }
if ($CaptureProfiles -and $api -lt 33) { throw 'Use Android 13+ for profile capture without root.' }
$virtual = ((Invoke-Device shell getprop ro.kernel.qemu) -eq '1') -or
    ((Invoke-Device shell getprop ro.boot.qemu) -eq '1')
if ($CaptureProfiles -and ($Smoke -or $ComposeTracing -or $Iterations -gt 15)) {
    throw 'Profile capture requires 1-15 iterations without -Smoke or -ComposeTracing.'
}
if ($virtual -and !$Smoke -and !$CaptureProfiles) { throw 'Use -Smoke on an emulator. Timing comparisons require hardware.' }

if ($UseInstalled -and $InstallOnly) { throw 'Choose either -InstallOnly or -UseInstalled.' }
if (!$SkipBuild -and !$UseInstalled) {
    Push-Location $root
    try {
        $tracing = $ComposeTracing.IsPresent.ToString().ToLowerInvariant()
        & .\gradlew.bat :app:assembleFullBenchmark :macrobenchmark:assembleBenchmark "-PaeroComposeTracing=$tracing"
        if ($LASTEXITCODE) { throw 'Gradle build failed.' }
    } finally { Pop-Location }
}
if (!$UseInstalled) {
    Invoke-Device install -r "$root\app\build\outputs\apk\full\benchmark\app-full-benchmark.apk"
    Invoke-Device install -r -t "$root\macrobenchmark\build\outputs\apk\benchmark\macrobenchmark-benchmark.apk"
}
$receivers = Invoke-Device shell cmd package query-receivers --brief -a androidx.tracing.profiler.action.START -p $target
$traceEnabled = ($receivers | Out-String) -match 'ConnectedProfilerTracingReceiver'
if ($traceEnabled -ne $ComposeTracing.IsPresent) {
    throw 'Installed tracing mode differs. Rebuild and install without -UseInstalled or -SkipBuild.'
}
if ($InstallOnly) { return }
if ((Invoke-Device shell appops get $target MANAGE_EXTERNAL_STORAGE | Out-String) -notmatch 'MANAGE_EXTERNAL_STORAGE: allow') {
    throw 'Grant All files access manually to AeroFiles Benchmark on a test device. Rerun with -UseInstalled.'
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
if (!$Results) { $Results = "$root\macrobenchmark\build\reports\journeys" }
$kind = if ($CaptureProfiles) { 'profiles' } elseif ($Smoke -and $ComposeTracing) { 'diagnostic-smoke' } elseif ($Smoke) { 'smoke' } elseif ($ComposeTracing) { 'diagnostic' } else { 'baseline' }
$folder = (New-Item -Type Directory -Path "$Results\$kind-$stamp" -Force).FullName
$remote = "/sdcard/Android/media/$test/$stamp"
Write-Host "Writing $kind results to $folder"
Invoke-Device shell mkdir -p $remote
$start = Invoke-Device shell date '+%s.000'
$instrument = @('shell','am','instrument','-w','-r','-e','aeroIterations',"$Iterations",
    '-e','additionalTestOutputDir',$remote)
if ($Smoke) { $instrument += @('-e','androidx.benchmark.dryRunMode.enable','true') }
$expected = 5
if ($CaptureProfiles) {
    $instrument += @('-e','class',"$test.GitHubProfiles",'-e','aeroProfileIterations',"$Iterations")
    $expected = 3
} elseif ($ComposeTracing) {
    # In-process tracing wakes the app before launch. Use it only for interactions.
    $journeys = 'firstTabSwitch','imagesReveal','overviewScroll' |
        ForEach-Object { "$test.FileJourneys#$_" }
    $instrument += @('-e','class',($journeys -join ','))
    $expected = 3
} else {
    $instrument += @('-e','class',"$test.FileJourneys")
}
$instrument += "$test/androidx.test.runner.AndroidJUnitRunner"
$log = "$folder\instrumentation.txt"
try {
    Invoke-Device @instrument | Tee-Object -FilePath $log
} finally {
    Invoke-Device logcat -d -T $start -v brief -s AeroPhase1:I |
        Where-Object { $_ -match 'surface=[A-Z]+ frames=\d+ janky=\d+ maxUiNs=\d+' } |
        Set-Content "$folder\frames.txt" -Encoding utf8
    Invoke-Device logcat -d -T $start -v brief -s Benchmark:D TestRunner:I |
        Where-Object { $_ -match 'started: \w+\(com\.expressive\.files\.macrobenchmark\.FileJourneys\)|LaunchState: (COLD|WARM|HOT)' } |
        Set-Content "$folder\launch-states.txt" -Encoding utf8
    Invoke-Device pull "$remote/." $folder
}
if (!(Select-String -Path $log -Pattern "OK \($expected tests\)" -Quiet)) {
    throw "Incomplete run. See $log"
}
if ($CaptureProfiles) {
    & py -3 "$PSScriptRoot\check_github_profiles.py" --import-from $folder
    if ($LASTEXITCODE) { throw 'Profile validation failed.' }
    return
}
if ($Smoke) { Write-Host "$expected journeys passed. Dry run only."; return }
$json = Get-ChildItem $folder -Filter '*benchmarkData.json' -Recurse | Select-Object -First 1
if (!$json -or !(Get-ChildItem $folder -Filter '*.perfetto-trace' -Recurse)) {
    throw 'Expected benchmark JSON and Perfetto traces. Check device output permissions.'
}
& "$PSScriptRoot\summarize-performance.ps1" -JsonPath $json.FullName
