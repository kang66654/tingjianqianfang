package com.tjqf.guide.core.nav

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 实景导航中的一次定位结果 */
data class NavProgress(
    val stepIndex: Int,
    val remainMeters: Int,
    val toTurnMeters: Int,
    val instruction: String,
    val offRoute: Boolean,
    val arrived: Boolean
)

/**
 * 真实步行导航：监听系统定位，把位置投影到高德返回的步行折线上，
 * 计算「剩余总里程 / 距离下一个转弯多少米 / 是否偏离路线 / 是否到达」。
 */
class NavTracker(context: Context) {

    private val appContext = context.applicationContext
    private var manager: LocationManager? = null
    private var listener: LocationListener? = null

    private var route: NavRoute = NavRoute(
        destination = "",
        distanceMeters = 0,
        minutes = 0,
        steps = emptyList()
    )
    private var cum = DoubleArray(0)
    private var total = 0.0
    private var boundaries: List<Double> = emptyList()
    private var onProgress: ((NavProgress) -> Unit)? = null

    val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun start(route: NavRoute, onProgress: (NavProgress) -> Unit) {
        stop()
        this.route = route
        this.onProgress = onProgress

        val points = route.polyline
        if (points.size < 2) {
            Log.w(TAG, "路线折线不足，无法实时导航")
            return
        }
        cum = DoubleArray(points.size)
        for (i in 1 until points.size) {
            cum[i] = cum[i - 1] + distance(
                points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon
            )
        }
        total = cum.last()

        // 每段终点在折线上的累计距离，作为转弯点
        boundaries = route.steps.mapNotNull { step ->
            val end = step.endPoint ?: return@mapNotNull null
            points.indexOfFirst {
                abs(it.lat - end.lat) < 1e-6 && abs(it.lon - end.lon) < 1e-6
            }.takeIf { it >= 0 }?.let { cum[it] }
        }.sorted()

        if (!hasPermission) {
            Log.w(TAG, "缺少定位权限，实时导航不可用")
            return
        }

        val mgr = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (mgr == null) {
            Log.w(TAG, "设备无定位服务")
            return
        }
        manager = mgr

        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) = emit(location)
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        listener = l

        runCatching {
            if (mgr.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                mgr.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, l, Looper.getMainLooper())
            }
            if (mgr.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                mgr.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 1f, l, Looper.getMainLooper())
            }
        }.onFailure { Log.w(TAG, "注册定位失败: ${it.message}") }
    }

    private fun emit(location: Location) {
        val points = route.polyline
        if (points.size < 2) return

        // 系统定位是 WGS-84，路线折线是 GCJ-02，先转换再投影
        val gcj = Geo.wgs2gcj(location.latitude, location.longitude)
        val lat = gcj.first
        val lon = gcj.second

        var bestSeg = 0
        var bestT = 0.0
        var bestDist = Double.MAX_VALUE

        for (i in 0 until points.size - 1) {
            val (t, d) = project(
                lat, lon,
                points[i].lat, points[i].lon,
                points[i + 1].lat, points[i + 1].lon
            )
            if (d < bestDist) {
                bestDist = d
                bestSeg = i
                bestT = t
            }
        }

        val segLen = cum[bestSeg + 1] - cum[bestSeg]
        val progress = cum[bestSeg] + segLen * bestT
        val remain = (total - progress).coerceAtLeast(0.0)

        val stepIndex = boundaries.indexOfFirst { progress < it - 0.5 }
            .let { if (it < 0) route.steps.lastIndex else it }
            .coerceIn(0, route.steps.lastIndex)

        val turnBoundary = boundaries.getOrNull(stepIndex) ?: total
        val toTurn = (turnBoundary - progress).coerceAtLeast(0.0)

        val destDistance = route.destPoint?.let {
            Geo.distanceMeters(lat, lon, it.lat, it.lon)
        } ?: remain

        val arrived = destDistance <= 12.0
        val offRoute = bestDist > 35.0

        onProgress?.invoke(
            NavProgress(
                stepIndex = stepIndex,
                remainMeters = remain.roundToInt(),
                toTurnMeters = toTurn.roundToInt(),
                instruction = route.steps[stepIndex].action,
                offRoute = offRoute,
                arrived = arrived
            )
        )
    }

    /** 返回 (线段上的投影比例 t, 点到线段距离米) */
    private fun project(
        lat: Double, lon: Double,
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ): Pair<Double, Double> {
        val kx = 111320.0 * cos(Math.toRadians(lat))
        val ky = 110540.0
        val px = (lon - lon1) * kx
        val py = (lat - lat1) * ky
        val ax = (lon2 - lon1) * kx
        val ay = (lat2 - lat1) * ky
        val len2 = ax * ax + ay * ay
        if (len2 < 1e-6) return 0.0 to sqrt(px * px + py * py)
        val t = ((px * ax + py * ay) / len2).coerceIn(0.0, 1.0)
        val dx = px - ax * t
        val dy = py - ay * t
        return t to sqrt(dx * dx + dy * dy)
    }

    fun stop() {
        val mgr = manager
        val l = listener
        if (mgr != null && l != null) {
            runCatching { mgr.removeUpdates(l) }
        }
        manager = null
        listener = null
        onProgress = null
    }

    private fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }

    private companion object {
        const val TAG = "NavTracker"
    }
}
