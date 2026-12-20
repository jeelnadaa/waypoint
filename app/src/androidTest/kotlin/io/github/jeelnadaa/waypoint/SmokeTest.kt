package io.github.jeelnadaa.waypoint

import android.Manifest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on the CI emulator (Pixel 8 profile): the real app, real map engine, real theme packs. */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test fun firstRunPickWorldThenSeeThemedMap() {
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Choose your world")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Frontier").performClick()
        compose.onNodeWithText("ENTER WORLD").performClick()
        // Home: the themed search hint and saved-places word are on screen, and the map is up.
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Scout the land")).fetchSemanticsNodes().isNotEmpty() }
        check(compose.onAllNodes(hasText("Hideouts")).fetchSemanticsNodes().isNotEmpty()) { "themed saved-places word missing" }
    }
}
