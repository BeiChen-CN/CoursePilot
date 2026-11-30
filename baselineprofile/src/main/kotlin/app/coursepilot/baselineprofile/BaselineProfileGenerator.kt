package app.coursepilot.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the startup and primary-navigation baseline profile used by
 * `:app`. The test intentionally performs no network or account operation.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startupAndNavigation() = rule.collect(
        packageName = "app.coursepilot.android",
        maxIterations = 5,
    ) {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.text("首页")), 5_000)
        device.findObject(By.text("我的"))?.click()
        device.waitForIdle()
        device.pressBack()
        device.waitForIdle()
    }
}
