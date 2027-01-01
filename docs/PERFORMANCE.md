# Measuring AeroFiles startup and navigation

These tests exercise the GitHub edition (`fullBenchmark`). The target is a non-debuggable,
shell-profileable build signed with the local debug key. It installs as **AeroFiles Benchmark**
(`com.expressive.files.benchmark`). The test APK uses `com.expressive.files.macrobenchmark`.
Both have separate package data from AeroFiles. Shared storage is still shared.
Use a dedicated test device with non-sensitive sample files. Standard smoke tests only browse and scroll.
The normal app variants have no frame tracker or Compose tracing dependency.

## Run from the repository root on Windows

Use a JDK compatible with the project, Android SDK and a USB-authorized phone running Android 12
or newer. Set ANDROID_HOME if the SDK is outside the default location. Get the serial with
`adb devices -l`. Use English, default layout and font scale, portrait, Overview as the
launch screen, and leave system animations enabled. Keep the phone unlocked and the screen on.

```powershell
.\scripts\run-performance.ps1 -Serial YOUR_SERIAL -InstallOnly
```

In Android Settings grant **All files access** to **AeroFiles Benchmark**. Keep Overview in
its default order. Open the test app once, resolve prompts, and go Home. Use the same set
of local images and recent files for both builds of a comparison. Disable network for
repeatability. Record model, OS, actual refresh mode, file counts, battery and thermal state.
Avoid interacting with the phone while the tests run.

```powershell
.\scripts\run-performance.ps1 -Serial YOUR_SERIAL -UseInstalled -Iterations 5
```

Omit `-UseInstalled` after source changes to build and reinstall both packages. Use `-Results PATH` to keep reports outside
the default `macrobenchmark/build/reports/journeys` directory. Each run gets its own folder.
Use `-Smoke` for a single dry run on an emulator. Smoke runs check the UI and runner only.
Run with `-ComposeTracing` and omit `-UseInstalled` to build the diagnostic APK. This runs
only the three interactions. The in-process tracing receiver wakes the app before launch,
so startup measurements use a separate build with the receiver disabled. Rebuild without
`-ComposeTracing` to return to baseline measurements. Compare like with like.
Repeat at each supported refresh setting (60, 90 and 120 Hz on suitable hardware). Check
actual frame deadlines in the trace because adaptive displays can change rates.

## What to inspect

* **coldStartup** and **warmStartup** measure first display and fully drawn. Fully drawn means
  the initial route can render its content, including cached categories. A background rescan
  may still be in progress. The benchmark waits for Categories and Images.
* **firstTabSwitch** opens Tools and returns to Overview in a fresh process.
* **imagesReveal** opens Images from Overview and verifies the browser Back button and active
  category chip.
* **overviewScroll** scrolls down to Recent Files and back to the search button.

Interaction setup launches a fresh process outside the measured block. UI Automator waits for
visible controls, so these are first interactions after the controls become accessible. They
do not represent a fixed tap time after launch. CompilationMode.None requests a run without
ahead-of-time compilation, which stresses first use. A cold process can still use persisted
app caches. Compare against the same compilation mode and cache preparation procedure.

Open `summary.csv` beside the raw AndroidX JSON. InitialMs and FullMs are startup medians.
Blank cells mean unavailable or inapplicable. LatePercent is the percentage of sampled frames
with positive overrun across iterations. The p95 and p99 overrun values use the AndroidX
percentiles in milliseconds. Negative overrun means time left before a deadline. Look at the
slowest interaction first, then inspect the corresponding Perfetto trace in Android Studio.
Compare frame timelines with main thread, RenderThread, GC and scheduler activity.
Search for `Aero.cache`, `Aero.volumes`, `Aero.inventory`, and `Aero.listWait`. These asynchronous
slices include suspension time. A long slice by itself does not establish main-thread blocking.

