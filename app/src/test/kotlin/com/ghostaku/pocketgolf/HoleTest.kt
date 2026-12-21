package com.ghostaku.pocketgolf

import android.graphics.*
import android.hardware.Sensor
import android.hardware.SensorManager
import android.content.Intent
import android.Manifest
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.SensorEventBuilder
import android.os.*
import android.view.MotionEvent
import android.view.View
import golf.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import kotlin.math.hypot
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class CanvasTest {
    protected val main get() = Shadows.shadowOf(Looper.getMainLooper())
    protected fun advance(ms: Long) = main.idleFor(ms, TimeUnit.MILLISECONDS)
    protected fun waitUntil(ready: () -> Boolean) {
        repeat(200) {
            advance(32)
            if (ready()) { advance(48); return }
            Thread.sleep(10)
        }
        fail("Timeout waiting for state")
    }
    protected fun MainActivity.content() = findViewById<View>(android.R.id.content)
    protected fun MainActivity.capture(name: String) {
        advance(40)
        val view = content()
        val b = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(b))
        val f = File("build/screens/$name.png")
        f.parentFile!!.mkdirs()
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        assertTrue("Blank frame $name",f.length()>10000)
    }
    protected fun MainActivity.tap(y: Float, x: Float = .5f) {
        val v = content()
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(now,now,action,v.width*x,v.height*y,0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        advance(64)
    }

    @org.junit.Before fun setupClock() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
    }

}

class HoleTest : CanvasTest() {
    @Test fun completeHole() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round != null }
                touch = true
                capture("01-course")
                tap(.738f)
                assertEquals(Panel.TOUCH,panel)
                advance(440)
                capture("02-align")
                tap(.5f)
                waitUntil { meter.phase == Phase.ARMED }
                advance(380)
                capture("03-ready")
                tap(.5f)
                assertEquals(Panel.FLIGHT,panel)
                repeat(18) { advance(40) }
                capture("04-flight")
                waitUntil { panel == Panel.MAP && round!!.stage == Stage.WALK }
                advance(800)
                capture("05-walk")
                assertTrue(round!!.leg().remaining in 30..45)
                ctrl.pause().stop().restart().start().resume().visible()
                assertEquals(1,round!!.shots)
                assist()
                waitUntil { round!!.stage == Stage.ARRIVED }
                advance(700)
                capture("06-arrived")
                tap(.5f)
                waitUntil { round!!.stage == Stage.PLAY }
                advance(780)
                assertEquals(Club.CHIP,club)
                tap(.85f)
                assertEquals(Club.PUTTER,club)
                capture("07-putt")
                tap(.738f)
                tap(.5f)
                waitUntil { meter.phase == Phase.ARMED }
                tap(.5f)
                waitUntil { panel == Panel.MAP && round!!.stage == Stage.WON }
                advance(560)
                capture("08-success")
                assertEquals(2,round!!.shots)
                assertEquals(0,round!!.steps)
                assertTrue(round!!.assisted)
                tap(.5f)
                waitUntil { round!!.shots == 0 }
            }
        }
    }

}

class StepTest : CanvasTest() {
    protected fun MainActivity.drag(x: Float, y: Float, endX: Float, endY: Float) {
        val v = content()
        val now = SystemClock.uptimeMillis()
        for (i in 0..12) {
            val t = i.coerceAtMost(11) / 11f
            val action = when (i) {
                0 -> MotionEvent.ACTION_DOWN
                12 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val e = MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,
                v.width*(x + t*(endX-x)),v.height*(y+t*(endY-y)),0)
            v.dispatchTouchEvent(e)
            e.recycle()
            advance(20)
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-xhdpi")
    fun dragAndWalkWithSyntheticCounter() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACTIVITY_RECOGNITION)
        val counter = ShadowSensor.newInstance(Sensor.TYPE_STEP_COUNTER)
        val manager = Shadows.shadowOf(app.getSystemService(SensorManager::class.java))
        manager.addSensor(counter)
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round != null }
                touch = true
                capture("small")
                tap(.738f)
                ctrl.pause().resume()
                advance(160)
                assertEquals(Panel.MAP,panel)
                assertEquals(0,round!!.shots)
                tap(.738f)
                assertEquals(Panel.TOUCH,panel)
                drag(.36f,.54f,.5f,.5f)
                assertTrue(meter.toString(),hypot(meter.x,meter.y)<0.23)
                waitUntil { meter.phase == Phase.ARMED }
                drag(.50f,.5f,.5f,.71f)
                waitUntil { panel == Panel.MAP && round!!.stage == Stage.WALK }
                val r = round!!
                assertEquals(39,r.leg().remaining)
                val service = Robolectric.buildService(WalkService::class.java).create()
                service.get().onStartCommand(Intent().putExtra("round",r.id).putExtra("shot",r.shots),0,1)
                waitUntil { manager.listeners.isNotEmpty() }
                fun event(n: Int) {
                    advance(100)
                    manager.sendSensorEventToListeners(SensorEventBuilder.newBuilder()
                        .setSensor(counter).setValues(floatArrayOf(n.toFloat()))
                        .setTimestamp(SystemClock.elapsedRealtimeNanos()).build())
                }
                event(120)
                waitUntil { round!!.source == "counter" }
                event(135)
                event(135)
                waitUntil { round!!.credit == 15 }
                advance(500)
                capture("walk-progress")
                ctrl.pause().stop()
                Robolectric.buildActivity(MainActivity::class.java).setup().use { restored ->
                    with(restored.get()) {
                    waitUntil { round?.credit == 15 }
                    event(160)
                    waitUntil { round?.stage == Stage.ARRIVED }
                    assertEquals(39,round!!.steps)
                    assertEquals(1,round!!.shots)
                    }
                }
                service.destroy()
            }
        }
    }
}
