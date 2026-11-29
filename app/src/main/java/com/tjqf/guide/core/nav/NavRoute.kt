package com.tjqf.guide.core.nav

enum class NavArrow { Up, Left, Right, Flag }

data class NavPoint(val lat: Double, val lon: Double)

/** 高德 POI 检索到的候选目的地（同名去重，按距离从近到远） */
data class PoiCandidate(
    val name: String,
    val lat: Double,
    val lon: Double,
    val distanceMeters: Int,
    val address: String? = null
)

data class NavStep(
    val action: String,
    val remainMeters: Int,
    val voice: String,
    val arrow: NavArrow,
    /** 该路段的终点，用于实时定位判断是否走到下一段 */
    val endPoint: NavPoint? = null
)

data class NavRoute(
    val destination: String,
    val distanceMeters: Int,
    val minutes: Int,
    val steps: List<NavStep>,
    val avoidSteps: Boolean = true,
    val fromAmap: Boolean = false,
    /** 高德返回的完整步行路线折线 */
    val polyline: List<NavPoint> = emptyList(),
    val destPoint: NavPoint? = null
)
