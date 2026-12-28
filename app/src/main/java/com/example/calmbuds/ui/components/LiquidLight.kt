package com.example.calmbuds.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Shared dynamic lighting state driving all liquid glass reflections and rims.
 * Combines a slow continuous orbital drift with real-time phone tilt (gravity/accelerometer).
 */
@Immutable
data class LiquidLightState(
    val angleDeg: Float = 320f,
    val tiltX: Float = 0f,
    val tiltY: Float = 0f,
    val breath: Float = 0.5f
)

val LocalLiquidLight = compositionLocalOf { LiquidLightState() }

@Composable
fun ProvideLiquidLight(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val transition = rememberInfiniteTransition(label = "liquid_light")

    val orbitDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "light_orbit"
    )

    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "light_breath"
    )

    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }

    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val listener = object : SensorEventListener {
            private val alpha = 0.12f
            override fun onSensorChanged(event: SensorEvent) {
                val rawX = (event.values[0] / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
                val rawY = (event.values[1] / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
                tiltX += (rawX - tiltX) * alpha
                tiltY += (rawY - tiltY) * alpha
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        if (sensorManager != null && sensor != null) {
            sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }

        onDispose {
            sensorManager?.unregisterListener(listener)
        }
    }

    val combinedAngle = ((orbitDeg + tiltX * 55f + tiltY * 35f) % 360f + 360f) % 360f
    val state = LiquidLightState(
        angleDeg = combinedAngle,
        tiltX = tiltX,
        tiltY = tiltY,
        breath = breath
    )

    CompositionLocalProvider(LocalLiquidLight provides state, content = content)
}
