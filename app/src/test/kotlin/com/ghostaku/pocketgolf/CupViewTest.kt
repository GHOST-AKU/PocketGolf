package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import golf.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*

class CupViewTest:CanvasTest() {
    @Test fun paintedDiametersShareOneScale() {
        val bitmap=Bitmap.createBitmap(440,160,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        for(ppm in listOf(18f,90f,180f,350f,602f,775f)) {
            bitmap.eraseColor(0xff00af46.toInt())
            val k=puttingScale(ppm)
            val cup=(k*CUP_RADIUS).toFloat()
            val ball=(k*BALL_RADIUS).toFloat()
            canvas.pin(100f,80f,true,0f,cup)
            canvas.rollingBall(330f,80f,ball,.5,0f)
            val opening=(0..200).count { Color.green(bitmap.getPixel(it,80))<120 }
            val sphere=(260..400).count { Color.red(bitmap.getPixel(it,80))>82 }
            assertEquals(108.0/42.67,(cup/ball).toDouble(),1e-5)
            assertEquals(2*cup,opening.toFloat(),1.2f)
            assertEquals(2*ball,sphere.toFloat(),1.2f)
        }
        bitmap.recycle()
    }

    // Optional comparison reel. Only the captions are test annotations.
    @Test fun threeFinishesAndAGraze() {
        val dir=System.getenv("GOLF_CUP_FRAMES")?.let { File(it).apply { mkdirs() } }
        val r=Round(1,y=28.0)
        val terrain=Terrain.render(r.hole())
        val b=Bitmap.createBitmap(780,1300,Bitmap.Config.ARGB_8888)
        val c=Canvas(b).apply { scale(2f,2f); translate(0f,-110f) }
        var index=0
        fun example(speed:Double,angle:Double,expected:CupResult,label:String) {
            val shot=SimulationCore.shoot(r,SwingResult(true,power=speed/Club.PUTTER.speed),
                angle,true,Club.PUTTER)
            assertEquals(expected,shot.cupResult)
            if(dir==null) return
            val f=Flight(r,shot)
            val n=f.path.lastIndex
            fun record(frame:Float) {
                c.course(terrain,390f,844f,r,angle.toFloat(),.5f,f,frame/n,0f,0f)
                val title=paint(INK).apply { textSize=28f; typeface=Typeface.DEFAULT_BOLD }
                c.drawText(label,20f,161f,title)
                title.textSize=14f
                title.textAlign=Paint.Align.RIGHT
                c.drawText(fmt("2 m    /    %.2f m/s",speed),370f,160f,title)
                title.textAlign=Paint.Align.LEFT
                title.color=BLUE.toInt()
                c.drawText("球   Ø 42.67 mm     /     杯口   Ø 108 mm",20f,737f,title)
                File(dir,"%04d.jpg".format(index++)).outputStream().use {
                    b.compress(Bitmap.CompressFormat.JPEG,96,it)
                }
            }
            repeat(10) { record(0f) }
            repeat(15) { record(f.approach*(it+1)/15f) }
            repeat(38) { record(f.approach+(f.contact-f.approach)*(it+1)/38f) }
            if(n>f.contact) repeat(25) { record(f.contact+(n-f.contact)*(it+1)/25f) }
            repeat(16) { record(n.toFloat()) }
        }
        example(2.23,0.0,CupResult.NONE,"短推停住")
        example(2.45,.040,CupResult.LIP_OUT,"擦过外沿")
        example(2.45,.031,CupResult.RIM,"绕杯入洞")
        example(3.75,0.0,CupResult.DIRECT,"快推入洞")
        b.recycle()
    }
}
