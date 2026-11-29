package com.tjqf.guide.core.nav

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.core.PoiItem
import com.amap.api.services.core.ServiceSettings
import com.amap.api.services.geocoder.GeocodeResult
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeQuery
import com.amap.api.services.geocoder.RegeocodeResult
import com.amap.api.services.poisearch.PoiResult
import com.amap.api.services.poisearch.PoiSearch
import com.amap.api.services.route.BusRouteResult
import com.amap.api.services.route.DriveRouteResult
import com.amap.api.services.route.RideRouteResult
import com.amap.api.services.route.RouteSearch
import com.amap.api.services.route.WalkPath
import com.amap.api.services.route.WalkRouteResult
import com.tjqf.guide.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 高德 Android SDK（搜索包）接入：目的地 POI 候选检索 + 步行路线规划。
 * - Key 由 local.properties 的 AMAP_KEY 注入 AndroidManifest
 * - 定位使用系统 LocationManager，避免与高德搜索 SDK 的类冲突
 * - 未配置 Key / 无定位权限 / 任一步失败 → 返回空，由界面提示重试（不造假数据）
 */
class AmapNavigator(context: Context) {

    private val appContext = context.applicationContext

    val configured: Boolean
        get() = BuildConfig.AMAP_KEY.isNotBlank()

    /** 按关键字检索候选目的地：同名去重、按距离排序，最多 6 个 */
    suspend fun findCandidates(destination: String): List<PoiCandidate> {
        if (!configured) {
            Log.w("AmapNavigator", "未配置 AMAP_KEY，无法搜索")
            return emptyList()
        }
        initPrivacy()
        Log.d("AmapNavigator", "搜索候选: $destination")

        return withTimeoutOrNull(15_000) {
            runCatching {
                val start = startPoint() ?: run {
                    Log.w("AmapNavigator", "获取定位失败（室内 GPS 无信号或无权限）")
                    return@runCatching emptyList()
                }
                val city = regeocodeCity(start)
                Log.d("AmapNavigator", "当前城市: $city")

                searchPoiList(destination, city)
                    .mapNotNull { item ->
                        val point = item.latLonPoint ?: return@mapNotNull null
                        PoiCandidate(
                            name = item.title?.takeIf { it.isNotBlank() } ?: destination,
                            lat = point.latitude,
                            lon = point.longitude,
                            distanceMeters = distanceMeters(
                                start.latitude,
                                start.longitude,
                                point.latitude,
                                point.longitude
                            ).roundToInt(),
                            address = item.snippet?.takeIf { it.isNotBlank() }
                        )
                    }
                    .groupBy { it.name }
                    .map { (_, group) -> group.minBy { it.distanceMeters } }
                    .sortedBy { it.distanceMeters }
                    .take(50)
            }.getOrDefault(emptyList())
        } ?: emptyList()
    }

    /** 用户选定候选目的地后，规划步行路线 */
    suspend fun planWalkTo(candidate: PoiCandidate): NavRoute? {
        if (!configured) {
            Log.w("AmapNavigator", "未配置 AMAP_KEY，无法规划")
            return null
        }
        initPrivacy()
        Log.d("AmapNavigator", "规划到: ${candidate.name} (${candidate.lat},${candidate.lon})")

        return withTimeoutOrNull(15_000) {
            runCatching {
                val start = startPoint() ?: return@runCatching null
                val walk = searchWalkRoute(start, LatLonPoint(candidate.lat, candidate.lon))
                    ?: return@runCatching null
                val path = walk.paths.firstOrNull() ?: return@runCatching null
                buildRoute(candidate.name, path)
            }.getOrNull()
        }.also { if (it == null) Log.w("AmapNavigator", "路线规划失败或超时") }
    }

    private suspend fun startPoint(): LatLonPoint? {
        val current = locate() ?: return null
        // 系统定位是 WGS-84，高德 SDK 需要 GCJ-02
        val gcj = Geo.wgs2gcj(current.first, current.second)
        Log.d("AmapNavigator", "当前定位(GCJ): ${gcj.first},${gcj.second}")
        return LatLonPoint(gcj.first, gcj.second)
    }

    private fun buildRoute(destName: String, path: WalkPath): NavRoute {
        val total = path.distance.toFloat()
        val rawSteps = path.steps.orEmpty()
        var covered = 0f
        val steps = rawSteps.map { ws ->
            val remain = (total - covered).roundToInt().coerceAtLeast(0)
            covered += ws.distance
            val act = ws.action.orEmpty()
            NavStep(
                action = ws.instruction?.takeIf { it.isNotBlank() } ?: act.ifBlank { "直行" },
                remainMeters = remain,
                voice = ws.instruction?.takeIf { it.isNotBlank() } ?: "继续直行",
                arrow = when {
                    act.contains("左") -> NavArrow.Left
                    act.contains("右") -> NavArrow.Right
                    act.contains("到达") || act.contains("终点") -> NavArrow.Flag
                    else -> NavArrow.Up
                },
                endPoint = ws.polyline.orEmpty().lastOrNull()
                    ?.let { NavPoint(it.latitude, it.longitude) }
            )
        }.ifEmpty {
            listOf(
                NavStep(
                    action = "朝目的地步行",
                    remainMeters = total.roundToInt(),
                    voice = "朝目的地步行",
                    arrow = NavArrow.Up
                )
            )
        }

        val polyline = rawSteps.flatMap { it.polyline.orEmpty() }
            .map { NavPoint(it.latitude, it.longitude) }

        Log.d(
            "AmapNavigator",
            "规划成功: $destName ${path.distance.toInt()}m ${steps.size}段 折线${polyline.size}点"
        )

        return NavRoute(
            destination = destName,
            distanceMeters = path.distance.toFloat().roundToInt().coerceAtLeast(1),
            minutes = (path.duration.toFloat() / 60f).roundToInt().coerceAtLeast(1),
            steps = steps,
            polyline = polyline,
            destPoint = polyline.lastOrNull(),
            fromAmap = true
        )
    }

