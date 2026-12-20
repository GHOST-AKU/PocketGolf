package com.ghostaku.pocketgolf

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.*
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import golf.Reading

class StepProvider(private val context: Context) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        ?: manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    val available get() = sensor != null
    val permitted get() = Build.VERSION.SDK_INT < 29 ||
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private var emit: ((Reading) -> Unit)? = null
    private var started = 0L
    private var detected = 0L

    fun start(callback: (Reading) -> Unit): Boolean {
        val s = sensor ?: return false
        if (!permitted) return false
        started = SystemClock.elapsedRealtimeNanos()
        detected = 0
        emit = callback
        val ok = try { manager.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL) }
            catch (_: SecurityException) { false }
        if (ok && s.type == Sensor.TYPE_STEP_DETECTOR) callback(Reading("detector:$started", boot, started, 0))
        return ok
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.timestamp < started) return
        val reading = if (event.sensor.type == Sensor.TYPE_STEP_COUNTER)
            Reading("counter", boot, event.timestamp, event.values[0].toLong())
        else Reading("detector:$started", boot, event.timestamp, ++detected)
        emit?.invoke(reading)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    fun stop() { emit = null; manager.unregisterListener(this) }
}
