package com.ghostaku.pocketgolf

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.SystemClock
import golf.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.*
import org.robolectric.shadows.*
import java.io.File
import kotlin.math.*

// Integration test with virtual devices only. The optional recording is rendered by the app.
class MotionTest : CanvasTest() {
    @Test fun motionToCup() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACTIVITY_RECOGNITION)
        val manager = Shadows.shadowOf(app.getSystemService(SensorManager::class.java))
        fun device(type: Int) = ShadowSensor.newInstance(type).also {
            Shadows.shadowOf(it).setMaximumRange(40f)
            manager.addSensor(it)
        }
        val orientation = device(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val gyro = device(Sensor.TYPE_GYROSCOPE)
        val linear = device(Sensor.TYPE_LINEAR_ACCELERATION)
        val counter = device(Sensor.TYPE_STEP_COUNTER)
        fun send(sensor: Sensor, vararg data: Float) {
            manager.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(sensor)
                .setValues(data).setTimestamp(SystemClock.elapsedRealtimeNanos()).build(),sensor)
        }
        Options(app).apply {
            set("safe",true)
            save(Calibration(V(y=1.0),0.79,0.25,false))
        }
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round != null }
                assertFalse(touch)
                val view = content()
                val recording = System.getenv("GOLF_FRAMES")?.let { File(it).apply { mkdirs() } }
                val frame = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
                var number = 0
                fun snap() {
                    if (recording == null) return
                    view.draw(Canvas(frame))
                    File(recording,"${number++}.jpg").outputStream().use {
                        frame.compress(Bitmap.CompressFormat.JPEG,96,it)
                    }
                }
                fun play(n: Int) = repeat(n) { advance(40); snap() }
                fun swing(putt: Boolean) {
                    tap(.738f)
                    assertEquals(Panel.SENSOR,panel)
                    var angle = 0.0
                    fun rotate(frames: Int, omega: Double) = repeat(frames) {
                        repeat(4) {
                            advance(10)
                            angle += omega*0.01
                            send(orientation,0f,sin(angle/2).toFloat(),0f,cos(angle/2).toFloat())
                            send(linear,0f,0.1f,0f)
                            send(gyro,0f,omega.toFloat(),0f)
                        }
                        snap()
                    }
                    rotate(22,0.0)
                    assertEquals(Phase.AIM,meter.phase)
                    rotate(12,0.145)
                    rotate(36,0.0)
                    assertEquals(Phase.ARMED,meter.phase)
                    rotate(10,if (putt) 0.312 else 0.625)
                    rotate(12,if (putt) -0.35 else -0.8)
                    rotate(4,0.0)
                    assertEquals(Panel.FLIGHT,panel)
                    play(62)
                    waitUntil { panel == Panel.MAP }
                }
                play(30)
                swing(false)
                assertEquals(Stage.WALK,round!!.stage)
                val service = Robolectric.buildService(WalkService::class.java).create()
                service.get().onStartCommand(Intent().putExtra("round",round!!.id).putExtra("shot",1),0,1)
                waitUntil { manager.listeners.isNotEmpty() }
                send(counter,200f)
                waitUntil { round!!.source == "counter" }
                play(20)
                val count = round!!.leg().remaining
                repeat(count) {
                    send(counter,201f+it)
                    play(3)
                }
                waitUntil { round!!.stage == Stage.ARRIVED }
                service.destroy()
                play(37)
                tap(.5f)
                waitUntil { round!!.stage == Stage.PLAY }
                play(43)
                swing(true)
                play(42)
                assertEquals(Stage.WON,round!!.stage)
                assertEquals(count,round!!.steps)
                assertFalse(round!!.touched || round!!.assisted)
            }
        }
    }
}
