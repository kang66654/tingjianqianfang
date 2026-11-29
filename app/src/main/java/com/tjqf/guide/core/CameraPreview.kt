package com.tjqf.guide.core

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.tjqf.guide.ui.theme.Blue
import com.tjqf.guide.ui.theme.InkDeep
import com.tjqf.guide.ui.theme.SurfaceWhite
import com.tjqf.guide.ui.theme.Text2
import java.util.concurrent.Executors

/**
 * 摄像头实时预览。无权限时展示与原型一致的浅色底 + 授权提示，
 * 避免出现黑屏造成的视觉割裂。
 */
@Composable
fun CameraPreview(
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier,
    lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    /** 传入则开启 ImageAnalysis，回调为（帧 Bitmap，需旋转角度）；回调方接管 Bitmap 所有权 */
    onFrame: ((Bitmap, Int) -> Unit)? = null,
    /** 相机就绪后回调 焦距(mm)/传感器宽(mm)，用于单目测距 */
    onCameraInfo: ((Float) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    val frameCallback by rememberUpdatedState(onFrame)
    val cameraInfoCallback by rememberUpdatedState(onCameraInfo)

    Box(modifier.fillMaxSize()) {
        if (hasPermission && lifecycleOwner != null) {
            val previewView = remember {
                PreviewView(context).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    // 画幅比例不一致时，未覆盖区域显示黑色而不是浅色背景
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            }

            DisposableEffect(lifecycleOwner, lensFacing, hasPermission) {
                var provider: ProcessCameraProvider? = null
                val analysisExecutor = Executors.newSingleThreadExecutor()
                val future = ProcessCameraProvider.getInstance(context)
                val listener = Runnable {
                    val p = runCatching { future.get() }.getOrNull() ?: return@Runnable
                    provider = p
                    val preview = Preview.Builder()
                        // 让相机用传感器原生分辨率（通常 16:9），由 FILL_CENTER 裁切覆盖整个屏幕
                        .build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                    val useCases = mutableListOf<androidx.camera.core.UseCase>(preview)
                    if (frameCallback != null) {
                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(
                                ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            Size(640, 480),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                        )
                                    )
                                    .build()
                            )
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analysis.setAnalyzer(analysisExecutor) { proxy ->
                            try {
                                val bitmap = proxy.toBitmap()
                                frameCallback?.invoke(bitmap, proxy.imageInfo.rotationDegrees)
                            } catch (e: Exception) {
                                android.util.Log.w("CameraPreview", "帧转换失败: ${e.message}")
                            } finally {
                                proxy.close()
                            }
                        }
                        useCases.add(analysis)
                    }
                    runCatching {
                        p.unbindAll()
                        val camera = p.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.Builder().requireLensFacing(lensFacing).build(),
                            *useCases.toTypedArray()
                        )
                        // 读出镜头焦距与传感器物理尺寸 → 像素焦距系数，供单目测距使用
                        runCatching {
                            val info = Camera2CameraInfo.from(camera.cameraInfo)
                            val focals: FloatArray? = info.getCameraCharacteristic(
                                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
                            )
                            val focal = focals?.firstOrNull()
                            val sensor: android.util.SizeF? = info.getCameraCharacteristic(
                                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE
                            )
                            if (focal != null && sensor != null && sensor.width > 0.1f) {
                                cameraInfoCallback?.invoke(focal / sensor.width)
                            } else {
                                android.util.Log.w("CameraPreview", "焦距信息为空 focal=$focal sensor=$sensor")
                            }
                        }.onFailure {
                            android.util.Log.w("CameraPreview", "读取焦距失败: ${it.message}")
                        }
                    }
                }
                future.addListener(listener, ContextCompat.getMainExecutor(context))

                onDispose {
                    runCatching { provider?.unbindAll() }
                    provider = null
                    analysisExecutor.shutdown()
                }
            }

            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFFEEF2F7), Color(0xFFE3E9F3)))
                    )
                    .clickable { if (!hasPermission) onRequestPermission() },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 40.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .background(SurfaceWhite.copy(alpha = 0.9f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = "摄像头未开启",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InkDeep
                        )
                    }
                    Text(
                        text = "点击授权，用镜头看前方",
                        fontSize = 11.sp,
                        color = Text2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        text = "辅助工具，识别可能漏报",
                        fontSize = 10.sp,
                        color = Blue,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}
