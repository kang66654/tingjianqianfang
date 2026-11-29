package com.tjqf.guide.ui.components

import android.content.Context
import android.graphics.Color
import android.location.LocationManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.MyLocationStyle
import com.amap.api.maps.model.PolylineOptions
import com.tjqf.guide.core.nav.AmapPrivacy
import com.tjqf.guide.core.nav.Geo
import com.tjqf.guide.core.nav.NavRoute
import com.tjqf.guide.core.nav.PoiCandidate

/**
 * 高德真实地图 + 步行路线可视化。
 * 有候选目的地时，把所有候选项标在地图上；已规划路线时高亮整条折线并缩放到全程。
 */
@Composable
fun AmapMapView(
    route: NavRoute,
    candidates: List<PoiCandidate> = emptyList(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        AmapPrivacy.ensure(context)
        TextureMapView(context).apply { onCreate(null) }
    }

    // 未选择目的地时，把地图中心放在当前位置
    val center = remember {
        runCatching {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            listOfNotNull(
                lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER),
                lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
                lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            ).maxByOrNull { it.time }?.let {
                Geo.wgs2gcj(it.latitude, it.longitude)
            }
        }.getOrNull()
    }

    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause() }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        onRelease = { view ->
            // TextureMapView 用 GL 渲染，离开页面只暂停，销毁会导致高德 GL 线程 SIGABRT
            runCatching { view.onPause() }
        }
    )

    val points = route.polyline
    val key = Triple(points.size, route.destination, candidates)

    DisposableEffect(key) {
        val map: AMap = mapView.map
        map.mapType = AMap.MAP_TYPE_NORMAL
        map.uiSettings.apply {
            isZoomControlsEnabled = false
            isScaleControlsEnabled = true
            isCompassEnabled = true
            isMyLocationButtonEnabled = false
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = false
        }
        map.isMyLocationEnabled = true
        // 去掉定位图层默认的紫色精度圈，只保留定位点
        map.myLocationStyle = MyLocationStyle()
            .myLocationType(MyLocationStyle.LOCATION_TYPE_LOCATION_ROTATE_NO_CENTER)
            .strokeColor(Color.TRANSPARENT)
            .radiusFillColor(Color.TRANSPARENT)
            .strokeWidth(0f)
        map.clear()

        var boundsUpdate: com.amap.api.maps.CameraUpdate? = null
        if (candidates.isNotEmpty()) {
            // 多个相似目的地：全部标点，并缩放到能同时看到所有候选
            val builder = LatLngBounds.Builder()
            candidates.forEachIndexed { index, candidate ->
                val position = LatLng(candidate.lat, candidate.lon)
                builder.include(position)
                map.addMarker(
                    MarkerOptions()
                        .position(position)
                        .title("${index + 1}. ${candidate.name}")
                        .snippet("距你 ${candidate.distanceMeters} 米")
                )
            }
            center?.let { builder.include(LatLng(it.first, it.second)) }
            val pointCount = candidates.size + if (center != null) 1 else 0
            boundsUpdate = if (pointCount >= 2) {
                CameraUpdateFactory.newLatLngBounds(builder.build(), 120)
            } else {
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(candidates.first().lat, candidates.first().lon),
                    16f
                )
            }
            map.moveCamera(boundsUpdate)
        } else if (points.size >= 2) {
            val latLngs = points.map { LatLng(it.lat, it.lon) }

            map.addPolyline(
                PolylineOptions()
                    .addAll(latLngs)
                    .width(18f)
                    .color(Color.parseColor("#2F6BFF"))
                    .setDottedLine(false)
            )

            val start = latLngs.first()
            val end = latLngs.last()
            map.addMarker(
                MarkerOptions().position(start).title("起点")
            )
            map.addMarker(
                MarkerOptions().position(end).title(route.destination)
            )

            val bounds = LatLngBounds.Builder()
                .include(start)
                .include(end)
                .build()
            boundsUpdate = CameraUpdateFactory.newLatLngBounds(bounds, 120)
            map.moveCamera(boundsUpdate)
        } else if (route.destPoint != null) {
            val update = CameraUpdateFactory.newLatLngZoom(
                LatLng(route.destPoint.lat, route.destPoint.lon),
                16f
            )
            boundsUpdate = update
            map.moveCamera(update)
        } else if (center != null) {
            val update = CameraUpdateFactory.newLatLngZoom(
                LatLng(center.first, center.second),
                17f
            )
            boundsUpdate = update
            map.moveCamera(update)
        }

        // 地图瓦片加载完成后再套一次视野，避免首次 moveCamera 时机太早导致没框住整条路线
        val finalUpdate = boundsUpdate
        map.setOnMapLoadedListener(object : AMap.OnMapLoadedListener {
            override fun onMapLoaded() {
                finalUpdate?.let { map.moveCamera(it) }
            }
        })

        onDispose {}
    }
}
