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
import kotlin.math.sqrt

/** Collects one Android sensor stream while an eligible foreground consumer is subscribed. */
@Singleton
internal class DeviceMotion @Inject constructor(
    @ApplicationContext private val context: Context,
) : ShakeGestureSource, DiscoveryDeviceAccess {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensors = listOfNotNull(
        manager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION),
        manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
    )
    private val detector = ShakeDetector()
    private val listenerCount = MutableStateFlow(0)
    internal val registeredListeners = listenerCount.asStateFlow()
    private val access = MutableStateFlow(if (sensors.isEmpty()) DeviceAccess.UNAVAILABLE else DeviceAccess.AVAILABLE)
    override val locationAccess = flow { emit(readLocationAccess()) }.flowOn(Dispatchers.IO)
    override val shakeAccess = access.asStateFlow()

    override val events = callbackFlow {
        val hardware = manager
        if (hardware == null || sensors.isEmpty()) {
            shakeDebug { "no sensor subscription: SensorManager or acceleration sensor unavailable" }
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            private val gravity = GravityFilter()
            private var lastLog: Long? = null
            private var peak = 0f

            override fun onSensorChanged(event: SensorEvent) {
                val time = event.timestamp / NANOS_PER_MS
                val values = event.values
                val magnitude = if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) gravity.magnitude(values)
                    else accelerationMagnitude(values[0], values[1], values[2])
                val accepted = detector.sample(time, magnitude)
                peak = maxOf(peak, magnitude)
                val previous = lastLog
                if (accepted || previous == null || time - previous >= SAMPLE_LOG_INTERVAL_MS) {
                    lastLog = time
                    shakeDebug {
                        val impulses = if (accepted) detector.acceptedImpulseCount else detector.impulseCount
                        "sensor sample: linear=$magnitude peak=$peak m/s² impulses=$impulses " +
                            "decision=${detector.decision}"
                    }
                    peak = 0f
                }
                if (accepted) {
                    val queued = trySend(Unit).isSuccess
                    shakeDebug { "recognized gesture queued=$queued" }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val sensor = sensors.firstOrNull { candidate ->
            val registered = try {
                hardware.registerListener(listener, candidate, SensorManager.SENSOR_DELAY_GAME)
            } catch (_: RuntimeException) {
                false
            }
            shakeDebug { "register sensor=${candidate.stringType} listener=$registered" }
            registered
        }
        if (sensor == null) {
            access.value = DeviceAccess.UNAVAILABLE
            shakeDebug { "no sensor subscription: all registrations failed" }
            close()
            return@callbackFlow
        }
        access.value = DeviceAccess.AVAILABLE
        listenerCount.value = 1
        awaitClose {
            hardware.unregisterListener(listener)
            listenerCount.value = 0
            detector.resetSamples()
            shakeDebug { "unregistered sensor=${sensor.stringType}" }
        }
    }.shareIn(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), SharingStarted.WhileSubscribed())

    private fun readLocationAccess() = when {
        !context.hasLocationServices() -> DeviceAccess.UNAVAILABLE
        !context.hasForegroundLocation() -> DeviceAccess.PERMISSION_REQUIRED
        else -> DeviceAccess.AVAILABLE
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val SAMPLE_LOG_INTERVAL_MS = 1_000L
    }
}

/** Removes the estimated static gravity only on the raw accelerometer fallback. */
internal class GravityFilter {
    private val gravity = FloatArray(3)
    private var initialized = false

    fun magnitude(values: FloatArray): Float {
        for (axis in gravity.indices) {
            gravity[axis] = if (initialized) SMOOTHING * gravity[axis] + (1 - SMOOTHING) * values[axis] else values[axis]
        }
        initialized = true
        return accelerationMagnitude(values[0] - gravity[0], values[1] - gravity[1], values[2] - gravity[2])
    }

    private companion object {
        const val SMOOTHING = 0.8f
    }
}

private fun accelerationMagnitude(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)
