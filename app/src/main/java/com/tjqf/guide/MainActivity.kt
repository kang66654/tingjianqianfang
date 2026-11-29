package com.tjqf.guide

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.tjqf.guide.core.nav.AmapPrivacy
import com.tjqf.guide.ui.AppRoot
import com.tjqf.guide.ui.theme.TingJianQianFangTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 高德 SDK 隐私合规，必须在创建地图前调用
        AmapPrivacy.ensure(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContent {
            TingJianQianFangTheme {
                AppRoot()
            }
        }
    }
}
