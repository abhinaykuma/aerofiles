package com.expressive.files.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET = "com.expressive.files.benchmark"
private const val TIMEOUT = 15_000L

@RunWith(AndroidJUnit4::class)
class FileJourneys {
    @get:Rule val benchmark = MacrobenchmarkRule()
    private val phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val iterations = InstrumentationRegistry.getArguments()
        .getString("aeroIterations", "5").toInt().also { require(it in 1..50) }

    private fun find(selector: BySelector): UiObject2 =
        checkNotNull(phone.wait(Until.findObject(selector.pkg(TARGET)), TIMEOUT)) {
            "Missing $selector. Check storage access, default Overview layout and screen lock."
        }

    private fun launch(mode: StartupMode) = benchmark.measureRepeated(
        packageName = TARGET,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.None(),
        startupMode = mode,
        iterations = iterations,
        setupBlock = { pressHome() }
    ) {
        startActivityAndWait()
        find(By.text("Categories"))
        find(By.text("Images"))
        phone.waitForIdle()
    }

    @Test fun coldStartup() = launch(StartupMode.COLD)
    @Test fun warmStartup() = launch(StartupMode.WARM)

    // Each journey starts in a fresh process. Only the interaction is timed.
    private fun interaction(
        ready: MacrobenchmarkScope.() -> Unit = {},
        action: MacrobenchmarkScope.() -> Unit
    ) = benchmark.measureRepeated(
        packageName = TARGET,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.None(),
        iterations = iterations,
        setupBlock = {
            pressHome()
            killProcess()
            startActivityAndWait()
            ready()
        },
        measureBlock = action
    )

    @Test fun firstTabSwitch() = interaction(
        ready = { find(By.text("Tools")) }
    ) {
        find(By.text("Tools")).click()
        find(By.text("Save tool outputs to"))
        find(By.text("Overview")).click()
        find(By.desc("Deep content search"))
        phone.waitForIdle()
    }

    @Test fun imagesReveal() = interaction(
        ready = { find(By.text("Images")) }
    ) {
        find(By.text("Images")).click()
        find(By.desc("Navigate up"))
        find(By.textStartsWith("Images "))
        phone.waitForIdle()
    }

    @Test fun overviewScroll() = interaction(
        ready = { find(By.text("Categories")) }
    ) {
        val x = phone.displayWidth / 2
        val high = phone.displayHeight / 4
        val low = phone.displayHeight * 4 / 5
        fun scrollUntil(from: Int, to: Int, goal: BySelector) {
            val selector = goal.pkg(TARGET)
            repeat(8) {
                check(phone.swipe(x, from, x, to, 45))
                phone.waitForIdle()
                if (phone.hasObject(selector)) return
            }
            error("Scroll did not reach $selector")
        }
        scrollUntil(low, high, By.text("Recent Files"))
        scrollUntil(high, low, By.desc("Deep content search"))
        phone.waitForIdle()
    }
}
