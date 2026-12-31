package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import golf.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Robolectric
import java.io.File
import kotlin.math.*

class ProjectionTest {
    @Test fun flyOverFollowsRealFlightAndNeverLiftsAPutt() {
        val r=Round(1,holeIndex=5)
        val shot=SimulationCore.shoot(r,SwingResult(true,power=1.0),0.0,true,Club.IRON7)
        val f=Flight(r,shot)
        assertTrue(f.touchdown>20)
        assertEquals(0f,f.bank(0f),0f)
        assertEquals(1f,f.bank(f.touchdown*.55f),.02f)
        assertEquals(0f,f.bank(f.path.lastIndex.toFloat()),0f)
        assertTrue(f.path.indices.drop(1).all { abs(f.bank(it.toFloat())-f.bank(it-1f))<.05f })
        val putt=r.copy(y=145.0)
        val g=Flight(putt,SimulationCore.shoot(putt,SwingResult(true,power=.42),0.0,true,Club.PUTTER))
        assertTrue(g.path.indices.all { g.bank(it.toFloat())==0f && g.path[it].z==0.0 })
        for(p in g.world) assertEquals(r.hole().height(p),p.z,1e-9)
    }


    @Test fun perpendicularProjectionIsThePlan() {
        for(h in Bay.holes) {
            val at=V()
            val s=350f/lensFor(h.length).toFloat()
            val view=MapCamera(h.world(at),195f,624f,s,0.0,0.0)
            val all=h.scenery.objects.map { it.origin } + h.green.outline + h.lakes.flatMap { it.outline }
            for(p in all) {
                assertEquals(195+p.x*s,view.x(p).toDouble(),.0001)
                assertEquals(624-p.y*s,view.y(p).toDouble(),.0001)
                assertEquals(view.y(p),view.y(p.copy(z=p.z+50)),0f)
            }
            val low=view.table(h,1f,390f,844f,Orbit())
            assertTrue(low.lens(0.0,0.0,0.0)>low.lens(0.0,h.length,0.0))
            var previous=view.y(h.world(h.cup))
            for(i in 1..100) {
                val oblique=view.table(h,i*.01f,390f,844f,Orbit())
                val flag=oblique.y(h.world(h.cup))
                assertTrue(h.name,abs(previous-flag)<7)
                assertTrue(oblique.x(h.world(at))>=195f)
                assertTrue(oblique.y(h.world(at)+V(z=4.0))<oblique.y(h.world(at)))
                previous=flag
            }
        }
    }
}

// Each Robolectric activity with a live Compose frame clock runs in its own worker.
class CameraPickerTest:CanvasTest() {
    @Test fun chooseFollowAndPlanWithoutChangingPlay() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round!=null }
                startSingle(5)
                advance(500)
                val saved=round
                tap(.658f,.87f)
                capture("camera-picker")
                tap(.326f,.425f)
                assertEquals(CameraMode.CHASE,Options(this).camera())
                repeat(24) { advance(34) }
                tap(.658f,.87f)
                tap(.326f,.888f)
                assertEquals(CameraMode.TOP,Options(this).camera())
                assertEquals(saved,round)
                assertEquals(0.0,aim,0.0)
            }
        }
    }
}

class MapViewTest:CanvasTest() {
    private fun MainActivity.tiltSwipe(start:Float,end:Float,dx:Float=0f) {
        val view=content()
        val down=SystemClock.uptimeMillis()
        for(i in 0..12) {
            val action=when(i) {
                0 -> MotionEvent.ACTION_DOWN
                12 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val y=view.height*(start+(end-start)*i/12f)
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,view.width*(.35f+dx*i/12),y,0)
            view.dispatchTouchEvent(event)
            event.recycle()
            advance(16)
        }
        // The return animation starts at finger-up. Pump the Compose frame clock.
        repeat(25) { advance(34) }
    }

