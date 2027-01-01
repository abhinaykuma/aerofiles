package com.expressive.files.macrobenchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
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

/** Run explicitly on a disposable benchmark device. Never target an installed user build. */
@RunWith(AndroidJUnit4::class)
class GitHubProfiles {
    @get:Rule val profile = BaselineProfileRule()
    private val app = "com.expressive.files.benchmark"
    private val phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val iterations = InstrumentationRegistry.getArguments()
        .getString("aeroProfileIterations", "5").toInt().also { require(it in 1..15) }

    private fun find(selector: BySelector): UiObject2 =
        checkNotNull(phone.wait(Until.findObject(selector.pkg(app)), 20_000)) {
            "Could not reach $selector in the benchmark installation"
        }

    private fun activate(selector: BySelector) {
        // Wait for the previous navigation animation, then resolve the current hit target.
        phone.waitForIdle()
        find(selector).click()
        phone.waitForIdle()
    }

    private fun tap(text: String) = activate(By.text(text))
    private fun icon(description: String) = activate(By.desc(description))

    private fun collect(
        prefix: String,
        startup: Boolean = false,
        journey: MacrobenchmarkScope.() -> Unit = {}
    ) = profile.collect(
        packageName = app,
        outputFilePrefix = prefix,
        includeInStartupProfile = startup,
        maxIterations = iterations,
        stableIterations = 3,
        filterPredicate = { rule ->
            val type = rule.dropWhile { it in "HSP" }
            type.startsWith("Lcom/expressive/files/") &&
                !type.startsWith("Lcom/expressive/files/perf/") &&
                !type.startsWith("Lcom/expressive/files/macrobenchmark/")
        }
    ) {
        pressHome()
        startActivityAndWait()
        find(By.text("Images"))
        phone.waitForIdle()
        journey()
        phone.waitForIdle()
    }

    @Test fun launch() = collect("AeroLaunch", startup = true)

    @Test fun browsing() = collect("AeroBrowse") {
        find(By.desc("Deep content search"))
        icon("Internal Storage")
        val up = By.desc("Navigate up").pkg(app)
        if (!phone.wait(Until.hasObject(up), 3_000) &&
            phone.hasObject(By.desc("Deep content search").pkg(app))) {
            // A refresh can replace the volume row between resolving the node and tapping it.
            tap("Internal Storage")
        }
        find(By.desc("Navigate up"))
        icon("Toggle dual-pane")
        find(By.desc("Choose folder"))
        icon("Toggle dual-pane")
        tap("Overview")
        for (category in listOf("Images", "Videos", "Audio")) {
            find(By.desc("Deep content search"))
            tap(category)
            find(By.textStartsWith("$category "))
            if (category == "Audio") {
                tap("Albums")
                find(By.text("Alpha"))
                tap("Songs")
            }
            tap("Overview")
        }
        find(By.desc("Deep content search"))
        val x = phone.displayWidth / 2
        val top = phone.displayHeight / 4
        val bottom = phone.displayHeight * 4 / 5
        check(phone.swipe(x, bottom, x, top, 45))
        phone.waitForIdle()
        if (!phone.hasObject(By.text("Recent Files").pkg(app))) {
            check(phone.swipe(x, bottom, x, top, 45))
        }
        find(By.text("Recent Files"))
        repeat(3) { check(phone.swipe(x, top, x, bottom, 40)) }
        find(By.desc("Deep content search"))
        tap("Tools")
        find(By.text("Save tool outputs to"))
    }

    @Test fun settingsAndPdf() = collect("AeroDetails") {
        icon("Settings")
        find(By.text("Theme"))
        tap("Dark")
        phone.waitForIdle()
        tap("System")
        phone.waitForIdle()
        icon("Back")
        tap("PDFs")
        tap("AeroProfile.pdf")
        find(By.desc("PDF Page 1"))
        icon("Close viewer")
        tap("Overview")
        find(By.desc("Deep content search"))
    }
}
