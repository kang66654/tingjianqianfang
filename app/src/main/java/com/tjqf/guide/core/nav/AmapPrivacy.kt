package com.tjqf.guide.core.nav

import android.content.Context
import com.amap.api.maps.MapsInitializer
import com.amap.api.services.core.ServiceSettings

/** 高德 SDK 隐私合规初始化，必须在创建地图 / 检索对象之前调用一次 */
object AmapPrivacy {

    private var done = false

    fun ensure(context: Context) {
        if (done) return
        done = true
        runCatching {
            ServiceSettings.updatePrivacyShow(context, true, true)
            ServiceSettings.updatePrivacyAgree(context, true)
            MapsInitializer.updatePrivacyShow(context, true, true)
            MapsInitializer.updatePrivacyAgree(context, true)
        }
    }
}
