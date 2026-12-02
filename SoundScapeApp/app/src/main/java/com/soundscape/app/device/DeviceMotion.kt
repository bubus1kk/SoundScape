package com.soundscape.app.device

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.ShakeGestureSource
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn

/** Collects one Android sensor stream while an eligible foreground consumer is subscribed. */
@Singleton
internal class DeviceMotion @Inject constructor(
    @ApplicationContext private val context: Context,
) : ShakeGestureSource, DiscoveryDeviceAccess {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val detector = ShakeDetector()
    private val listenerCount = MutableStateFlow(0)
    internal val registeredListeners = listenerCount.asStateFlow()
    private val access = MutableStateFlow(if (sensor == null) DeviceAccess.UNAVAILABLE else DeviceAccess.AVAILABLE)
    override val locationAccess = flow { emit(readLocationAccess()) }.flowOn(Dispatchers.IO)
    override val shakeAccess = access.asStateFlow()

    override val events = callbackFlow {
        val hardware = manager ?: return@callbackFlow close().let { Unit }
        val accelerometer = sensor ?: return@callbackFlow close().let { Unit }
        val listener = object : SensorEventListener {
            private val gravity = FloatArray(AXES)
            private var initialized = false

            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values
                if (accelerometer.type == Sensor.TYPE_ACCELEROMETER) {
                    for (axis in gravity.indices) {
                        gravity[axis] = if (initialized) SMOOTHING * gravity[axis] +
                            (1 - SMOOTHING) * values[axis] else values[axis]
                    }
                    initialized = true
                }
                if (detector.sample(
                        event.timestamp / NANOS_PER_MS,
                        values[0] - gravity[0], values[1] - gravity[1], values[2] - gravity[2],
                    )
                ) trySend(Unit)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (!hardware.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)) {
            access.value = DeviceAccess.UNAVAILABLE
            close()
            return@callbackFlow
        }
        listenerCount.value = 1
        awaitClose {
            hardware.unregisterListener(listener)
            listenerCount.value = 0
            detector.resetSamples()
        }
    }.shareIn(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), SharingStarted.WhileSubscribed())

    private fun readLocationAccess() = when {
        !context.hasLocationServices() -> DeviceAccess.UNAVAILABLE
        !context.hasForegroundLocation() -> DeviceAccess.PERMISSION_REQUIRED
        else -> DeviceAccess.AVAILABLE
    }

    private companion object {
        const val AXES = 3
        const val SMOOTHING = 0.8f
        const val NANOS_PER_MS = 1_000_000L
    }
}
