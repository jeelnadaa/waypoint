package io.github.jeelnadaa.waypoint.profile

import android.Manifest
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Start, map, search: what everybody does every day. Works without internet, so a slow service cannot spoil it. */
@RunWith(AndroidJUnit4::class)
class AppProfile {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test fun startMapAndSearch() = rule.collect(packageName = "io.github.jeelnadaa.waypoint", includeInStartupProfile = true) {
        device.executeShellCommand("pm grant $packageName ${Manifest.permission.ACCESS_FINE_LOCATION}")
        device.executeShellCommand("pm grant $packageName ${Manifest.permission.ACCESS_COARSE_LOCATION}")
        device.executeShellCommand("pm grant $packageName ${Manifest.permission.POST_NOTIFICATIONS}")
        pressHome()
        startActivityAndWait()
        chooseWorldTheFirstTime()
        check(device.wait(Until.hasObject(By.desc("Map")), 30_000)) { "no map" }
        device.waitForIdle()
        // Look around.
        repeat(3) { device.swipe(device.displayWidth / 2, device.displayHeight / 2, device.displayWidth / 4, device.displayHeight / 3, 20) }
        device.findObject(By.text("Scout the land"))?.let {
            it.click()
            device.wait(Until.findObject(By.focused(true)), 5_000)?.text = "fuel station"
            device.waitForIdle()
            Thread.sleep(3_000)
            device.pressBack()
        }
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.chooseWorldTheFirstTime() {
        device.wait(Until.findObject(By.text("Frontier")), 5_000)?.click() ?: return
        device.wait(Until.findObject(By.text("ENTER WORLD")), 5_000)?.click()
    }
}
