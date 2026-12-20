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
        // Exercise the upgrade as well. An old profile must not gate the first shot.
        app.getSharedPreferences("controls",0).edit()
            .putBoolean("arcSafety",true).putBoolean("safe",true).putString("profile1:false","0,1,0,0.8,0.25").apply()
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
                    if (practice || putt) assertEquals(Panel.SAFETY,panel)
                    if (panel==Panel.SAFETY) {
                        assertEquals(Panel.SAFETY,panel)
                        if (putt) {
                            play(136)
                            capture("lesson-putt")
                        } else {
                            play(40)
                            capture("lesson-stance")
                            play(100)
                            capture("lesson-backswing")
                            play(62)
                            capture("lesson-down")
                            play(95)
                            capture("lesson-finish")
                            tap(.665f)
                            play(32)
                            capture("motion-intro")
                            play(39)
                        }
                        action()
                    }
                    assertEquals(Panel.SENSOR,panel)
                    var angle = 0.0
                    val axis = V(-sin(0.5),0.0,cos(0.5))
                    fun rotate(frames: Int, omega: Double) = repeat(frames) {
                        repeat(4) {
                            advance(10)
                            angle += omega*0.01
                            val pose = Q.rotation(V(x=PI/2))*Q.rotation(axis*angle)
                            send(orientation,pose.v.x.toFloat(),pose.v.y.toFloat(),pose.v.z.toFloat(),pose.w.toFloat())
                            send(linear,0f,if (omega< -5) 25f else 0.1f,0f)
                            send(gyro,(axis.x*omega).toFloat(),0f,(axis.z*omega).toFloat())
                        }
                        snap()
                    }
                    rotate(13,0.0)
                    assertEquals(Phase.AIM,meter.phase)
                    rotate(32,0.0)
                    assertEquals(Phase.ARMED,meter.phase)
                    rotate(10,if (putt) 0.30 else 0.8)
                    assertEquals(Phase.BACK,meter.phase)
                    if (!putt) capture("motion-back")
                    if (practice) {
                        rotate(3,-7.0)
                        rotate(4,7.0)
                        rotate(4,-7.0)
                        rotate(4,0.0)
                        assertEquals(3,series)
                        assertEquals(Panel.SENSOR,panel)
                        assertEquals(0,round!!.shots)
                        capture("free-series")
                        endSeries()
                    } else {
                        rotate(12,if (putt) -.615 else -3.15)
                        rotate(4,0.0)
                    }
                    assertEquals(Panel.FLIGHT,panel)
                    play(16 + flight!!.shot.playbackMillis/40)
                    waitUntil { panel == if (practice) Panel.REVIEW else Panel.MAP }
                }
                play(30)
                tap(.965f,.16f)
                assertEquals(Panel.BAG,panel)
                play(44)
                tap(.793f)
                assertTrue(practice)
                play(20)
                swing(false)
                play(55)
                capture("bay-feedback")
                assertEquals(0,round!!.shots)
                assertTrue(review!!.shot.swing.contact!!.rate>5.5)
                assertTrue(review!!.shot.launch.speed<=Club.CHIP.speed)
                rehearse(false)
                play(25)
                swing(false)
                assertEquals(Stage.WALK,round!!.stage)
                assertEquals(1,round!!.shots)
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
                assertEquals(Club.CHIP,club)
                choose(Club.PUTTER)
                play(12)
                swing(true)
                play(42)
                assertEquals(Stage.WON,round!!.stage)
                assertEquals(count,round!!.steps)
                assertFalse(round!!.touched || round!!.assisted)
                tap(.5f)
                waitUntil { round?.holeIndex==1 }
                play(39)
                guide()
                play(54)
                cancel()
                play(12)
                repeat(30) { aim=Math.toRadians(-12.0*(it+1)/30); play(1) }
                play(42)
                bag()
                play(45)
                capture("bay-driver")
            }
        }
    }
}

// No fused rotation or linear acceleration. The pause/retry path must create a
// fresh detector and one active listener, never a second settlement.
class RetryTest : CanvasTest() {
    @Test fun retryFromGreenWithBasicSensors() {
        val app = RuntimeEnvironment.getApplication()
        Options(app).set("swingLesson5",true)
        val manager = Shadows.shadowOf(app.getSystemService(SensorManager::class.java))
        val gyro = ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE)
        val accel = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        manager.addSensor(gyro)
        manager.addSensor(accel)
        fun send(sensor: Sensor, vararg values: Float) {
            manager.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(sensor)
                .setValues(values).setTimestamp(SystemClock.elapsedRealtimeNanos()).build(),sensor)
        }
        fun motion(n: Int, speed: Float) = repeat(n) {
            advance(10)
            send(accel,0f,9.81f,0f)
            send(gyro,-0.48f*speed,0f,0.88f*speed)
        }
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round != null }
                assertFalse(touch)
                tap(.738f)
                motion(100,0f)
                assertEquals(Phase.ARMED,meter.phase)
                motion(32,0.8f)
                advance(120) // a real gap in the gyro stream
                motion(2,0f)
                assertEquals(Phase.REJECTED,meter.phase)
                assertTrue(meter.result!!.errorReason.contains("中断"))
                assertEquals(0,round!!.shots)
                assertTrue(manager.listeners.isEmpty())
                advance(400)
                capture("motion-retry")
                tap(.50f)
                motion(110,0f)
                assertEquals(Phase.ARMED,meter.phase)
                motion(40,0.85f)
                motion(46,-1.2f)
                motion(10,0f)
                waitUntil { round?.shots == 1 }
                assertFalse(round!!.touched)
                assertTrue(manager.listeners.isEmpty())
            }
        }
    }
}