    // Sample the middle of the live view. The moving dashed line and pin
    // account for a small number of pixels even at a fixed camera pose.
    private fun MainActivity.sample():IntArray {
        val view=content()
        val b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(b))
        val pixels=IntArray(80*60) {
            b.getPixel(it%80*b.width/80,b.height/3+it/80*b.height/180)
        }
        b.recycle()
        return pixels
    }
    private fun difference(a:IntArray,b:IntArray)=a.indices.count { a[it]!=b[it] }/a.size.toFloat()

    @Test fun compareAnglesAndPlayIsland() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round!=null }
                val saved=round
                touch=true
                startSingle(5)
                advance(800)
                capture("isle-2d")
                val plan=sample()
                tap(.658f,.725f)
                repeat(8) { advance(34) }
                capture("isle-between")
                repeat(16) { advance(34) }
                capture("isle-3d")
                val model=sample()
                assertTrue(difference(plan,model)>.20f)
                tiltSwipe(.38f,.61f)
                capture("isle-back")
                val back=difference(plan,sample())
                assertTrue("Return to plan changed $back of the map",back<.05f)
                tiltSwipe(.61f,.38f)
                assertTrue(difference(model,sample())<.05f)
                tiltSwipe(.47f,.47f,.35f)
                assertTrue(difference(model,sample())>.10f)
                assertEquals(Panel.MAP,panel)
                assertEquals(0.0,aim,0.0)
                assertEquals(0,round!!.shots)
                tap(.658f,.725f)
                repeat(23) { advance(34) }
                tap(.738f)
                assertEquals(Panel.TOUCH,panel)
                tap(.5f)
                waitUntil { meter.phase==Phase.ARMED }
                tap(.5f)
                assertEquals(Panel.FLIGHT,panel)
                repeat(56) { advance(34) }
                capture("isle-flight")
                waitUntil { panel==Panel.MAP }
                assertEquals(Lie.GREEN,round!!.lie())
                assertEquals(Stage.ARRIVED,round!!.stage)
                assertEquals(0,round!!.steps)
                advance(1800)
                tap(.5f)
                waitUntil { round!!.stage==Stage.PLAY }
                advance(620)
                capture("isle-green")
                guide()
                advance(400)
                capture("isle-atlas")
                tap(.94f,.22f)
                advance(400)
                capture("isle-guide")
                tap(.414f)
                repeat(24) { advance(34) }
                tap(.748f,.644f)
                capture("isle-guide-3d")
                cancel()
                resumeOfficial()
                assertEquals(saved,round)
            }
        }
    }

    @Test fun renderEachHoleFromBothCameras() {
        val output=File("build/screens/maps").apply { mkdirs() }
        val b=Bitmap.createBitmap(780,1688,Bitmap.Config.ARGB_8888)
        for(i in Bay.holes.indices) {
            val r=Round(1,holeIndex=i)
            val terrain=Terrain.render(r.hole())
            val c=Canvas(b)
            c.scale(2f,2f)
            fun frame(tilt:Float,name:String) {
                c.course(terrain,390f,844f,r,0f,.5f,null,0f,0f,0f,tilt=tilt)
                File(output,name+".png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
            }
            val id=(i+1).toString().padStart(2,'0')
            frame(0f,id+"-plan")
            val sample=IntArray(780*720)
            b.getPixels(sample,0,780,0,530,780,720)
            frame(1f,id+"-relief")
            val tilted=IntArray(sample.size)
            b.getPixels(tilted,0,780,0,530,780,720)
            assertTrue(r.hole().name,sample.indices.count { sample[it]!=tilted[it] }>sample.size/8)
        }
        b.recycle()
    }
}

class MapPreviewTest:CanvasTest() {
    // Reproducible, silent app recording from synthetic touch events.
    // Frame export is opt-in. Native Android views supply every pixel.
    @Test fun playIslandAndStrikeMill() {
        val output=System.getenv("GOLF_MAP_FRAMES")?.let { File(it).apply { mkdirs() } }
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round!=null }
                touch=true
                val display=content()
                val b=Bitmap.createBitmap(display.width,display.height,Bitmap.Config.ARGB_8888)
                var index=0
                fun record(n:Int) = repeat(n) {
                    advance(40)
                    if(output==null) return@repeat
                    display.draw(Canvas(b))
                    File(output,"%04d.jpg".format(index++)).outputStream().use {
                        b.compress(Bitmap.CompressFormat.JPEG,95,it)
                    }
                }
                fun play(hole:Int,showAngles:Boolean) {
                    startSingle(hole-1)
                    advance(500)
                    record(24)
                    if(showAngles) {
                        tap(.658f,.725f)
                        record(38)
                        tap(.658f,.725f)
                        record(24)
                    }
                    tap(.738f)
                    assertEquals(Panel.TOUCH,panel)
                    record(14)
                    tap(.5f)
                    record(26)
                    waitUntil { meter.phase==Phase.ARMED }
                    tap(.5f)
                    assertEquals(Panel.FLIGHT,panel)
                    repeat(190) { if(panel==Panel.FLIGHT) record(1) }
                    assertEquals(Panel.MAP,panel)
                    record(32)
                }
                play(6,true)
                assertEquals(Lie.GREEN,round!!.lie())
                play(8,true)
                assertEquals(ImpactKind.SAIL,review!!.shot.impacts.first().kind)
                assertEquals(1,round!!.shots)
                startSingle(16)
                advance(500)
                record(24)
                tap(.658f,.725f)
                record(60)
                b.recycle()
            }
        }
    }
}
