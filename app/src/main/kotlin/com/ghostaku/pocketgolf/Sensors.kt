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
    private val gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val orientation = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    // Without a fused pose we need gravity from the raw accelerometer.
    private val acceleration = orientation?.let { manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) }
        ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val available get() = gyro != null && acceleration != null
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
            var pose = Q()
            var qt = 0L
            var at = 0L
            var gt = 0L
            var accel = 0.0
            var down = V()
            var last = 0L
            var phase: Phase? = null
            var done = false
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                if (done) return
                val t = event.timestamp
                val v = event.values
                when (event.sensor.type) {
                    Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getQuaternionFromVector(q, v)
                        pose = Q(q[0].toDouble(), q.vector(1))
                        qt = t
                    }
                    Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_ACCELEROMETER -> {
                        val gravity = if (event.sensor.type == Sensor.TYPE_ACCELEROMETER)
                            SensorManager.GRAVITY_EARTH.toDouble() else 0.0
                        if (gravity>0) down = v.vector(0).unit()*-1.0
                        accel = abs(v.vector(0).length() - gravity)
                        at = t
                    }
                    Sensor.TYPE_GYROSCOPE -> {
                        if (at == 0L || (orientation != null && qt == 0L)) return
                        val dt = if (gt == 0L) 0.0 else (t - gt) / 1e9
                        val omega = v.vector(0)
                        // Bridge slower orientation updates with a short angular integration.
                        // There is no position estimate from acceleration.
                        if (qt <= gt && dt in 0.0..0.080) pose *= Q.rotation(omega*dt)
                        gt = t
                        val stale = (orientation != null && abs(t-qt)>180_000_000L) || abs(t-at)>180_000_000L
                        // Android rotation vector maps local axes to world +Z up.
                        if (orientation!=null) down=pose.relative(Q()).rotate(V(z=-1.0))
                        val limit = event.sensor.maximumRange
                        val meter = if (stale) Meter(Phase.REJECTED, result = SwingResult(false, errorReason = "传感器数据中断"))
                            else detector.feed(Sample(t,pose,omega,accel,limit > 0 && v.any { abs(it) >= limit*0.99 },down))
                        done = meter.result != null && !(detector.continuous && meter.phase==Phase.VALID)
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
        val sensors = listOfNotNull(orientation,acceleration,gyro)
        if (!sensors.all { manager.registerListener(active, it, 10_000, handler) }) {
            stop()
            unavailable()
        } else main.postDelayed({ if (listener === active) { stop(); unavailable() } }, 23_000)
    }

    fun stop() {
        listener?.let(manager::unregisterListener)
        listener = null
        thread?.quitSafely()
        thread = null
    }
}

private fun FloatArray.vector(i: Int) = V(this[i].toDouble(), this[i+1].toDouble(), this[i+2].toDouble())
