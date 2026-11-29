import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun localValue(key: String, default: String = "")   : String =
    localProps.getProperty(key) ?: default

android {
    namespace = "com.tjqf.guide"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.tjqf.guide"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        // 只打包真机使用的 ABI，避免 APK 被 x86/armeabi 原生库撑大
        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 高德 Android SDK Key：填入 local.properties 的 AMAP_KEY 即可生效
        manifestPlaceholders["AMAP_KEY"] = localValue("AMAP_KEY")

        buildConfigField("String", "AMAP_KEY", "\"${localValue("AMAP_KEY")}\"")
        // 云端全模态实时语音：Qwen3.8-Omni-Flash-Realtime（业务空间专属域名）
        buildConfigField("String", "OMNI_WORKSPACE", "\"${localValue("OMNI_WORKSPACE")}\"")
        buildConfigField("String", "OMNI_API_KEY", "\"${localValue("OMNI_API_KEY")}\"")
        buildConfigField("String", "OMNI_MODEL", "\"${localValue("OMNI_MODEL", "qwen3.8-omni-flash-realtime")}\"")
        buildConfigField("String", "OMNI_REGION", "\"${localValue("OMNI_REGION", "cn-beijing")}\"")
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    androidResources {
        // ONNX 模型不压缩，避免加载时解压开销
        noCompress += "onnx"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.amap.search)
    implementation(libs.amap.map)
    implementation(libs.onnxruntime.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