    private fun initPrivacy() {
        AmapPrivacy.ensure(appContext)
    }

    private suspend fun locate(): Pair<Double, Double>? =
        suspendCancellableCoroutine { cont ->
            val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (manager == null) {
                cont.resume(null)
                return@suspendCancellableCoroutine
            }
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                cont.resume(null)
                return@suspendCancellableCoroutine
            }

            val last = runCatching {
                listOfNotNull(
                    manager.getLastKnownLocation(LocationManager.GPS_PROVIDER),
                    manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
                    manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
                ).maxByOrNull { it.time }
            }.getOrNull()

            if (last != null && System.currentTimeMillis() - last.time < 30 * 60_000L) {
                Log.d("AmapNavigator", "使用最近一次定位（${(System.currentTimeMillis() - last.time) / 1000}s 前）")
                cont.resume(last.latitude to last.longitude)
                return@suspendCancellableCoroutine
            }

            val done = AtomicBoolean(false)

            fun finish(location: Location?) {
                if (!done.compareAndSet(false, true)) return
                if (!cont.isCompleted) {
                    cont.resume(location?.let { it.latitude to it.longitude })
                }
            }

            // 5 秒内拿不到新定位，就退回上一次已知位置，避免室内长时间无响应
            val handler = Handler(Looper.getMainLooper())
            handler.postDelayed({ finish(last) }, 5000L)

            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    runCatching { manager.removeUpdates(this) }
                    finish(location)
                }

                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }

            val provider = if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                LocationManager.GPS_PROVIDER
            } else {
                LocationManager.NETWORK_PROVIDER
            }

            runCatching {
                manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
            }

            cont.invokeOnCancellation {
                runCatching { manager.removeUpdates(listener) }
            }
        }

    private suspend fun regeocodeCity(point: LatLonPoint): String? =
        suspendCancellableCoroutine { cont ->
            val search = GeocodeSearch(appContext)
            search.setOnGeocodeSearchListener(object : GeocodeSearch.OnGeocodeSearchListener {
                override fun onRegeocodeSearched(result: RegeocodeResult?, code: Int) {
                    if (cont.isCompleted) return
                    val address = if (code == 1000) result?.regeocodeAddress else null
                    cont.resume(
                        address?.city?.takeIf { it.isNotBlank() } ?: address?.province
                    )
                }

                override fun onGeocodeSearched(result: GeocodeResult?, code: Int) {
                    if (!cont.isCompleted) cont.resume(null)
                }
            })
            runCatching {
                search.getFromLocationAsyn(RegeocodeQuery(point, 200f, GeocodeSearch.AMAP))
            }.onFailure { if (!cont.isCompleted) cont.resume(null) }
        }

    private suspend fun searchPoiList(keyword: String, city: String?): List<PoiItem> =
        suspendCancellableCoroutine { cont ->
            val query = PoiSearch.Query(keyword, "", city.orEmpty())
            query.pageSize = 50
            query.pageNum = 1
            query.setCityLimit(!city.isNullOrBlank())
            val search = PoiSearch(appContext, query)
            search.setOnPoiSearchListener(object : PoiSearch.OnPoiSearchListener {
                override fun onPoiSearched(result: PoiResult?, code: Int) {
                    if (code != 1000) {
                        Log.w("AmapNavigator", "POI 检索失败 code=$code（检查 Key 包名/SHA1 绑定）")
                    }
                    cont.resume(if (code == 1000) result?.pois.orEmpty() else emptyList())
                }

                override fun onPoiItemSearched(item: PoiItem?, code: Int) {
                    cont.resume(listOfNotNull(item))
                }
            })
            runCatching { search.searchPOIAsyn() }
        }

    private suspend fun searchWalkRoute(from: LatLonPoint, to: LatLonPoint): WalkRouteResult? =
        suspendCancellableCoroutine { cont ->
            val search = RouteSearch(appContext)
            search.setRouteSearchListener(object : RouteSearch.OnRouteSearchListener {
                override fun onBusRouteSearched(result: BusRouteResult?, errorCode: Int) {}
                override fun onDriveRouteSearched(result: DriveRouteResult?, errorCode: Int) {}
                override fun onRideRouteSearched(result: RideRouteResult?, errorCode: Int) {}
                override fun onWalkRouteSearched(result: WalkRouteResult?, errorCode: Int) {
                    if (errorCode != 1000) {
                        Log.w("AmapNavigator", "步行路线失败 code=$errorCode")
                    }
                    cont.resume(if (errorCode == 1000) result else null)
                }
            })
            val query = RouteSearch.WalkRouteQuery(
                RouteSearch.FromAndTo(from, to),
                RouteSearch.WALK_DEFAULT
            )
            runCatching { search.calculateWalkRouteAsyn(query) }
        }

    private fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }
}
