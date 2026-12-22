package io.github.jeelnadaa.waypoint

import android.app.PictureInPictureParams
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.WaypointRoot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the splash only until the theme pack is loaded (a few ms), never for network.
        splash.setKeepOnScreenCondition { !viewModel.state.value.ready }
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        addOnPictureInPictureModeChangedListener { viewModel.setFloating(it.isInPictureInPictureMode) }
        lifecycleScope.launch { viewModel.state.map(::driving).distinctUntilChanged().collect(::floatOnLeave) }
        setContent { WaypointRoot(viewModel) }
    }

    private fun driving(s: AppUiState) = s.settings?.floatingTrip != false && s.nav != null && s.nav.guidance?.arrived != true

    /** Android 12 and later make the small window by themselves when the driver leaves the app. */
    private fun floatOnLeave(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { setPictureInPictureParams(floatingWindow().setAutoEnterEnabled(on).build()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && driving(viewModel.state.value)) runCatching { enterPictureInPictureMode(floatingWindow().build()) }
    }

    private fun floatingWindow() = PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4))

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
