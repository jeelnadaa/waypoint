package io.github.jeelnadaa.waypoint.car

import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/** Entry point Android Auto binds to. The app provides the host through [CarHostProvider]. */
class WaypointCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR // debug builds: Desktop Head Unit and test hosts
        } else {
            // Release: only Google's signed Android Auto hosts.
            HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()
        }

    override fun onCreateSession(): Session = WaypointCarSession((application as CarHostProvider).carHost)
}
