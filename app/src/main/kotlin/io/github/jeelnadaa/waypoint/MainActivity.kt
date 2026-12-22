package io.github.jeelnadaa.waypoint

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.WaypointRoot

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the splash only until the theme pack is loaded (a few ms), never for network.
        splash.setKeepOnScreenCondition { !viewModel.state.value.ready }
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent { WaypointRoot(viewModel) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> viewModel.handleGeoIntent(intent.dataString)
            Intent.ACTION_SEND -> viewModel.openShared(intent.getStringExtra(Intent.EXTRA_TEXT))
        }
    }
}
