package com.ghostaku.pocketgolf

import android.content.Context
import android.hardware.*
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import golf.*
import kotlin.math.abs

class SensorAdapter(context: Context) {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensors = listOf(Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_GYROSCOPE)
        .mapNotNull(manager::getDefaultSensor)
    val available get() = sensors.size == 3
    private val main = Handler(Looper.getMainLooper())
    private var listener: SensorEventListener? = null
    private var thread: HandlerThread? = null

    fun start(detector: SwingDetector, emit: (Meter) -> Unit) {
        stop()
        fun unavailable() = emit(Meter(Phase.REJECTED, result = SwingResult(false, errorReason = "传感器不可用，请改用触控")))
        if (!available) return unavailable()
        val worker = HandlerThread("golf-motion").also { it.start(); thread = it }
        val handler = Handler(worker.looper)
        val active = object : SensorEventListener {
            val q = FloatArray(4)
            var qt = 0L
            var at = 0L
            var accel = 0.0
            var last = 0L
            var phase: Phase? = null
            var done = false
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                if (done) return
                val t = event.timestamp
                val v = event.values
                when (event.sensor.type) {
                    Sensor.TYPE_GAME_ROTATION_VECTOR -> { SensorManager.getQuaternionFromVector(q, v); qt = t }
                    Sensor.TYPE_LINEAR_ACCELERATION -> { accel = v.vector(0).length(); at = t }
                    Sensor.TYPE_GYROSCOPE -> {
                        if (at == 0L || qt == 0L) return
                        val stale = abs(t - qt) > 80_000_000L || abs(t - at) > 80_000_000L
                        val meter = if (stale) Meter(Phase.REJECTED, result = SwingResult(false, errorReason = "姿态数据中断"))
                            else detector.feed(Sample(t, Q(q[0].toDouble(), q.vector(1)), v.vector(0), accel,
                                v.any { abs(it) >= event.sensor.maximumRange * 0.99 }))
                        done = meter.result != null
                        if (phase != meter.phase || t - last >= 16_000_000L) {
                            last = t
                            phase = meter.phase
                            main.post { if (listener === this) emit(meter) }
                        }
                    }
                }
            }
        }
        listener = active
        if (!sensors.all { manager.registerListener(active, it, 10_000, handler) }) {
            stop()
            unavailable()
        } else main.postDelayed({ if (listener === active) { stop(); unavailable() } }, 21_000)
    }

    fun stop() {
        listener?.let(manager::unregisterListener)
        listener = null
        thread?.quitSafely()
        thread = null
    }
}

private fun FloatArray.vector(i: Int) = V(this[i].toDouble(), this[i+1].toDouble(), this[i+2].toDouble())