`frames.txt` contains per-screen JankStats totals emitted on activity pause. The last iteration
may be force-stopped before pause and may have no totals. JankStats and positive frame overrun
use different definitions. Use JSON and Perfetto for comparisons. To inspect a manual session,
open the benchmark app, reproduce the issue, press Home, then run
`adb -s YOUR_SERIAL logcat -d -s AeroPhase1:I`. The custom counters use fixed screen names.
Keep raw system traces local because they can contain other process information.

When done, uninstall the two test packages using Android Settings. Revoke their all-files
access if keeping the benchmark installed. The script never grants storage access itself.

## GitHub navigation and category checks

The GitHub build keeps the browser outside the Overview / Tools pager. Category entry and
return use a circular clip over a separate drawing layer. No file screenshots are stored by
the app. During a reveal, skip warming the adjacent Tools page. The browser stays in the
same composition while a category opens so file loading continues.

The original category may appear both in Space Analyzer and in the category grid. For Back,
Up and Overview, resolve the nearest visible matching tile after restoring the root layout.
When it is unavailable, finish navigation directly. Back must first dismiss overlays, viewers
or selection. Opening a volume or the Vault must never reuse a category reveal. Each folder
keeps its own list position, including across temporary empty pages during loading.

Run the focused tests with
`./gradlew :app:testFullDebugUnitTest --tests com.expressive.files.ui.components.GitHubNavigationTest`.
For a visual regression check, use a disposable device with at least 30 numbered images.

1. Open Images and scroll down. Go back, reopen Images and check the visible filenames.
   A different, previously unopened category should start at its first item.
2. Try system Back, top Up and the Overview tab independently. Interrupt an opening with
   Back and repeat rapid taps. Specifically double-tap Images where a photo row will
   appear. No file should open, and one Back should reach Overview.
3. Select an image. Back must clear selection before returning to Overview. Open a viewer
   and check that closing it leaves the category visible.
4. Switch between Overview and Tools by tap and swipe. Check direct navigation from a
   category to Tools, then open Internal Storage and test folder navigation.

For visual inspection only, a slower animator scale on the disposable emulator can make the
clip easier to see. Restore normal speed before running the timing journeys. Never use a
slowed recording as evidence of physical-device performance.

## GitHub thumbnail and recomposition checks

The GitHub edition uses its existing `OPTIMIZE_FILE_LISTINGS` switch. Overview receives
only the storage, permissions, recent files, cleaner and appearance data it displays. Keep
`overviewState()` and its tests in sync when adding any new Overview inputs. The list and
grid draw animated card backgrounds within the existing clip. Changing the selected state
can still recompose a row, while the subsequent spring frames update its background in draw.

The GitHub thumbnail path rounds the requested edge up in 32-pixel steps, subject to the
caller's size limit. For example, at 2x density the 44 dp and 46 dp views share a 96 px
request. Existing file-version keys still separate modified files. A concurrent request for
a video, PDF, APK or album cover joins before reading the disk cache. Recycling the owner
allows a remaining row to retry. Encrypted items and Vault rows do not enter this path.

Run the focused tests with
`./gradlew :app:testFullDebugUnitTest --tests com.expressive.files.ui.components.PreviewPipelineTest`.
On a test device, use numbered images and distinct videos, switch list and grid, fling both
ways and compare the previews to the filenames. Check selection, back navigation, Recent
Files, a PDF and a locked Vault. Use the optimized release for visual acceptance. Compare
frame metrics on the same physical device before making a smoothness claim.

## Validate the optimized GitHub APK

The GitHub `fullRelease` build uses R8 and optimized resource shrinking. FOSS retains its
previous release settings. The Play release already used both optimizations. Debug and the
separately signed benchmark target are unminified. Benchmark smoke tests alone cannot
exercise the optimized code.

```powershell
.\gradlew.bat :app:testFullDebugUnitTest :app:assembleFullRelease
py -3 -B scripts/check_github_release.py
py -3 -B scripts/check_github_profiles.py --built
```

