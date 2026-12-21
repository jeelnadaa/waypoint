package io.github.jeelnadaa.waypoint.core.routing

import android.content.Context
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import com.valhalla.valhalla.config.ValhallaConfigManager
import com.valhalla.valhalla.files.ValhallaFile

/** Valhalla running on the phone over one region's tile extract (a .tar). Reuse one instance: opening is slow. */
class OnDeviceRouter(context: Context, tilesTar: String, areaId: String) : RouteEngine {
    private val engine = Valhalla(
        context,
        ValhallaConfigFactory.usingTileExtract(tilesTar),
        ValhallaConfigManager(context, ValhallaFile(context, "valhalla-$areaId.json")),
    )

    /** Same JSON in and out as the Valhalla server's /route. */
    override fun routeJson(request: String): String = engine.routeRaw(request)

    /** Same JSON in and out as the Valhalla server's /trace_attributes (speed limits & turn lanes). */
    override fun traceAttributesJson(request: String): String = engine.traceAttributesRaw(request)

    override fun close() = engine.close()
}
