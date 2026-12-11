package com.abyss.tools.feature.interactive

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.abyss.tools.core.common.background.BackgroundErrorCode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abyss.tools.core.common.background.InteractionMath
import com.abyss.tools.feature.background.SafBackgroundAssetGateway

/**
 * N-BG-005 §5 · 轻量互动源（四类事件；AUDIO 明确不做，FR-008）。
 *
 *  - TOUCH：触点拖动视差（根 Box pointerInput 空闲手势，见 [TouchParallax]）；
 *  - GYRO：陀螺仪视差（SensorManager，**用户显式开关**，默认关；
 *    [close] 幂等注销监听 —— 传感器常驻监听耗电，不可见即停）；
 *  - TIME_OF_DAY：系统时钟（纯 JVM 数学，PlaylistMath 承担）；
 *  - POWER_STATE：省电 / 低电量降频（PowerManager 快照经 BackgroundEnv）。
 *
 * 互动事件**只作用于可见播放面**（FR-011）：偏移经归一化 [InteractionMath]
 * 输出，渲染侧乘进 graphicsLayer —— 不得触发 `LayerBackdrop` 重录
 * （RenderThread 崩溃史红线）。
 */
class GyroInteractionSource(context: Context) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    /** 是否处于监听态（close 幂等：重复关闭无副作用）。 */
    var active: Boolean = false
        private set

    /** 归一化倾斜（[-1, 1]，渲染侧乘视差系数；Compose state 驱动重组）。 */
    var tiltX: Float by mutableStateOf(0f)
        private set

    var tiltY: Float by mutableStateOf(0f)
        private set

    /** 开启监听（传感器不可用 → 分类回执，其余互动照常）。 */
    fun start(): Result<Unit> {
        if (active) return Result.success(Unit)
        val sm = sensorManager ?: return Result.failure(
            IllegalStateException(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_INTERACTION_DENIED),
            ),
        )
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return Result.failure(
                IllegalStateException(
                    SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_INTERACTION_DENIED),
                ),
            )
        return runCatching {
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
            active = true
        }
    }

    /** 幂等注销（N-BG-005 FR-007：不可见 / 关闭即释放传感器）。 */
    fun close() {
        if (!active) return
        sensorManager?.unregisterListener(this)
        active = false
        tiltX = 0f
        tiltY = 0f
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val values = event?.values ?: return
        if (event.sensor?.type != Sensor.TYPE_ACCELEROMETER || values.size < 2) return
        // 重力方向 → 归一化倾斜（±π/4 内线性映射，超界夹取）。
        tiltX = InteractionMath.normalizeTilt(values[0] / 4f * (Math.PI.toFloat() / 2f))
        tiltY = InteractionMath.normalizeTilt(-values[1] / 4f * (Math.PI.toFloat() / 2f))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