Run the checks against one build before starting another. The release check binds the DEX
checksums and embedded mapping identifier to the R8 outputs and validates the entry points
used by Android and WorkManager. Keep `app/build/outputs/mapping/fullRelease/mapping.txt`
privately with each APK for stack trace recovery. Never reuse another build's mapping.
For acceptance testing, install the previous signed version on a disposable device, set up a
test Vault and save preferences. Use `adb install -r` with the new signed APK. Check the saved
state, unlock the test Vault, open media and office files, and check the device crash buffer.
A real phone is needed for meaningful startup and frame timing comparisons.

## Regenerate the GitHub release profiles

Only `fullRelease` consumes the two text files in `app/src/fullRelease/generated/baselineProfiles`.
Builds use those checked-in inputs directly. There is no device dependency for an ordinary build.
Run capture separately after changing launch or navigation code. The importer checks the
original class files before R8 changes names, merges classes and inlines methods.

Use Python 3, the Android SDK, local release signing, and a disposable Android 13+ emulator.
The capture here used API 37, 720 x 1600 at 320 dpi, English, portrait, light system theme,
Overview at launch and a fresh benchmark install. Use only generated, non-sensitive test media.
The capture changes the benchmark theme from System to Dark and back, opens a PDF, toggles
dual-pane mode and scrolls through recent files. It does not exercise the Vault.

1. Build the release from the same sources so the importer can verify class names.
   Install both test APKs with the command below. Grant All files access in Settings to
   **AeroFiles Benchmark** on the emulator.
2. Put a small, unencrypted, one-page PDF named `AeroProfile.pdf` in Download, a short WAV
   in Music/Alpha whose indexed album is `Alpha`, a PNG in Pictures and a short MP4 in Movies.
   Wait for indexing. Check the Audio albums and PDF list in the benchmark app, then
   return to Overview. Ensure the app has the default settings and no dialogs open.
3. Capture all three tests. Only a complete run imports the rules. Review the two text files,
   rebuild the release and validate the actual APK.

```powershell
.\gradlew.bat :app:assembleFullRelease
.\scripts\run-performance.ps1 -Serial YOUR_SERIAL -CaptureProfiles -InstallOnly
# Prepare permissions and fixtures as above.
.\scripts\run-performance.ps1 -Serial YOUR_SERIAL -CaptureProfiles -UseInstalled -Iterations 5
.\gradlew.bat :app:assembleFullRelease
py -3 scripts/check_github_profiles.py --built
```

Capture uses the launch profile for startup methods and their declaring classes. Browsing,
settings, theme and PDF journeys contribute to the broader Baseline Profile. Import drops
unstable external synthetic names and rules whose owners are absent from the release compilation.
The verifier uses the mapping and R8's rewritten profile to check the merged inputs, primary
DEX placement, retained app descriptors and both binary assets.
The package and test APK have different application IDs. Timing results from the test target
do not measure the signed APK's profile installation or compilation.

To test sideload behavior on a disposable emulator, launch the signed app, wait at least 15
seconds, then use `adb shell pm dump-profiles --dump-classes-and-methods com.expressive.files`.
Pull the reported text file before manual compilation or further navigation. Run
`py -3 scripts/check_github_profiles.py --built --installed PATH_TO_DUMP` to verify coverage.
Only after this check, test compilation with
`adb shell cmd package compile -f -m speed-profile com.expressive.files`.
Verify the dexopt status in `adb shell dumpsys package com.expressive.files`. This is a forced
test. Android schedules normal optimization independently. Use physical devices for timings.

[Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview) ·
[Startup Profiles](https://developer.android.com/topic/performance/startupprofiles/dex-layout-optimizations) ·
[Verification](https://developer.android.com/topic/performance/baselineprofiles/debug-baseline-profiles)

## References

[Macrobenchmark setup](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) ·
[Frame and startup metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics) ·
[Instrumentation arguments](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-instrumentation-args) ·
[JankStats](https://developer.android.com/topic/performance/jankstats)
